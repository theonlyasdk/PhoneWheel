package com.phonewheel.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.phonewheel.app.data.ConnectionConfig
import com.phonewheel.app.haptics.HapticController
import com.phonewheel.app.net.QrPairParser
import com.phonewheel.app.net.UdpDiscovery
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

@Composable
fun SetupCardScreen(
    initialConfig: ConnectionConfig,
    haptics: HapticController,
    hasLocalNetworkPermission: Boolean,
    onRequestLocalNetwork: () -> Unit,
    onStartDriving: (ConnectionConfig) -> Unit,
) {
    val context = LocalContext.current
    var host by remember { mutableStateOf(initialConfig.host) }
    var portText by remember { mutableStateOf(initialConfig.port.toString()) }
    var code by remember { mutableStateOf(initialConfig.pairingCode) }
    var statusText by remember { mutableStateOf("Searching for receiver.py on Wi-Fi...") }

    LaunchedEffect(hasLocalNetworkPermission) {
        if (!hasLocalNetworkPermission) {
            statusText = "Allow Local Network permission to find your PC"
            return@LaunchedEffect
        }
        statusText = "Searching for receiver.py on Wi-Fi..."
        while (isActive) {
            val port = portText.toIntOrNull()?.coerceIn(1, 65535) ?: 5555
            val found = withContext(Dispatchers.IO) {
                UdpDiscovery.probeOnce(port = port, timeoutMs = 450)
            }
            if (found != null) {
                statusText = "Found ${found.hostname} (${found.host}) — connecting..."
                haptics.triggerButtonPress()
                onStartDriving(
                    ConnectionConfig(
                        host = found.host,
                        port = found.port,
                        pairingCode = found.pairingCode,
                        setupDone = true,
                    ),
                )
                break
            }
            delay(350)
        }
    }

    val canDrive = host.isNotBlank() && code.trim().length == 6

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(WheelPalette.Background)
            .padding(24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.widthIn(max = 580.dp),
            shape = RoundedCornerShape(16.dp),
            color = WheelPalette.Surface,
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Phone Wheel Setup",
                    style = MaterialTheme.typography.headlineSmall,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = WheelPalette.Accent,
                    )
                    Text(
                        text = statusText,
                        style = MaterialTheme.typography.bodyMedium,
                        color = WheelPalette.Accent,
                    )
                }
                if (!hasLocalNetworkPermission) {
                    Surface(
                        onClick = {
                            haptics.triggerUiTap()
                            onRequestLocalNetwork()
                        },
                        shape = RoundedCornerShape(10.dp),
                        color = WheelPalette.AccentTint,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Box(
                            modifier = Modifier.padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text("Allow Local Network Access", color = WheelPalette.Accent)
                        }
                    }
                }
                Text(
                    text = "Auto-connects on Wi-Fi, scan the desktop QR code, or enter pairing details:",
                    style = MaterialTheme.typography.bodySmall,
                    color = WheelPalette.TextSecondary,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    OutlinedTextField(
                        value = host,
                        onValueChange = { host = it },
                        label = { Text("PC IP address") },
                        placeholder = { Text("192.168.1.100") },
                        singleLine = true,
                        modifier = Modifier.weight(2f),
                    )
                    OutlinedTextField(
                        value = portText,
                        onValueChange = { portText = it.filter(Char::isDigit).take(5) },
                        label = { Text("Port") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f),
                    )
                }
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.filter(Char::isDigit).take(6) },
                    label = { Text("6-digit pairing code") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(modifier = Modifier.height(4.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Surface(
                        onClick = {
                            haptics.triggerUiTap()
                            QrPairParser.launchScanner(
                                context = context,
                                onResult = { scanned ->
                                    host = scanned.host
                                    portText = scanned.port.toString()
                                    code = scanned.pairingCode
                                    haptics.triggerButtonPress()
                                    onStartDriving(scanned)
                                },
                                onError = { err ->
                                    statusText = err
                                },
                            )
                        },
                        shape = RoundedCornerShape(10.dp),
                        color = WheelPalette.AccentTint,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text("Scan QR Code", color = WheelPalette.Accent)
                        }
                    }
                    Button(
                        onClick = {
                            haptics.triggerButtonPress()
                            val port = portText.toIntOrNull()?.coerceIn(1, 65535) ?: 5555
                            onStartDriving(
                                ConnectionConfig(
                                    host = host.trim(),
                                    port = port,
                                    pairingCode = code.trim(),
                                    setupDone = true,
                                ),
                            )
                        },
                        enabled = canDrive,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = WheelPalette.Accent,
                            contentColor = Color.White,
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp),
                    ) {
                        Text("Drive")
                    }
                }
            }
        }
    }
}
