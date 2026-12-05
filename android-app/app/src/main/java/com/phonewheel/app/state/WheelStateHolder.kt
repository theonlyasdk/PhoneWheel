package com.phonewheel.app.state

import com.phonewheel.app.input.AppSettings
import com.phonewheel.app.input.SteerSettings
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.LockSupport

/**
 * Lock-free / volatile state bridge between 200 Hz sensors/touch and the UDP sender thread.
 * Enforces an 80 ms minimum button pulse latch and wakes the sender immediately on button edges
 * so quick taps (e.g. Camera, Lights) are never dropped during 20 Hz idle periods.
 */
class WheelStateHolder {
    @Volatile
    var steerSettings: SteerSettings = SteerSettings()

    @Volatile
    var appSettings: AppSettings = AppSettings()

    @Volatile
    var lastRawAngleDeg: Float = 0f

    @Volatile
    var steerNormalized: Float = 0f

    // Driving mode (v1) fields
    val steerInt16 = AtomicInteger(0)
    val gasUint8 = AtomicInteger(0)
    val brakeUint8 = AtomicInteger(0)
    val buttonMask = AtomicInteger(0)
    val shiftState = AtomicInteger(0)
    val manualGear = AtomicInteger(0)

    // Standard Xbox 360 Gamepad mode (v2) fields
    @Volatile
    var isGamepadMode: Boolean = false

    @Volatile
    var gamepadGyroLeftStick: Boolean = false

    val gpLx = AtomicInteger(0)
    val gpLy = AtomicInteger(0)
    val gpRx = AtomicInteger(0)
    val gpRy = AtomicInteger(0)
    val gpLt = AtomicInteger(0)
    val gpRt = AtomicInteger(0)
    val gpButtons = AtomicInteger(0)

    // Minimum hold deadline per bit index (ms monotonic) so fast taps stay asserted >= 80 ms
    private val driveHoldUntilMs = LongArray(16)
    private val gpHoldUntilMs = LongArray(16)

    @Volatile
    var senderThreadRef: Thread? = null

    @Volatile
    var isStreamingActive: Boolean = false

    @Volatile
    var lastError: String? = null

    val packetsPerSecond = AtomicInteger(0)
    val lastRttMs = AtomicInteger(-1)
    val lastPacketAckTimeMs = AtomicLong(0L)
    val steerResetEpoch = AtomicLong(0L)

    fun markWheelReset() {
        steerResetEpoch.incrementAndGet()
    }

    fun setButtonPressed(bit: Int, pressed: Boolean) {
        updateLatchedMask(buttonMask, driveHoldUntilMs, bit, pressed)
    }

    fun setGamepadButtonPressed(bit: Int, pressed: Boolean) {
        updateLatchedMask(gpButtons, gpHoldUntilMs, bit, pressed)
    }

    fun readEffectiveDriveButtons(nowMs: Long): Int {
        return readWithHold(buttonMask.get(), driveHoldUntilMs, nowMs)
    }

    fun readEffectiveGamepadButtons(nowMs: Long): Int {
        return readWithHold(gpButtons.get(), gpHoldUntilMs, nowMs)
    }

    private fun updateLatchedMask(
        targetMask: AtomicInteger,
        holdTable: LongArray,
        bit: Int,
        pressed: Boolean,
    ) {
        val idx = Integer.numberOfTrailingZeros(bit)
        if (pressed && idx in holdTable.indices) {
            holdTable[idx] = System.nanoTime() / 1_000_000L + 85L
        }
        while (true) {
            val current = targetMask.get()
            val next = if (pressed) current or bit else current and bit.inv()
            if (targetMask.compareAndSet(current, next)) {
                LockSupport.unpark(senderThreadRef)
                return
            }
        }
    }

    private fun readWithHold(rawMask: Int, holdTable: LongArray, nowMs: Long): Int {
        var combined = rawMask
        for (i in holdTable.indices) {
            val until = holdTable[i]
            if (until > 0L) {
                if (nowMs < until) {
                    combined = combined or (1 shl i)
                } else {
                    holdTable[i] = 0L
                }
            }
        }
        return combined
    }

    fun setManualGear(gear: Int) {
        if (manualGear.getAndSet(gear.coerceIn(-1, 8)) != gear.coerceIn(-1, 8)) {
            LockSupport.unpark(senderThreadRef)
        }
    }

    fun toggleButtonBit(bit: Int): Boolean {
        while (true) {
            val current = buttonMask.get()
            val nowOn = (current and bit) == 0
            val next = if (nowOn) current or bit else current and bit.inv()
            if (buttonMask.compareAndSet(current, next)) {
                LockSupport.unpark(senderThreadRef)
                return nowOn
            }
        }
    }

    fun resetControls() {
        markWheelReset()
        steerNormalized = 0f
        steerInt16.set(0)
        gasUint8.set(0)
        brakeUint8.set(0)
        buttonMask.set(0)
        shiftState.set(0)
        manualGear.set(0)
        gpLx.set(0)
        gpLy.set(0)
        gpRx.set(0)
        gpRy.set(0)
        gpLt.set(0)
        gpRt.set(0)
        gpButtons.set(0)
        driveHoldUntilMs.fill(0L)
        gpHoldUntilMs.fill(0L)
    }
}
