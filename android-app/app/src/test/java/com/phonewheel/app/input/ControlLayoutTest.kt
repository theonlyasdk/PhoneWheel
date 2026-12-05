package com.phonewheel.app.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ControlLayoutTest {
    @Test
    fun serializeAndParseOffsetsRoundTripsAndClamps() {
        val original = mapOf(
            ControlSlotId.WHEEL to ControlOffset(24.5f, -18.0f),
            ControlSlotId.BRAKE_PEDAL to ControlOffset(999f, -999f),
            ControlSlotId.GAS_PEDAL to ControlOffset(0f, 0f),
        )
        val raw = CustomLayoutConfig.serializeOffsets(original)
        val parsed = CustomLayoutConfig.parseOffsets(raw)

        assertEquals(ControlOffset(24.5f, -18.0f), parsed[ControlSlotId.WHEEL])
        assertEquals(ControlOffset(400f, -250f), parsed[ControlSlotId.BRAKE_PEDAL])
        assertTrue(ControlSlotId.GAS_PEDAL !in parsed)
    }

    @Test
    fun parseOffsetsIgnoresMalformedEntries() {
        val parsed = CustomLayoutConfig.parseOffsets("BAD_SLOT:10,20;LEFT_1:nan,5;RIGHT_2:12,-8")
        assertEquals(1, parsed.size)
        assertEquals(ControlOffset(12f, -8f), parsed[ControlSlotId.RIGHT_2])
        assertEquals(ControlOffset(0f, 0f), CustomLayoutConfig(parsed).offsetFor(ControlSlotId.LEFT_1))
    }

    @Test
    fun serializeAndParseMappingsPreservesCustomAndDefaults() {
        val defaults = CustomLayoutConfig.defaultButtonMappings().toMutableMap()
        defaults[ControlSlotId.LEFT_1] = DriveAction.HANDBRAKE
        defaults[ControlSlotId.BOTTOM_4] = DriveAction.DISABLED

        val raw = CustomLayoutConfig.serializeMappings(defaults)
        val parsed = CustomLayoutConfig.parseMappings(raw)
        val config = CustomLayoutConfig(buttonMappings = parsed)

        assertEquals(DriveAction.HANDBRAKE, config.actionFor(ControlSlotId.LEFT_1))
        assertEquals(DriveAction.DISABLED, config.actionFor(ControlSlotId.BOTTOM_4))
        assertEquals(DriveAction.ENGINE, config.actionFor(ControlSlotId.BOTTOM_3))
    }

    @Test
    fun parseMappingsHandlesBlankAndInvalidTokens() {
        val blank = CustomLayoutConfig.parseMappings("")
        assertEquals(CustomLayoutConfig.defaultButtonMappings(), blank)

        val partial = CustomLayoutConfig.parseMappings("NOPE:CLUTCH;LEFT_2:NOPE;RIGHT_1:HORN")
        assertEquals(DriveAction.HORN, partial[ControlSlotId.RIGHT_1])
        assertEquals(DriveAction.HORN, partial[ControlSlotId.LEFT_2])
    }
}
