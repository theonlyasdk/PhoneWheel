package com.phonewheel.app.net

import android.content.Context
import androidx.core.net.toUri
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.phonewheel.app.data.ConnectionConfig

object QrPairParser {
    /**
     * Parses QR payloads of either form:
     * - phonewheel://pair?ip=10.0.0.5&port=5555&code=123456
     * - PW_PAIR|10.0.0.5|5555|123456
     */
    fun parse(raw: String): ConnectionConfig? {
        val trimmed = raw.trim()
        if (trimmed.startsWith("PW_PAIR|")) {
            val parts = trimmed.split("|")
            if (parts.size < 4) return null
            val host = parts[1].trim()
            val port = parts[2].toIntOrNull()?.coerceIn(1, 65535) ?: return null
            val code = parts[3].trim()
            if (host.isBlank() || code.length != 6 || !code.all(Char::isDigit)) return null
            return ConnectionConfig(host = host, port = port, pairingCode = code, setupDone = true)
        }
        if (trimmed.startsWith("phonewheel://")) {
            return try {
                val uri = trimmed.toUri()
                val host = uri.getQueryParameter("ip")?.trim().orEmpty()
                val port = uri.getQueryParameter("port")?.toIntOrNull()?.coerceIn(1, 65535) ?: 5555
                val code = uri.getQueryParameter("code")?.trim().orEmpty()
                if (host.isBlank() || code.length != 6 || !code.all(Char::isDigit)) null
                else ConnectionConfig(host = host, port = port, pairingCode = code, setupDone = true)
            } catch (_: Exception) {
                null
            }
        }
        return null
    }

    /** Pure-Kotlin query parser for unit tests without android.net.Uri dependency. */
    internal fun parsePlain(raw: String): ConnectionConfig? {
        val trimmed = raw.trim()
        if (trimmed.startsWith("PW_PAIR|")) {
            val parts = trimmed.split("|")
            if (parts.size < 4) return null
            val host = parts[1].trim()
            val port = parts[2].toIntOrNull()?.coerceIn(1, 65535) ?: return null
            val code = parts[3].trim()
            if (host.isBlank() || code.length != 6 || !code.all(Char::isDigit)) return null
            return ConnectionConfig(host = host, port = port, pairingCode = code, setupDone = true)
        }
        if (trimmed.startsWith("phonewheel://pair?")) {
            val query = trimmed.substringAfter("?")
            val map = query.split("&").mapNotNull { kv ->
                val idx = kv.indexOf('=')
                if (idx <= 0) null else kv.substring(0, idx) to kv.substring(idx + 1)
            }.toMap()
            val host = map["ip"]?.trim().orEmpty()
            val port = map["port"]?.toIntOrNull()?.coerceIn(1, 65535) ?: 5555
            val code = map["code"]?.trim().orEmpty()
            if (host.isBlank() || code.length != 6 || !code.all(Char::isDigit)) return null
            return ConnectionConfig(host = host, port = port, pairingCode = code, setupDone = true)
        }
        return null
    }

    fun launchScanner(
        context: Context,
        onResult: (ConnectionConfig) -> Unit,
        onError: (String) -> Unit,
    ) {
        val options = GmsBarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
            .build()
        val scanner = GmsBarcodeScanning.getClient(context, options)
        scanner.startScan()
            .addOnSuccessListener { barcode ->
                val raw = barcode.rawValue.orEmpty()
                val parsed = parse(raw)
                if (parsed != null) {
                    onResult(parsed)
                } else {
                    onError("Invalid Phone Wheel QR code")
                }
            }
            .addOnFailureListener { exc ->
                onError(exc.localizedMessage ?: "QR scanner unavailable")
            }
    }
}
