package com.phonewheel.app.net

import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.NetworkInterface

data class DiscoveredReceiver(
    val host: String,
    val port: Int,
    val pairingCode: String,
    val hostname: String,
)

object UdpDiscovery {
    private val PROBE_BYTES = "PW_DISCOVER_V1".toByteArray(Charsets.UTF_8)
    private const val REPLY_PREFIX = "PW_HERE|"

    /**
     * Broadcasts a single discovery probe on the LAN and waits up to [timeoutMs] for a receiver reply.
     * Uses only standard UDP sockets (requires only INTERNET permission).
     */
    fun probeOnce(port: Int = 5555, timeoutMs: Int = 450): DiscoveredReceiver? {
        val targets = collectBroadcastAddresses()
        val rxBuf = ByteArray(128)
        var socket: DatagramSocket? = null
        return try {
            socket = DatagramSocket().apply {
                broadcast = true
                soTimeout = timeoutMs
            }
            for (addr in targets) {
                try {
                    socket.send(DatagramPacket(PROBE_BYTES, PROBE_BYTES.size, addr, port))
                } catch (_: Exception) {
                }
            }
            val rxPacket = DatagramPacket(rxBuf, rxBuf.size)
            socket.receive(rxPacket)
            val text = String(rxPacket.data, 0, rxPacket.length, Charsets.UTF_8).trim()
            parseReply(text, rxPacket.address.hostAddress ?: "")
        } catch (_: Exception) {
            null
        } finally {
            socket?.close()
        }
    }

    internal fun parseReply(reply: String, senderIp: String): DiscoveredReceiver? {
        if (!reply.startsWith(REPLY_PREFIX) || senderIp.isBlank()) return null
        val parts = reply.split("|")
        if (parts.size < 3) return null
        val port = parts[1].toIntOrNull()?.coerceIn(1, 65535) ?: return null
        val code = parts[2].trim()
        if (code.length != 6 || !code.all(Char::isDigit)) return null
        val hostname = parts.getOrNull(3)?.takeIf { it.isNotBlank() } ?: senderIp
        return DiscoveredReceiver(
            host = senderIp,
            port = port,
            pairingCode = code,
            hostname = hostname,
        )
    }

    private fun collectBroadcastAddresses(): List<InetAddress> {
        val result = linkedSetOf<InetAddress>()
        try {
            val ifaces = NetworkInterface.getNetworkInterfaces()
            while (ifaces != null && ifaces.hasMoreElements()) {
                val iface = ifaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                for (ifaceAddr in iface.interfaceAddresses) {
                    ifaceAddr.broadcast?.let { result.add(it) }
                }
            }
        } catch (_: Exception) {
        }
        try {
            result.add(InetAddress.getByName("255.255.255.255"))
        } catch (_: Exception) {
        }
        return result.toList()
    }
}
