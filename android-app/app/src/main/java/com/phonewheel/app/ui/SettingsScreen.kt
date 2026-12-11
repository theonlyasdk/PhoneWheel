package com.phonewheel.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import com.phonewheel.app.R
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phonewheel.app.data.ConnectionConfig
import com.phonewheel.app.haptics.HapticController
import com.phonewheel.app.input.AppSettings
import com.phonewheel.app.input.ControlSlotId
import com.phonewheel.app.input.CustomLayoutConfig
import com.phonewheel.app.input.DriveAction
import com.phonewheel.app.input.DrivingPreset
import com.phonewheel.app.input.DrivingPresets
import com.phonewheel.app.input.GearboxMode
import com.phonewheel.app.input.HapticStrength
import com.phonewheel.app.input.HapticType
import com.phonewheel.app.input.ManualGearCount
import com.phonewheel.app.input.PedalWidthMode
import com.phonewheel.app.input.PresetStoreState
import com.phonewheel.app.input.SteerMath
import com.phonewheel.app.input.SteerPosture
import com.phonewheel.app.input.SteerSettings
import com.phonewheel.app.input.ThemeMode
import com.phonewheel.app.input.WheelStyle
import com.phonewheel.app.input.WheelVisualState
import com.phonewheel.app.net.PresetSyncState
import com.phonewheel.app.net.QrPairParser
import com.phonewheel.app.net.UdpDiscovery
import com.phonewheel.app.state.WheelStateHolder
import com.phonewheel.app.update.AppUpdateState
import com.phonewheel.app.update.AppUpdater
import com.phonewheel.app.update.UpdateStage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

private enum class SettingsTab(
    val title: String,
    val icon: CarIconType,
) {
    PRESETS("Presets", CarIconType.PRESETS),
    STEERING("Steering", CarIconType.STEERING),
    PEDALS("Pedals & Gears", CarIconType.PEDALS),
    LAYOUT("Layout & Mapping", CarIconType.LAYOUT),
    HAPTICS("Haptics", CarIconType.HAPTICS),
    DISPLAY("Display & UI", CarIconType.DISPLAY),
    CALIBRATION("Calibration", CarIconType.CALIBRATE),
    CONNECTION("Connection", CarIconType.WIFI),
    ABOUT("About", CarIconType.INFO),
}

private enum class ConjoinedPosition {
    SINGLE,
    FIRST,
    MIDDLE,
    LAST,
}

private fun conjoinedShape(pos: ConjoinedPosition): Shape = when (pos) {
    ConjoinedPosition.SINGLE -> RoundedCornerShape(14.dp)
    ConjoinedPosition.FIRST -> RoundedCornerShape(topStart = 14.dp, topEnd = 14.dp, bottomStart = 4.dp, bottomEnd = 4.dp)
    ConjoinedPosition.MIDDLE -> RoundedCornerShape(4.dp)
    ConjoinedPosition.LAST -> RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp, bottomStart = 14.dp, bottomEnd = 14.dp)
}

@Composable
fun SettingsScreen(
    stateHolder: WheelStateHolder,
    haptics: HapticController,
    connectionConfig: ConnectionConfig,
    steerSettings: SteerSettings,
    appSettings: AppSettings,
    layoutConfig: CustomLayoutConfig,
    presetStore: PresetStoreState,
    presetSyncState: PresetSyncState,
    sensorName: String,
    updateState: AppUpdateState,
    autoUpdateEnabled: Boolean,
    onCheckForUpdates: () -> Unit,
    onOpenUpdateDialog: () -> Unit,
    onToggleAutoUpdate: (Boolean) -> Unit,
    onSelectPreset: (String) -> Unit,
    onCreatePreset: (String, Boolean) -> Unit,
    onDuplicatePreset: (String, String) -> Unit,
    onRenamePreset: (String, String) -> Unit,
    onResetBuiltInPreset: (String) -> Unit,
    onDeletePreset: (String) -> Unit,
    onUpdateSteerSettings: (SteerSettings) -> Unit,
    onUpdateAppSettings: (AppSettings) -> Unit,
    onUpdateButtonMapping: (ControlSlotId, DriveAction) -> Unit,
    onResetButtonMappings: () -> Unit,
    onLaunchLayoutEditor: () -> Unit,
    onResetLayoutOffsets: () -> Unit,
    onRecenterWheel: () -> Unit,
    onSaveConnection: (ConnectionConfig) -> Unit,
    onBackToDrive: () -> Unit,
) {
    val context = LocalContext.current
    var selectedTab by remember { mutableStateOf(SettingsTab.PRESETS) }
    var host by remember(connectionConfig) { mutableStateOf(connectionConfig.host) }
    var portText by remember(connectionConfig) { mutableStateOf(connectionConfig.port.toString()) }
    var code by remember(connectionConfig) { mutableStateOf(connectionConfig.pairingCode) }
    var previewSteerNorm by remember { mutableFloatStateOf(0f) }
    var previewRawDeg by remember { mutableFloatStateOf(0f) }
    var liveHz by remember { mutableIntStateOf(0) }
    var liveRtt by remember { mutableIntStateOf(-1) }
    var discoveryStatus by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    LaunchedEffect(stateHolder) {
        var lastStatsNs = 0L
        var prevFrameNs = 0L
        var wheelVisual = WheelVisualState(lastResetEpoch = stateHolder.steerResetEpoch.get())
        while (true) {
            withFrameNanos { frameNs ->
                val dtSec = if (prevFrameNs == 0L) 0.016f else ((frameNs - prevFrameNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                prevFrameNs = frameNs

                wheelVisual = SteerMath.stepWheelVisual(
                    state = wheelVisual,
                    targetNorm = stateHolder.steerNormalized,
                    resetEpoch = stateHolder.steerResetEpoch.get(),
                    dtSeconds = dtSec,
                )
                previewSteerNorm = wheelVisual.displayNorm

                if (frameNs - lastStatsNs >= 150_000_000L) {
                    lastStatsNs = frameNs
                    previewRawDeg = stateHolder.lastRawAngleDeg
                    liveHz = stateHolder.packetsPerSecond.get()
                    liveRtt = stateHolder.lastRttMs.get()
                }
            }
        }
    }

    val maxHalfDeg = (steerSettings.lockToLockDeg / 2f).coerceIn(20f, 450f)
    val previewDeg = previewSteerNorm * maxHalfDeg

    Row(
        modifier = Modifier
            .fillMaxSize()
            .background(WheelPalette.Background)
            .padding(14.dp),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Left-side Navigation Rail
        Surface(
            modifier = Modifier
                .width(210.dp)
                .fillMaxHeight(),
            shape = RoundedCornerShape(16.dp),
            color = WheelPalette.Surface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(12.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "Settings",
                        style = MaterialTheme.typography.titleLarge,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                    Spacer(modifier = Modifier.height(2.dp))
                    SettingsTab.entries.forEach { tab ->
                        val selected = selectedTab == tab
                        Surface(
                            onClick = {
                                haptics.triggerUiTap()
                                selectedTab = tab
                            },
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) WheelPalette.AccentTint else Color.Transparent,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                CarControlIcon(
                                    type = tab.icon,
                                    tint = if (selected) WheelPalette.Accent else WheelPalette.TextSecondary,
                                    size = 16.dp,
                                )
                                Text(
                                    text = tab.title,
                                    color = if (selected) WheelPalette.Accent else WheelPalette.TextPrimary,
                                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                                    fontSize = 14.sp,
                                )
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(8.dp))
                Button(
                    onClick = {
                        haptics.triggerUiTap()
                        onBackToDrive()
                    },
                    shape = RoundedCornerShape(10.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = WheelPalette.Accent,
                        contentColor = Color.White,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp),
                ) {
                    CarControlIcon(type = CarIconType.ARROW_LEFT, tint = Color.White, size = 16.dp)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Back to Drive", fontWeight = FontWeight.Medium)
                }
            }
        }

        // Right-side Content Pane with Conjoined Material 3 List Items
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            when (selectedTab) {
                SettingsTab.PRESETS -> {
                    PresetsTabContent(
                        presetStore = presetStore,
                        presetSyncState = presetSyncState,
                        haptics = haptics,
                        onSelectPreset = onSelectPreset,
                        onCreatePreset = onCreatePreset,
                        onDuplicatePreset = onDuplicatePreset,
                        onRenamePreset = onRenamePreset,
                        onResetBuiltInPreset = onResetBuiltInPreset,
                        onDeletePreset = onDeletePreset,
                    )
                }

                SettingsTab.STEERING -> {
                    SectionLabel("Holding posture")
                    ConjoinedGroup {
                        ConjoinedRadioItem(
                            position = ConjoinedPosition.FIRST,
                            title = "Wheel (Upright)",
                            subtitle = "Continuous multi-turn angle when holding upright",
                            selected = steerSettings.posture == SteerPosture.WHEEL,
                            haptics = haptics,
                            onClick = { onUpdateSteerSettings(steerSettings.copy(posture = SteerPosture.WHEEL)) },
                        )
                        ConjoinedRadioItem(
                            position = ConjoinedPosition.LAST,
                            title = "Flat (Tilt)",
                            subtitle = "Tilt left or right edge while held flat",
                            selected = steerSettings.posture == SteerPosture.FLAT,
                            haptics = haptics,
                            onClick = { onUpdateSteerSettings(steerSettings.copy(posture = SteerPosture.FLAT)) },
                        )
                    }

                    SectionLabel("Steering feel")
                    ConjoinedGroup {
                        ConjoinedSliderItem(
                            position = ConjoinedPosition.FIRST,
                            title = "Lock-to-lock range",
                            valueText = "${steerSettings.lockToLockDeg.roundToInt()}°",
                            value = steerSettings.lockToLockDeg,
                            valueRange = 40f..900f,
                            onValueChange = { onUpdateSteerSettings(steerSettings.copy(lockToLockDeg = it)) },
                        )
                        ConjoinedSliderItem(
                            position = ConjoinedPosition.MIDDLE,
                            title = "Center deadzone",
                            valueText = "${"%.1f".format(steerSettings.deadzoneDeg)}°",
                            value = steerSettings.deadzoneDeg,
                            valueRange = 0f..10f,
                            onValueChange = { onUpdateSteerSettings(steerSettings.copy(deadzoneDeg = it)) },
                        )
                        val curveVal = steerSettings.curveExponent
                        val curveIsLinear = kotlin.math.abs(curveVal - 1.0f) < 0.02f
                        ConjoinedSliderItem(
                            position = ConjoinedPosition.MIDDLE,
                            title = "Response curve",
                            subtitle = "1.00 = linear 1:1 rotation (< 1.00 boosts center, > 1.00 softens center)",
                            valueText = when {
                                curveIsLinear -> "1.00 (Linear)"
                                curveVal < 1.0f -> "${"%.2f".format(curveVal)} (Fast center)"
                                else -> "${"%.2f".format(curveVal)} (Soft center)"
                            },
                            value = curveVal,
                            valueRange = 0.5f..2.5f,
                            resetLabel = if (curveIsLinear) null else "Set 1:1",
                            onResetClick = {
                                haptics.triggerUiTap()
                                onUpdateSteerSettings(steerSettings.copy(curveExponent = 1.0f))
                            },
                            onValueChange = { raw ->
                                val snapped = if (kotlin.math.abs(raw - 1.0f) < 0.04f) 1.0f else raw
                                onUpdateSteerSettings(steerSettings.copy(curveExponent = snapped))
                            },
                        )
                        ConjoinedSliderItem(
                            position = ConjoinedPosition.MIDDLE,
                            title = "Base smoothing",
                            valueText = "%.2f".format(steerSettings.smoothingAlpha),
                            value = steerSettings.smoothingAlpha,
                            valueRange = 0f..0.75f,
                            onValueChange = { onUpdateSteerSettings(steerSettings.copy(smoothingAlpha = it)) },
                        )
                        ConjoinedSwitchItem(
                            position = ConjoinedPosition.MIDDLE,
                            title = "Velocity-adaptive smoothing",
                            subtitle = "Smooth at slow turns, instant response on fast counter-steering",
                            checked = steerSettings.velocityAdaptiveSmoothing,
                            haptics = haptics,
                            onCheckedChange = {
                                onUpdateSteerSettings(steerSettings.copy(velocityAdaptiveSmoothing = it))
                            },
                        )
                        ConjoinedSwitchItem(
                            position = ConjoinedPosition.LAST,
                            title = "Soft-lock haptic bump",
                            subtitle = "Feel a pulse when hitting full steering lock",
                            checked = steerSettings.fullLockHapticBump,
                            haptics = haptics,
                            onCheckedChange = {
                                onUpdateSteerSettings(steerSettings.copy(fullLockHapticBump = it))
                            },
                        )
                    }
                }

                SettingsTab.PEDALS -> {
                    SectionLabel("Pedal tuning")
                    ConjoinedGroup {
                        ConjoinedSliderItem(
                            position = ConjoinedPosition.FIRST,
                            title = "Pedal response curve",
                            valueText = "%.2f".format(appSettings.pedalCurveExponent),
                            value = appSettings.pedalCurveExponent,
                            valueRange = 0.6f..2.2f,
                            onValueChange = {
                                onUpdateAppSettings(appSettings.copy(pedalCurveExponent = it))
                            },
                        )
                        ConjoinedSliderItem(
                            position = ConjoinedPosition.MIDDLE,
                            title = "Max gas cap (parking limiter)",
                            valueText = "${appSettings.maxGasPercent}%",
                            value = appSettings.maxGasPercent.toFloat(),
                            valueRange = 30f..100f,
                            onValueChange = {
                                onUpdateAppSettings(appSettings.copy(maxGasPercent = it.roundToInt()))
                            },
                        )
                        ConjoinedSwitchItem(
                            position = ConjoinedPosition.LAST,
                            title = "Swap Brake and Gas pedals",
                            subtitle = "Move Gas to the left side and Brake to the right side",
                            checked = appSettings.swapPedals,
                            haptics = haptics,
                            onCheckedChange = { onUpdateAppSettings(appSettings.copy(swapPedals = it)) },
                        )
                    }

                    SectionLabel("Gearbox & transmission")
                    ConjoinedGroup {
                        ConjoinedRadioItem(
                            position = ConjoinedPosition.FIRST,
                            title = "DCT / Sequential",
                            subtitle = "Tap Shift + and Shift - paddles for automatic & dual-clutch shifting",
                            selected = appSettings.gearboxMode == GearboxMode.DCT,
                            haptics = haptics,
                            onClick = { onUpdateAppSettings(appSettings.copy(gearboxMode = GearboxMode.DCT)) },
                        )
                        ConjoinedRadioItem(
                            position = if (appSettings.gearboxMode == GearboxMode.MANUAL) ConjoinedPosition.MIDDLE else ConjoinedPosition.LAST,
                            title = "Manual (H-Shifter)",
                            subtitle = "Gated H-pattern gear lever with rail detents and synchro lock haptics",
                            selected = appSettings.gearboxMode == GearboxMode.MANUAL,
                            haptics = haptics,
                            onClick = { onUpdateAppSettings(appSettings.copy(gearboxMode = GearboxMode.MANUAL)) },
                        )
                        if (appSettings.gearboxMode == GearboxMode.MANUAL) {
                            ConjoinedItem(position = ConjoinedPosition.LAST) {
                                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = "Manual gear setup",
                                            fontWeight = FontWeight.Medium,
                                            fontSize = 14.sp,
                                        )
                                        Text(
                                            text = appSettings.manualGearCount.label,
                                            color = WheelPalette.Accent,
                                            fontWeight = FontWeight.Medium,
                                            fontSize = 13.sp,
                                        )
                                    }
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        ManualGearCount.entries.forEach { count ->
                                            val chosen = appSettings.manualGearCount == count
                                            Surface(
                                                onClick = {
                                                    haptics.triggerShiftGateEngage(isReverse = false)
                                                    onUpdateAppSettings(appSettings.copy(manualGearCount = count))
                                                },
                                                shape = RoundedCornerShape(10.dp),
                                                color = if (chosen) WheelPalette.Accent else WheelPalette.SurfaceTonal,
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .height(40.dp),
                                            ) {
                                                Box(contentAlignment = Alignment.Center) {
                                                    Text(
                                                        text = "${count.forwardGears}-Spd",
                                                        color = if (chosen) Color.White else WheelPalette.TextPrimary,
                                                        fontWeight = FontWeight.SemiBold,
                                                        fontSize = 12.sp,
                                                    )
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    SectionLabel("Driving assists")
                    ConjoinedGroup {
                        ConjoinedSwitchItem(
                            position = ConjoinedPosition.FIRST,
                            title = "Auto-clutch on gear shift",
                            subtitle = "Automatically pulse clutch when shifting in DCT or Manual mode",
                            checked = appSettings.autoClutchOnShift,
                            haptics = haptics,
                            onCheckedChange = {
                                onUpdateAppSettings(appSettings.copy(autoClutchOnShift = it))
                            },
                        )
                        ConjoinedSwitchItem(
                            position = ConjoinedPosition.MIDDLE,
                            title = "Hold Exit guard (350 ms)",
                            subtitle = "Prevent accidental car exits from stray taps",
                            checked = appSettings.exitHoldConfirm,
                            haptics = haptics,
                            onCheckedChange = {
                                onUpdateAppSettings(appSettings.copy(exitHoldConfirm = it))
                            },
                        )
                        ConjoinedSwitchItem(
                            position = ConjoinedPosition.LAST,
                            title = "Volume keys quick-center",
                            subtitle = "Press Volume Up or Down while driving to center the wheel",
                            checked = appSettings.volumeKeyRecenter,
                            haptics = haptics,
                            onCheckedChange = {
                                onUpdateAppSettings(appSettings.copy(volumeKeyRecenter = it))
                            },
                        )
                    }
                }

                SettingsTab.LAYOUT -> {
                    SectionLabel("Control positions")
                    ConjoinedGroup {
                        ConjoinedItem(position = ConjoinedPosition.SINGLE) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Surface(
                                    onClick = {
                                        haptics.triggerButtonPress()
                                        onLaunchLayoutEditor()
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    color = WheelPalette.AccentTint,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(44.dp),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = "Drag & move controls",
                                            color = WheelPalette.Accent,
                                            fontWeight = FontWeight.Medium,
                                            fontSize = 13.sp,
                                        )
                                    }
                                }
                                Surface(
                                    onClick = {
                                        haptics.triggerUiTap()
                                        onResetLayoutOffsets()
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    color = WheelPalette.SurfaceTonal,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(44.dp),
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Text(
                                            text = "Reset positions",
                                            color = WheelPalette.TextPrimary,
                                            fontWeight = FontWeight.Medium,
                                            fontSize = 13.sp,
                                        )
                                    }
                                }
                            }
                        }
                    }

                    SectionLabel("Button slot mappings (tap to cycle)")
                    ConjoinedGroup {
                        val slots = CustomLayoutConfig.mappableSlots
                        val allActions = DriveAction.entries
                        slots.forEachIndexed { idx, slot ->
                            val current = layoutConfig.actionFor(slot)
                            val pos = when (idx) {
                                0 -> ConjoinedPosition.FIRST
                                else -> ConjoinedPosition.MIDDLE
                            }
                            ConjoinedItem(
                                position = pos,
                                onClick = {
                                    haptics.triggerUiTap()
                                    val nextIdx = (allActions.indexOf(current) + 1) % allActions.size
                                    onUpdateButtonMapping(slot, allActions[nextIdx])
                                },
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(slot.label, fontWeight = FontWeight.Medium, fontSize = 14.sp)
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = current.tintColor.copy(alpha = 0.16f),
                                    ) {
                                        Text(
                                            text = current.label,
                                            color = current.tintColor,
                                            fontWeight = FontWeight.Medium,
                                            fontSize = 13.sp,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                        )
                                    }
                                }
                            }
                        }
                        ConjoinedItem(position = ConjoinedPosition.LAST) {
                            Surface(
                                onClick = {
                                    haptics.triggerUiTap()
                                    onResetButtonMappings()
                                },
                                shape = RoundedCornerShape(10.dp),
                                color = WheelPalette.SurfaceTonal,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(42.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = "Reset button mappings",
                                        color = WheelPalette.TextPrimary,
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 13.sp,
                                    )
                                }
                            }
                        }
                    }
                }

                SettingsTab.HAPTICS -> {
                    SectionLabel("Haptic strength")
                    ConjoinedGroup {
                        HapticStrength.entries.forEachIndexed { idx, level ->
                            val pos = when (idx) {
                                0 -> ConjoinedPosition.FIRST
                                HapticStrength.entries.lastIndex -> ConjoinedPosition.LAST
                                else -> ConjoinedPosition.MIDDLE
                            }
                            ConjoinedRadioItem(
                                position = pos,
                                title = level.label,
                                subtitle = when (level) {
                                    HapticStrength.OFF -> "Disable all vibration feedback"
                                    HapticStrength.LIGHT -> "Subtle tactile tap"
                                    HapticStrength.MEDIUM -> "Balanced driving feedback"
                                    HapticStrength.STRONG -> "Firm vibration on every input"
                                },
                                selected = appSettings.hapticStrength == level,
                                haptics = haptics,
                                triggerTapHaptic = false,
                                onClick = {
                                    onUpdateAppSettings(appSettings.copy(hapticStrength = level))
                                    haptics.previewStrength(level)
                                },
                            )
                        }
                    }

                    SectionLabel("Haptic pattern & behavior")
                    ConjoinedGroup {
                        HapticType.entries.forEachIndexed { idx, type ->
                            val pos = if (idx == 0) ConjoinedPosition.FIRST else ConjoinedPosition.MIDDLE
                            ConjoinedRadioItem(
                                position = pos,
                                title = type.label,
                                subtitle = "Vibration profile for buttons and pedals",
                                selected = appSettings.hapticType == type,
                                haptics = haptics,
                                triggerTapHaptic = false,
                                onClick = {
                                    onUpdateAppSettings(appSettings.copy(hapticType = type))
                                    haptics.previewType(type)
                                },
                            )
                        }
                        ConjoinedSwitchItem(
                            position = ConjoinedPosition.MIDDLE,
                            title = "Vibrate on release",
                            subtitle = "Add a light release tick when lifting off buttons or pedals",
                            checked = appSettings.hapticOnRelease,
                            haptics = haptics,
                            triggerTapHaptic = false,
                            onCheckedChange = { enabled ->
                                onUpdateAppSettings(appSettings.copy(hapticOnRelease = enabled))
                                if (enabled) haptics.previewRelease()
                            },
                        )
                        ConjoinedItem(position = ConjoinedPosition.LAST) {
                            Surface(
                                onClick = { haptics.triggerTest() },
                                shape = RoundedCornerShape(10.dp),
                                color = WheelPalette.AccentTint,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(44.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Text(
                                        text = "Test haptic feedback",
                                        color = WheelPalette.Accent,
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 14.sp,
                                    )
                                }
                            }
                        }
                    }
                }

                SettingsTab.DISPLAY -> {
                    SectionLabel("Appearance")
                    ConjoinedGroup {
                        ThemeMode.entries.forEachIndexed { idx, mode ->
                            val pos = when (idx) {
                                0 -> ConjoinedPosition.FIRST
                                ThemeMode.entries.lastIndex -> ConjoinedPosition.LAST
                                else -> ConjoinedPosition.MIDDLE
                            }
                            ConjoinedRadioItem(
                                position = pos,
                                title = mode.label,
                                subtitle = mode.subtitle,
                                selected = appSettings.themeMode == mode,
                                haptics = haptics,
                                onClick = { onUpdateAppSettings(appSettings.copy(themeMode = mode)) },
                            )
                        }
                    }

                    SectionLabel("Wheel style")
                    WheelStyleHorizontalSelector(
                        selectedStyle = appSettings.wheelStyle,
                        previewAngleDeg = previewDeg,
                        haptics = haptics,
                        onSelectStyle = { style ->
                            onUpdateAppSettings(appSettings.copy(wheelStyle = style))
                        },
                    )

                    SectionLabel("HUD options")
                    ConjoinedGroup {
                        ConjoinedSwitchItem(
                            position = ConjoinedPosition.FIRST,
                            title = "Show degree readout",
                            subtitle = "Display live steering angle below the wheel",
                            checked = appSettings.showDegreeReadout,
                            haptics = haptics,
                            onCheckedChange = {
                                onUpdateAppSettings(appSettings.copy(showDegreeReadout = it))
                            },
                        )
                        ConjoinedSwitchItem(
                            position = ConjoinedPosition.LAST,
                            title = "Show telemetry bar",
                            subtitle = "Display connection state, packet rate, and latency",
                            checked = appSettings.showTelemetryBar,
                            haptics = haptics,
                            onCheckedChange = {
                                onUpdateAppSettings(appSettings.copy(showTelemetryBar = it))
                            },
                        )
                    }

                    SectionLabel("Pedal width")
                    ConjoinedGroup {
                        PedalWidthMode.entries.forEachIndexed { idx, mode ->
                            val pos = when (idx) {
                                0 -> ConjoinedPosition.FIRST
                                PedalWidthMode.entries.lastIndex -> ConjoinedPosition.LAST
                                else -> ConjoinedPosition.MIDDLE
                            }
                            ConjoinedRadioItem(
                                position = pos,
                                title = mode.label,
                                subtitle = "${mode.widthDp} dp pedal touch area",
                                selected = appSettings.pedalWidth == mode,
                                haptics = haptics,
                                onClick = { onUpdateAppSettings(appSettings.copy(pedalWidth = mode)) },
                            )
                        }
                    }
                }

                SettingsTab.CALIBRATION -> {
                    SectionLabel("Live preview & diagnostics")
                    ConjoinedGroup {
                        ConjoinedItem(position = ConjoinedPosition.FIRST) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(20.dp),
                            ) {
                                WheelGraphic(
                                    rotationDegProvider = { previewDeg },
                                    displayAngleDeg = previewDeg,
                                    showDegreeReadout = true,
                                    wheelStyle = appSettings.wheelStyle,
                                    size = 110.dp,
                                )
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Text(
                                        text = "Sensor: $sensorName",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = WheelPalette.TextSecondary,
                                    )
                                    val rttText = if (liveRtt >= 0) "$liveRtt ms" else "-- ms"
                                    Text(
                                        text = "Raw ${"%.1f".format(previewRawDeg)}° · Offset ${"%.1f".format(steerSettings.centerOffsetDeg)}° · $liveHz Hz · $rttText",
                                        style = TextStyle(
                                            fontFamily = InterFontFamily,
                                            fontSize = 12.sp,
                                            fontFeatureSettings = "tnum",
                                            color = WheelPalette.TextPrimary,
                                        ),
                                    )
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Surface(
                                            onClick = {
                                                haptics.triggerButtonPress()
                                                onRecenterWheel()
                                            },
                                            shape = RoundedCornerShape(10.dp),
                                            color = WheelPalette.AccentTint,
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(42.dp),
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Text(
                                                    text = "Center wheel",
                                                    color = WheelPalette.Accent,
                                                    fontWeight = FontWeight.Medium,
                                                    fontSize = 13.sp,
                                                )
                                            }
                                        }
                                        Surface(
                                            onClick = {
                                                haptics.triggerUiTap()
                                                onUpdateSteerSettings(steerSettings.copy(centerOffsetDeg = 0f))
                                            },
                                            shape = RoundedCornerShape(10.dp),
                                            color = WheelPalette.SurfaceTonal,
                                            modifier = Modifier
                                                .weight(1f)
                                                .height(42.dp),
                                        ) {
                                            Box(contentAlignment = Alignment.Center) {
                                                Text(
                                                    text = "Reset",
                                                    color = WheelPalette.TextPrimary,
                                                    fontWeight = FontWeight.Medium,
                                                    fontSize = 13.sp,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        ConjoinedSwitchItem(
                            position = ConjoinedPosition.MIDDLE,
                            title = "Invert steering",
                            subtitle = "Reverse left and right steering direction",
                            checked = steerSettings.invert,
                            haptics = haptics,
                            onCheckedChange = { onUpdateSteerSettings(steerSettings.copy(invert = it)) },
                        )
                        ConjoinedSwitchItem(
                            position = ConjoinedPosition.LAST,
                            title = "Flip landscape (90° vs 270°)",
                            subtitle = "Rotate screen to place the charging port on the opposite side",
                            checked = steerSettings.flipLandscape,
                            haptics = haptics,
                            onCheckedChange = { onUpdateSteerSettings(steerSettings.copy(flipLandscape = it)) },
                        )
                    }
                }

                SettingsTab.CONNECTION -> {
                    SectionLabel("Stream rate")
                    ConjoinedGroup {
                        listOf(50, 100, 150).forEachIndexed { idx, hz ->
                            val pos = when (idx) {
                                0 -> ConjoinedPosition.FIRST
                                2 -> ConjoinedPosition.LAST
                                else -> ConjoinedPosition.MIDDLE
                            }
                            ConjoinedRadioItem(
                                position = pos,
                                title = "$hz Hz active rate",
                                subtitle = when (hz) {
                                    50 -> "Battery friendly over weaker Wi-Fi"
                                    100 -> "Recommended low-latency default"
                                    else -> "Maximum responsiveness on 5 GHz Wi-Fi"
                                },
                                selected = appSettings.sendRateHz == hz,
                                haptics = haptics,
                                onClick = { onUpdateAppSettings(appSettings.copy(sendRateHz = hz)) },
                            )
                        }
                    }

                    SectionLabel("PC receiver")
                    ConjoinedGroup {
                        ConjoinedItem(position = ConjoinedPosition.FIRST) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(
                                    modifier = Modifier
                                        .weight(1f)
                                        .padding(end = 12.dp),
                                ) {
                                    Text("Auto-connect on Wi-Fi", fontWeight = FontWeight.Medium)
                                    Text(
                                        text = discoveryStatus.ifEmpty {
                                            "Scan local network for receiver.py and pair automatically"
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = WheelPalette.TextSecondary,
                                    )
                                }
                                Surface(
                                    onClick = {
                                        haptics.triggerUiTap()
                                        discoveryStatus = "Scanning..."
                                        val port = portText.toIntOrNull()?.coerceIn(1, 65535) ?: 5555
                                        scope.launch {
                                            val found = withContext(Dispatchers.IO) {
                                                UdpDiscovery.probeOnce(port = port, timeoutMs = 600)
                                            }
                                            if (found != null) {
                                                host = found.host
                                                portText = found.port.toString()
                                                code = found.pairingCode
                                                discoveryStatus = "Connected to ${found.hostname} (${found.host})"
                                                haptics.triggerButtonPress()
                                                onSaveConnection(
                                                    ConnectionConfig(
                                                        host = found.host,
                                                        port = found.port,
                                                        pairingCode = found.pairingCode,
                                                        setupDone = true,
                                                    ),
                                                )
                                            } else {
                                                discoveryStatus = "No PC found — check receiver.py and firewall"
                                            }
                                        }
                                    },
                                    shape = RoundedCornerShape(10.dp),
                                    color = WheelPalette.AccentTint,
                                ) {
                                    Text(
                                        text = "Auto-connect",
                                        color = WheelPalette.Accent,
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 13.sp,
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                    )
                                }
                            }
                        }
                        ConjoinedItem(position = ConjoinedPosition.LAST) {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    OutlinedTextField(
                                        value = host,
                                        onValueChange = { host = it },
                                        label = { Text("PC IP") },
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
                                    OutlinedTextField(
                                        value = code,
                                        onValueChange = { code = it.filter(Char::isDigit).take(6) },
                                        label = { Text("Code") },
                                        singleLine = true,
                                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                        modifier = Modifier.weight(1f),
                                    )
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Surface(
                                        onClick = {
                                            if (host.isNotBlank() && code.trim().length == 6) {
                                                haptics.triggerButtonPress()
                                                val port = portText.toIntOrNull()?.coerceIn(1, 65535) ?: 5555
                                                onSaveConnection(
                                                    ConnectionConfig(
                                                        host = host.trim(),
                                                        port = port,
                                                        pairingCode = code.trim(),
                                                        setupDone = true,
                                                    ),
                                                )
                                            }
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        color = WheelPalette.SurfaceTonal,
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = "Save & reconnect",
                                                color = WheelPalette.TextPrimary,
                                                fontWeight = FontWeight.Medium,
                                                fontSize = 13.sp,
                                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                            )
                                        }
                                    }
                                    Surface(
                                        onClick = {
                                            haptics.triggerUiTap()
                                            QrPairParser.launchScanner(
                                                context = context,
                                                onResult = { scanned ->
                                                    host = scanned.host
                                                    portText = scanned.port.toString()
                                                    code = scanned.pairingCode
                                                    discoveryStatus = "QR paired (${scanned.host})"
                                                    haptics.triggerButtonPress()
                                                    onSaveConnection(scanned)
                                                },
                                                onError = { err ->
                                                    discoveryStatus = err
                                                },
                                            )
                                        },
                                        shape = RoundedCornerShape(10.dp),
                                        color = WheelPalette.AccentTint,
                                        modifier = Modifier.weight(1f),
                                    ) {
                                        Box(contentAlignment = Alignment.Center) {
                                            Text(
                                                text = "Scan QR code",
                                                color = WheelPalette.Accent,
                                                fontWeight = FontWeight.Medium,
                                                fontSize = 13.sp,
                                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                SettingsTab.ABOUT -> {
                    val versionLabel = remember(context) { AppUpdater.appVersionName(context) }
                    val openUrl: (String) -> Unit = { url ->
                        haptics.triggerUiTap()
                        try {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                        } catch (_: Exception) {
                        }
                    }

                    // Brand Identity Card
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        color = WheelPalette.Surface,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(18.dp),
                            horizontalArrangement = Arrangement.spacedBy(18.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = WheelPalette.SurfaceTonal,
                            ) {
                                Box(
                                    modifier = Modifier.padding(10.dp),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Image(
                                        painter = painterResource(id = R.drawable.splash_wheel),
                                        contentDescription = "Phone Wheel logo",
                                        modifier = Modifier.size(72.dp),
                                    )
                                }
                            }
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = "Phone Wheel",
                                    style = TextStyle(
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 20.sp,
                                        color = WheelPalette.TextPrimary,
                                    ),
                                )
                                Text(
                                    text = "Low-latency Android steering wheel, pedals & virtual Xbox 360 / DualShock 4 controller for PC.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = WheelPalette.TextSecondary,
                                )
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = WheelPalette.AccentTint,
                                    ) {
                                        Text(
                                            text = "v$versionLabel",
                                            color = WheelPalette.Accent,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        )
                                    }
                                    Surface(
                                        shape = RoundedCornerShape(8.dp),
                                        color = Color(0x2810B981),
                                    ) {
                                        Text(
                                            text = "MIT License",
                                            color = Color(0xFF34D399),
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }

                    SectionLabel("Specifications")
                    ConjoinedGroup {
                        AboutSpecRow(
                            position = ConjoinedPosition.FIRST,
                            label = "Sensor Sampling",
                            value = "200 Hz fusion ($sensorName)",
                        )
                        AboutSpecRow(
                            position = ConjoinedPosition.MIDDLE,
                            label = "Steering Range",
                            value = "40° to 900° continuous unwrapping",
                        )
                        AboutSpecRow(
                            position = ConjoinedPosition.MIDDLE,
                            label = "PC Backends",
                            value = "Xbox 360 (X360) & DualShock 4 (DS4)",
                        )
                        AboutSpecRow(
                            position = ConjoinedPosition.LAST,
                            label = "Privacy",
                            value = "Zero ads, zero tracking, local Wi-Fi only",
                        )
                    }

                    SectionLabel("Updates")
                    ConjoinedGroup {
                        ConjoinedItem(position = ConjoinedPosition.FIRST) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Column(
                                    modifier = Modifier.weight(1f),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    val hasRelease = updateState.release != null
                                    val headline = when (updateState.stage) {
                                        UpdateStage.AVAILABLE -> "Update available: ${updateState.release?.tagName}"
                                        UpdateStage.READY_TO_INSTALL -> "Ready to install: ${updateState.release?.tagName}"
                                        UpdateStage.DOWNLOADING -> "Downloading ${updateState.release?.tagName}…"
                                        UpdateStage.CHECKING -> "Checking for updates…"
                                        UpdateStage.UP_TO_DATE -> "Up to date"
                                        UpdateStage.ERROR -> "Update check failed"
                                        UpdateStage.IDLE -> "App Updates"
                                    }
                                    Text(
                                        text = headline,
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 14.sp,
                                        color = if (hasRelease) WheelPalette.Accent else WheelPalette.TextPrimary,
                                    )
                                    Text(
                                        text = updateState.statusMessage,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = if (updateState.stage == UpdateStage.ERROR) {
                                            Color(0xFFF87171)
                                        } else {
                                            WheelPalette.TextSecondary
                                        },
                                    )
                                }
                                val isBusy = updateState.stage == UpdateStage.CHECKING
                                val hasReadyOrAvail = updateState.release != null &&
                                    (updateState.stage == UpdateStage.AVAILABLE ||
                                        updateState.stage == UpdateStage.READY_TO_INSTALL ||
                                        updateState.stage == UpdateStage.DOWNLOADING)
                                Button(
                                    onClick = {
                                        haptics.triggerUiTap()
                                        if (hasReadyOrAvail) {
                                            onOpenUpdateDialog()
                                        } else {
                                            onCheckForUpdates()
                                        }
                                    },
                                    enabled = !isBusy,
                                    shape = RoundedCornerShape(10.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = if (hasReadyOrAvail) WheelPalette.Accent else WheelPalette.SurfaceTonal,
                                        contentColor = if (hasReadyOrAvail) Color.White else WheelPalette.TextPrimary,
                                    ),
                                ) {
                                    Text(
                                        text = when {
                                            updateState.stage == UpdateStage.CHECKING -> "Checking…"
                                            updateState.stage == UpdateStage.DOWNLOADING -> "Progress"
                                            updateState.stage == UpdateStage.READY_TO_INSTALL -> "Install"
                                            updateState.stage == UpdateStage.AVAILABLE -> "Update"
                                            else -> "Check Now"
                                        },
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                            }
                        }
                        ConjoinedSwitchItem(
                            position = ConjoinedPosition.LAST,
                            title = "Check for updates on startup",
                            subtitle = "Automatically check GitHub Releases every 6 hours",
                            checked = autoUpdateEnabled,
                            haptics = haptics,
                            onCheckedChange = onToggleAutoUpdate,
                        )
                    }

                    SectionLabel("Project & source")
                    ConjoinedGroup {
                        ConjoinedItem(position = ConjoinedPosition.FIRST) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                AboutLinkButton(
                                    label = "GitHub Repo",
                                    tintColor = WheelPalette.Accent,
                                    bgColor = WheelPalette.AccentTint,
                                    modifier = Modifier.weight(1f),
                                    onClick = { openUrl("https://github.com/theonlyasdk/PhoneWheel") },
                                )
                                AboutLinkButton(
                                    label = "Showcase Site",
                                    tintColor = WheelPalette.TextPrimary,
                                    bgColor = WheelPalette.SurfaceTonal,
                                    modifier = Modifier.weight(1f),
                                    onClick = { openUrl("https://theonlyasdk.github.io/PhoneWheel/") },
                                )
                                AboutLinkButton(
                                    label = "Releases",
                                    tintColor = Color(0xFF34D399),
                                    bgColor = Color(0x2410B981),
                                    modifier = Modifier.weight(1f),
                                    onClick = { openUrl("https://github.com/theonlyasdk/PhoneWheel/releases/latest") },
                                )
                            }
                        }
                        ConjoinedItem(position = ConjoinedPosition.LAST) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "Open Source — MIT License",
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.sp,
                                )
                                Text(
                                    text = "Copyright © 2026 theonlyasdk. Free to use, inspect, modify, and redistribute.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = WheelPalette.TextSecondary,
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        color = WheelPalette.TextSecondary,
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        modifier = Modifier.padding(start = 4.dp),
    )
}

@Composable
private fun ConjoinedGroup(content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        content = content,
    )
}

@Composable
private fun ConjoinedItem(
    position: ConjoinedPosition,
    onClick: (() -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    val shape = conjoinedShape(position)
    val mod = Modifier
        .fillMaxWidth()
        .clip(shape)
        .let { if (onClick != null) it.clickable(onClick = onClick) else it }

    Surface(
        modifier = mod,
        shape = shape,
        color = WheelPalette.Surface,
    ) {
        Box(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            content()
        }
    }
}

@Composable
private fun WheelStyleHorizontalSelector(
    selectedStyle: WheelStyle,
    previewAngleDeg: Float,
    haptics: HapticController,
    onSelectStyle: (WheelStyle) -> Unit,
) {
    // Explicit visual sort: Simple -> Vector -> Realistic
    val orderedStyles = listOf(WheelStyle.MINIMAL, WheelStyle.SPORT, WheelStyle.REALISTIC)

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        orderedStyles.forEach { style ->
            val selected = selectedStyle == style
            val shape = RoundedCornerShape(16.dp)
            val caption = when (style) {
                WheelStyle.MINIMAL -> "Clean ring & top marker"
                WheelStyle.SPORT -> "Switch pods & V-spoke"
                WheelStyle.REALISTIC -> "Realistic studio rim"
            }

            Surface(
                onClick = {
                    haptics.triggerButtonPress()
                    onSelectStyle(style)
                },
                shape = shape,
                color = if (selected) WheelPalette.AccentTint else WheelPalette.Surface,
                border = if (selected) BorderStroke(1.5.dp, WheelPalette.Accent) else null,
                modifier = Modifier
                    .weight(1f)
                    .clip(shape),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    // Showcase preview stage: rotates live as the user tilts their phone
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = WheelPalette.SurfaceTonal,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            WheelGraphic(
                                rotationDegProvider = { previewAngleDeg },
                                displayAngleDeg = previewAngleDeg,
                                showDegreeReadout = false,
                                wheelStyle = style,
                                size = 78.dp,
                            )
                        }
                    }

                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = style.label,
                            color = if (selected) WheelPalette.Accent else WheelPalette.TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                        )
                        Text(
                            text = caption,
                            color = WheelPalette.TextSecondary,
                            fontSize = 11.sp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ConjoinedRadioItem(
    position: ConjoinedPosition,
    title: String,
    subtitle: String,
    selected: Boolean,
    haptics: HapticController,
    triggerTapHaptic: Boolean = true,
    onClick: () -> Unit,
) {
    ConjoinedItem(
        position = position,
        onClick = {
            if (triggerTapHaptic) haptics.triggerUiTap()
            onClick()
        },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.Medium, fontSize = 14.sp)
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = WheelPalette.TextSecondary,
                )
            }
            RadioButton(
                selected = selected,
                onClick = {
                    if (triggerTapHaptic) haptics.triggerUiTap()
                    onClick()
                },
            )
        }
    }
}

@Composable
private fun ConjoinedSliderItem(
    position: ConjoinedPosition,
    title: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    subtitle: String? = null,
    resetLabel: String? = null,
    onResetClick: (() -> Unit)? = null,
    onValueChange: (Float) -> Unit,
) {
    ConjoinedItem(position = position) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(end = 8.dp),
                ) {
                    Text(title, fontWeight = FontWeight.Medium, fontSize = 14.sp)
                    if (subtitle != null) {
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = WheelPalette.TextSecondary,
                        )
                    }
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (resetLabel != null && onResetClick != null) {
                        Surface(
                            onClick = onResetClick,
                            shape = RoundedCornerShape(8.dp),
                            color = WheelPalette.AccentTint,
                        ) {
                            Text(
                                text = resetLabel,
                                color = WheelPalette.Accent,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 12.sp,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                    Text(
                        text = valueText,
                        color = WheelPalette.Accent,
                        fontWeight = FontWeight.Medium,
                        fontSize = 13.sp,
                    )
                }
            }
            Slider(
                value = value,
                onValueChange = onValueChange,
                valueRange = valueRange,
            )
        }
    }
}

@Composable
private fun ConjoinedSwitchItem(
    position: ConjoinedPosition,
    title: String,
    subtitle: String,
    checked: Boolean,
    haptics: HapticController,
    triggerTapHaptic: Boolean = true,
    onCheckedChange: (Boolean) -> Unit,
) {
    ConjoinedItem(
        position = position,
        onClick = {
            if (triggerTapHaptic) haptics.triggerUiTap()
            onCheckedChange(!checked)
        },
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 12.dp),
            ) {
                Text(title, fontWeight = FontWeight.Medium, fontSize = 14.sp)
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = WheelPalette.TextSecondary,
                )
            }
            Switch(
                checked = checked,
                onCheckedChange = {
                    if (triggerTapHaptic) haptics.triggerUiTap()
                    onCheckedChange(it)
                },
            )
        }
    }
}

@Composable
private fun AboutSpecRow(
    position: ConjoinedPosition,
    label: String,
    value: String,
) {
    ConjoinedItem(position = position) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                fontWeight = FontWeight.Medium,
                fontSize = 14.sp,
                color = WheelPalette.TextPrimary,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.bodySmall,
                color = WheelPalette.TextSecondary,
            )
        }
    }
}

@Composable
private fun AboutLinkButton(
    label: String,
    tintColor: Color,
    bgColor: Color,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = bgColor,
        modifier = modifier,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 11.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = label,
                color = tintColor,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
            )
            CarControlIcon(type = CarIconType.EXTERNAL, tint = tintColor, size = 14.dp)
        }
    }
}

@Composable
private fun PresetsTabContent(
    presetStore: PresetStoreState,
    presetSyncState: PresetSyncState,
    haptics: HapticController,
    onSelectPreset: (String) -> Unit,
    onCreatePreset: (String, Boolean) -> Unit,
    onDuplicatePreset: (String, String) -> Unit,
    onRenamePreset: (String, String) -> Unit,
    onResetBuiltInPreset: (String) -> Unit,
    onDeletePreset: (String) -> Unit,
) {
    var showCreateDialog by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<DrivingPreset?>(null) }
    var duplicateTarget by remember { mutableStateOf<DrivingPreset?>(null) }
    var deleteTarget by remember { mutableStateOf<DrivingPreset?>(null) }

    val active = presetStore.activePreset
    val visible = presetStore.visiblePresets

    SectionLabel("Active preset")
    ConjoinedGroup {
        ConjoinedItem(position = ConjoinedPosition.FIRST) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Row(
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    haptics.triggerUiTap()
                                    renameTarget = active
                                }
                                .padding(horizontal = 2.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            Text(
                                text = active.name,
                                fontWeight = FontWeight.SemiBold,
                                fontSize = 16.sp,
                                color = WheelPalette.TextPrimary,
                            )
                            CarControlIcon(
                                type = CarIconType.PENCIL,
                                tint = WheelPalette.TextSecondary,
                                size = 14.dp,
                            )
                        }
                        if (DrivingPresets.isModifiedBuiltIn(active)) {
                            PresetBadge(
                                text = "Modified",
                                fg = Color(0xFFF59E0B),
                                bg = Color(0x26F59E0B),
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(2.dp))
                    Text(
                        text = "${active.summarySubtitle()} · Tap name to rename",
                        style = MaterialTheme.typography.bodySmall,
                        color = WheelPalette.TextSecondary,
                    )
                }
                if (presetSyncState != PresetSyncState.OFFLINE) {
                    val (syncBg, syncFg) = when (presetSyncState) {
                        PresetSyncState.SYNCED -> Color(0x2810B981) to Color(0xFF10B981)
                        PresetSyncState.SYNCING -> WheelPalette.AccentTint to WheelPalette.Accent
                        PresetSyncState.OFFLINE -> WheelPalette.SurfaceTonal to WheelPalette.TextSecondary
                    }
                    PresetBadge(text = presetSyncState.label, fg = syncFg, bg = syncBg)
                }
            }
        }
        ConjoinedItem(position = ConjoinedPosition.LAST) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Surface(
                    onClick = {
                        haptics.triggerButtonPress()
                        showCreateDialog = true
                    },
                    shape = RoundedCornerShape(10.dp),
                    color = WheelPalette.Accent,
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CarControlIcon(type = CarIconType.PLUS, tint = Color.White, size = 16.dp)
                        Text(
                            text = "New Preset",
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                        )
                    }
                }
                Surface(
                    onClick = {
                        haptics.triggerUiTap()
                        duplicateTarget = active
                    },
                    shape = RoundedCornerShape(10.dp),
                    color = WheelPalette.SurfaceTonal,
                    modifier = Modifier
                        .weight(1f)
                        .height(42.dp),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        CarControlIcon(
                            type = CarIconType.COPY,
                            tint = WheelPalette.TextPrimary,
                            size = 16.dp,
                        )
                        Text(
                            text = "Duplicate \"${active.name}\"",
                            color = WheelPalette.TextPrimary,
                            fontWeight = FontWeight.Medium,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }

    SectionLabel("All presets (${visible.size})")
    ConjoinedGroup {
        visible.forEachIndexed { idx, preset ->
            val pos = when {
                visible.size == 1 -> ConjoinedPosition.SINGLE
                idx == 0 -> ConjoinedPosition.FIRST
                idx == visible.lastIndex -> ConjoinedPosition.LAST
                else -> ConjoinedPosition.MIDDLE
            }
            val isSelected = preset.id == active.id
            val isModified = DrivingPresets.isModifiedBuiltIn(preset)

            ConjoinedItem(
                position = pos,
                onClick = {
                    if (!isSelected) {
                        onSelectPreset(preset.id)
                    } else {
                        haptics.triggerUiTap()
                    }
                },
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(
                        modifier = Modifier.weight(1f),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        RadioButton(
                            selected = isSelected,
                            onClick = {
                                if (!isSelected) onSelectPreset(preset.id)
                            },
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = preset.name,
                                    fontWeight = FontWeight.Medium,
                                    fontSize = 14.sp,
                                    color = if (isSelected) WheelPalette.Accent else WheelPalette.TextPrimary,
                                )
                                PresetBadge(
                                    text = if (preset.isBuiltIn) "Built-in" else "Custom",
                                    fg = if (preset.isBuiltIn) WheelPalette.TextSecondary else WheelPalette.Accent,
                                    bg = if (preset.isBuiltIn) WheelPalette.SurfaceTonal else WheelPalette.AccentTint,
                                )
                                if (isModified) {
                                    PresetBadge(
                                        text = "Modified",
                                        fg = Color(0xFFF59E0B),
                                        bg = Color(0x26F59E0B),
                                    )
                                }
                            }
                            Text(
                                text = preset.summarySubtitle(),
                                style = MaterialTheme.typography.bodySmall,
                                color = WheelPalette.TextSecondary,
                            )
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (isModified) {
                            Surface(
                                onClick = { onResetBuiltInPreset(preset.id) },
                                shape = RoundedCornerShape(10.dp),
                                color = WheelPalette.SurfaceTonal,
                                border = BorderStroke(
                                    1.dp,
                                    WheelPalette.TextSecondary.copy(alpha = 0.25f),
                                ),
                                modifier = Modifier.size(34.dp),
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    CarControlIcon(
                                        type = CarIconType.ROTATE_CCW,
                                        tint = WheelPalette.TextPrimary,
                                        size = 16.dp,
                                    )
                                }
                            }
                        }
                        if (!preset.isBuiltIn) {
                            PresetActionChip(
                                label = "Rename",
                                fg = WheelPalette.TextPrimary,
                                bg = WheelPalette.SurfaceTonal,
                                onClick = {
                                    haptics.triggerUiTap()
                                    renameTarget = preset
                                },
                            )
                            PresetActionChip(
                                label = "Delete",
                                fg = Color(0xFFEF4444),
                                bg = Color(0x24EF4444),
                                onClick = {
                                    haptics.triggerUiTap()
                                    deleteTarget = preset
                                },
                            )
                        }
                    }
                }
            }
        }
    }

    if (showCreateDialog) {
        var name by remember { mutableStateOf("") }
        var copyCurrent by remember { mutableStateOf(true) }
        AlertDialog(
            onDismissRequest = { showCreateDialog = false },
            containerColor = WheelPalette.Surface,
            titleContentColor = WheelPalette.TextPrimary,
            textContentColor = WheelPalette.TextPrimary,
            title = { Text("New Preset", fontWeight = FontWeight.SemiBold) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Preset name") },
                        placeholder = { Text("e.g. F1 / GT3") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Copy current setup", fontSize = 14.sp, fontWeight = FontWeight.Medium)
                            Text(
                                "Otherwise starts from Arcade defaults",
                                fontSize = 12.sp,
                                color = WheelPalette.TextSecondary,
                            )
                        }
                        Switch(checked = copyCurrent, onCheckedChange = { copyCurrent = it })
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        onCreatePreset(name.ifBlank { "Custom Preset" }, copyCurrent)
                        showCreateDialog = false
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = WheelPalette.Accent, contentColor = Color.White),
                ) {
                    Text("Create")
                }
            },
            dismissButton = {
                TextButton(onClick = { showCreateDialog = false }) {
                    Text("Cancel", color = WheelPalette.TextSecondary)
                }
            },
        )
    }

    duplicateTarget?.let { target ->
        var name by remember(target.id) { mutableStateOf("${target.name} Copy") }
        AlertDialog(
            onDismissRequest = { duplicateTarget = null },
            containerColor = WheelPalette.Surface,
            titleContentColor = WheelPalette.TextPrimary,
            textContentColor = WheelPalette.TextPrimary,
            title = { Text("Duplicate Preset", fontWeight = FontWeight.SemiBold) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("New preset name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDuplicatePreset(target.id, name)
                        duplicateTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = WheelPalette.Accent, contentColor = Color.White),
                ) {
                    Text("Duplicate")
                }
            },
            dismissButton = {
                TextButton(onClick = { duplicateTarget = null }) {
                    Text("Cancel", color = WheelPalette.TextSecondary)
                }
            },
        )
    }

    renameTarget?.let { target ->
        var name by remember(target.id) { mutableStateOf(target.name) }
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = WheelPalette.Surface,
            titleContentColor = WheelPalette.TextPrimary,
            textContentColor = WheelPalette.TextPrimary,
            title = { Text("Rename Preset", fontWeight = FontWeight.SemiBold) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Preset name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        if (name.isNotBlank()) onRenamePreset(target.id, name)
                        renameTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = WheelPalette.Accent, contentColor = Color.White),
                ) {
                    Text("Save")
                }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) {
                    Text("Cancel", color = WheelPalette.TextSecondary)
                }
            },
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            containerColor = WheelPalette.Surface,
            titleContentColor = WheelPalette.TextPrimary,
            textContentColor = WheelPalette.TextPrimary,
            title = { Text("Delete Preset", fontWeight = FontWeight.SemiBold) },
            text = { Text("Delete \"${target.name}\"? This will also remove it from your synced PC receiver.") },
            confirmButton = {
                Button(
                    onClick = {
                        onDeletePreset(target.id)
                        deleteTarget = null
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Color(0xFFEF4444), contentColor = Color.White),
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text("Cancel", color = WheelPalette.TextSecondary)
                }
            },
        )
    }
}

@Composable
private fun PresetBadge(text: String, fg: Color, bg: Color) {
    Surface(shape = RoundedCornerShape(6.dp), color = bg) {
        Text(
            text = text,
            color = fg,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
        )
    }
}

@Composable
private fun PresetActionChip(
    label: String,
    fg: Color,
    bg: Color,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = bg,
        border = BorderStroke(1.dp, fg.copy(alpha = 0.28f)),
    ) {
        Text(
            text = label,
            color = fg,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
        )
    }
}
