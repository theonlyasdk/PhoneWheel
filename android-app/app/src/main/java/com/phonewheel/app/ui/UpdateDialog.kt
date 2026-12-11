package com.phonewheel.app.ui

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phonewheel.app.update.AppUpdateState
import com.phonewheel.app.update.AppUpdater
import com.phonewheel.app.update.UpdateStage
import java.io.File

@Composable
fun UpdatePromptDialog(
    updateState: AppUpdateState,
    onStartDownload: () -> Unit,
    onCancelDownload: () -> Unit,
    onSkipVersion: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val release = updateState.release ?: return
    val context = LocalContext.current
    var needsInstallPermission by remember(release.tagName) { mutableStateOf(false) }
    var installLaunchError by remember(release.tagName) { mutableStateOf<String?>(null) }

    fun tryLaunchInstaller(apkPath: String) {
        val apkFile = File(apkPath)
        if (!apkFile.exists()) {
            installLaunchError = "Downloaded APK file missing. Please download again."
            return
        }
        if (!AppUpdater.canInstallPackages(context)) {
            needsInstallPermission = true
            return
        }
        needsInstallPermission = false
        installLaunchError = null
        try {
            context.startActivity(AppUpdater.createInstallIntent(context, apkFile))
        } catch (e: Exception) {
            installLaunchError = e.message ?: "Unable to launch package installer."
        }
    }

    val unknownSourcesLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) {
        val apkPath = updateState.downloadedApkPath
        if (apkPath != null && AppUpdater.canInstallPackages(context)) {
            needsInstallPermission = false
            tryLaunchInstaller(apkPath)
        }
    }

    LaunchedEffect(updateState.stage, updateState.downloadedApkPath) {
        if (updateState.stage == UpdateStage.READY_TO_INSTALL) {
            updateState.downloadedApkPath?.let { tryLaunchInstaller(it) }
        }
    }

    val isDownloading = updateState.stage == UpdateStage.DOWNLOADING
    val isReady = updateState.stage == UpdateStage.READY_TO_INSTALL
    val isError = updateState.stage == UpdateStage.ERROR
    val sizeText = AppUpdater.formatBytesMb(release.sizeBytes)

    AlertDialog(
        onDismissRequest = {
            if (!isDownloading) onDismiss()
        },
        containerColor = WheelPalette.Surface,
        titleContentColor = WheelPalette.TextPrimary,
        textContentColor = WheelPalette.TextPrimary,
        shape = RoundedCornerShape(20.dp),
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = if (isReady) "Update Ready to Install" else "Update Available",
                    fontWeight = FontWeight.Bold,
                    fontSize = 18.sp,
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = WheelPalette.SurfaceTonal,
                    ) {
                        Text(
                            text = "v${updateState.currentVersion}",
                            color = WheelPalette.TextSecondary,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                    Text(
                        text = "->",
                        color = WheelPalette.TextSecondary,
                        fontSize = 12.sp,
                    )
                    Surface(
                        shape = RoundedCornerShape(8.dp),
                        color = WheelPalette.AccentTint,
                    ) {
                        Text(
                            text = release.tagName,
                            color = WheelPalette.Accent,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                    if (sizeText.isNotEmpty()) {
                        Text(
                            text = sizeText,
                            color = WheelPalette.TextSecondary,
                            fontSize = 12.sp,
                        )
                    }
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 220.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (release.releaseNotes.isNotBlank()) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = WheelPalette.SurfaceTonal,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 120.dp),
                    ) {
                        Text(
                            text = release.releaseNotes,
                            style = MaterialTheme.typography.bodySmall,
                            color = WheelPalette.TextSecondary,
                            modifier = Modifier
                                .verticalScroll(rememberScrollState())
                                .padding(12.dp),
                        )
                    }
                }

                if (isDownloading) {
                    val total = updateState.totalBytes
                    val fraction = if (total > 0L) {
                        (updateState.bytesDownloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f)
                    } else {
                        null
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (fraction != null) {
                            LinearProgressIndicator(
                                progress = { fraction },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp)),
                                color = WheelPalette.Accent,
                                trackColor = WheelPalette.SurfaceTonal,
                            )
                            val pct = (fraction * 100f).toInt()
                            val dlMb = AppUpdater.formatBytesMb(updateState.bytesDownloaded)
                            val totMb = AppUpdater.formatBytesMb(total)
                            Text(
                                text = "Downloading… $pct% ($dlMb / $totMb)",
                                style = MaterialTheme.typography.bodySmall,
                                color = WheelPalette.TextSecondary,
                            )
                        } else {
                            LinearProgressIndicator(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(6.dp)),
                                color = WheelPalette.Accent,
                                trackColor = WheelPalette.SurfaceTonal,
                            )
                            Text(
                                text = "Downloading ${release.apkName}…",
                                style = MaterialTheme.typography.bodySmall,
                                color = WheelPalette.TextSecondary,
                            )
                        }
                    }
                }

                if (needsInstallPermission) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = WheelPalette.AccentTint,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = "Allow Phone Wheel to install unknown apps in Android Settings to apply this update.",
                            style = MaterialTheme.typography.bodySmall,
                            color = WheelPalette.Accent,
                            modifier = Modifier.padding(10.dp),
                        )
                    }
                }

                val err = installLaunchError ?: (if (isError) updateState.errorMessage else null)
                if (err != null) {
                    Surface(
                        shape = RoundedCornerShape(10.dp),
                        color = Color(0x2AEF4444),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Text(
                                text = err,
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFF87171),
                            )
                            TextButton(
                                onClick = {
                                    try {
                                        context.startActivity(
                                            Intent(Intent.ACTION_VIEW, Uri.parse(release.htmlUrl)),
                                        )
                                    } catch (_: Exception) {
                                    }
                                },
                            ) {
                                Text("Open Releases in Browser", color = WheelPalette.Accent)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            when {
                isDownloading -> {
                    TextButton(onClick = onCancelDownload) {
                        Text("Cancel", color = WheelPalette.TextSecondary)
                    }
                }
                needsInstallPermission -> {
                    Button(
                        onClick = {
                            unknownSourcesLauncher.launch(AppUpdater.createUnknownSourcesIntent(context))
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = WheelPalette.Accent),
                    ) {
                        Text("Open Settings", color = Color.White)
                    }
                }
                isReady && updateState.downloadedApkPath != null -> {
                    Button(
                        onClick = { tryLaunchInstaller(updateState.downloadedApkPath) },
                        colors = ButtonDefaults.buttonColors(containerColor = WheelPalette.Accent),
                    ) {
                        Text("Install", color = Color.White)
                    }
                }
                else -> {
                    Button(
                        onClick = onStartDownload,
                        colors = ButtonDefaults.buttonColors(containerColor = WheelPalette.Accent),
                    ) {
                        Text(if (isError) "Retry Download" else "Update Now", color = Color.White)
                    }
                }
            }
        },
        dismissButton = {
            if (!isDownloading) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = { onSkipVersion(release.tagName) }) {
                        Text("Skip ${release.tagName}", color = WheelPalette.TextSecondary)
                    }
                    TextButton(onClick = onDismiss) {
                        Text("Later", color = WheelPalette.TextSecondary)
                    }
                }
            }
        },
    )
}
