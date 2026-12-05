package com.phonewheel.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phonewheel.app.haptics.HapticController
import com.phonewheel.app.input.AppSettings
import com.phonewheel.app.input.SteerMath
import com.phonewheel.app.input.SteerSettings
import com.phonewheel.app.protocol.WheelPacket
import com.phonewheel.app.state.WheelStateHolder
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

private object ControlColors {
    val Brake = Color(0xFFEF4444)
    val Gas = Color(0xFF10B981)
    val Clutch = Color(0xFFA855F7)
    val Horn = Color(0xFFEAB308)
    val Lights = Color(0xFF06B6D4)
    val Shift = Color(0xFF3B82F6)
    val Camera = Color(0xFF6366F1)
    val Handbrake = Color(0xFFF59E0B)
    val Lock = Color(0xFFFB923C)
    val Engine = Color(0xFF10B981)
    val Exit = Color(0xFFEF4444)
    val Menu = Color(0xFF14B8A6)
    val Settings = Color(0xFF64748B)
}

@Composable
fun DriveScreen(
    stateHolder: WheelStateHolder,
    haptics: HapticController,
    steerSettings: SteerSettings,
    appSettings: AppSettings,
    hasLocalNetworkPermission: Boolean,
    onRequestLocalNetwork: () -> Unit,
    onSwitchToGamepad: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    // Frame-throttled UI snapshot (never on the 200 Hz sensor / 100 Hz UDP path)
    var uiSteerNorm by remember { mutableFloatStateOf(0f) }
    var uiGasFrac by remember { mutableFloatStateOf(0f) }
    var uiBrakeFrac by remember { mutableFloatStateOf(0f) }
    var uiHz by remember { mutableIntStateOf(0) }
    var uiRttMs by remember { mutableIntStateOf(-1) }
    var uiAckFresh by remember { mutableStateOf(false) }
    var uiErr by remember { mutableStateOf<String?>(null) }
    var handbrakeLatched by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    LaunchedEffect(stateHolder) {
        var lastTextUpdateNs = 0L
        while (true) {
            withFrameNanos { frameNs ->
                // Smooth visual chase at full display refresh rate
                val targetNorm = stateHolder.steerNormalized
                uiSteerNorm += (targetNorm - uiSteerNorm) * 0.45f
                uiGasFrac = stateHolder.gasUint8.get() / 255f
                uiBrakeFrac = stateHolder.brakeUint8.get() / 255f
                if (frameNs - lastTextUpdateNs >= 200_000_000L) {
                    lastTextUpdateNs = frameNs
                    uiHz = stateHolder.packetsPerSecond.get()
                    uiRttMs = stateHolder.lastRttMs.get()
                    val lastAck = stateHolder.lastPacketAckTimeMs.get()
                    uiAckFresh = lastAck > 0L && (System.currentTimeMillis() - lastAck) < 2500L
                    uiErr = stateHolder.lastError
                }
            }
        }
    }

    val maxHalfDeg = (steerSettings.lockToLockDeg / 2f).coerceIn(20f, 450f)
    val displayTurnDeg = uiSteerNorm * maxHalfDeg
    val pedalWidth = appSettings.pedalWidth.widthDp.dp

    val brakePedal: @Composable () -> Unit = {
        AnalogPedal(
            label = "Brake",
            fillFraction = uiBrakeFrac,
            tintColor = ControlColors.Brake,
            haptics = haptics,
            onValueChanged = { rawFrac ->
                val shaped = SteerMath.shapePedalFraction(rawFrac, appSettings.pedalCurveExponent, 100)
                stateHolder.brakeUint8.set((shaped * 255f).roundToInt().coerceIn(0, 255))
            },
            modifier = Modifier
                .width(pedalWidth)
                .fillMaxHeight()
                .systemGestureExclusion(),
        )
    }

    val gasPedal: @Composable () -> Unit = {
        AnalogPedal(
            label = "Gas",
            fillFraction = uiGasFrac,
            tintColor = ControlColors.Gas,
            haptics = haptics,
            onValueChanged = { rawFrac ->
                val shaped = SteerMath.shapePedalFraction(
                    rawFrac,
                    appSettings.pedalCurveExponent,
                    appSettings.maxGasPercent,
                )
                stateHolder.gasUint8.set((shaped * 255f).roundToInt().coerceIn(0, 255))
            },
            modifier = Modifier
                .width(pedalWidth)
                .fillMaxHeight()
                .systemGestureExclusion(),
        )
    }

    val triggerShift: (Int, Boolean) -> Unit = { dir, pressed ->
        if (pressed && appSettings.autoClutchOnShift) {
            stateHolder.setButtonPressed(WheelPacket.BTN_CLUTCH, true)
            stateHolder.shiftState.set(dir)
            scope.launch {
                delay(120)
                stateHolder.setButtonPressed(WheelPacket.BTN_CLUTCH, false)
            }
        } else {
            stateHolder.shiftState.set(if (pressed) dir else 0)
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
                    verticalAlignment = Alignment.CenterVertically,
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
                    } else {
                        Box(modifier = Modifier.width(1.dp))
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        TapControlButton(
                            label = "Gamepad",
                            icon = CarIconType.PEDALS,
                            tintColor = WheelPalette.Accent,
                            haptics = haptics,
                            active = true,
                            minWidth = 76.dp,
                            onClick = onSwitchToGamepad,
                        )
                        MomentaryControlButton(
                            label = "Menu",
                            icon = CarIconType.MENU,
                            tintColor = ControlColors.Menu,
                            haptics = haptics,
                            minWidth = 68.dp,
                            onPressedChanged = { pressed ->
                                stateHolder.setButtonPressed(WheelPacket.BTN_MENU, pressed)
                            },
                        )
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
                        MomentaryControlButton(
                            label = "Clutch",
                            icon = CarIconType.CLUTCH,
                            tintColor = ControlColors.Clutch,
                            haptics = haptics,
                            onPressedChanged = { pressed ->
                                stateHolder.setButtonPressed(WheelPacket.BTN_CLUTCH, pressed)
                            },
                        )
                        MomentaryControlButton(
                            label = "Horn",
                            icon = CarIconType.HORN,
                            tintColor = ControlColors.Horn,
                            haptics = haptics,
                            onPressedChanged = { pressed ->
                                stateHolder.setButtonPressed(WheelPacket.BTN_HORN, pressed)
                            },
                        )
                        MomentaryControlButton(
                            label = "Lights",
                            icon = CarIconType.LIGHTS,
                            tintColor = ControlColors.Lights,
                            haptics = haptics,
                            onPressedChanged = { pressed ->
                                stateHolder.setButtonPressed(WheelPacket.BTN_LIGHTS, pressed)
                            },
                        )
                    }

                    WheelGraphic(
                        rotationDegProvider = { uiSteerNorm * maxHalfDeg },
                        displayAngleDeg = displayTurnDeg,
                        showDegreeReadout = appSettings.showDegreeReadout,
                        wheelStyle = appSettings.wheelStyle,
                        size = 152.dp,
                    )

                    Column(
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        MomentaryControlButton(
                            label = "Shift +",
                            icon = CarIconType.SHIFT_UP,
                            tintColor = ControlColors.Shift,
                            haptics = haptics,
                            onPressedChanged = { pressed -> triggerShift(1, pressed) },
                        )
                        MomentaryControlButton(
                            label = "Shift -",
                            icon = CarIconType.SHIFT_DOWN,
                            tintColor = ControlColors.Shift,
                            haptics = haptics,
                            onPressedChanged = { pressed -> triggerShift(-1, pressed) },
                        )
                        MomentaryControlButton(
                            label = "Camera",
                            icon = CarIconType.CAMERA,
                            tintColor = ControlColors.Camera,
                            haptics = haptics,
                            onPressedChanged = { pressed ->
                                stateHolder.setButtonPressed(WheelPacket.BTN_CAMERA, pressed)
                            },
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MomentaryControlButton(
                        label = "Handbrake",
                        icon = CarIconType.HANDBRAKE,
                        tintColor = ControlColors.Handbrake,
                        haptics = haptics,
                        onPressedChanged = { pressed ->
                            stateHolder.setButtonPressed(WheelPacket.BTN_HANDBRAKE, pressed)
                        },
                    )
                    TapControlButton(
                        label = if (handbrakeLatched) "Locked" else "Lock",
                        icon = CarIconType.LOCK,
                        tintColor = ControlColors.Lock,
                        haptics = haptics,
                        active = handbrakeLatched,
                        onClick = {
                            handbrakeLatched = stateHolder.toggleButtonBit(WheelPacket.BTN_HANDBRAKE_LOCK)
                        },
                    )
                    MomentaryControlButton(
                        label = "Engine",
                        icon = CarIconType.ENGINE,
                        tintColor = ControlColors.Engine,
                        haptics = haptics,
                        onPressedChanged = { pressed ->
                            stateHolder.setButtonPressed(WheelPacket.BTN_ENGINE, pressed)
                        },
                    )
                    MomentaryControlButton(
                        label = if (appSettings.exitHoldConfirm) "Hold Exit" else "Exit",
                        icon = CarIconType.EXIT_CAR,
                        tintColor = ControlColors.Exit,
                        haptics = haptics,
                        holdDelayMs = if (appSettings.exitHoldConfirm) 350L else 0L,
                        onPressedChanged = { pressed ->
                            stateHolder.setButtonPressed(WheelPacket.BTN_EXIT_CAR, pressed)
                        },
                    )
                }
            }

            if (appSettings.swapPedals) brakePedal() else gasPedal()
        }
    }
}

@Composable
private fun AnalogPedal(
    label: String,
    fillFraction: Float,
    tintColor: Color,
    haptics: HapticController,
    onValueChanged: (Float) -> Unit,
    modifier: Modifier = Modifier,
) {
    var heightPx by remember { mutableIntStateOf(1) }
    val shape = RoundedCornerShape(14.dp)

    Box(
        modifier = modifier
            .clip(shape)
            .background(tintColor.copy(alpha = 0.08f))
            .onSizeChanged { heightPx = it.height.coerceAtLeast(1) }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    haptics.triggerButtonPress()
                    val initial = (1f - (down.position.y / heightPx.toFloat())).coerceIn(0f, 1f)
                    onValueChanged(initial)

                    var activeId = down.id
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == activeId }
                            ?: event.changes.firstOrNull { it.pressed }
                        if (change == null || !change.pressed || event.type == PointerEventType.Release) {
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
            },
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
    holdDelayMs: Long = 0L,
    minWidth: Dp = 92.dp,
) {
    var pressed by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    val scope = rememberCoroutineScope()

    val containerColor = if (pressed) {
        tintColor.copy(alpha = 0.88f)
    } else {
        tintColor.copy(alpha = 0.14f)
    }
    val contentColor = if (pressed) Color(0xFF09090B) else WheelPalette.TextPrimary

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
                tint = if (pressed) Color(0xFF09090B) else tintColor,
                size = 15.dp,
            )
            Text(
                text = label,
                color = contentColor,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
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
    val contentColor = if (active) Color(0xFF09090B) else WheelPalette.TextPrimary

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
                tint = if (active) Color(0xFF09090B) else tintColor,
                size = 15.dp,
            )
            Text(
                text = label,
                color = contentColor,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}
