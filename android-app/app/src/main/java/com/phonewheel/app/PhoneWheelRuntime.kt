package com.phonewheel.app

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import com.phonewheel.app.data.ConnectionConfig
import com.phonewheel.app.data.UpdatePreferences
import com.phonewheel.app.data.WheelPreferences
import com.phonewheel.app.haptics.HapticController
import com.phonewheel.app.input.AppSettings
import com.phonewheel.app.input.ControlOffset
import com.phonewheel.app.input.ControlSlotId
import com.phonewheel.app.input.CustomLayoutConfig
import com.phonewheel.app.input.DriveAction
import com.phonewheel.app.input.DrivingPreset
import com.phonewheel.app.input.DrivingPresets
import com.phonewheel.app.input.GearboxMode
import com.phonewheel.app.input.PedalGearProfile
import com.phonewheel.app.input.PresetStoreState
import com.phonewheel.app.input.SteerMath
import com.phonewheel.app.input.SteerProfile
import com.phonewheel.app.input.SteerSettings
import com.phonewheel.app.net.PresetSyncClient
import com.phonewheel.app.net.PresetSyncState
import com.phonewheel.app.net.UdpDiscovery
import com.phonewheel.app.net.UdpSenderThread
import com.phonewheel.app.sensor.SteerSensorManager
import com.phonewheel.app.state.WheelStateHolder
import com.phonewheel.app.update.AppUpdateState
import com.phonewheel.app.update.AppUpdater
import com.phonewheel.app.update.UpdateCancelledException
import com.phonewheel.app.update.UpdateCheckOutcome
import com.phonewheel.app.update.UpdateStage
import java.io.File
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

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
    var presetStore by mutableStateOf(PresetStoreState())
        private set
    var presetSyncState by mutableStateOf(PresetSyncState.OFFLINE)
        private set
    var updatePreferences by mutableStateOf(UpdatePreferences())
        private set
    var updateState by mutableStateOf(AppUpdateState())
        private set
    var showUpdateDialog by mutableStateOf(false)
        private set

    private lateinit var presetSyncClient: PresetSyncClient
    private val mainHandler = Handler(Looper.getMainLooper())
    private val updateExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "PhoneWheel-Updater").apply { isDaemon = true }
    }
    private val updateDownloadCancelled = AtomicBoolean(false)

    @Volatile
    private var startupUpdateCheckAttempted = false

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
        presetStore = prefs.loadPresetStore(steerSettings, appSettings, customLayoutConfig)
        applyPresetFieldsLocally(presetStore.activePreset)

        val currentVer = AppUpdater.appVersionName(appCtx)
        updatePreferences = prefs.loadUpdatePreferences()
        updateState = AppUpdateState(currentVersion = currentVer)

        presetSyncClient = PresetSyncClient(
            storeProvider = { presetStore },
            onRemotePresetApplied = { merged, activeChanged ->
                presetStore = merged
                prefs.savePresetStore(merged)
                if (activeChanged) {
                    applyPresetFieldsLocally(merged.activePreset)
                }
            },
            onSyncStateChanged = { state ->
                presetSyncState = state
            },
        )

        stateHolder.steerSettings = steerSettings
        stateHolder.appSettings = appSettings
        haptics.settings = appSettings
        refreshLocalNetworkPermission(appCtx)
        initialized = true
    }

    private fun applyPresetFieldsLocally(preset: DrivingPreset) {
        val nextSteer = preset.steer.applyTo(steerSettings)
        val nextApp = preset.pedalGear.applyTo(appSettings)
        val nextLayout = preset.layout

        if (nextApp.gearboxMode == GearboxMode.DCT) {
            stateHolder.setManualGear(0)
        } else if (stateHolder.manualGear.get() > nextApp.manualGearCount.forwardGears) {
            stateHolder.setManualGear(0)
        }

        steerSettings = nextSteer
        stateHolder.steerSettings = nextSteer
        prefs.saveSteerSettings(nextSteer)

        appSettings = nextApp
        stateHolder.appSettings = nextApp
        haptics.settings = nextApp
        prefs.saveAppSettings(nextApp)

        customLayoutConfig = nextLayout
        prefs.saveCustomLayout(nextLayout)
    }

    private fun autoSaveActivePreset(
        steer: SteerProfile? = null,
        pedalGear: PedalGearProfile? = null,
        layout: CustomLayoutConfig? = null,
    ) {
        val cur = presetStore
        val active = cur.activePreset
        val nextPreset = active.copy(
            updatedAtMs = System.currentTimeMillis(),
            steer = steer ?: active.steer,
            pedalGear = pedalGear ?: active.pedalGear,
            layout = layout ?: active.layout,
        )
        if (nextPreset.hasSameConfig(active)) return
        val nextList = cur.presets.map { if (it.id == active.id) nextPreset else it }
        val updatedStore = cur.copy(presets = nextList)
        presetStore = updatedStore
        prefs.savePresetStore(updatedStore)
        presetSyncClient.requestSyncSoon()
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
        val oldProfile = SteerProfile.from(steerSettings)
        val newProfile = SteerProfile.from(updated)
        steerSettings = updated
        stateHolder.steerSettings = updated
        prefs.saveSteerSettings(updated)
        if (oldProfile != newProfile) {
            autoSaveActivePreset(steer = newProfile)
        }
    }

    fun updateAppSettings(updated: AppSettings) {
        val oldProfile = PedalGearProfile.from(appSettings)
        val newProfile = PedalGearProfile.from(updated)
        if (updated.gearboxMode == GearboxMode.DCT) {
            stateHolder.setManualGear(0)
        } else if (stateHolder.manualGear.get() > updated.manualGearCount.forwardGears) {
            stateHolder.setManualGear(0)
        }
        appSettings = updated
        stateHolder.appSettings = updated
        haptics.settings = updated
        prefs.saveAppSettings(updated)
        if (oldProfile != newProfile) {
            autoSaveActivePreset(pedalGear = newProfile)
        }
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
        autoSaveActivePreset(layout = updated)
    }

    fun updateButtonMapping(slot: ControlSlotId, action: DriveAction) {
        val updated = customLayoutConfig.copy(
            buttonMappings = customLayoutConfig.buttonMappings + (slot to action),
        )
        customLayoutConfig = updated
        prefs.saveCustomLayout(updated)
        autoSaveActivePreset(layout = updated)
    }

    fun resetLayoutOffsets() {
        val updated = customLayoutConfig.copy(offsets = emptyMap())
        customLayoutConfig = updated
        prefs.saveCustomLayout(updated)
        autoSaveActivePreset(layout = updated)
        haptics.triggerUiTap()
    }

    fun resetButtonMappings() {
        val updated = customLayoutConfig.copy(buttonMappings = CustomLayoutConfig.defaultButtonMappings())
        customLayoutConfig = updated
        prefs.saveCustomLayout(updated)
        autoSaveActivePreset(layout = updated)
        haptics.triggerUiTap()
    }

    fun selectPreset(presetId: String) {
        val target = presetStore.visiblePresets.firstOrNull { it.id == presetId } ?: return
        val now = System.currentTimeMillis()
        val updatedStore = presetStore.copy(
            activePresetId = target.id,
            activeUpdatedAtMs = now,
        )
        presetStore = updatedStore
        prefs.savePresetStore(updatedStore)
        applyPresetFieldsLocally(target)
        haptics.triggerButtonPress()
        presetSyncClient.requestSyncSoon(delayMs = 50L)
    }

    fun createPreset(name: String, copyFromCurrent: Boolean = true) {
        val cleanName = name.trim().ifBlank { "Custom Preset" }
        val now = System.currentTimeMillis()
        val base = if (copyFromCurrent) {
            presetStore.activePreset
        } else {
            DrivingPresets.builtInPresets().first()
        }
        val created = base.copy(
            id = DrivingPresets.newCustomId(),
            name = cleanName,
            isBuiltIn = false,
            updatedAtMs = now,
            deletedAtMs = null,
        )
        val updatedStore = presetStore.copy(
            activePresetId = created.id,
            activeUpdatedAtMs = now,
            presets = presetStore.presets + created,
        )
        presetStore = updatedStore
        prefs.savePresetStore(updatedStore)
        applyPresetFieldsLocally(created)
        haptics.triggerButtonPress()
        presetSyncClient.requestSyncSoon(delayMs = 50L)
    }

    fun duplicatePreset(presetId: String, newName: String) {
        val source = presetStore.visiblePresets.firstOrNull { it.id == presetId } ?: return
        val cleanName = newName.trim().ifBlank { "${source.name} Copy" }
        val now = System.currentTimeMillis()
        val copy = source.copy(
            id = DrivingPresets.newCustomId(),
            name = cleanName,
            isBuiltIn = false,
            updatedAtMs = now,
            deletedAtMs = null,
        )
        val updatedStore = presetStore.copy(
            activePresetId = copy.id,
            activeUpdatedAtMs = now,
            presets = presetStore.presets + copy,
        )
        presetStore = updatedStore
        prefs.savePresetStore(updatedStore)
        applyPresetFieldsLocally(copy)
        haptics.triggerButtonPress()
        presetSyncClient.requestSyncSoon(delayMs = 50L)
    }

    fun renamePreset(presetId: String, newName: String) {
        val cleanName = newName.trim()
        if (cleanName.isBlank()) return
        val now = System.currentTimeMillis()
        val updatedList = presetStore.presets.map {
            if (it.id == presetId && !it.isBuiltIn) {
                it.copy(name = cleanName, updatedAtMs = now)
            } else {
                it
            }
        }
        val updatedStore = presetStore.copy(presets = updatedList)
        presetStore = updatedStore
        prefs.savePresetStore(updatedStore)
        haptics.triggerUiTap()
        presetSyncClient.requestSyncSoon(delayMs = 50L)
    }

    fun resetBuiltInPreset(presetId: String) {
        val def = DrivingPresets.builtInDefaultsById(presetId) ?: return
        val now = System.currentTimeMillis()
        val restored = def.copy(updatedAtMs = now)
        val updatedList = presetStore.presets.map { if (it.id == presetId) restored else it }
        val updatedStore = presetStore.copy(presets = updatedList)
        presetStore = updatedStore
        prefs.savePresetStore(updatedStore)
        if (presetStore.activePresetId == presetId) {
            applyPresetFieldsLocally(restored)
        }
        haptics.triggerUiTap()
        presetSyncClient.requestSyncSoon(delayMs = 50L)
    }

    fun deletePreset(presetId: String) {
        val target = presetStore.visiblePresets.firstOrNull { it.id == presetId } ?: return
        if (target.isBuiltIn) return
        val now = System.currentTimeMillis()
        val updatedList = presetStore.presets.map {
            if (it.id == presetId) it.copy(updatedAtMs = now, deletedAtMs = now) else it
        }
        val nextActiveId = if (presetStore.activePresetId == presetId) {
            DrivingPresets.BUILTIN_ARCADE_ID
        } else {
            presetStore.activePresetId
        }
        val nextActiveUpdated = if (presetStore.activePresetId == presetId) now else presetStore.activeUpdatedAtMs
        val updatedStore = DrivingPresets.normalizeStore(
            presetStore.copy(
                activePresetId = nextActiveId,
                activeUpdatedAtMs = nextActiveUpdated,
                presets = updatedList,
            ),
        )
        presetStore = updatedStore
        prefs.savePresetStore(updatedStore)
        applyPresetFieldsLocally(updatedStore.activePreset)
        haptics.triggerUiTap()
        presetSyncClient.requestSyncSoon(delayMs = 50L)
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
            presetSyncClient.start(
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
        presetSyncClient.stop()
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
                            presetSyncClient.start(updated.host, updated.port, updated.pairingCode)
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

    fun maybeCheckForUpdatesOnStartup(context: Context) {
        ensureInitialized(context)
        if (startupUpdateCheckAttempted) return
        startupUpdateCheckAttempted = true
        if (!updatePreferences.autoCheckEnabled) return
        val now = System.currentTimeMillis()
        if (now - updatePreferences.lastCheckMs < AppUpdater.AUTO_CHECK_INTERVAL_MS) return
        checkForUpdates(manual = false)
    }

    fun checkForUpdatesNow(context: Context) {
        ensureInitialized(context)
        checkForUpdates(manual = true)
    }

    private fun checkForUpdates(manual: Boolean) {
        if (updateState.stage == UpdateStage.CHECKING || updateState.stage == UpdateStage.DOWNLOADING) {
            return
        }
        val currentVer = updateState.currentVersion
        updateState = updateState.copy(
            stage = UpdateStage.CHECKING,
            statusMessage = "Checking GitHub Releases…",
            errorMessage = null,
        )
        updateExecutor.execute {
            val outcome = AppUpdater.fetchLatestRelease(currentVersion = currentVer)
            mainHandler.post {
                val now = System.currentTimeMillis()
                when (outcome) {
                    is UpdateCheckOutcome.UpdateAvailable -> {
                        val updatedPrefs = updatePreferences.copy(lastCheckMs = now)
                        updatePreferences = updatedPrefs
                        prefs.saveUpdatePreferences(updatedPrefs)

                        val release = outcome.release
                        val existingFile = updateState.downloadedApkPath?.let { File(it) }
                        val alreadyDownloaded = existingFile != null &&
                            existingFile.exists() &&
                            updateState.release?.tagName == release.tagName

                        updateState = updateState.copy(
                            stage = if (alreadyDownloaded) UpdateStage.READY_TO_INSTALL else UpdateStage.AVAILABLE,
                            release = release,
                            statusMessage = if (alreadyDownloaded) {
                                "Update ${release.tagName} ready to install"
                            } else {
                                "Update available: ${release.tagName}"
                            },
                            errorMessage = null,
                        )
                        if (manual || release.tagName != updatedPrefs.skippedTag) {
                            showUpdateDialog = true
                        }
                    }

                    is UpdateCheckOutcome.UpToDate -> {
                        val updatedPrefs = updatePreferences.copy(lastCheckMs = now)
                        updatePreferences = updatedPrefs
                        prefs.saveUpdatePreferences(updatedPrefs)
                        updateState = updateState.copy(
                            stage = UpdateStage.UP_TO_DATE,
                            release = null,
                            downloadedApkPath = null,
                            statusMessage = "You're up to date (v$currentVer)",
                            errorMessage = null,
                        )
                    }

                    is UpdateCheckOutcome.Error -> {
                        updateState = updateState.copy(
                            stage = if (manual) UpdateStage.ERROR else UpdateStage.IDLE,
                            statusMessage = if (manual) outcome.message else "Tap Check Now to look for updates",
                            errorMessage = if (manual) outcome.message else null,
                        )
                    }
                }
            }
        }
    }

    fun startUpdateDownload(context: Context) {
        ensureInitialized(context)
        val release = updateState.release ?: return
        if (updateState.stage == UpdateStage.DOWNLOADING) return
        val appCtx = appContext ?: context.applicationContext
        val currentVer = updateState.currentVersion

        updateDownloadCancelled.set(false)
        updateState = updateState.copy(
            stage = UpdateStage.DOWNLOADING,
            bytesDownloaded = 0L,
            totalBytes = release.sizeBytes,
            statusMessage = "Downloading ${release.tagName}…",
            errorMessage = null,
        )

        updateExecutor.execute {
            try {
                var lastUiPostMs = 0L
                val file = AppUpdater.downloadApk(
                    context = appCtx,
                    release = release,
                    currentVersion = currentVer,
                    onProgress = { downloaded, total ->
                        val now = System.currentTimeMillis()
                        if (now - lastUiPostMs >= 80L || (total > 0L && downloaded >= total)) {
                            lastUiPostMs = now
                            mainHandler.post {
                                if (updateState.stage == UpdateStage.DOWNLOADING) {
                                    updateState = updateState.copy(
                                        bytesDownloaded = downloaded,
                                        totalBytes = if (total > 0L) total else release.sizeBytes,
                                    )
                                }
                            }
                        }
                    },
                    isCancelled = { updateDownloadCancelled.get() },
                )
                mainHandler.post {
                    updateState = updateState.copy(
                        stage = UpdateStage.READY_TO_INSTALL,
                        downloadedApkPath = file.absolutePath,
                        bytesDownloaded = file.length(),
                        totalBytes = file.length(),
                        statusMessage = "Update ${release.tagName} ready to install",
                        errorMessage = null,
                    )
                }
            } catch (_: UpdateCancelledException) {
                mainHandler.post {
                    updateState = updateState.copy(
                        stage = UpdateStage.AVAILABLE,
                        bytesDownloaded = 0L,
                        statusMessage = "Update available: ${release.tagName}",
                        errorMessage = null,
                    )
                }
            } catch (e: Exception) {
                mainHandler.post {
                    val msg = e.message ?: "Download failed."
                    updateState = updateState.copy(
                        stage = UpdateStage.ERROR,
                        statusMessage = msg,
                        errorMessage = msg,
                    )
                }
            }
        }
    }

    fun cancelUpdateDownload() {
        updateDownloadCancelled.set(true)
    }

    fun skipUpdateVersion(tag: String) {
        val updated = updatePreferences.copy(skippedTag = tag)
        updatePreferences = updated
        prefs.saveUpdatePreferences(updated)
        showUpdateDialog = false
    }

    fun openUpdateDialog() {
        if (updateState.release != null) {
            showUpdateDialog = true
        }
    }

    fun dismissUpdateDialog() {
        if (updateState.stage == UpdateStage.DOWNLOADING) {
            cancelUpdateDownload()
        }
        showUpdateDialog = false
    }

    fun setAutoUpdateEnabled(enabled: Boolean) {
        val updated = updatePreferences.copy(autoCheckEnabled = enabled)
        updatePreferences = updated
        prefs.saveUpdatePreferences(updated)
    }
}
