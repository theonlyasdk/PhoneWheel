package com.phonewheel.app.input

import java.util.UUID

data class SteerProfile(
    val posture: SteerPosture = SteerPosture.WHEEL,
    val lockToLockDeg: Float = 180f,
    val deadzoneDeg: Float = 1.5f,
    val curveExponent: Float = 1.0f,
    val smoothingAlpha: Float = 0.15f,
    val velocityAdaptiveSmoothing: Boolean = true,
    val invert: Boolean = false,
    val fullLockHapticBump: Boolean = true,
) {
    fun applyTo(base: SteerSettings): SteerSettings = base.copy(
        posture = posture,
        lockToLockDeg = lockToLockDeg,
        deadzoneDeg = deadzoneDeg,
        curveExponent = curveExponent,
        smoothingAlpha = smoothingAlpha,
        velocityAdaptiveSmoothing = velocityAdaptiveSmoothing,
        invert = invert,
        fullLockHapticBump = fullLockHapticBump,
    )

    companion object {
        fun from(s: SteerSettings): SteerProfile = SteerProfile(
            posture = s.posture,
            lockToLockDeg = s.lockToLockDeg,
            deadzoneDeg = s.deadzoneDeg,
            curveExponent = s.curveExponent,
            smoothingAlpha = s.smoothingAlpha,
            velocityAdaptiveSmoothing = s.velocityAdaptiveSmoothing,
            invert = s.invert,
            fullLockHapticBump = s.fullLockHapticBump,
        )
    }
}

data class PedalGearProfile(
    val pedalCurveExponent: Float = 1.0f,
    val maxGasPercent: Int = 100,
    val swapPedals: Boolean = false,
    val autoClutchOnShift: Boolean = false,
    val exitHoldConfirm: Boolean = true,
    val gearboxMode: GearboxMode = GearboxMode.DCT,
    val manualGearCount: ManualGearCount = ManualGearCount.SIX,
) {
    fun applyTo(base: AppSettings): AppSettings = base.copy(
        pedalCurveExponent = pedalCurveExponent,
        maxGasPercent = maxGasPercent,
        swapPedals = swapPedals,
        autoClutchOnShift = autoClutchOnShift,
        exitHoldConfirm = exitHoldConfirm,
        gearboxMode = gearboxMode,
        manualGearCount = manualGearCount,
    )

    companion object {
        fun from(a: AppSettings): PedalGearProfile = PedalGearProfile(
            pedalCurveExponent = a.pedalCurveExponent,
            maxGasPercent = a.maxGasPercent,
            swapPedals = a.swapPedals,
            autoClutchOnShift = a.autoClutchOnShift,
            exitHoldConfirm = a.exitHoldConfirm,
            gearboxMode = a.gearboxMode,
            manualGearCount = a.manualGearCount,
        )
    }
}

data class PcMappingProfile(
    val backend: String = "x360",
    val x360ButtonMap: Map<String, String> = defaultX360ButtonMap(),
    val manualOutputMode: String = "seq_pulse",
    val manualKeyMap: Map<String, String> = defaultManualKeyMap(),
) {
    companion object {
        fun defaultX360ButtonMap(): Map<String, String> = linkedMapOf(
            "handbrake" to "XUSB_GAMEPAD_B",
            "handbrake_lock" to "XUSB_GAMEPAD_LEFT_SHOULDER",
            "clutch" to "XUSB_GAMEPAD_RIGHT_SHOULDER",
            "horn" to "XUSB_GAMEPAD_LEFT_THUMB",
            "lights" to "XUSB_GAMEPAD_DPAD_LEFT",
            "camera" to "XUSB_GAMEPAD_BACK",
            "engine" to "XUSB_GAMEPAD_X",
            "exit_car" to "XUSB_GAMEPAD_Y",
            "menu" to "XUSB_GAMEPAD_START",
        )

        fun defaultManualKeyMap(): Map<String, String> = linkedMapOf(
            "-1" to "r",
            "0" to "",
            "1" to "1",
            "2" to "2",
            "3" to "3",
            "4" to "4",
            "5" to "5",
            "6" to "6",
            "7" to "7",
            "8" to "8",
        )
    }
}

data class DrivingPreset(
    val id: String,
    val name: String,
    val isBuiltIn: Boolean = false,
    val updatedAtMs: Long = 0L,
    val deletedAtMs: Long? = null,
    val steer: SteerProfile = SteerProfile(),
    val pedalGear: PedalGearProfile = PedalGearProfile(),
    val layout: CustomLayoutConfig = CustomLayoutConfig(),
    val pcMapping: PcMappingProfile = PcMappingProfile(),
) {
    val isDeleted: Boolean get() = deletedAtMs != null

    fun summarySubtitle(): String {
        val lock = "${steer.lockToLockDeg.toInt()}°"
        val box = if (pedalGear.gearboxMode == GearboxMode.MANUAL) {
            "Manual ${pedalGear.manualGearCount.forwardGears}-Spd"
        } else {
            "DCT"
        }
        return "$lock · $box"
    }

    /** Compares driving/layout/PC configuration ignoring metadata timestamps. */
    fun hasSameConfig(other: DrivingPreset): Boolean =
        steer == other.steer &&
            pedalGear == other.pedalGear &&
            layout == other.layout &&
            pcMapping == other.pcMapping
}

data class PresetStoreState(
    val activePresetId: String = DrivingPresets.BUILTIN_ARCADE_ID,
    val activeUpdatedAtMs: Long = 0L,
    val presets: List<DrivingPreset> = DrivingPresets.builtInPresets(),
) {
    val visiblePresets: List<DrivingPreset>
        get() = presets.filter { !it.isDeleted }

    val activePreset: DrivingPreset
        get() = visiblePresets.firstOrNull { it.id == activePresetId }
            ?: visiblePresets.firstOrNull()
            ?: DrivingPresets.builtInPresets().first()
}

data class PresetManifestEntry(
    val id: String,
    val updatedAtMs: Long,
    val deletedAtMs: Long? = null,
)

data class PresetSyncManifest(
    val activePresetId: String,
    val activeUpdatedAtMs: Long,
    val entries: List<PresetManifestEntry>,
)

object DrivingPresets {
    const val BUILTIN_ARCADE_ID = "builtin_arcade"
    const val BUILTIN_SIM_ID = "builtin_sim"
    const val BUILTIN_DRIFT_ID = "builtin_drift"
    const val BUILTIN_TRUCK_ID = "builtin_truck"
    const val BUILTIN_GAME_CPM2_ID = "builtin_game_cpm2"
    const val BUILTIN_GAME_FH5_ID = "builtin_game_fh5"
    const val BUILTIN_GAME_AC_ID = "builtin_game_ac"
    const val BUILTIN_GAME_BEAMNG_ID = "builtin_game_beamng"
    const val BUILTIN_GAME_ETS2_ID = "builtin_game_ets2"
    const val BUILTIN_GAME_F1_ID = "builtin_game_f1"
    const val BUILTIN_GAME_DIRTRALLY2_ID = "builtin_game_dirtrally2"
    const val BUILTIN_GAME_CARX_ID = "builtin_game_carx"
    const val BUILTIN_GAME_GTAV_ID = "builtin_game_gtav"
    const val BUILTIN_GAME_NFSHEAT_ID = "builtin_game_nfsheat"

    private fun builtInTemplate(
        id: String,
        name: String,
        lockToLockDeg: Float,
        deadzoneDeg: Float,
        curveExponent: Float,
        smoothingAlpha: Float,
        pedalCurveExponent: Float,
        maxGasPercent: Int = 100,
        autoClutchOnShift: Boolean = false,
        gearboxMode: GearboxMode = GearboxMode.DCT,
        manualGearCount: ManualGearCount = ManualGearCount.SIX,
        manualOutputMode: String = "seq_pulse",
    ): DrivingPreset = DrivingPreset(
        id = id,
        name = name,
        isBuiltIn = true,
        updatedAtMs = 1L,
        steer = SteerProfile(
            posture = SteerPosture.WHEEL,
            lockToLockDeg = lockToLockDeg,
            deadzoneDeg = deadzoneDeg,
            curveExponent = curveExponent,
            smoothingAlpha = smoothingAlpha,
            velocityAdaptiveSmoothing = true,
            invert = false,
            fullLockHapticBump = true,
        ),
        pedalGear = PedalGearProfile(
            pedalCurveExponent = pedalCurveExponent,
            maxGasPercent = maxGasPercent,
            swapPedals = false,
            autoClutchOnShift = autoClutchOnShift,
            exitHoldConfirm = true,
            gearboxMode = gearboxMode,
            manualGearCount = manualGearCount,
        ),
        layout = CustomLayoutConfig(),
        pcMapping = PcMappingProfile(manualOutputMode = manualOutputMode),
    )

    fun builtInDefaultsById(id: String): DrivingPreset? =
        builtInPresets().firstOrNull { it.id == id }

    fun builtInPresets(): List<DrivingPreset> = listOf(
        builtInTemplate(
            id = BUILTIN_ARCADE_ID,
            name = "Arcade / GTA",
            lockToLockDeg = 180f,
            deadzoneDeg = 1.5f,
            curveExponent = 1.0f,
            smoothingAlpha = 0.15f,
            pedalCurveExponent = 1.0f,
        ),
        builtInTemplate(
            id = BUILTIN_SIM_ID,
            name = "Sim Racing",
            lockToLockDeg = 540f,
            deadzoneDeg = 0.5f,
            curveExponent = 1.15f,
            smoothingAlpha = 0.10f,
            pedalCurveExponent = 1.20f,
            gearboxMode = GearboxMode.MANUAL,
            manualOutputMode = "keys_hold",
        ),
        builtInTemplate(
            id = BUILTIN_DRIFT_ID,
            name = "Drift",
            lockToLockDeg = 900f,
            deadzoneDeg = 1.0f,
            curveExponent = 0.80f,
            smoothingAlpha = 0.12f,
            pedalCurveExponent = 0.90f,
            gearboxMode = GearboxMode.MANUAL,
            manualOutputMode = "seq_pulse",
        ),
        builtInTemplate(
            id = BUILTIN_TRUCK_ID,
            name = "Trucking",
            lockToLockDeg = 720f,
            deadzoneDeg = 2.0f,
            curveExponent = 1.25f,
            smoothingAlpha = 0.22f,
            pedalCurveExponent = 1.30f,
            autoClutchOnShift = true,
            gearboxMode = GearboxMode.MANUAL,
            manualGearCount = ManualGearCount.EIGHT,
            manualOutputMode = "keys_hold",
        ),
        builtInTemplate(
            id = BUILTIN_GAME_CPM2_ID,
            name = "Car Parking Multiplayer 2",
            lockToLockDeg = 180f,
            deadzoneDeg = 1.5f,
            curveExponent = 1.0f,
            smoothingAlpha = 0.14f,
            pedalCurveExponent = 1.10f,
            maxGasPercent = 85,
        ),
        builtInTemplate(
            id = BUILTIN_GAME_FH5_ID,
            name = "Forza Horizon 5",
            lockToLockDeg = 360f,
            deadzoneDeg = 1.0f,
            curveExponent = 1.05f,
            smoothingAlpha = 0.12f,
            pedalCurveExponent = 1.05f,
        ),
        builtInTemplate(
            id = BUILTIN_GAME_AC_ID,
            name = "Assetto Corsa",
            lockToLockDeg = 900f,
            deadzoneDeg = 0.5f,
            curveExponent = 1.0f,
            smoothingAlpha = 0.08f,
            pedalCurveExponent = 1.25f,
            gearboxMode = GearboxMode.MANUAL,
            manualOutputMode = "keys_hold",
        ),
        builtInTemplate(
            id = BUILTIN_GAME_BEAMNG_ID,
            name = "BeamNG.drive",
            lockToLockDeg = 720f,
            deadzoneDeg = 1.0f,
            curveExponent = 1.10f,
            smoothingAlpha = 0.12f,
            pedalCurveExponent = 1.20f,
            autoClutchOnShift = true,
            gearboxMode = GearboxMode.MANUAL,
            manualOutputMode = "keys_hold",
        ),
        builtInTemplate(
            id = BUILTIN_GAME_ETS2_ID,
            name = "Euro Truck Simulator 2",
            lockToLockDeg = 900f,
            deadzoneDeg = 2.0f,
            curveExponent = 1.30f,
            smoothingAlpha = 0.22f,
            pedalCurveExponent = 1.35f,
            autoClutchOnShift = true,
            gearboxMode = GearboxMode.MANUAL,
            manualGearCount = ManualGearCount.EIGHT,
            manualOutputMode = "keys_hold",
        ),
        builtInTemplate(
            id = BUILTIN_GAME_F1_ID,
            name = "F1 24",
            lockToLockDeg = 360f,
            deadzoneDeg = 0.5f,
            curveExponent = 1.0f,
            smoothingAlpha = 0.06f,
            pedalCurveExponent = 1.15f,
        ),
        builtInTemplate(
            id = BUILTIN_GAME_DIRTRALLY2_ID,
            name = "Dirt Rally 2.0",
            lockToLockDeg = 540f,
            deadzoneDeg = 0.8f,
            curveExponent = 0.90f,
            smoothingAlpha = 0.09f,
            pedalCurveExponent = 1.0f,
            gearboxMode = GearboxMode.MANUAL,
            manualOutputMode = "seq_pulse",
        ),
        builtInTemplate(
            id = BUILTIN_GAME_CARX_ID,
            name = "CarX Drift Racing Online",
            lockToLockDeg = 900f,
            deadzoneDeg = 1.0f,
            curveExponent = 0.80f,
            smoothingAlpha = 0.11f,
            pedalCurveExponent = 0.90f,
            gearboxMode = GearboxMode.MANUAL,
            manualOutputMode = "seq_pulse",
        ),
        builtInTemplate(
            id = BUILTIN_GAME_GTAV_ID,
            name = "Grand Theft Auto V",
            lockToLockDeg = 180f,
            deadzoneDeg = 2.0f,
            curveExponent = 0.95f,
            smoothingAlpha = 0.16f,
            pedalCurveExponent = 1.0f,
        ),
        builtInTemplate(
            id = BUILTIN_GAME_NFSHEAT_ID,
            name = "Need for Speed Heat",
            lockToLockDeg = 240f,
            deadzoneDeg = 1.5f,
            curveExponent = 0.85f,
            smoothingAlpha = 0.12f,
            pedalCurveExponent = 0.95f,
        ),
    )

    fun newCustomId(): String = "custom_${UUID.randomUUID().toString().replace("-", "").take(12)}"

    fun isModifiedBuiltIn(preset: DrivingPreset): Boolean {
        if (!preset.isBuiltIn) return false
        val def = builtInDefaultsById(preset.id) ?: return false
        return !preset.hasSameConfig(def) || preset.name != def.name
    }

    /** Ensure all built-ins exist in store (preserving user edits) and active ID is valid. */
    fun normalizeStore(raw: PresetStoreState): PresetStoreState {
        val byId = LinkedHashMap<String, DrivingPreset>()
        for (p in raw.presets) {
            byId[p.id] = p
        }
        for (def in builtInPresets()) {
            if (def.id !in byId) {
                byId[def.id] = def
            }
        }
        val list = byId.values.toList()
        val visible = list.filter { !it.isDeleted }
        val validActive = visible.firstOrNull { it.id == raw.activePresetId }?.id
            ?: visible.firstOrNull()?.id
            ?: BUILTIN_ARCADE_ID
        return PresetStoreState(
            activePresetId = validActive,
            activeUpdatedAtMs = raw.activeUpdatedAtMs,
            presets = list,
        )
    }

    /** Last-write-wins merge for 2-way sync between Phone and PC stores. */
    fun mergeStores(local: PresetStoreState, incoming: PresetStoreState): PresetStoreState {
        val merged = LinkedHashMap<String, DrivingPreset>()
        for (p in local.presets) merged[p.id] = p
        for (inc in incoming.presets) {
            val cur = merged[inc.id]
            if (cur == null || inc.updatedAtMs > cur.updatedAtMs) {
                merged[inc.id] = inc
            }
        }
        val useIncomingActive = incoming.activeUpdatedAtMs > local.activeUpdatedAtMs
        return normalizeStore(
            PresetStoreState(
                activePresetId = if (useIncomingActive) incoming.activePresetId else local.activePresetId,
                activeUpdatedAtMs = maxOf(local.activeUpdatedAtMs, incoming.activeUpdatedAtMs),
                presets = merged.values.toList(),
            ),
        )
    }
}

/**
 * Dependency-free pure Kotlin JSON codec for DrivingPreset, PresetStoreState, and PresetSyncManifest
 * so serialization is shared identically across Android runtime and JVM JUnit tests.
 */
object PresetCodec {
    fun encodeStore(store: PresetStoreState): String = buildString {
        append('{')
        appendKey("active_preset_id"); appendStr(store.activePresetId); append(',')
        appendKey("active_updated_at_ms"); append(store.activeUpdatedAtMs); append(',')
        appendKey("presets"); append('[')
        store.presets.forEachIndexed { i, p ->
            if (i > 0) append(',')
            appendPresetJson(p)
        }
        append(']')
        append('}')
    }

    fun decodeStore(json: String): PresetStoreState? {
        val root = parseObjectOrNull(json) ?: return null
        val activeId = (root["active_preset_id"] as? String) ?: DrivingPresets.BUILTIN_ARCADE_ID
        val activeUpdated = (root["active_updated_at_ms"] as? Number)?.toLong() ?: 0L
        val rawPresets = (root["presets"] as? List<*>) ?: emptyList<Any?>()
        val presets = rawPresets.mapNotNull { item ->
            (item as? Map<*, *>)?.let { presetFromMap(it) }
        }
        return DrivingPresets.normalizeStore(
            PresetStoreState(
                activePresetId = activeId,
                activeUpdatedAtMs = activeUpdated,
                presets = presets,
            ),
        )
    }

    fun encodePreset(preset: DrivingPreset): String = buildString {
        appendPresetJson(preset)
    }

    fun decodePreset(json: String): DrivingPreset? {
        val map = parseObjectOrNull(json) ?: return null
        return presetFromMap(map)
    }

    fun encodeManifest(manifest: PresetSyncManifest): String = buildString {
        append('{')
        appendKey("active_preset_id"); appendStr(manifest.activePresetId); append(',')
        appendKey("active_updated_at_ms"); append(manifest.activeUpdatedAtMs); append(',')
        appendKey("entries"); append('[')
        manifest.entries.forEachIndexed { i, e ->
            if (i > 0) append(',')
            append('{')
            appendKey("id"); appendStr(e.id); append(',')
            appendKey("updated_at_ms"); append(e.updatedAtMs)
            if (e.deletedAtMs != null) {
                append(','); appendKey("deleted_at_ms"); append(e.deletedAtMs)
            }
            append('}')
        }
        append(']')
        append('}')
    }

    fun decodeManifest(json: String): PresetSyncManifest? {
        val root = parseObjectOrNull(json) ?: return null
        val activeId = (root["active_preset_id"] as? String) ?: return null
        val activeUpdated = (root["active_updated_at_ms"] as? Number)?.toLong() ?: 0L
        val entriesRaw = (root["entries"] as? List<*>) ?: emptyList<Any?>()
        val entries = entriesRaw.mapNotNull { item ->
            val m = item as? Map<*, *> ?: return@mapNotNull null
            val id = m["id"] as? String ?: return@mapNotNull null
            val upd = (m["updated_at_ms"] as? Number)?.toLong() ?: 0L
            val del = (m["deleted_at_ms"] as? Number)?.toLong()
            PresetManifestEntry(id = id, updatedAtMs = upd, deletedAtMs = del)
        }
        return PresetSyncManifest(
            activePresetId = activeId,
            activeUpdatedAtMs = activeUpdated,
            entries = entries,
        )
    }

    private fun StringBuilder.appendPresetJson(p: DrivingPreset) {
        append('{')
        appendKey("id"); appendStr(p.id); append(',')
        appendKey("name"); appendStr(p.name); append(',')
        appendKey("is_built_in"); append(p.isBuiltIn); append(',')
        appendKey("updated_at_ms"); append(p.updatedAtMs); append(',')
        appendKey("deleted_at_ms"); if (p.deletedAtMs == null) append("null") else append(p.deletedAtMs); append(',')

        appendKey("steer"); append('{')
        appendKey("posture"); appendStr(p.steer.posture.name); append(',')
        appendKey("lock_to_lock_deg"); append(p.steer.lockToLockDeg); append(',')
        appendKey("deadzone_deg"); append(p.steer.deadzoneDeg); append(',')
        appendKey("curve_exponent"); append(p.steer.curveExponent); append(',')
        appendKey("smoothing_alpha"); append(p.steer.smoothingAlpha); append(',')
        appendKey("velocity_adaptive_smoothing"); append(p.steer.velocityAdaptiveSmoothing); append(',')
        appendKey("invert"); append(p.steer.invert); append(',')
        appendKey("full_lock_haptic_bump"); append(p.steer.fullLockHapticBump)
        append("},")

        appendKey("pedal_gear"); append('{')
        appendKey("pedal_curve_exponent"); append(p.pedalGear.pedalCurveExponent); append(',')
        appendKey("max_gas_percent"); append(p.pedalGear.maxGasPercent); append(',')
        appendKey("swap_pedals"); append(p.pedalGear.swapPedals); append(',')
        appendKey("auto_clutch_on_shift"); append(p.pedalGear.autoClutchOnShift); append(',')
        appendKey("exit_hold_confirm"); append(p.pedalGear.exitHoldConfirm); append(',')
        appendKey("gearbox_mode"); appendStr(p.pedalGear.gearboxMode.name); append(',')
        appendKey("manual_gear_count"); appendStr(p.pedalGear.manualGearCount.name)
        append("},")

        appendKey("layout"); append('{')
        appendKey("offsets"); appendStr(CustomLayoutConfig.serializeOffsets(p.layout.offsets)); append(',')
        appendKey("button_mappings"); appendStr(CustomLayoutConfig.serializeMappings(p.layout.buttonMappings))
        append("},")

        appendKey("pc_mapping"); append('{')
        appendKey("backend"); appendStr(p.pcMapping.backend); append(',')
        appendKey("manual_output_mode"); appendStr(p.pcMapping.manualOutputMode); append(',')
        appendKey("x360_button_map"); appendStringMap(p.pcMapping.x360ButtonMap); append(',')
        appendKey("manual_key_map"); appendStringMap(p.pcMapping.manualKeyMap)
        append('}')

        append('}')
    }

    private fun StringBuilder.appendStringMap(map: Map<String, String>) {
        append('{')
        var first = true
        for ((k, v) in map) {
            if (!first) append(',')
            first = false
            appendKey(k)
            appendStr(v)
        }
        append('}')
    }

    private fun StringBuilder.appendKey(k: String) {
        appendStr(k)
        append(':')
    }

    private fun StringBuilder.appendStr(s: String) {
        append('"')
        for (ch in s) {
            when (ch) {
                '"' -> append("\\\"")
                '\\' -> append("\\\\")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> {
                    if (ch.code < 0x20) {
                        append("\\u").append(ch.code.toString(16).padStart(4, '0'))
                    } else {
                        append(ch)
                    }
                }
            }
        }
        append('"')
    }

    private fun presetFromMap(m: Map<*, *>): DrivingPreset? {
        val id = (m["id"] as? String)?.takeIf { it.isNotBlank() } ?: return null
        val name = (m["name"] as? String)?.takeIf { it.isNotBlank() } ?: id
        val isBuiltIn = (m["is_built_in"] as? Boolean) ?: DrivingPresets.builtInDefaultsById(id) != null
        val updatedAtMs = (m["updated_at_ms"] as? Number)?.toLong() ?: 0L
        val deletedAtMs = (m["deleted_at_ms"] as? Number)?.toLong()

        val sm = m["steer"] as? Map<*, *>
        val steer = if (sm != null) {
            SteerProfile(
                posture = SteerPosture.entries.firstOrNull { it.name == sm["posture"] } ?: SteerPosture.WHEEL,
                lockToLockDeg = (sm["lock_to_lock_deg"] as? Number)?.toFloat() ?: 180f,
                deadzoneDeg = (sm["deadzone_deg"] as? Number)?.toFloat() ?: 1.5f,
                curveExponent = (sm["curve_exponent"] as? Number)?.toFloat() ?: 1.0f,
                smoothingAlpha = (sm["smoothing_alpha"] as? Number)?.toFloat() ?: 0.15f,
                velocityAdaptiveSmoothing = (sm["velocity_adaptive_smoothing"] as? Boolean) ?: true,
                invert = (sm["invert"] as? Boolean) ?: false,
                fullLockHapticBump = (sm["full_lock_haptic_bump"] as? Boolean) ?: true,
            )
        } else {
            SteerProfile()
        }

        val pm = m["pedal_gear"] as? Map<*, *>
        val pedalGear = if (pm != null) {
            PedalGearProfile(
                pedalCurveExponent = (pm["pedal_curve_exponent"] as? Number)?.toFloat() ?: 1.0f,
                maxGasPercent = (pm["max_gas_percent"] as? Number)?.toInt() ?: 100,
                swapPedals = (pm["swap_pedals"] as? Boolean) ?: false,
                autoClutchOnShift = (pm["auto_clutch_on_shift"] as? Boolean) ?: false,
                exitHoldConfirm = (pm["exit_hold_confirm"] as? Boolean) ?: true,
                gearboxMode = GearboxMode.entries.firstOrNull { it.name == pm["gearbox_mode"] } ?: GearboxMode.DCT,
                manualGearCount = ManualGearCount.entries.firstOrNull { it.name == pm["manual_gear_count"] } ?: ManualGearCount.SIX,
            )
        } else {
            PedalGearProfile()
        }

        val lm = m["layout"] as? Map<*, *>
        val layout = if (lm != null) {
            CustomLayoutConfig(
                offsets = CustomLayoutConfig.parseOffsets((lm["offsets"] as? String).orEmpty()),
                buttonMappings = CustomLayoutConfig.parseMappings((lm["button_mappings"] as? String).orEmpty()),
            )
        } else {
            CustomLayoutConfig()
        }

        val pcm = m["pc_mapping"] as? Map<*, *>
        val pcMapping = if (pcm != null) {
            PcMappingProfile(
                backend = (pcm["backend"] as? String) ?: "x360",
                manualOutputMode = (pcm["manual_output_mode"] as? String) ?: "seq_pulse",
                x360ButtonMap = parseStringMap(pcm["x360_button_map"], PcMappingProfile.defaultX360ButtonMap()),
                manualKeyMap = parseStringMap(pcm["manual_key_map"], PcMappingProfile.defaultManualKeyMap()),
            )
        } else {
            PcMappingProfile()
        }

        return DrivingPreset(
            id = id,
            name = name,
            isBuiltIn = isBuiltIn,
            updatedAtMs = updatedAtMs,
            deletedAtMs = deletedAtMs,
            steer = steer,
            pedalGear = pedalGear,
            layout = layout,
            pcMapping = pcMapping,
        )
    }

    private fun parseStringMap(raw: Any?, fallback: Map<String, String>): Map<String, String> {
        val m = raw as? Map<*, *> ?: return fallback
        val result = LinkedHashMap<String, String>()
        for ((k, v) in m) {
            if (k is String && v is String) {
                result[k] = v
            }
        }
        return if (result.isEmpty()) fallback else result
    }

    internal fun parseObjectOrNull(json: String): Map<*, *>? {
        return try {
            val parser = MiniJsonParser(json)
            val parsed = parser.parseValue()
            parser.skipWhitespace()
            if (!parser.isAtEnd()) null else parsed as? Map<*, *>
        } catch (_: Exception) {
            null
        }
    }

    private class MiniJsonParser(private val src: String) {
        private var pos = 0

        fun isAtEnd(): Boolean = pos >= src.length

        fun skipWhitespace() {
            while (pos < src.length && src[pos].isWhitespace()) pos++
        }

        fun parseValue(): Any? {
            skipWhitespace()
            if (pos >= src.length) throw IllegalStateException("Unexpected EOF")
            return when (val ch = src[pos]) {
                '{' -> parseObject()
                '[' -> parseArray()
                '"' -> parseString()
                't' -> { expect("true"); true }
                'f' -> { expect("false"); false }
                'n' -> { expect("null"); null }
                '-', in '0'..'9' -> parseNumber()
                else -> throw IllegalStateException("Unexpected char: $ch")
            }
        }

        private fun parseObject(): Map<String, Any?> {
            pos++ // '{'
            val map = LinkedHashMap<String, Any?>()
            skipWhitespace()
            if (pos < src.length && src[pos] == '}') {
                pos++
                return map
            }
            while (true) {
                skipWhitespace()
                val key = parseString()
                skipWhitespace()
                if (pos >= src.length || src[pos] != ':') throw IllegalStateException("Expected :")
                pos++
                val value = parseValue()
                map[key] = value
                skipWhitespace()
                if (pos >= src.length) throw IllegalStateException("Unterminated object")
                when (src[pos]) {
                    ',' -> pos++
                    '}' -> { pos++; return map }
                    else -> throw IllegalStateException("Expected , or }")
                }
            }
        }

        private fun parseArray(): List<Any?> {
            pos++ // '['
            val list = ArrayList<Any?>()
            skipWhitespace()
            if (pos < src.length && src[pos] == ']') {
                pos++
                return list
            }
            while (true) {
                list.add(parseValue())
                skipWhitespace()
                if (pos >= src.length) throw IllegalStateException("Unterminated array")
                when (src[pos]) {
                    ',' -> pos++
                    ']' -> { pos++; return list }
                    else -> throw IllegalStateException("Expected , or ]")
                }
            }
        }

        private fun parseString(): String {
            if (pos >= src.length || src[pos] != '"') throw IllegalStateException("Expected \"")
            pos++
            val sb = StringBuilder()
            while (pos < src.length) {
                val ch = src[pos++]
                when (ch) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        if (pos >= src.length) throw IllegalStateException("Bad escape")
                        when (val esc = src[pos++]) {
                            '"', '\\', '/' -> sb.append(esc)
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'n' -> sb.append('\n')
                            'r' -> sb.append('\r')
                            't' -> sb.append('\t')
                            'u' -> {
                                if (pos + 4 > src.length) throw IllegalStateException("Bad \\u")
                                val hex = src.substring(pos, pos + 4)
                                sb.append(hex.toInt(16).toChar())
                                pos += 4
                            }
                            else -> throw IllegalStateException("Unknown escape: $esc")
                        }
                    }
                    else -> sb.append(ch)
                }
            }
            throw IllegalStateException("Unterminated string")
        }

        private fun parseNumber(): Number {
            val start = pos
            if (src[pos] == '-') pos++
            while (pos < src.length && src[pos].isDigit()) pos++
            var isFloat = false
            if (pos < src.length && src[pos] == '.') {
                isFloat = true
                pos++
                while (pos < src.length && src[pos].isDigit()) pos++
            }
            if (pos < src.length && (src[pos] == 'e' || src[pos] == 'E')) {
                isFloat = true
                pos++
                if (pos < src.length && (src[pos] == '+' || src[pos] == '-')) pos++
                while (pos < src.length && src[pos].isDigit()) pos++
            }
            val raw = src.substring(start, pos)
            return if (isFloat) raw.toDouble() else raw.toLong()
        }

        private fun expect(literal: String) {
            if (!src.startsWith(literal, pos)) throw IllegalStateException("Expected $literal")
            pos += literal.length
        }
    }
}
