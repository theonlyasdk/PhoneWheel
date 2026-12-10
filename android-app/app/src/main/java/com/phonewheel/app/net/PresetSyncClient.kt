package com.phonewheel.app.net

import android.os.Handler
import android.os.Looper
import com.phonewheel.app.input.DrivingPreset
import com.phonewheel.app.input.DrivingPresets
import com.phonewheel.app.input.PresetCodec
import com.phonewheel.app.input.PresetManifestEntry
import com.phonewheel.app.input.PresetStoreState
import com.phonewheel.app.input.PresetSyncManifest
import com.phonewheel.app.protocol.WheelPacket
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledFuture
import java.util.concurrent.TimeUnit
import kotlin.concurrent.Volatile

enum class PresetSyncState(val label: String) {
    OFFLINE("Local only"),
    SYNCING("Syncing with PC…"),
    SYNCED("Synced with PC"),
}

/**
 * Bidirectional UDP sync client for DrivingPresets over the paired port (default 5555).
 * Uses token-authenticated PW_SYNC1| messages so zero extra firewall ports are required.
 */
class PresetSyncClient(
    private val storeProvider: () -> PresetStoreState,
    private val onRemotePresetApplied: (
        mergedStore: PresetStoreState,
        activeChanged: Boolean,
    ) -> Unit,
    private val onSyncStateChanged: (PresetSyncState) -> Unit,
) {
    companion object {
        private const val PREFIX = "PW_SYNC1|"
        private const val PERIODIC_SYNC_SEC = 3L
    }

    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadScheduledExecutor { r ->
        Thread(r, "PhoneWheel-PresetSync").apply { isDaemon = true }
    }

    @Volatile
    private var host: String = ""

    @Volatile
    private var port: Int = 5555

    @Volatile
    private var pairingCode: String = ""

    @Volatile
    private var active: Boolean = false

    private var periodicFuture: ScheduledFuture<*>? = null
    private var debounceFuture: ScheduledFuture<*>? = null

    fun start(host: String, port: Int, pairingCode: String) {
        this.host = host.trim()
        this.port = port.coerceIn(1, 65535)
        this.pairingCode = pairingCode.trim()
        active = this.host.isNotBlank() && this.pairingCode.length == 6
        periodicFuture?.cancel(false)
        if (!active) {
            postSyncState(PresetSyncState.OFFLINE)
            return
        }
        periodicFuture = executor.scheduleWithFixedDelay(
            {
                try {
                    syncOnce()
                } catch (_: Exception) {
                }
            },
            0L,
            PERIODIC_SYNC_SEC,
            TimeUnit.SECONDS,
        )
    }

    fun stop() {
        active = false
        periodicFuture?.cancel(false)
        periodicFuture = null
        debounceFuture?.cancel(false)
        debounceFuture = null
        postSyncState(PresetSyncState.OFFLINE)
    }

    fun requestSyncSoon(delayMs: Long = 350L) {
        if (!active) return
        debounceFuture?.cancel(false)
        debounceFuture = executor.schedule(
            {
                try {
                    syncOnce()
                } catch (_: Exception) {
                }
            },
            delayMs,
            TimeUnit.MILLISECONDS,
        )
    }

    private fun postSyncState(state: PresetSyncState) {
        mainHandler.post { onSyncStateChanged(state) }
    }

    @Synchronized
    private fun syncOnce() {
        if (!active) return
        val targetHost = host
        val targetPort = port
        val code = pairingCode
        if (targetHost.isBlank() || code.length != 6) return

        val tokenHex = WheelPacket.deriveToken(code).toString(16).padStart(8, '0')
        val localSnapshot = storeProvider()
        val manifest = PresetSyncManifest(
            activePresetId = localSnapshot.activePresetId,
            activeUpdatedAtMs = localSnapshot.activeUpdatedAtMs,
            entries = localSnapshot.presets.map {
                PresetManifestEntry(id = it.id, updatedAtMs = it.updatedAtMs, deletedAtMs = it.deletedAtMs)
            },
        )

        var socket: DatagramSocket? = null
        try {
            val address = InetAddress.getByName(targetHost)
            socket = DatagramSocket().apply { soTimeout = 700 }

            val manifestMsg = "${PREFIX}MANIFEST|$tokenHex|${PresetCodec.encodeManifest(manifest)}"
                .toByteArray(Charsets.UTF_8)
            socket.send(DatagramPacket(manifestMsg, manifestMsg.size, address, targetPort))

            val rxBuf = ByteArray(8192)
            val rxPacket = DatagramPacket(rxBuf, rxBuf.size)
            socket.receive(rxPacket)
            val respText = String(rxPacket.data, 0, rxPacket.length, Charsets.UTF_8)
            val parts = respText.split('|', limit = 4)
            if (parts.size < 4 || parts[0] != "PW_SYNC1" || parts[1] != "MANIFEST_RESP" || parts[2] != tokenHex) {
                return
            }

            postSyncState(PresetSyncState.SYNCING)
            val respInfo = parseManifestResponse(parts[3]) ?: run {
                postSyncState(PresetSyncState.SYNCED)
                return
            }

            // 1. Push presets that are newer on Phone
            val byId = localSnapshot.presets.associateBy { it.id }
            for (pushId in respInfo.pullFromPhone) {
                val preset = byId[pushId] ?: continue
                val putMsg = "${PREFIX}PUT|$tokenHex|${PresetCodec.encodePreset(preset)}"
                    .toByteArray(Charsets.UTF_8)
                socket.send(DatagramPacket(putMsg, putMsg.size, address, targetPort))
                try {
                    socket.receive(rxPacket) // drain ACK
                } catch (_: SocketTimeoutException) {
                }
            }

            // 2. Pull presets that are newer on PC
            val pulledPresets = mutableListOf<DrivingPreset>()
            for (pullId in respInfo.pushToPhone) {
                val getMsg = "${PREFIX}GET|$tokenHex|$pullId".toByteArray(Charsets.UTF_8)
                socket.send(DatagramPacket(getMsg, getMsg.size, address, targetPort))
                try {
                    socket.receive(rxPacket)
                    val pText = String(rxPacket.data, 0, rxPacket.length, Charsets.UTF_8)
                    val pParts = pText.split('|', limit = 4)
                    if (pParts.size == 4 && pParts[0] == "PW_SYNC1" && pParts[1] == "PUT" && pParts[2] == tokenHex) {
                        PresetCodec.decodePreset(pParts[3])?.let { pulledPresets.add(it) }
                    }
                } catch (_: SocketTimeoutException) {
                }
            }

            val remoteActiveNewer = respInfo.activeUpdatedAtMs > localSnapshot.activeUpdatedAtMs
            if (pulledPresets.isNotEmpty() || remoteActiveNewer) {
                mainHandler.post {
                    val latestLocal = storeProvider()
                    val incoming = PresetStoreState(
                        activePresetId = respInfo.activePresetId,
                        activeUpdatedAtMs = respInfo.activeUpdatedAtMs,
                        presets = pulledPresets,
                    )
                    val merged = DrivingPresets.mergeStores(latestLocal, incoming)
                    val activeChanged = merged.activePresetId != latestLocal.activePresetId ||
                        pulledPresets.any { it.id == merged.activePresetId }
                    onRemotePresetApplied(merged, activeChanged)
                }
            }
            postSyncState(PresetSyncState.SYNCED)
        } catch (_: SocketTimeoutException) {
            postSyncState(PresetSyncState.OFFLINE)
        } catch (_: Exception) {
            postSyncState(PresetSyncState.OFFLINE)
        } finally {
            socket?.close()
        }
    }

    private data class ManifestResponse(
        val activePresetId: String,
        val activeUpdatedAtMs: Long,
        val pullFromPhone: List<String>,
        val pushToPhone: List<String>,
    )

    private fun parseManifestResponse(json: String): ManifestResponse? {
        // Use org.json in Android runtime cleanly (not called in JVM unit tests)
        return try {
            val obj = org.json.JSONObject(json)
            val activeId = obj.optString("active_preset_id", DrivingPresets.BUILTIN_ARCADE_ID)
            val activeUpdated = obj.optLong("active_updated_at_ms", 0L)
            val pullArr = obj.optJSONArray("pull_from_phone")
            val pushArr = obj.optJSONArray("push_to_phone")
            val pull = buildList {
                if (pullArr != null) {
                    for (i in 0 until pullArr.length()) add(pullArr.getString(i))
                }
            }
            val push = buildList {
                if (pushArr != null) {
                    for (i in 0 until pushArr.length()) add(pushArr.getString(i))
                }
            }
            ManifestResponse(activeId, activeUpdated, pull, push)
        } catch (_: Exception) {
            null
        }
    }
}
