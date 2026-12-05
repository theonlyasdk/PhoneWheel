package com.phonewheel.app.input

import androidx.compose.ui.graphics.Color
import com.phonewheel.app.protocol.WheelPacket
import com.phonewheel.app.ui.CarIconType

enum class ControlSlotId(val label: String) {
    BRAKE_PEDAL("Brake pedal"),
    GAS_PEDAL("Gas pedal"),
    WHEEL("Steering wheel"),
    SHIFTER("Manual H-shifter"),
    TOP_MENU("Top bar button"),
    LEFT_1("Left slot 1"),
    LEFT_2("Left slot 2"),
    LEFT_3("Left slot 3"),
    RIGHT_1("Right slot 1"),
    RIGHT_2("Right slot 2"),
    RIGHT_3("Right slot 3"),
    BOTTOM_1("Bottom slot 1"),
    BOTTOM_2("Bottom slot 2"),
    BOTTOM_3("Bottom slot 3"),
    BOTTOM_4("Bottom slot 4"),
}

enum class DriveAction(
    val label: String,
    val icon: CarIconType,
    val tintColor: Color,
    val bitMask: Int = 0,
    val shiftDir: Int = 0,
    val isLatch: Boolean = false,
) {
    HANDBRAKE("Handbrake", CarIconType.HANDBRAKE, Color(0xFFF59E0B), bitMask = WheelPacket.BTN_HANDBRAKE),
    HANDBRAKE_LOCK("Lock", CarIconType.LOCK, Color(0xFFFB923C), bitMask = WheelPacket.BTN_HANDBRAKE_LOCK, isLatch = true),
    CLUTCH("Clutch", CarIconType.CLUTCH, Color(0xFFA855F7), bitMask = WheelPacket.BTN_CLUTCH),
    HORN("Horn", CarIconType.HORN, Color(0xFFEAB308), bitMask = WheelPacket.BTN_HORN),
    LIGHTS("Lights", CarIconType.LIGHTS, Color(0xFF06B6D4), bitMask = WheelPacket.BTN_LIGHTS),
    CAMERA("Camera", CarIconType.CAMERA, Color(0xFF6366F1), bitMask = WheelPacket.BTN_CAMERA),
    ENGINE("Engine", CarIconType.ENGINE, Color(0xFF10B981), bitMask = WheelPacket.BTN_ENGINE),
    EXIT_CAR("Exit", CarIconType.EXIT_CAR, Color(0xFFEF4444), bitMask = WheelPacket.BTN_EXIT_CAR),
    MENU("Menu", CarIconType.MENU, Color(0xFF14B8A6), bitMask = WheelPacket.BTN_MENU),
    SHIFT_UP("Shift +", CarIconType.SHIFT_UP, Color(0xFF3B82F6), shiftDir = 1),
    SHIFT_DOWN("Shift -", CarIconType.SHIFT_DOWN, Color(0xFF3B82F6), shiftDir = -1),
    DISABLED("Hidden", CarIconType.MENU, Color(0xFF64748B)),
}

data class ControlOffset(
    val xDp: Float = 0f,
    val yDp: Float = 0f,
)

data class CustomLayoutConfig(
    val offsets: Map<ControlSlotId, ControlOffset> = emptyMap(),
    val buttonMappings: Map<ControlSlotId, DriveAction> = defaultButtonMappings(),
) {
    fun offsetFor(slot: ControlSlotId): ControlOffset = offsets[slot] ?: ControlOffset()

    fun actionFor(slot: ControlSlotId): DriveAction =
        buttonMappings[slot] ?: defaultButtonMappings()[slot] ?: DriveAction.DISABLED

    companion object {
        val mappableSlots: List<ControlSlotId> = listOf(
            ControlSlotId.LEFT_1,
            ControlSlotId.LEFT_2,
            ControlSlotId.LEFT_3,
            ControlSlotId.RIGHT_1,
            ControlSlotId.RIGHT_2,
            ControlSlotId.RIGHT_3,
            ControlSlotId.BOTTOM_1,
            ControlSlotId.BOTTOM_2,
            ControlSlotId.BOTTOM_3,
            ControlSlotId.BOTTOM_4,
            ControlSlotId.TOP_MENU,
        )

        fun defaultButtonMappings(): Map<ControlSlotId, DriveAction> = mapOf(
            ControlSlotId.TOP_MENU to DriveAction.MENU,
            ControlSlotId.LEFT_1 to DriveAction.CLUTCH,
            ControlSlotId.LEFT_2 to DriveAction.HORN,
            ControlSlotId.LEFT_3 to DriveAction.LIGHTS,
            ControlSlotId.RIGHT_1 to DriveAction.SHIFT_UP,
            ControlSlotId.RIGHT_2 to DriveAction.SHIFT_DOWN,
            ControlSlotId.RIGHT_3 to DriveAction.CAMERA,
            ControlSlotId.BOTTOM_1 to DriveAction.HANDBRAKE,
            ControlSlotId.BOTTOM_2 to DriveAction.HANDBRAKE_LOCK,
            ControlSlotId.BOTTOM_3 to DriveAction.ENGINE,
            ControlSlotId.BOTTOM_4 to DriveAction.EXIT_CAR,
        )

        fun serializeOffsets(offsets: Map<ControlSlotId, ControlOffset>): String =
            offsets.entries
                .filter { it.value.xDp != 0f || it.value.yDp != 0f }
                .joinToString(";") { (slot, off) -> "${slot.name}:${off.xDp},${off.yDp}" }

        fun parseOffsets(raw: String): Map<ControlSlotId, ControlOffset> {
            if (raw.isBlank()) return emptyMap()
            val map = mutableMapOf<ControlSlotId, ControlOffset>()
            for (entry in raw.split(";")) {
                val kv = entry.split(":")
                if (kv.size != 2) continue
                val slot = ControlSlotId.entries.firstOrNull { it.name == kv[0] } ?: continue
                val coords = kv[1].split(",")
                if (coords.size != 2) continue
                val x = coords[0].toFloatOrNull() ?: continue
                val y = coords[1].toFloatOrNull() ?: continue
                map[slot] = ControlOffset(x.coerceIn(-400f, 400f), y.coerceIn(-250f, 250f))
            }
            return map
        }

        fun serializeMappings(mappings: Map<ControlSlotId, DriveAction>): String =
            mappings.entries.joinToString(";") { (slot, act) -> "${slot.name}:${act.name}" }

        fun parseMappings(raw: String): Map<ControlSlotId, DriveAction> {
            val result = defaultButtonMappings().toMutableMap()
            if (raw.isBlank()) return result
            for (entry in raw.split(";")) {
                val kv = entry.split(":")
                if (kv.size != 2) continue
                val slot = ControlSlotId.entries.firstOrNull { it.name == kv[0] } ?: continue
                val action = DriveAction.entries.firstOrNull { it.name == kv[1] } ?: continue
                result[slot] = action
            }
            return result
        }
    }
}
