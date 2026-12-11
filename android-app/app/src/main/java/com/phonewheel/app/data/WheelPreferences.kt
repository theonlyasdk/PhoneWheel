package com.phonewheel.app.data

import android.content.Context
import androidx.core.content.edit
import com.phonewheel.app.input.AppSettings
import com.phonewheel.app.input.CustomLayoutConfig
import com.phonewheel.app.input.DrivingPreset
import com.phonewheel.app.input.DrivingPresets
import com.phonewheel.app.input.GearboxMode
import com.phonewheel.app.input.HapticStrength
import com.phonewheel.app.input.HapticType
import com.phonewheel.app.input.ManualGearCount
import com.phonewheel.app.input.PedalGearProfile
import com.phonewheel.app.input.PedalWidthMode
import com.phonewheel.app.input.PresetCodec
import com.phonewheel.app.input.PresetStoreState
import com.phonewheel.app.input.SteerPosture
import com.phonewheel.app.input.SteerProfile
import com.phonewheel.app.input.SteerSettings
import com.phonewheel.app.input.ThemeMode
import com.phonewheel.app.input.WheelStyle

data class ConnectionConfig(
    val host: String = "",
    val port: Int = 5555,
    val pairingCode: String = "",
    val setupDone: Boolean = false,
)

data class UpdatePreferences(
    val autoCheckEnabled: Boolean = true,
    val lastCheckMs: Long = 0L,
    val skippedTag: String = "",
)

class WheelPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("phone_wheel_prefs", Context.MODE_PRIVATE)

    fun loadConnection(): ConnectionConfig {
        return ConnectionConfig(
            host = prefs.getString("host", "") ?: "",
            port = prefs.getInt("port", 5555),
            pairingCode = prefs.getString("code", "") ?: "",
            setupDone = prefs.getBoolean("setup_done", false),
        )
    }

    fun saveConnection(config: ConnectionConfig) {
        prefs.edit {
            putString("host", config.host.trim())
            putInt("port", config.port)
            putString("code", config.pairingCode.trim())
            putBoolean("setup_done", config.setupDone)
        }
    }

    fun loadSteerSettings(): SteerSettings {
        val postureName = prefs.getString("posture", SteerPosture.WHEEL.name) ?: SteerPosture.WHEEL.name
        val posture = SteerPosture.entries.firstOrNull { it.name == postureName } ?: SteerPosture.WHEEL
        val centerOffset = if (prefs.getBoolean("calib_v2", false)) {
            prefs.getFloat("center_deg", 0f)
        } else {
            prefs.edit {
                putBoolean("calib_v2", true)
                putFloat("center_deg", 0f)
            }
            0f
        }
        return SteerSettings(
            posture = posture,
            lockToLockDeg = prefs.getFloat("lock_deg", 180f),
            deadzoneDeg = prefs.getFloat("deadzone_deg", 1.5f),
            curveExponent = prefs.getFloat("curve", 1.0f),
            smoothingAlpha = prefs.getFloat("smoothing", 0.15f),
            velocityAdaptiveSmoothing = prefs.getBoolean("vel_smooth", true),
            invert = prefs.getBoolean("invert", false),
            flipLandscape = prefs.getBoolean("flip_landscape", false),
            centerOffsetDeg = centerOffset,
            fullLockHapticBump = prefs.getBoolean("lock_bump", true),
        )
    }

    fun saveSteerSettings(s: SteerSettings) {
        prefs.edit {
            putBoolean("calib_v2", true)
            putString("posture", s.posture.name)
            putFloat("lock_deg", s.lockToLockDeg)
            putFloat("deadzone_deg", s.deadzoneDeg)
            putFloat("curve", s.curveExponent)
            putFloat("smoothing", s.smoothingAlpha)
            putBoolean("vel_smooth", s.velocityAdaptiveSmoothing)
            putBoolean("invert", s.invert)
            putBoolean("flip_landscape", s.flipLandscape)
            putFloat("center_deg", s.centerOffsetDeg)
            putBoolean("lock_bump", s.fullLockHapticBump)
        }
    }

    fun loadAppSettings(): AppSettings {
        val strengthName = prefs.getString("hap_strength", HapticStrength.MEDIUM.name)
        val typeName = prefs.getString("hap_type", HapticType.CLICK.name)
        val widthName = prefs.getString("pedal_width", PedalWidthMode.STANDARD.name)
        val styleName = prefs.getString("wheel_style", WheelStyle.SPORT.name)
        val gearboxName = prefs.getString("gearbox_mode", GearboxMode.DCT.name)
        val gearCountName = prefs.getString("manual_gear_count", ManualGearCount.SIX.name)
        val themeModeName = prefs.getString("theme_mode", ThemeMode.SYSTEM.name)

        return AppSettings(
            hapticStrength = HapticStrength.entries.firstOrNull { it.name == strengthName }
                ?: HapticStrength.MEDIUM,
            hapticType = HapticType.entries.firstOrNull { it.name == typeName } ?: HapticType.CLICK,
            hapticOnRelease = prefs.getBoolean("hap_release", false),
            pedalCurveExponent = prefs.getFloat("pedal_curve", 1.0f),
            maxGasPercent = prefs.getInt("max_gas_pct", 100),
            swapPedals = prefs.getBoolean("swap_pedals", false),
            autoClutchOnShift = prefs.getBoolean("auto_clutch", false),
            exitHoldConfirm = prefs.getBoolean("exit_hold", true),
            wheelStyle = WheelStyle.entries.firstOrNull { it.name == styleName } ?: WheelStyle.SPORT,
            showTelemetryBar = prefs.getBoolean("show_telemetry", true),
            showDegreeReadout = prefs.getBoolean("show_deg", true),
            pedalWidth = PedalWidthMode.entries.firstOrNull { it.name == widthName }
                ?: PedalWidthMode.STANDARD,
            sendRateHz = prefs.getInt("send_hz", 100),
            volumeKeyRecenter = prefs.getBoolean("vol_recenter", true),
            gearboxMode = GearboxMode.entries.firstOrNull { it.name == gearboxName }
                ?: GearboxMode.DCT,
            manualGearCount = ManualGearCount.entries.firstOrNull { it.name == gearCountName }
                ?: ManualGearCount.SIX,
            themeMode = ThemeMode.entries.firstOrNull { it.name == themeModeName }
                ?: ThemeMode.SYSTEM,
        )
    }

    fun saveAppSettings(a: AppSettings) {
        prefs.edit {
            putString("hap_strength", a.hapticStrength.name)
            putString("hap_type", a.hapticType.name)
            putBoolean("hap_release", a.hapticOnRelease)
            putFloat("pedal_curve", a.pedalCurveExponent)
            putInt("max_gas_pct", a.maxGasPercent)
            putBoolean("swap_pedals", a.swapPedals)
            putBoolean("auto_clutch", a.autoClutchOnShift)
            putBoolean("exit_hold", a.exitHoldConfirm)
            putString("wheel_style", a.wheelStyle.name)
            putBoolean("show_telemetry", a.showTelemetryBar)
            putBoolean("show_deg", a.showDegreeReadout)
            putString("pedal_width", a.pedalWidth.name)
            putInt("send_hz", a.sendRateHz)
            putBoolean("vol_recenter", a.volumeKeyRecenter)
            putString("gearbox_mode", a.gearboxMode.name)
            putString("manual_gear_count", a.manualGearCount.name)
            putString("theme_mode", a.themeMode.name)
        }
    }

    fun loadCustomLayout(): CustomLayoutConfig {
        val offsetsRaw = prefs.getString("layout_offsets", "").orEmpty()
        val mappingsRaw = prefs.getString("button_mappings", "").orEmpty()
        return CustomLayoutConfig(
            offsets = CustomLayoutConfig.parseOffsets(offsetsRaw),
            buttonMappings = CustomLayoutConfig.parseMappings(mappingsRaw),
        )
    }

    fun saveCustomLayout(layout: CustomLayoutConfig) {
        prefs.edit {
            putString("layout_offsets", CustomLayoutConfig.serializeOffsets(layout.offsets))
            putString("button_mappings", CustomLayoutConfig.serializeMappings(layout.buttonMappings))
        }
    }

    fun loadPresetStore(
        fallbackSteer: SteerSettings,
        fallbackApp: AppSettings,
        fallbackLayout: CustomLayoutConfig,
    ): PresetStoreState {
        val raw = prefs.getString("presets_json", null)
        if (!raw.isNullOrBlank()) {
            val decoded = PresetCodec.decodeStore(raw)
            if (decoded != null) return decoded
        }

        val builtIns = DrivingPresets.builtInPresets()
        val arcade = builtIns.first()
        val currentSteerProfile = SteerProfile.from(fallbackSteer)
        val currentPedalProfile = PedalGearProfile.from(fallbackApp)
        val hasExistingCustom = currentSteerProfile != arcade.steer ||
            currentPedalProfile != arcade.pedalGear ||
            fallbackLayout != arcade.layout

        val seeded = if (hasExistingCustom) {
            val now = System.currentTimeMillis()
            val mySetup = DrivingPreset(
                id = DrivingPresets.newCustomId(),
                name = "My Setup",
                isBuiltIn = false,
                updatedAtMs = now,
                steer = currentSteerProfile,
                pedalGear = currentPedalProfile,
                layout = fallbackLayout,
            )
            PresetStoreState(
                activePresetId = mySetup.id,
                activeUpdatedAtMs = now,
                presets = builtIns + mySetup,
            )
        } else {
            PresetStoreState(
                activePresetId = DrivingPresets.BUILTIN_ARCADE_ID,
                activeUpdatedAtMs = 1L,
                presets = builtIns,
            )
        }
        savePresetStore(seeded)
        return seeded
    }

    fun savePresetStore(store: PresetStoreState) {
        prefs.edit {
            putString("presets_json", PresetCodec.encodeStore(store))
        }
    }

    fun loadUpdatePreferences(): UpdatePreferences {
        return UpdatePreferences(
            autoCheckEnabled = prefs.getBoolean("auto_update_check", true),
            lastCheckMs = prefs.getLong("last_update_check_ms", 0L),
            skippedTag = prefs.getString("skipped_update_tag", "") ?: "",
        )
    }

    fun saveUpdatePreferences(updatePrefs: UpdatePreferences) {
        prefs.edit {
            putBoolean("auto_update_check", updatePrefs.autoCheckEnabled)
            putLong("last_update_check_ms", updatePrefs.lastCheckMs)
            putString("skipped_update_tag", updatePrefs.skippedTag)
        }
    }
}
