package com.phonewheel.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.phonewheel.app.data.ConnectionConfig
import com.phonewheel.app.data.WheelPreferences
import com.phonewheel.app.haptics.HapticController
import com.phonewheel.app.input.AppSettings
import com.phonewheel.app.input.ControlOffset
import com.phonewheel.app.input.ControlSlotId
import com.phonewheel.app.input.CustomLayoutConfig
import com.phonewheel.app.input.DriveAction
import com.phonewheel.app.input.GearboxMode
import com.phonewheel.app.input.SteerMath
import com.phonewheel.app.input.SteerSettings
import com.phonewheel.app.net.UdpDiscovery
import com.phonewheel.app.net.UdpSenderThread
import com.phonewheel.app.sensor.SteerSensorManager
import com.phonewheel.app.state.WheelStateHolder

/**
 * Shared process-level runtime bridging MainActivity (Drive) and SettingsActivity
 * so live wheel telemetry and UDP streaming continue smoothly across Activity transitions.
 */
object PhoneWheelRuntime {
    private var initialized = false

    lateinit var prefs: WheelPreferences
        private set
    val stateHolder = WheelStateHolder()
    lateinit var haptics: HapticController
        private set
    lateinit var sensorManager: SteerSensorManager
        private set
    lateinit var senderThread: UdpSenderThread
        private set

    var connectionConfig by mutableStateOf(ConnectionConfig())
        private set
    var steerSettings by mutableStateOf(SteerSettings())
        private set
    var appSettings by mutableStateOf(AppSettings())
        private set
    var hasLocalNetworkPermission by mutableStateOf(true)
        private set
    var isGamepadMode by mutableStateOf(false)
        private set
    var gamepadGyroLeftStick by mutableStateOf(false)
        private set
    var customLayoutConfig by mutableStateOf(CustomLayoutConfig())
        private set
    var isEditingLayout by mutableStateOf(false)
        private set

    @Volatile
    var hasShownLaunchSplash: Boolean = false

    @Volatile
    private var appContext: Context? = null

    @Volatile
    private var activeClients = 0

    @Volatile
    private var autoDiscoverActive = false
    private var autoDiscoverThread: Thread? = null

    fun ensureInitialized(context: Context) {
        if (initialized) return
        val appCtx = context.applicationContext
        appContext = appCtx
        prefs = WheelPreferences(appCtx)
        haptics = HapticController(appCtx)
        sensorManager = SteerSensorManager(appCtx, stateHolder, haptics)
        senderThread = UdpSenderThread(appCtx, stateHolder)

        connectionConfig = prefs.loadConnection()
        steerSettings = prefs.loadSteerSettings()
        appSettings = prefs.loadAppSettings()
        customLayoutConfig = prefs.loadCustomLayout()

        stateHolder.steerSettings = steerSettings
        stateHolder.appSettings = appSettings
        haptics.settings = appSettings
        refreshLocalNetworkPermission(appCtx)
        initialized = true
    }

    fun refreshLocalNetworkPermission(context: Context? = appContext): Boolean {
        val ctx = context ?: return true
        val granted = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
            ContextCompat.checkSelfPermission(
                ctx,
                Manifest.permission.ACCESS_LOCAL_NETWORK,
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
        hasLocalNetworkPermission = granted
        return granted
    }

    fun onLocalNetworkPermissionResult(granted: Boolean) {
        hasLocalNetworkPermission = granted
        if (granted && activeClients > 0 && connectionConfig.setupDone) {
            stateHolder.lastError = null
            startStreaming()
        }
    }

    fun updateSteerSettings(updated: SteerSettings) {
        steerSettings = updated
        stateHolder.steerSettings = updated
        prefs.saveSteerSettings(updated)
    }

    fun updateAppSettings(updated: AppSettings) {
        if (updated.gearboxMode == GearboxMode.DCT) {
            stateHolder.setManualGear(0)
        } else if (stateHolder.manualGear.get() > updated.manualGearCount.forwardGears) {
            stateHolder.setManualGear(0)
        }
        appSettings = updated
        stateHolder.appSettings = updated
        haptics.settings = updated
        prefs.saveAppSettings(updated)
    }

    fun updateConnection(updated: ConnectionConfig) {
        connectionConfig = updated
        prefs.saveConnection(updated)
        if (activeClients > 0) {
            startStreaming()
        }
    }

    fun recenterNow() {
        val currentWrapped = sensorManager.resetUnwrapToCurrent()
        val cleanOffset = SteerMath.wrapDeltaDeg(currentWrapped)
        stateHolder.steerNormalized = 0f
        stateHolder.steerInt16.set(0)
        stateHolder.markWheelReset()
        updateSteerSettings(steerSettings.copy(centerOffsetDeg = cleanOffset))
        haptics.triggerUiTap()
    }

    fun switchGamepadMode(enabled: Boolean) {
        if (isGamepadMode == enabled) return
        stateHolder.resetControls()
        isGamepadMode = enabled
        stateHolder.isGamepadMode = enabled
        haptics.triggerButtonPress()
    }

    fun setGamepadGyroStick(enabled: Boolean) {
        gamepadGyroLeftStick = enabled
        stateHolder.gamepadGyroLeftStick = enabled
        haptics.triggerUiTap()
    }

    fun startLayoutEditor() {
        isGamepadMode = false
        stateHolder.isGamepadMode = false
        stateHolder.resetControls()
        isEditingLayout = true
    }

    fun finishLayoutEditor() {
        isEditingLayout = false
    }

    fun moveControlSlot(slot: ControlSlotId, deltaXDp: Float, deltaYDp: Float) {
        val current = customLayoutConfig.offsetFor(slot)
        val nextOffset = ControlOffset(
            xDp = (current.xDp + deltaXDp).coerceIn(-400f, 400f),
            yDp = (current.yDp + deltaYDp).coerceIn(-250f, 250f),
        )
        val updated = customLayoutConfig.copy(
            offsets = customLayoutConfig.offsets + (slot to nextOffset),
        )
        customLayoutConfig = updated
        prefs.saveCustomLayout(updated)
    }

    fun updateButtonMapping(slot: ControlSlotId, action: DriveAction) {
        val updated = customLayoutConfig.copy(
            buttonMappings = customLayoutConfig.buttonMappings + (slot to action),
        )
        customLayoutConfig = updated
        prefs.saveCustomLayout(updated)
    }

    fun resetLayoutOffsets() {
        val updated = customLayoutConfig.copy(offsets = emptyMap())
        customLayoutConfig = updated
        prefs.saveCustomLayout(updated)
        haptics.triggerUiTap()
    }

    fun resetButtonMappings() {
        val updated = customLayoutConfig.copy(buttonMappings = CustomLayoutConfig.defaultButtonMappings())
        customLayoutConfig = updated
        prefs.saveCustomLayout(updated)
        haptics.triggerUiTap()
    }

    fun onActivityStarted() {
        activeClients++
        if (connectionConfig.setupDone) {
            startStreaming()
        }
    }

    fun onActivityStopped() {
        activeClients = (activeClients - 1).coerceAtLeast(0)
        if (activeClients == 0) {
            stopStreaming()
        }
    }

    fun startStreaming() {
        sensorManager.start()
        if (!refreshLocalNetworkPermission()) {
            stateHolder.lastError = "Local network permission required"
            return
        }
        stateHolder.lastError = null
        if (connectionConfig.host.isNotBlank() && connectionConfig.pairingCode.length == 6) {
            senderThread.start(
                host = connectionConfig.host,
                port = connectionConfig.port,
                pairingCode = connectionConfig.pairingCode,
            )
        }
        startAutoReconnectDiscovery()
    }

    fun stopStreaming() {
        autoDiscoverActive = false
        autoDiscoverThread?.interrupt()
        autoDiscoverThread = null
        sensorManager.stop()
        senderThread.stop()
        stateHolder.resetControls()
    }

    private fun startAutoReconnectDiscovery() {
        if (autoDiscoverActive) return
        autoDiscoverActive = true
        autoDiscoverThread = Thread({
            try {
                Thread.sleep(1500)
                while (autoDiscoverActive) {
                    val lastAck = stateHolder.lastPacketAckTimeMs.get()
                    val stale = lastAck == 0L || (System.currentTimeMillis() - lastAck) > 2500L
                    if (stale) {
                        val found = UdpDiscovery.probeOnce(port = connectionConfig.port, timeoutMs = 450)
                        if (found != null && (found.host != connectionConfig.host || found.pairingCode != connectionConfig.pairingCode)) {
                            val updated = ConnectionConfig(
                                host = found.host,
                                port = found.port,
                                pairingCode = found.pairingCode,
                                setupDone = true,
                            )
                            connectionConfig = updated
                            prefs.saveConnection(updated)
                            senderThread.start(updated.host, updated.port, updated.pairingCode)
                        }
                    }
                    Thread.sleep(2000)
                }
            } catch (_: InterruptedException) {
            }
        }, "PhoneWheel-AutoDiscover").apply {
            isDaemon = true
            start()
        }
    }
}
