package com.phonewheel.app.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DrivingPresetTest {
    @Test
    fun presetCodecRoundTripsStoreAndCustomFields() {
        val custom = DrivingPreset(
            id = "custom_rally01",
            name = "Rally \"Gravel\"\nStage",
            isBuiltIn = false,
            updatedAtMs = 1700000123456L,
            steer = SteerProfile(
                posture = SteerPosture.FLAT,
                lockToLockDeg = 540f,
                deadzoneDeg = 0.8f,
                curveExponent = 0.85f,
                smoothingAlpha = 0.2f,
                velocityAdaptiveSmoothing = false,
                invert = true,
                fullLockHapticBump = false,
            ),
            pedalGear = PedalGearProfile(
                pedalCurveExponent = 1.4f,
                maxGasPercent = 85,
                swapPedals = true,
                autoClutchOnShift = true,
                exitHoldConfirm = false,
                gearboxMode = GearboxMode.MANUAL,
                manualGearCount = ManualGearCount.SEVEN,
            ),
            layout = CustomLayoutConfig(
                offsets = mapOf(ControlSlotId.WHEEL to ControlOffset(18f, -12f)),
                buttonMappings = CustomLayoutConfig.defaultButtonMappings() + (ControlSlotId.LEFT_1 to DriveAction.HANDBRAKE),
            ),
            pcMapping = PcMappingProfile(
                backend = "ds4",
                manualOutputMode = "keys_hold",
                x360ButtonMap = PcMappingProfile.defaultX360ButtonMap() + ("handbrake" to "XUSB_GAMEPAD_A"),
                manualKeyMap = PcMappingProfile.defaultManualKeyMap() + ("-1" to "z"),
            ),
        )

        val store = PresetStoreState(
            activePresetId = custom.id,
            activeUpdatedAtMs = 1700000123456L,
            presets = DrivingPresets.builtInPresets() + custom,
        )

        val encoded = PresetCodec.encodeStore(store)
        val decoded = PresetCodec.decodeStore(encoded)
        assertNotNull(decoded)
        decoded!!

        assertEquals(custom.id, decoded.activePresetId)
        assertEquals(1700000123456L, decoded.activeUpdatedAtMs)
        val roundTripped = decoded.presets.first { it.id == custom.id }
        assertEquals(custom.name, roundTripped.name)
        assertEquals(custom.steer, roundTripped.steer)
        assertEquals(custom.pedalGear, roundTripped.pedalGear)
        assertEquals(custom.layout, roundTripped.layout)
        assertEquals(custom.pcMapping, roundTripped.pcMapping)
    }

    @Test
    fun builtInModifiedDetectionAndManifestRoundTrip() {
        val arcade = DrivingPresets.builtInDefaultsById(DrivingPresets.BUILTIN_ARCADE_ID)!!
        assertFalse(DrivingPresets.isModifiedBuiltIn(arcade))

        val edited = arcade.copy(
            updatedAtMs = 5000L,
            steer = arcade.steer.copy(lockToLockDeg = 360f),
        )
        assertTrue(DrivingPresets.isModifiedBuiltIn(edited))

        val manifest = PresetSyncManifest(
            activePresetId = DrivingPresets.BUILTIN_DRIFT_ID,
            activeUpdatedAtMs = 9999L,
            entries = listOf(
                PresetManifestEntry(id = DrivingPresets.BUILTIN_ARCADE_ID, updatedAtMs = 5000L),
                PresetManifestEntry(id = "custom_deleted", updatedAtMs = 8000L, deletedAtMs = 8000L),
            ),
        )
        val decodedManifest = PresetCodec.decodeManifest(PresetCodec.encodeManifest(manifest))
        assertEquals(manifest, decodedManifest)
    }

    @Test
    fun mergeStoresUsesLastWriteWinsAndRespectsTombstones() {
        val arcade = DrivingPresets.builtInDefaultsById(DrivingPresets.BUILTIN_ARCADE_ID)!!
        val local = PresetStoreState(
            activePresetId = DrivingPresets.BUILTIN_ARCADE_ID,
            activeUpdatedAtMs = 100L,
            presets = listOf(
                arcade.copy(updatedAtMs = 200L, steer = arcade.steer.copy(lockToLockDeg = 270f)),
                DrivingPreset(id = "custom_a", name = "Old A", updatedAtMs = 50L),
            ),
        )
        val remote = PresetStoreState(
            activePresetId = DrivingPresets.BUILTIN_SIM_ID,
            activeUpdatedAtMs = 300L,
            presets = listOf(
                arcade.copy(updatedAtMs = 150L, steer = arcade.steer.copy(lockToLockDeg = 180f)),
                DrivingPreset(id = "custom_a", name = "Old A", updatedAtMs = 400L, deletedAtMs = 400L),
            ),
        )

        val merged = DrivingPresets.mergeStores(local, remote)
        assertEquals(DrivingPresets.BUILTIN_SIM_ID, merged.activePresetId)
        val mergedArcade = merged.presets.first { it.id == DrivingPresets.BUILTIN_ARCADE_ID }
        assertEquals(270f, mergedArcade.steer.lockToLockDeg)
        assertFalse(merged.visiblePresets.any { it.id == "custom_a" })
    }

    @Test
    fun gameTailoredBuiltInsExistAndRenameMarksBuiltInModified() {
        val builtIns = DrivingPresets.builtInPresets()
        assertEquals(14, builtIns.size)
        assertTrue(builtIns.any { it.id == DrivingPresets.BUILTIN_GAME_CPM2_ID })
        assertTrue(builtIns.any { it.id == DrivingPresets.BUILTIN_GAME_FH5_ID })
        assertTrue(builtIns.any { it.id == DrivingPresets.BUILTIN_GAME_AC_ID })
        assertTrue(builtIns.any { it.id == DrivingPresets.BUILTIN_GAME_ETS2_ID })
        assertTrue(builtIns.any { it.id == DrivingPresets.BUILTIN_GAME_F1_ID })

        val fh5 = DrivingPresets.builtInDefaultsById(DrivingPresets.BUILTIN_GAME_FH5_ID)!!
        assertFalse(DrivingPresets.isModifiedBuiltIn(fh5))
        assertTrue(DrivingPresets.isModifiedBuiltIn(fh5.copy(name = "FH5 Custom")))
    }
}
