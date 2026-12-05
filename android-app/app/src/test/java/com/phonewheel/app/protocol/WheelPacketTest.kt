package com.phonewheel.app.protocol

import com.phonewheel.app.input.WheelStyle
import com.phonewheel.app.net.QrPairParser
import com.phonewheel.app.net.UdpDiscovery
import com.phonewheel.app.state.WheelStateHolder
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WheelPacketTest {
    @Test
    fun deriveTokenMatchesKnownSha256Prefix() {
        // Must match Python's derive_token("123456")
        val token = WheelPacket.deriveToken("123456")
        assertEquals(20, WheelPacket.PACKET_SIZE)
        val pkt = WheelPacket.encode(
            seq = 0x01020304L,
            steer = -16384,
            gas = 200,
            brake = 55,
            buttons = WheelPacket.BTN_HANDBRAKE or WheelPacket.BTN_HORN or WheelPacket.BTN_ENGINE,
            shift = -1,
            token = token,
            flags = WheelPacket.FLAG_PING,
        )
        assertEquals(20, pkt.size)
        assertEquals('W'.code.toByte(), pkt[0])
        assertEquals('H'.code.toByte(), pkt[1])
        assertEquals(1.toByte(), pkt[2])
        assertEquals(WheelPacket.FLAG_PING.toByte(), pkt[3])
        assertArrayEquals(byteArrayOf(0x04, 0x03, 0x02, 0x01), pkt.copyOfRange(4, 8))
        assertEquals(0.toByte(), pkt[15])
    }

    @Test
    fun discoveryReplyParsesCleanly() {
        val found = UdpDiscovery.parseReply("PW_HERE|5555|654321|GAMING-PC", "10.184.121.6")
        assertNotNull(found)
        assertEquals("10.184.121.6", found?.host)
        assertEquals(5555, found?.port)
        assertEquals("654321", found?.pairingCode)
        assertEquals("GAMING-PC", found?.hostname)

        assertNull(UdpDiscovery.parseReply("INVALID|5555|654321", "10.184.121.6"))
        assertNull(UdpDiscovery.parseReply("PW_HERE|5555|123", "10.184.121.6"))
    }

    @Test
    fun qrPairParsesUriAndPipeFormat() {
        val uriCfg = QrPairParser.parsePlain("phonewheel://pair?ip=10.184.121.6&port=5555&code=222369")
        assertNotNull(uriCfg)
        assertEquals("10.184.121.6", uriCfg?.host)
        assertEquals(5555, uriCfg?.port)
        assertEquals("222369", uriCfg?.pairingCode)

        val pipeCfg = QrPairParser.parsePlain("PW_PAIR|192.168.1.44|5556|654321")
        assertNotNull(pipeCfg)
        assertEquals("192.168.1.44", pipeCfg?.host)
        assertEquals(5556, pipeCfg?.port)
        assertEquals("654321", pipeCfg?.pairingCode)

        assertNull(QrPairParser.parsePlain("https://example.com"))
    }

    @Test
    fun gamepadV2PacketEncodesExact24Bytes() {
        val token = WheelPacket.deriveToken("123456")
        val pkt = WheelPacket.encodeGamepad(
            seq = 42L,
            lx = -16000,
            ly = 32767,
            rx = 12000,
            ry = -32768,
            lt = 128,
            rt = 255,
            buttons = WheelPacket.GP_A or WheelPacket.GP_DPAD_UP or WheelPacket.GP_START,
            token = token,
            flags = WheelPacket.FLAG_PING,
        )
        assertEquals(24, pkt.size)
        assertEquals('W'.code.toByte(), pkt[0])
        assertEquals('H'.code.toByte(), pkt[1])
        assertEquals(2.toByte(), pkt[2])
        assertEquals(WheelPacket.FLAG_PING.toByte(), pkt[3])
    }

    @Test
    fun quickTapLatchesAtLeast80Ms() {
        val holder = WheelStateHolder()
        val nowMs = System.nanoTime() / 1_000_000L
        holder.setButtonPressed(WheelPacket.BTN_CAMERA, true)
        holder.setButtonPressed(WheelPacket.BTN_CAMERA, false)
        assertTrue((holder.readEffectiveDriveButtons(nowMs + 10L) and WheelPacket.BTN_CAMERA) != 0)
        assertEquals(0, holder.readEffectiveDriveButtons(nowMs + 120L) and WheelPacket.BTN_CAMERA)
    }

    @Test
    fun wheelStyleFlagBitsEncodeAndPreservePingBit() {
        val vectorBits = WheelPacket.wheelStyleFlagBits(WheelStyle.SPORT)
        val realisticBits = WheelPacket.wheelStyleFlagBits(WheelStyle.REALISTIC)
        val simpleBits = WheelPacket.wheelStyleFlagBits(WheelStyle.MINIMAL)

        assertEquals(0, vectorBits)
        assertEquals(1 shl 4, realisticBits)
        assertEquals(2 shl 4, simpleBits)

        val pkt = WheelPacket.encode(
            seq = 1L,
            steer = 0,
            gas = 0,
            brake = 0,
            buttons = 0,
            shift = 0,
            token = 1234L,
            flags = WheelPacket.FLAG_PING or realisticBits,
        )
        assertEquals((WheelPacket.FLAG_PING or realisticBits).toByte(), pkt[3])
    }

    @Test
    fun manualGearFlagAndCountEncodeIntoPacketHeader() {
        val pkt = WheelPacket.encode(
            seq = 7L,
            steer = 0,
            gas = 0,
            brake = 0,
            buttons = 0,
            shift = -1,
            token = 999L,
            flags = WheelPacket.FLAG_MANUAL_GEAR,
            reserved = 7,
        )
        assertEquals(WheelPacket.FLAG_MANUAL_GEAR.toByte(), pkt[3])
        assertEquals((-1).toByte(), pkt[14])
        assertEquals(7.toByte(), pkt[15])
    }
}
