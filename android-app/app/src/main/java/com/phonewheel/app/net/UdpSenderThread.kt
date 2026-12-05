package com.phonewheel.app.net

import android.content.Context
import android.net.wifi.WifiManager
import android.os.Build
import android.util.Log
import com.phonewheel.app.input.GearboxMode
import com.phonewheel.app.protocol.WheelPacket
import com.phonewheel.app.state.WheelStateHolder
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.nio.ByteBuffer
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.LockSupport
import kotlin.math.abs

/**
 * Dedicated UDP sender thread: supports v1 (20B Driving) and v2 (24B Full Xbox 360 Gamepad).
 * Uses LockSupport.parkNanos so button presses wake the thread immediately even when idle at 20 Hz.
 */
class UdpSenderThread(
    context: Context,
    private val stateHolder: WheelStateHolder,
) {
    private val wifiManager = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
    private var wifiLock: WifiManager.WifiLock? = null

    @Volatile
    private var running = false
    private var workerThread: Thread? = null

    @Volatile
    private var targetHost: String = ""

    @Volatile
    private var targetPort: Int = 5555

    @Volatile
    private var pairingToken: Long = 0L

    private val seqCounter = AtomicLong(1L)

    fun start(host: String, port: Int, pairingCode: String) {
        stop()
        if (host.isBlank() || pairingCode.isBlank()) return

        targetHost = host.trim()
        targetPort = port.coerceIn(1, 65535)
        pairingToken = WheelPacket.deriveToken(pairingCode)
        stateHolder.lastError = null
        stateHolder.lastRttMs.set(-1)
        stateHolder.lastPacketAckTimeMs.set(0L)
        running = true
        stateHolder.isStreamingActive = true
        acquireWifiLock()

        workerThread = Thread(::runLoop, "PhoneWheel-UDP").apply {
            priority = Thread.MAX_PRIORITY
            stateHolder.senderThreadRef = this
            start()
        }
    }

    fun stop() {
        running = false
        stateHolder.isStreamingActive = false
        workerThread?.let { thread ->
            LockSupport.unpark(thread)
            try {
                thread.join(250)
            } catch (_: InterruptedException) {
            }
        }
        stateHolder.senderThreadRef = null
        workerThread = null
        stateHolder.packetsPerSecond.set(0)
        releaseWifiLock()
    }

    @Suppress("DEPRECATION")
    private fun acquireWifiLock() {
        val wm = wifiManager ?: return
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            WifiManager.WIFI_MODE_FULL_LOW_LATENCY
        } else {
            WifiManager.WIFI_MODE_FULL_HIGH_PERF
        }
        try {
            val lock = wm.createWifiLock(mode, "PhoneWheel:LowLatency")
            lock.setReferenceCounted(false)
            lock.acquire()
            wifiLock = lock
        } catch (_: SecurityException) {
        }
    }

    private fun releaseWifiLock() {
        try {
            wifiLock?.let { if (it.isHeld) it.release() }
        } catch (_: RuntimeException) {
        }
        wifiLock = null
    }

    private fun runLoop() {
        val sendBuffer = ByteBuffer.allocate(WheelPacket.PACKET_SIZE_GAMEPAD)
        val sendBytes = sendBuffer.array()
        val recvBytes = ByteArray(WheelPacket.PACKET_SIZE_GAMEPAD)
        val pingSentNanos = ConcurrentHashMap<Long, Long>()

        var socket: DatagramSocket? = null
        try {
            val address = InetAddress.getByName(targetHost)
            socket = DatagramSocket().apply {
                soTimeout = 500
            }

            var lastHash = 0L
            var lastMoveNanos = System.nanoTime()
            var lastPingNanos = 0L
            var hzCounter = 0
            var hzWindowStart = System.nanoTime()

            val echoThread = Thread({
                val rxPacket = DatagramPacket(recvBytes, recvBytes.size)
                while (running && !socket.isClosed) {
                    try {
                        socket.receive(rxPacket)
                        if (rxPacket.length >= WheelPacket.PACKET_SIZE &&
                            recvBytes[0] == WheelPacket.MAGIC_0 &&
                            recvBytes[1] == WheelPacket.MAGIC_1
                        ) {
                            val rxBuf = ByteBuffer.wrap(recvBytes).order(java.nio.ByteOrder.LITTLE_ENDIAN)
                            val echoSeq = rxBuf.getInt(4).toLong() and 0xFFFFFFFFL
                            val sentAt = pingSentNanos.remove(echoSeq)
                            if (sentAt != null) {
                                val rttMs = ((System.nanoTime() - sentAt) / 1_000_000L).toInt().coerceAtLeast(0)
                                stateHolder.lastRttMs.set(rttMs)
                                stateHolder.lastPacketAckTimeMs.set(System.currentTimeMillis())
                            }
                        }
                    } catch (_: SocketTimeoutException) {
                    } catch (_: Exception) {
                        if (!running || socket.isClosed) break
                    }
                }
            }, "PhoneWheel-Echo").apply {
                isDaemon = true
                start()
            }

            val txPacket = DatagramPacket(sendBytes, WheelPacket.PACKET_SIZE, address, targetPort)

            while (running) {
                val loopStart = System.nanoTime()
                val nowMs = loopStart / 1_000_000L
                val seq = seqCounter.getAndIncrement() and 0xFFFFFFFFL

                val isPing = (loopStart - lastPingNanos) >= 1_000_000_000L
                val settings = stateHolder.appSettings
                val isManualGear = !stateHolder.isGamepadMode && settings.gearboxMode == GearboxMode.MANUAL
                val styleBits = WheelPacket.wheelStyleFlagBits(settings.wheelStyle)
                val flags = (if (isPing) WheelPacket.FLAG_PING else 0) or
                    (if (isManualGear) WheelPacket.FLAG_MANUAL_GEAR else 0) or
                    styleBits
                if (isPing) {
                    lastPingNanos = loopStart
                    pingSentNanos[seq] = loopStart
                    if (pingSentNanos.size > 16) {
                        pingSentNanos.clear()
                    }
                }

                val stateHash: Long
                val nonZero: Boolean
                if (stateHolder.isGamepadMode) {
                    val lx = if (stateHolder.gamepadGyroLeftStick) {
                        stateHolder.steerInt16.get()
                    } else {
                        stateHolder.gpLx.get()
                    }
                    val ly = stateHolder.gpLy.get()
                    val rx = stateHolder.gpRx.get()
                    val ry = stateHolder.gpRy.get()
                    val lt = stateHolder.gpLt.get()
                    val rt = stateHolder.gpRt.get()
                    val btns = stateHolder.readEffectiveGamepadButtons(nowMs)
                    stateHash = (lx.toLong() * 31L) xor ly.toLong() xor (rx.toLong() shl 16) xor
                        (ry.toLong() shl 24) xor (lt.toLong() shl 32) xor (rt.toLong() shl 40) xor (btns.toLong() shl 48)
                    nonZero = abs(lx) > 40 || abs(ly) > 40 || abs(rx) > 40 || abs(ry) > 40 || lt > 0 || rt > 0 || btns != 0

                    WheelPacket.encodeGamepadInto(
                        buffer = sendBuffer,
                        seq = seq,
                        lx = lx,
                        ly = ly,
                        rx = rx,
                        ry = ry,
                        lt = lt,
                        rt = rt,
                        buttons = btns,
                        token = pairingToken,
                        flags = flags,
                    )
                    txPacket.length = WheelPacket.PACKET_SIZE_GAMEPAD
                } else {
                    val steer = stateHolder.steerInt16.get()
                    val gas = stateHolder.gasUint8.get()
                    val brake = stateHolder.brakeUint8.get()
                    val buttons = stateHolder.readEffectiveDriveButtons(nowMs)
                    val shift = if (isManualGear) stateHolder.manualGear.get() else stateHolder.shiftState.get()
                    val reserved = if (isManualGear) settings.manualGearCount.forwardGears else 0
                    stateHash = (steer.toLong() / 40L) xor (gas.toLong() shl 16) xor
                        (brake.toLong() shl 24) xor (buttons.toLong() shl 32) xor
                        (shift.toLong() shl 48) xor (reserved.toLong() shl 56)
                    nonZero = abs(steer) > 40 || gas > 0 || brake > 0 || buttons != 0 || shift != 0

                    WheelPacket.encodeInto(
                        buffer = sendBuffer,
                        seq = seq,
                        steer = steer,
                        gas = gas,
                        brake = brake,
                        buttons = buttons,
                        shift = shift,
                        token = pairingToken,
                        flags = flags,
                        reserved = reserved,
                    )
                    txPacket.length = WheelPacket.PACKET_SIZE
                }

                if (stateHash != lastHash || nonZero) {
                    lastMoveNanos = loopStart
                }
                lastHash = stateHash

                socket.send(txPacket)
                hzCounter++

                val now = System.nanoTime()
                if (now - hzWindowStart >= 1_000_000_000L) {
                    stateHolder.packetsPerSecond.set(hzCounter)
                    hzCounter = 0
                    hzWindowStart = now
                }

                val active = (now - lastMoveNanos) < 500_000_000L
                val targetHz = stateHolder.appSettings.sendRateHz.coerceIn(50, 150)
                val intervalNs = if (active) (1_000_000_000L / targetHz) else 50_000_000L
                val sleepNs = intervalNs - (now - loopStart)
                if (sleepNs > 500_000L) {
                    LockSupport.parkNanos(sleepNs)
                }
            }

            // Send neutral packet immediately on stop/pause
            WheelPacket.encodeInto(
                buffer = sendBuffer,
                seq = seqCounter.getAndIncrement() and 0xFFFFFFFFL,
                steer = 0,
                gas = 0,
                brake = 0,
                buttons = 0,
                shift = 0,
                token = pairingToken,
                flags = WheelPacket.FLAG_NEUTRAL,
            )
            txPacket.length = WheelPacket.PACKET_SIZE
            socket.send(txPacket)
            echoThread.interrupt()
        } catch (exc: Exception) {
            Log.w("PhoneWheel-UDP", "Sender loop failed: ${exc.message}")
            stateHolder.lastError = exc.localizedMessage ?: "Network error"
        } finally {
            socket?.close()
        }
    }
}
