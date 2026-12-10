package com.phonewheel.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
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
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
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
import com.phonewheel.app.input.SteerMath
import com.phonewheel.app.protocol.WheelPacket
import com.phonewheel.app.state.WheelStateHolder
import kotlin.math.hypot
import kotlin.math.roundToInt

private object XboxColors {
    val A = Color(0xFF10B981)
    val B = Color(0xFFEF4444)
    val X = Color(0xFF3B82F6)
    val Y = Color(0xFFF59E0B)
    val Bumper = Color(0xFF6366F1)
    val TriggerL = Color(0xFFEF4444)
    val TriggerR = Color(0xFF10B981)
    val Dpad = Color(0xFF94A3B8)
    val System = Color(0xFF14B8A6)
    val Stick = Color(0xFF3B82F6)
}

@Composable
fun GamepadScreen(
    stateHolder: WheelStateHolder,
    haptics: HapticController,
    gyroStickEnabled: Boolean,
    onToggleGyroStick: (Boolean) -> Unit,
    onSwitchToWheel: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    var uiHz by remember { mutableIntStateOf(0) }
    var uiRttMs by remember { mutableIntStateOf(-1) }
    var uiAckFresh by remember { mutableStateOf(false) }
    var uiGyroX by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(stateHolder) {
        var lastStatsNs = 0L
        while (true) {
            withFrameNanos { frameNs ->
                uiGyroX = stateHolder.steerNormalized
                if (frameNs - lastStatsNs >= 200_000_000L) {
                    lastStatsNs = frameNs
                    uiHz = stateHolder.packetsPerSecond.get()
                    uiRttMs = stateHolder.lastRttMs.get()
                    val lastAck = stateHolder.lastPacketAckTimeMs.get()
                    uiAckFresh = lastAck > 0L && (System.currentTimeMillis() - lastAck) < 2500L
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(WheelPalette.Background)
            .padding(horizontal = 14.dp, vertical = 10.dp),
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            // Top bar: telemetry + Gyro Stick toggle + Wheel Switch + Settings
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val rttText = if (uiRttMs >= 0) "${uiRttMs} ms" else "-- ms"
                Text(
                    text = if (uiAckFresh) "Xbox 360 · $uiHz Hz · $rttText" else "Waiting PC · $uiHz Hz tx · -- ms",
                    style = TextStyle(
                        fontFamily = InterFontFamily,
                        fontWeight = FontWeight.Medium,
                        fontSize = 13.sp,
                        fontFeatureSettings = "tnum",
                        color = if (uiAckFresh) WheelPalette.TextPrimary else WheelPalette.TextSecondary,
                    ),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GamepadTapChip(
                        label = if (gyroStickEnabled) "Gyro LS: On" else "Gyro LS: Off",
                        tint = XboxColors.Stick,
                        active = gyroStickEnabled,
                        haptics = haptics,
                        onClick = { onToggleGyroStick(!gyroStickEnabled) },
                    )
                    GamepadTapChip(
                        label = "Wheel Mode",
                        tint = WheelPalette.Accent,
                        active = true,
                        haptics = haptics,
                        onClick = onSwitchToWheel,
                    )
                    GamepadTapChip(
                        label = "Settings",
                        tint = Color(0xFF64748B),
                        active = false,
                        haptics = haptics,
                        onClick = onOpenSettings,
                    )
                }
            }

            // Bumpers & Triggers Row
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GamepadHoldButton(
                        label = "LT",
                        tint = XboxColors.TriggerL,
                        haptics = haptics,
                        minWidth = 88.dp,
                        onPressedChanged = { down -> stateHolder.gpLt.set(if (down) 255 else 0) },
                    )
                    GamepadHoldButton(
                        label = "LB",
                        tint = XboxColors.Bumper,
                        haptics = haptics,
                        minWidth = 88.dp,
                        onPressedChanged = { down ->
                            stateHolder.setGamepadButtonPressed(WheelPacket.GP_LB, down)
                        },
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GamepadHoldButton(
                        label = "View",
                        tint = XboxColors.System,
                        haptics = haptics,
                        minWidth = 76.dp,
                        onPressedChanged = { down ->
                            stateHolder.setGamepadButtonPressed(WheelPacket.GP_BACK, down)
                        },
                    )
                    GamepadHoldButton(
                        label = "Menu",
                        tint = XboxColors.System,
                        haptics = haptics,
                        minWidth = 76.dp,
                        onPressedChanged = { down ->
                            stateHolder.setGamepadButtonPressed(WheelPacket.GP_START, down)
                        },
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GamepadHoldButton(
                        label = "RB",
                        tint = XboxColors.Bumper,
                        haptics = haptics,
                        minWidth = 88.dp,
                        onPressedChanged = { down ->
                            stateHolder.setGamepadButtonPressed(WheelPacket.GP_RB, down)
                        },
                    )
                    GamepadHoldButton(
                        label = "RT",
                        tint = XboxColors.TriggerR,
                        haptics = haptics,
                        minWidth = 88.dp,
                        onPressedChanged = { down -> stateHolder.gpRt.set(if (down) 255 else 0) },
                    )
                }
            }

            // Main Xbox 360 Controls Area: Left Stick + D-Pad | Right Stick + ABXY
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .padding(top = 8.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                // Left side: Left Thumbstick + D-Pad
                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.systemGestureExclusion(),
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        AnalogThumbstick(
                            label = if (gyroStickEnabled) "LS (Gyro)" else "LS",
                            externalX = if (gyroStickEnabled) uiGyroX else null,
                            haptics = haptics,
                            onStickMoved = { x, y ->
                                if (!gyroStickEnabled) {
                                    stateHolder.gpLx.set((x * 32767f).roundToInt().coerceIn(-32768, 32767))
                                }
                                // Push up on screen = positive Y on Xbox 360 Left Stick
                                stateHolder.gpLy.set((-y * 32767f).roundToInt().coerceIn(-32768, 32767))
                            },
                        )
                        GamepadHoldButton(
                            label = "L3",
                            tint = XboxColors.Stick,
                            haptics = haptics,
                            minWidth = 72.dp,
                            onPressedChanged = { down ->
                                stateHolder.setGamepadButtonPressed(WheelPacket.GP_LS, down)
                            },
                        )
                    }

                    // D-Pad Cross
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        GamepadHoldButton(
                            label = "▲",
                            tint = XboxColors.Dpad,
                            haptics = haptics,
                            minWidth = 52.dp,
                            onPressedChanged = { down ->
                                stateHolder.setGamepadButtonPressed(WheelPacket.GP_DPAD_UP, down)
                            },
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                            GamepadHoldButton(
                                label = "◀",
                                tint = XboxColors.Dpad,
                                haptics = haptics,
                                minWidth = 52.dp,
                                onPressedChanged = { down ->
                                    stateHolder.setGamepadButtonPressed(WheelPacket.GP_DPAD_LEFT, down)
                                },
                            )
                            Spacer(modifier = Modifier.width(52.dp))
                            GamepadHoldButton(
                                label = "▶",
                                tint = XboxColors.Dpad,
                                haptics = haptics,
                                minWidth = 52.dp,
                                onPressedChanged = { down ->
                                    stateHolder.setGamepadButtonPressed(WheelPacket.GP_DPAD_RIGHT, down)
                                },
                            )
                        }
                        GamepadHoldButton(
                            label = "▼",
                            tint = XboxColors.Dpad,
                            haptics = haptics,
                            minWidth = 52.dp,
                            onPressedChanged = { down ->
                                stateHolder.setGamepadButtonPressed(WheelPacket.GP_DPAD_DOWN, down)
                            },
                        )
                    }
                }

                // Right side: Right Thumbstick + ABXY Diamond
                Row(
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.systemGestureExclusion(),
                ) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        AnalogThumbstick(
                            label = "RS",
                            externalX = null,
                            haptics = haptics,
                            onStickMoved = { x, y ->
                                stateHolder.gpRx.set((x * 32767f).roundToInt().coerceIn(-32768, 32767))
                                stateHolder.gpRy.set((-y * 32767f).roundToInt().coerceIn(-32768, 32767))
                            },
                        )
                        GamepadHoldButton(
                            label = "R3",
                            tint = XboxColors.Stick,
                            haptics = haptics,
                            minWidth = 72.dp,
                            onPressedChanged = { down ->
                                stateHolder.setGamepadButtonPressed(WheelPacket.GP_RS, down)
                            },
                        )
                    }

                    // Xbox ABXY Diamond
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        XboxFaceButton(
                            label = "Y",
                            tint = XboxColors.Y,
                            haptics = haptics,
                            onPressedChanged = { down ->
                                stateHolder.setGamepadButtonPressed(WheelPacket.GP_Y, down)
                            },
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                            XboxFaceButton(
                                label = "X",
                                tint = XboxColors.X,
                                haptics = haptics,
                                onPressedChanged = { down ->
                                    stateHolder.setGamepadButtonPressed(WheelPacket.GP_X, down)
                                },
                            )
                            XboxFaceButton(
                                label = "B",
                                tint = XboxColors.B,
                                haptics = haptics,
                                onPressedChanged = { down ->
                                    stateHolder.setGamepadButtonPressed(WheelPacket.GP_B, down)
                                },
                            )
                        }
                        XboxFaceButton(
                            label = "A",
                            tint = XboxColors.A,
                            haptics = haptics,
                            onPressedChanged = { down ->
                                stateHolder.setGamepadButtonPressed(WheelPacket.GP_A, down)
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun AnalogThumbstick(
    label: String,
    externalX: Float?,
    haptics: HapticController,
    onStickMoved: (Float, Float) -> Unit,
    size: Dp = 136.dp,
) {
    var targetX by remember { mutableFloatStateOf(0f) }
    var targetY by remember { mutableFloatStateOf(0f) }
    var visualX by remember { mutableFloatStateOf(0f) }
    var visualY by remember { mutableFloatStateOf(0f) }
    var isDragging by remember { mutableStateOf(false) }
    var sizePx by remember { mutableIntStateOf(1) }

    LaunchedEffect(isDragging, targetX, targetY) {
        if (isDragging) {
            visualX = targetX
            visualY = targetY
        } else {
            var prevNs = 0L
            while (visualX != targetX || visualY != targetY) {
                withFrameNanos { ns ->
                    val dt = if (prevNs == 0L) 0.016f else ((ns - prevNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                    prevNs = ns
                    visualX = SteerMath.lerpWhenInactive(visualX, targetX, false, dt, speed = 13f)
                    visualY = SteerMath.lerpWhenInactive(visualY, targetY, false, dt, speed = 13f)
                }
            }
        }
    }

    val displayX = externalX ?: visualX

    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(WheelPalette.Surface)
            .onSizeChanged { sizePx = it.width.coerceAtLeast(1) }
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    isDragging = true
                    haptics.triggerButtonPress()

                    val updateFromPos: (Offset) -> Unit = { pos ->
                        val half = sizePx / 2f
                        val maxR = half * 0.65f
                        val dx = pos.x - half
                        val dy = pos.y - half
                        val dist = hypot(dx, dy).coerceAtLeast(1e-4f)
                        val clamped = dist.coerceAtMost(maxR)
                        val nx = (dx / dist) * (clamped / maxR)
                        val ny = (dy / dist) * (clamped / maxR)
                        targetX = nx
                        targetY = ny
                        visualX = nx
                        visualY = ny
                        onStickMoved(nx, ny)
                    }
                    updateFromPos(down.position)

                    var activeId = down.id
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == activeId }
                            ?: event.changes.firstOrNull { it.pressed }
                        if (change == null || !change.pressed || event.type == PointerEventType.Release) {
                            isDragging = false
                            haptics.triggerButtonRelease()
                            targetX = 0f
                            targetY = 0f
                            onStickMoved(0f, 0f)
                            break
                        }
                        activeId = change.id
                        change.consume()
                        updateFromPos(change.position)
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        val stickTrackColor = WheelPalette.SurfaceTonal
        Canvas(modifier = Modifier.fillMaxSize()) {
            val cx = this.size.width / 2f
            val cy = this.size.height / 2f
            val travel = this.size.minDimension * 0.28f
            drawCircle(
                color = stickTrackColor,
                radius = this.size.minDimension * 0.44f,
                center = Offset(cx, cy),
            )
            drawCircle(
                color = XboxColors.Stick.copy(alpha = 0.85f),
                radius = this.size.minDimension * 0.19f,
                center = Offset(cx + displayX * travel, cy + visualY * travel),
            )
        }
        Text(
            text = label,
            color = WheelPalette.TextPrimary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun XboxFaceButton(
    label: String,
    tint: Color,
    haptics: HapticController,
    onPressedChanged: (Boolean) -> Unit,
) {
    var pressed by remember { mutableStateOf(false) }
    Surface(
        modifier = Modifier
            .size(56.dp)
            .clip(CircleShape)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    pressed = true
                    haptics.triggerButtonPress()
                    onPressedChanged(true)
                    while (true) {
                        val event = awaitPointerEvent()
                        val stillDown = event.changes.any { it.id == down.id && it.pressed }
                        if (!stillDown) {
                            pressed = false
                            haptics.triggerButtonRelease()
                            onPressedChanged(false)
                            break
                        }
                        event.changes.forEach { if (it.id == down.id) it.consume() }
                    }
                }
            },
        shape = CircleShape,
        color = if (pressed) tint.copy(alpha = 0.90f) else tint.copy(alpha = 0.16f),
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                color = if (pressed) Color(0xFF09090B) else tint,
                fontSize = 17.sp,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun GamepadHoldButton(
    label: String,
    tint: Color,
    haptics: HapticController,
    minWidth: Dp,
    onPressedChanged: (Boolean) -> Unit,
) {
    var pressed by remember { mutableStateOf(false) }
    val shape = RoundedCornerShape(10.dp)
    Surface(
        modifier = Modifier
            .sizeIn(minWidth = minWidth, minHeight = 46.dp)
            .clip(shape)
            .pointerInput(Unit) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    pressed = true
                    haptics.triggerButtonPress()
                    onPressedChanged(true)
                    while (true) {
                        val event = awaitPointerEvent()
                        val stillDown = event.changes.any { it.id == down.id && it.pressed }
                        if (!stillDown) {
                            pressed = false
                            haptics.triggerButtonRelease()
                            onPressedChanged(false)
                            break
                        }
                        event.changes.forEach { if (it.id == down.id) it.consume() }
                    }
                }
            },
        shape = shape,
        color = if (pressed) tint.copy(alpha = 0.88f) else tint.copy(alpha = 0.14f),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                color = if (pressed) Color(0xFF09090B) else WheelPalette.TextPrimary,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun GamepadTapChip(
    label: String,
    tint: Color,
    active: Boolean,
    haptics: HapticController,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(10.dp)
    Surface(
        onClick = {
            haptics.triggerUiTap()
            onClick()
        },
        shape = shape,
        color = if (active) tint.copy(alpha = 0.24f) else tint.copy(alpha = 0.14f),
        modifier = Modifier.height(38.dp),
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = label,
                color = if (active) tint else WheelPalette.TextPrimary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
            )
        }
    }
}
