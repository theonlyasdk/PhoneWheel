package com.phonewheel.app.protocol

import com.phonewheel.app.input.WheelStyle
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.MessageDigest

object WheelPacket {
    const val PACKET_SIZE = 20
    const val PACKET_SIZE_GAMEPAD = 24
    const val MAGIC_0: Byte = 'W'.code.toByte()
    const val MAGIC_1: Byte = 'H'.code.toByte()
    const val VERSION: Byte = 1
    const val VERSION_GAMEPAD: Byte = 2

    const val FLAG_PING: Int = 0x01
    const val FLAG_NEUTRAL: Int = 0x02
    const val FLAG_MANUAL_GEAR: Int = 0x04
    const val FLAG_WHEEL_STYLE_SHIFT: Int = 4
    const val FLAG_WHEEL_STYLE_MASK: Int = 0x30

    fun wheelStyleFlagBits(style: WheelStyle): Int {
        val code = when (style) {
            WheelStyle.SPORT -> 0
            WheelStyle.REALISTIC -> 1
            WheelStyle.MINIMAL -> 2
        }
        return (code shl FLAG_WHEEL_STYLE_SHIFT) and FLAG_WHEEL_STYLE_MASK
    }

    // Driving mode (v1) button bits
    const val BTN_HANDBRAKE: Int = 1 shl 0
    const val BTN_HORN: Int = 1 shl 1
    const val BTN_ENGINE: Int = 1 shl 2
    const val BTN_EXIT_CAR: Int = 1 shl 3
    const val BTN_CLUTCH: Int = 1 shl 4
    const val BTN_HANDBRAKE_LOCK: Int = 1 shl 5
    const val BTN_LIGHTS: Int = 1 shl 6
    const val BTN_CAMERA: Int = 1 shl 7
    const val BTN_MENU: Int = 1 shl 8

    // Full standard Xbox 360 Gamepad mode (v2) button bits
    const val GP_A: Int = 1 shl 0
    const val GP_B: Int = 1 shl 1
    const val GP_X: Int = 1 shl 2
    const val GP_Y: Int = 1 shl 3
    const val GP_LB: Int = 1 shl 4
    const val GP_RB: Int = 1 shl 5
    const val GP_BACK: Int = 1 shl 6
    const val GP_START: Int = 1 shl 7
    const val GP_LS: Int = 1 shl 8
    const val GP_RS: Int = 1 shl 9
    const val GP_DPAD_UP: Int = 1 shl 10
    const val GP_DPAD_DOWN: Int = 1 shl 11
    const val GP_DPAD_LEFT: Int = 1 shl 12
    const val GP_DPAD_RIGHT: Int = 1 shl 13

    fun deriveToken(code: String): Long {
        val input = "PhoneWheel:${code.trim()}".toByteArray(Charsets.UTF_8)
        val digest = MessageDigest.getInstance("SHA-256").digest(input)
        return (digest[0].toLong() and 0xFFL) or
            ((digest[1].toLong() and 0xFFL) shl 8) or
            ((digest[2].toLong() and 0xFFL) shl 16) or
            ((digest[3].toLong() and 0xFFL) shl 24)
    }

    fun encodeInto(
        buffer: ByteBuffer,
        seq: Long,
        steer: Int,
        gas: Int,
        brake: Int,
        buttons: Int,
        shift: Int,
        token: Long,
        flags: Int = 0,
        reserved: Int = 0,
    ) {
        buffer.clear()
        buffer.order(ByteOrder.LITTLE_ENDIAN)
        buffer.put(MAGIC_0)
        buffer.put(MAGIC_1)
        buffer.put(VERSION)
        buffer.put((flags and 0xFF).toByte())
        buffer.putInt((seq and 0xFFFFFFFFL).toInt())
        buffer.putShort(steer.coerceIn(-32768, 32767).toShort())
        buffer.put(gas.coerceIn(0, 255).toByte())
        buffer.put(brake.coerceIn(0, 255).toByte())
        buffer.putShort((buttons and 0xFFFF).toShort())
        buffer.put(shift.coerceIn(-128, 127).toByte())
        buffer.put((reserved and 0xFF).toByte())
        buffer.putInt((token and 0xFFFFFFFFL).toInt())
        buffer.flip()
    }

    fun encodeGamepadInto(
        buffer: ByteBuffer,
        seq: Long,
        lx: Int,
        ly: Int,
        rx: Int,
        ry: Int,
        lt: Int,
        rt: Int,
        buttons: Int,
        token: Long,
        flags: Int = 0,
    ) {
        buffer.clear()
        buffer.order(ByteOrder.LITTLE_ENDIAN)
        buffer.put(MAGIC_0)
        buffer.put(MAGIC_1)
        buffer.put(VERSION_GAMEPAD)
        buffer.put((flags and 0xFF).toByte())
        buffer.putInt((seq and 0xFFFFFFFFL).toInt())
        buffer.putShort(lx.coerceIn(-32768, 32767).toShort())
        buffer.putShort(ly.coerceIn(-32768, 32767).toShort())
        buffer.putShort(rx.coerceIn(-32768, 32767).toShort())
        buffer.putShort(ry.coerceIn(-32768, 32767).toShort())
        buffer.put(lt.coerceIn(0, 255).toByte())
        buffer.put(rt.coerceIn(0, 255).toByte())
        buffer.putShort((buttons and 0xFFFF).toShort())
        buffer.putInt((token and 0xFFFFFFFFL).toInt())
        buffer.flip()
    }

    fun encode(
        seq: Long,
        steer: Int,
        gas: Int,
        brake: Int,
        buttons: Int,
        shift: Int,
        token: Long,
        flags: Int = 0,
        reserved: Int = 0,
    ): ByteArray {
        val buf = ByteBuffer.allocate(PACKET_SIZE)
        encodeInto(buf, seq, steer, gas, brake, buttons, shift, token, flags, reserved)
        return buf.array()
    }

    fun encodeGamepad(
        seq: Long,
        lx: Int,
        ly: Int,
        rx: Int,
        ry: Int,
        lt: Int,
        rt: Int,
        buttons: Int,
        token: Long,
        flags: Int = 0,
    ): ByteArray {
        val buf = ByteBuffer.allocate(PACKET_SIZE_GAMEPAD)
        encodeGamepadInto(buf, seq, lx, ly, rx, ry, lt, rt, buttons, token, flags)
        return buf.array()
    }
}
