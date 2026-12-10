package com.phonewheel.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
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
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phonewheel.app.haptics.HapticController
import com.phonewheel.app.input.AppSettings
import com.phonewheel.app.input.ControlSlotId
import com.phonewheel.app.input.CustomLayoutConfig
import com.phonewheel.app.input.DriveAction
import com.phonewheel.app.input.DrivingPresets
import com.phonewheel.app.input.GearboxMode
import com.phonewheel.app.input.PresetStoreState
import com.phonewheel.app.input.SteerMath
import com.phonewheel.app.input.SteerSettings
import com.phonewheel.app.input.WheelVisualState
import com.phonewheel.app.protocol.WheelPacket
import com.phonewheel.app.state.WheelStateHolder
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private object ControlColors {
    val Brake = Color(0xFFEF4444)
    val Gas = Color(0xFF10B981)
    val Settings = Color(0xFF64748B)
    val Handbrake = Color(0xFFF59E0B)
}

@Composable
fun DriveScreen(
    stateHolder: WheelStateHolder,
    haptics: HapticController,
    steerSettings: SteerSettings,
    appSettings: AppSettings,
    layoutConfig: CustomLayoutConfig,
    presetStore: PresetStoreState,
    isEditingLayout: Boolean,
    hasLocalNetworkPermission: Boolean,
    onRequestLocalNetwork: () -> Unit,
    onMoveControl: (ControlSlotId, Float, Float) -> Unit,
    onFinishEditingLayout: () -> Unit,
    onResetLayoutOffsets: () -> Unit,
    onSelectPreset: (String) -> Unit,
    onSwitchToGamepad: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    // Frame-throttled UI snapshot (never on the 200 Hz sensor / 100 Hz UDP path)
    var uiSteerNorm by remember { mutableFloatStateOf(0f) }
    var uiGasFrac by remember { mutableFloatStateOf(0f) }
    var uiBrakeFrac by remember { mutableFloatStateOf(0f) }
    var isGasActive by remember { mutableStateOf(false) }
    var isBrakeActive by remember { mutableStateOf(false) }
    var uiHz by remember { mutableIntStateOf(0) }
    var uiRttMs by remember { mutableIntStateOf(-1) }
    var uiAckFresh by remember { mutableStateOf(false) }
    var uiErr by remember { mutableStateOf<String?>(null) }
    var handbrakeLatched by remember { mutableStateOf(false) }
    var autoClutchActive by remember { mutableStateOf(false) }
    var manualClutchHeld by remember { mutableStateOf(false) }
    var autoClutchReleaseJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var uiManualGear by remember { mutableIntStateOf(stateHolder.manualGear.get()) }
    var showPresetSwitcher by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current

    LaunchedEffect(stateHolder) {
        var lastTextUpdateNs = 0L
        var prevFrameNs = 0L
        var wheelVisual = WheelVisualState(lastResetEpoch = stateHolder.steerResetEpoch.get())

        while (true) {
            withFrameNanos { frameNs ->
                val dtSec = if (prevFrameNs == 0L) {
                    0.016f
                } else {
                    ((frameNs - prevFrameNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                }
                prevFrameNs = frameNs

                wheelVisual = SteerMath.stepWheelVisual(
                    state = wheelVisual,
                    targetNorm = stateHolder.steerNormalized,
                    resetEpoch = stateHolder.steerResetEpoch.get(),
                    dtSeconds = dtSec,
                )
                uiSteerNorm = wheelVisual.displayNorm

                uiGasFrac = SteerMath.lerpWhenInactive(
                    current = uiGasFrac,
                    target = stateHolder.gasUint8.get() / 255f,
                    isActiveInput = isGasActive,
                    dtSeconds = dtSec,
                    speed = 11.5f,
                )
                uiBrakeFrac = SteerMath.lerpWhenInactive(
                    current = uiBrakeFrac,
                    target = stateHolder.brakeUint8.get() / 255f,
                    isActiveInput = isBrakeActive,
                    dtSeconds = dtSec,
                    speed = 11.5f,
                )

                if (frameNs - lastTextUpdateNs >= 200_000_000L) {
                    lastTextUpdateNs = frameNs
                    uiHz = stateHolder.packetsPerSecond.get()
                    uiRttMs = stateHolder.lastRttMs.get()
                    val lastAck = stateHolder.lastPacketAckTimeMs.get()
                    uiAckFresh = lastAck > 0L && (System.currentTimeMillis() - lastAck) < 2500L
                    uiErr = stateHolder.lastError
                    uiManualGear = stateHolder.manualGear.get()
                }
            }
        }
    }

    val maxHalfDeg = (steerSettings.lockToLockDeg / 2f).coerceIn(20f, 450f)
    val displayTurnDeg = uiSteerNorm * maxHalfDeg
    val pedalWidth = appSettings.pedalWidth.widthDp.dp

    @Composable
    fun slotOffsetModifier(slot: ControlSlotId, base: Modifier = Modifier): Modifier {
        val off = layoutConfig.offsetFor(slot)
        val moved = base.offset {
            IntOffset(off.xDp.dp.roundToPx(), off.yDp.dp.roundToPx())
        }
        return if (!isEditingLayout) {
            moved
        } else {
            moved
                .border(1.dp, WheelPalette.Accent.copy(alpha = 0.7f), RoundedCornerShape(12.dp))
                .pointerInput(slot) {
                    detectDragGestures { change, dragAmount ->
                        change.consume()
                        with(density) {
                            onMoveControl(slot, dragAmount.x.toDp().value, dragAmount.y.toDp().value)
                        }
                    }
                }
        }
    }

    val triggerShift: (Int, Boolean) -> Unit = { dir, pressed ->
        if (pressed) {
            stateHolder.shiftState.set(dir)
            if (appSettings.autoClutchOnShift) {
                autoClutchReleaseJob?.cancel()
                autoClutchActive = true
                stateHolder.setButtonPressed(WheelPacket.BTN_CLUTCH, true)
            }
        } else {
            stateHolder.shiftState.set(0)
            if (autoClutchActive) {
                autoClutchReleaseJob?.cancel()
                autoClutchReleaseJob = scope.launch {
                    delay(140)
                    autoClutchActive = false
                    if (!manualClutchHeld) {
                        stateHolder.setButtonPressed(WheelPacket.BTN_CLUTCH, false)
                    }
                }
            }
        }
    }

    val onManualGearSelected: (Int) -> Unit = { newGear ->
        uiManualGear = newGear
        stateHolder.setManualGear(newGear)
        if (appSettings.autoClutchOnShift) {
            autoClutchReleaseJob?.cancel()
            autoClutchActive = true
            stateHolder.setButtonPressed(WheelPacket.BTN_CLUTCH, true)
            autoClutchReleaseJob = scope.launch {
                delay(180)
                autoClutchActive = false
                if (!manualClutchHeld) {
                    stateHolder.setButtonPressed(WheelPacket.BTN_CLUTCH, false)
                }
            }
        }
    }

    @Composable
    fun renderSlotButton(slot: ControlSlotId, minWidth: Dp = 92.dp) {
        val action = layoutConfig.actionFor(slot)
        if (action == DriveAction.DISABLED && !isEditingLayout) {
            Box(modifier = Modifier.sizeIn(minWidth = minWidth, minHeight = 48.dp))
            return
        }
        val wrapMod = slotOffsetModifier(slot)
        Box(modifier = wrapMod) {
            if (isEditingLayout) {
                StaticPreviewButton(label = action.label, icon = action.icon, tintColor = action.tintColor, minWidth = minWidth)
            } else if (action.isLatch) {
                TapControlButton(
                    label = if (handbrakeLatched) "Locked" else action.label,
                    icon = action.icon,
                    tintColor = action.tintColor,
                    haptics = haptics,
                    active = handbrakeLatched,
                    minWidth = minWidth,
                    onClick = {
                        handbrakeLatched = stateHolder.toggleButtonBit(action.bitMask)
                    },
                )
            } else {
                val isExitConfirm = action == DriveAction.EXIT_CAR && appSettings.exitHoldConfirm
                MomentaryControlButton(
                    label = if (isExitConfirm) "Hold Exit" else action.label,
                    icon = action.icon,
                    tintColor = action.tintColor,
                    haptics = haptics,
                    externalPressed = action == DriveAction.CLUTCH && autoClutchActive,
                    holdDelayMs = if (isExitConfirm) 350L else 0L,
                    minWidth = minWidth,
                    onPressedChanged = { pressed ->
                        if (action.shiftDir != 0) {
                            triggerShift(action.shiftDir, pressed)
                        } else if (action.bitMask == WheelPacket.BTN_CLUTCH) {
                            manualClutchHeld = pressed
                            if (pressed || !autoClutchActive) {
                                stateHolder.setButtonPressed(action.bitMask, pressed)
                            }
                        } else if (action.bitMask != 0) {
                            stateHolder.setButtonPressed(action.bitMask, pressed)
                        }
                    },
                )
            }
        }
    }

    val brakePedal: @Composable () -> Unit = {
        Box(
            modifier = slotOffsetModifier(
                ControlSlotId.BRAKE_PEDAL,
                Modifier
                    .width(pedalWidth)
                    .fillMaxHeight()
                    .systemGestureExclusion(),
            ),
        ) {
            AnalogPedal(
                label = "Brake",
                fillFraction = uiBrakeFrac,
                tintColor = ControlColors.Brake,
                haptics = haptics,
                enabled = !isEditingLayout,
                onActiveChanged = { isBrakeActive = it },
                onValueChanged = { rawFrac ->
                    val shaped = SteerMath.shapePedalFraction(rawFrac, appSettings.pedalCurveExponent, 100)
                    stateHolder.brakeUint8.set((shaped * 255f).roundToInt().coerceIn(0, 255))
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }

    val gasPedal: @Composable () -> Unit = {
        Box(
            modifier = slotOffsetModifier(
                ControlSlotId.GAS_PEDAL,
                Modifier
                    .width(pedalWidth)
                    .fillMaxHeight()
                    .systemGestureExclusion(),
            ),
        ) {
            AnalogPedal(
                label = "Gas",
                fillFraction = uiGasFrac,
                tintColor = ControlColors.Gas,
                haptics = haptics,
                enabled = !isEditingLayout,
                onActiveChanged = { isGasActive = it },
                onValueChanged = { rawFrac ->
                    val shaped = SteerMath.shapePedalFraction(
                        rawFrac,
                        appSettings.pedalCurveExponent,
                        appSettings.maxGasPercent,
                    )
                    stateHolder.gasUint8.set((shaped * 255f).roundToInt().coerceIn(0, 255))
                },
                modifier = Modifier.fillMaxSize(),
            )
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(WheelPalette.Background)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (appSettings.swapPedals) gasPedal() else brakePedal()

            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Top,
                ) {
                    if (isEditingLayout) {
                        Text(
                            text = "Drag any control to move",
                            style = TextStyle(
                                fontFamily = InterFontFamily,
                                fontWeight = FontWeight.Medium,
                                fontSize = 13.sp,
                                color = WheelPalette.Accent,
                            ),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TapControlButton(
                                label = "Reset",
                                icon = CarIconType.CALIBRATE,
                                tintColor = ControlColors.Settings,
                                haptics = haptics,
                                minWidth = 76.dp,
                                onClick = onResetLayoutOffsets,
                            )
                            TapControlButton(
                                label = "Done",
                                icon = CarIconType.SETTINGS,
                                tintColor = WheelPalette.Accent,
                                haptics = haptics,
                                active = true,
                                minWidth = 76.dp,
                                onClick = onFinishEditingLayout,
                            )
                        }
                    } else {
                        Column(
                            modifier = Modifier.weight(1f, fill = false),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            horizontalAlignment = Alignment.Start,
                        ) {
                            if (!hasLocalNetworkPermission) {
                                TapControlButton(
                                    label = "Allow LAN",
                                    icon = CarIconType.WIFI,
                                    tintColor = ControlColors.Handbrake,
                                    haptics = haptics,
                                    active = true,
                                    onClick = onRequestLocalNetwork,
                                )
                            } else if (appSettings.showTelemetryBar) {
                                val rttText = if (uiRttMs >= 0) "${uiRttMs} ms" else "-- ms"
                                val statusText = when {
                                    uiErr != null -> "Error: $uiErr"
                                    uiAckFresh -> "Connected · $uiHz Hz · $rttText"
                                    else -> "Waiting PC · $uiHz Hz tx · -- ms"
                                }
                                Text(
                                    text = statusText,
                                    style = TextStyle(
                                        fontFamily = InterFontFamily,
                                        fontWeight = FontWeight.Medium,
                                        fontSize = 13.sp,
                                        fontFeatureSettings = "tnum",
                                        color = if (uiAckFresh) WheelPalette.TextPrimary else WheelPalette.TextSecondary,
                                    ),
                                )
                            }

                            val activePreset = presetStore.activePreset
                            val pillLabel = if (DrivingPresets.isModifiedBuiltIn(activePreset)) {
                                "${activePreset.name} •"
                            } else {
                                activePreset.name
                            }
                            Surface(
                                onClick = {
                                    haptics.triggerButtonPress()
                                    showPresetSwitcher = true
                                },
                                shape = RoundedCornerShape(9.dp),
                                color = WheelPalette.AccentTint,
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    CarControlIcon(
                                        type = CarIconType.PRESETS,
                                        tint = WheelPalette.Accent,
                                        size = 13.dp,
                                    )
                                    Text(
                                        text = pillLabel,
                                        color = WheelPalette.Accent,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                    )
                                }
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            TapControlButton(
                                label = "Gamepad",
                                icon = CarIconType.GAMEPAD,
                                tintColor = WheelPalette.Accent,
                                haptics = haptics,
                                active = true,
                                minWidth = 76.dp,
                                onClick = onSwitchToGamepad,
                            )
                            renderSlotButton(ControlSlotId.TOP_MENU, minWidth = 68.dp)
                            TapControlButton(
                                label = "Settings",
                                icon = CarIconType.SETTINGS,
                                tintColor = ControlColors.Settings,
                                haptics = haptics,
                                minWidth = 76.dp,
                                onClick = onOpenSettings,
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        renderSlotButton(ControlSlotId.LEFT_1)
                        renderSlotButton(ControlSlotId.LEFT_2)
                        renderSlotButton(ControlSlotId.LEFT_3)
                    }

                    Box(modifier = slotOffsetModifier(ControlSlotId.WHEEL)) {
                        WheelGraphic(
                            rotationDegProvider = { uiSteerNorm * maxHalfDeg },
                            displayAngleDeg = displayTurnDeg,
                            showDegreeReadout = appSettings.showDegreeReadout,
                            wheelStyle = appSettings.wheelStyle,
                            size = 152.dp,
                        )
                    }

                    if (appSettings.gearboxMode == GearboxMode.MANUAL) {
                        Box(modifier = slotOffsetModifier(ControlSlotId.SHIFTER)) {
                            ManualHShifter(
                                gearCount = appSettings.manualGearCount,
                                currentGear = uiManualGear,
                                haptics = haptics,
                                enabled = !isEditingLayout,
                                onGearSelected = onManualGearSelected,
                            )
                        }
                    } else {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            renderSlotButton(ControlSlotId.RIGHT_1)
                            renderSlotButton(ControlSlotId.RIGHT_2)
                            renderSlotButton(ControlSlotId.RIGHT_3)
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    val botMinW = if (appSettings.gearboxMode == GearboxMode.MANUAL) 78.dp else 92.dp
                    renderSlotButton(ControlSlotId.BOTTOM_1, minWidth = botMinW)
                    renderSlotButton(ControlSlotId.BOTTOM_2, minWidth = botMinW)
                    renderSlotButton(ControlSlotId.BOTTOM_3, minWidth = botMinW)
                    renderSlotButton(ControlSlotId.BOTTOM_4, minWidth = botMinW)
                    if (appSettings.gearboxMode == GearboxMode.MANUAL) {
                        renderSlotButton(ControlSlotId.RIGHT_3, minWidth = botMinW)
                    }
                }
            }

            if (appSettings.swapPedals) brakePedal() else gasPedal()
        }

        if (showPresetSwitcher) {
            val active = presetStore.activePreset
            AlertDialog(
                onDismissRequest = { showPresetSwitcher = false },
                containerColor = WheelPalette.Surface,
                titleContentColor = WheelPalette.TextPrimary,
                textContentColor = WheelPalette.TextPrimary,
                title = { Text("Switch Preset", fontWeight = FontWeight.SemiBold) },
                text = {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        presetStore.visiblePresets.forEach { preset ->
                            val selected = preset.id == active.id
                            Surface(
                                onClick = {
                                    onSelectPreset(preset.id)
                                    showPresetSwitcher = false
                                },
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) WheelPalette.AccentTint else WheelPalette.SurfaceTonal,
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    RadioButton(
                                        selected = selected,
                                        onClick = {
                                            onSelectPreset(preset.id)
                                            showPresetSwitcher = false
                                        },
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = preset.name,
                                            fontWeight = FontWeight.Medium,
                                            fontSize = 14.sp,
                                            color = if (selected) WheelPalette.Accent else WheelPalette.TextPrimary,
                                        )
                                        Text(
                                            text = preset.summarySubtitle(),
                                            fontSize = 12.sp,
                                            color = WheelPalette.TextSecondary,
                                        )
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showPresetSwitcher = false
                            onOpenSettings()
                        },
                    ) {
                        Text("Manage in Settings", color = WheelPalette.Accent)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showPresetSwitcher = false }) {
                        Text("Close", color = WheelPalette.TextSecondary)
                    }
                },
            )
        }
    }
}

@Composable
private fun StaticPreviewButton(
    label: String,
    icon: CarIconType,
    tintColor: Color,
    minWidth: Dp,
) {
    val shape = RoundedCornerShape(10.dp)
    Surface(
        modifier = Modifier.sizeIn(minWidth = minWidth, minHeight = 48.dp),
        color = tintColor.copy(alpha = 0.14f),
        shape = shape,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CarControlIcon(type = icon, tint = tintColor, size = 15.dp)
            Text(text = label, color = WheelPalette.TextPrimary, fontSize = 13.sp, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun AnalogPedal(
    label: String,
    fillFraction: Float,
    tintColor: Color,
    haptics: HapticController,
    enabled: Boolean,
    onActiveChanged: (Boolean) -> Unit,
    onValueChanged: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    var heightPx by remember { mutableIntStateOf(1) }
    val shape = RoundedCornerShape(14.dp)

    val touchMod = if (!enabled) {
        Modifier
    } else {
        Modifier.pointerInput(Unit) {
            awaitEachGesture {
                val down = awaitFirstDown(requireUnconsumed = false)
                down.consume()
                onActiveChanged(true)
                haptics.triggerButtonPress()
                val initial = (1f - (down.position.y / heightPx.toFloat())).coerceIn(0f, 1f)
                onValueChanged(initial)

                var activeId = down.id
                while (true) {
                    val event = awaitPointerEvent()
                    val change = event.changes.firstOrNull { it.id == activeId }
                        ?: event.changes.firstOrNull { it.pressed }
                    if (change == null || !change.pressed || event.type == PointerEventType.Release) {
                        onActiveChanged(false)
                        haptics.triggerButtonRelease()
                        onValueChanged(0f)
                        break
                    }
                    activeId = change.id
                    change.consume()
                    val frac = (1f - (change.position.y / heightPx.toFloat())).coerceIn(0f, 1f)
                    onValueChanged(frac)
                }
            }
        }
    }

    Box(
        modifier = modifier
            .clip(shape)
            .background(tintColor.copy(alpha = 0.08f))
            .onSizeChanged { heightPx = it.height.coerceAtLeast(1) }
            .then(touchMod),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(fillFraction.coerceIn(0f, 1f))
                .background(tintColor.copy(alpha = 0.58f)),
        )
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(12.dp),
            verticalArrangement = Arrangement.SpaceBetween,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = "${(fillFraction * 100f).roundToInt()}%",
                style = TextStyle(
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.Medium,
                    fontSize = 13.sp,
                    fontFeatureSettings = "tnum",
                    color = WheelPalette.TextPrimary,
                ),
            )
            Text(
                text = label,
                style = TextStyle(
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                    color = WheelPalette.TextPrimary,
                ),
            )
        }
    }
}

@Composable
private fun MomentaryControlButton(
    label: String,
    icon: CarIconType,
    tintColor: Color,
    haptics: HapticController,
    onPressedChanged: (Boolean) -> Unit,
    externalPressed: Boolean = false,
    holdDelayMs: Long = 0L,
    minWidth: Dp = 92.dp,
) {
    var pressed by remember { mutableStateOf(false) }
    val isHighlighted = pressed || externalPressed
    val shape = RoundedCornerShape(10.dp)
    val scope = rememberCoroutineScope()

    val containerColor = if (isHighlighted) {
        tintColor.copy(alpha = 0.88f)
    } else {
        tintColor.copy(alpha = 0.14f)
    }
    val activeOnTint = if (tintColor.luminance() > 0.35f) Color(0xFF09090B) else Color.White
    val contentColor = if (isHighlighted) activeOnTint else WheelPalette.TextPrimary

    Surface(
        modifier = Modifier
            .sizeIn(minWidth = minWidth, minHeight = 48.dp)
            .clip(shape)
            .pointerInput(holdDelayMs) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    pressed = true
                    haptics.triggerButtonPress()

                    val delayJob = if (holdDelayMs > 0L) {
                        scope.launch {
                            delay(holdDelayMs)
                            if (pressed) {
                                haptics.triggerSoftLockBump()
                                onPressedChanged(true)
                            }
                        }
                    } else {
                        onPressedChanged(true)
                        null
                    }

                    while (true) {
                        val event = awaitPointerEvent()
                        val stillDown = event.changes.any { it.id == down.id && it.pressed }
                        if (!stillDown) {
                            pressed = false
                            delayJob?.cancel()
                            haptics.triggerButtonRelease()
                            onPressedChanged(false)
                            break
                        }
                        event.changes.forEach { if (it.id == down.id) it.consume() }
                    }
                }
            },
        color = containerColor,
        shape = shape,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CarControlIcon(
                type = icon,
                tint = if (isHighlighted) activeOnTint else tintColor,
                size = 15.dp,
            )
            Text(
                text = label,
                color = contentColor,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}

@Composable
private fun TapControlButton(
    label: String,
    icon: CarIconType,
    tintColor: Color,
    haptics: HapticController,
    onClick: () -> Unit,
    active: Boolean = false,
    minWidth: Dp = 92.dp,
) {
    val shape = RoundedCornerShape(10.dp)
    val containerColor = if (active) {
        tintColor.copy(alpha = 0.88f)
    } else {
        tintColor.copy(alpha = 0.14f)
    }
    val activeOnTint = if (tintColor.luminance() > 0.35f) Color(0xFF09090B) else Color.White
    val contentColor = if (active) activeOnTint else WheelPalette.TextPrimary

    Surface(
        onClick = {
            haptics.triggerButtonPress()
            onClick()
        },
        modifier = Modifier.sizeIn(minWidth = minWidth, minHeight = 48.dp),
        color = containerColor,
        shape = shape,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(7.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            CarControlIcon(
                type = icon,
                tint = if (active) activeOnTint else tintColor,
                size = 15.dp,
            )
            Text(
                text = label,
                color = contentColor,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                softWrap = false,
            )
        }
    }
}
