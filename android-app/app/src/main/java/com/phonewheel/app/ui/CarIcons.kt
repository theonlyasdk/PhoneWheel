package com.phonewheel.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

enum class CarIconType {
    CLUTCH,
    HORN,
    LIGHTS,
    SHIFT_UP,
    SHIFT_DOWN,
    CAMERA,
    HANDBRAKE,
    LOCK,
    ENGINE,
    EXIT_CAR,
    MENU,
    SETTINGS,
    STEERING,
    CALIBRATE,
    WIFI,
    PEDALS,
    HAPTICS,
    DISPLAY,
}

/** Single-weight Lucide-style stroke icons for car controls. */
@Composable
fun CarControlIcon(
    type: CarIconType,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 16.dp,
) {
    Canvas(modifier = modifier.size(size)) {
        val w = this.size.width
        val h = this.size.height
        val stroke = 1.6.dp.toPx()
        val strokeStyle = Stroke(width = stroke, cap = StrokeCap.Round, join = StrokeJoin.Round)

        when (type) {
            CarIconType.CLUTCH -> {
                drawLine(tint, Offset(w * 0.25f, h * 0.80f), Offset(w * 0.68f, h * 0.28f), stroke, StrokeCap.Round)
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.56f, h * 0.16f),
                    size = Size(w * 0.26f, h * 0.18f),
                    cornerRadius = CornerRadius(w * 0.05f),
                    style = strokeStyle,
                )
            }

            CarIconType.HORN -> {
                val path = Path().apply {
                    moveTo(w * 0.18f, h * 0.42f)
                    lineTo(w * 0.42f, h * 0.42f)
                    lineTo(w * 0.66f, h * 0.22f)
                    lineTo(w * 0.66f, h * 0.78f)
                    lineTo(w * 0.42f, h * 0.58f)
                    lineTo(w * 0.18f, h * 0.58f)
                    close()
                }
                drawPath(path, tint, style = strokeStyle)
                drawArc(tint, -45f, 90f, false, Offset(w * 0.64f, h * 0.30f), Size(w * 0.22f, h * 0.40f), style = strokeStyle)
            }

            CarIconType.LIGHTS -> {
                drawArc(
                    color = tint,
                    startAngle = -90f,
                    sweepAngle = 180f,
                    useCenter = true,
                    topLeft = Offset(w * 0.38f, h * 0.22f),
                    size = Size(w * 0.44f, h * 0.56f),
                    style = strokeStyle,
                )
                drawLine(tint, Offset(w * 0.14f, h * 0.32f), Offset(w * 0.32f, h * 0.32f), stroke, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.12f, h * 0.50f), Offset(w * 0.32f, h * 0.50f), stroke, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.14f, h * 0.68f), Offset(w * 0.32f, h * 0.68f), stroke, StrokeCap.Round)
            }

            CarIconType.SHIFT_UP -> {
                val path = Path().apply {
                    moveTo(w * 0.24f, h * 0.64f)
                    lineTo(w * 0.50f, h * 0.32f)
                    lineTo(w * 0.76f, h * 0.64f)
                }
                drawPath(path, tint, style = strokeStyle)
            }

            CarIconType.SHIFT_DOWN -> {
                val path = Path().apply {
                    moveTo(w * 0.24f, h * 0.36f)
                    lineTo(w * 0.50f, h * 0.68f)
                    lineTo(w * 0.76f, h * 0.36f)
                }
                drawPath(path, tint, style = strokeStyle)
            }

            CarIconType.CAMERA -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.14f, h * 0.28f),
                    size = Size(w * 0.72f, h * 0.50f),
                    cornerRadius = CornerRadius(w * 0.10f),
                    style = strokeStyle,
                )
                drawCircle(tint, radius = w * 0.14f, center = Offset(w * 0.50f, h * 0.53f), style = strokeStyle)
            }

            CarIconType.HANDBRAKE -> {
                drawCircle(tint, radius = w * 0.24f, center = Offset(w * 0.50f, h * 0.50f), style = strokeStyle)
                drawArc(tint, 130f, 100f, false, Offset(w * 0.12f, h * 0.12f), Size(w * 0.76f, h * 0.76f), style = strokeStyle)
                drawArc(tint, -50f, 100f, false, Offset(w * 0.12f, h * 0.12f), Size(w * 0.76f, h * 0.76f), style = strokeStyle)
                drawLine(tint, Offset(w * 0.50f, h * 0.37f), Offset(w * 0.50f, h * 0.53f), stroke, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.50f, h * 0.63f), Offset(w * 0.50f, h * 0.64f), stroke, StrokeCap.Round)
            }

            CarIconType.LOCK -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.22f, h * 0.46f),
                    size = Size(w * 0.56f, h * 0.38f),
                    cornerRadius = CornerRadius(w * 0.08f),
                    style = strokeStyle,
                )
                drawArc(
                    color = tint,
                    startAngle = 180f,
                    sweepAngle = 180f,
                    useCenter = false,
                    topLeft = Offset(w * 0.32f, h * 0.18f),
                    size = Size(w * 0.36f, h * 0.38f),
                    style = strokeStyle,
                )
            }

            CarIconType.ENGINE -> {
                drawArc(
                    color = tint,
                    startAngle = -55f,
                    sweepAngle = 290f,
                    useCenter = false,
                    topLeft = Offset(w * 0.18f, h * 0.22f),
                    size = Size(w * 0.64f, h * 0.64f),
                    style = strokeStyle,
                )
                drawLine(tint, Offset(w * 0.50f, h * 0.14f), Offset(w * 0.50f, h * 0.48f), stroke, StrokeCap.Round)
            }

            CarIconType.EXIT_CAR -> {
                val door = Path().apply {
                    moveTo(w * 0.52f, h * 0.22f)
                    lineTo(w * 0.22f, h * 0.22f)
                    lineTo(w * 0.22f, h * 0.78f)
                    lineTo(w * 0.52f, h * 0.78f)
                }
                drawPath(door, tint, style = strokeStyle)
                drawLine(tint, Offset(w * 0.44f, h * 0.50f), Offset(w * 0.80f, h * 0.50f), stroke, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.67f, h * 0.37f), Offset(w * 0.80f, h * 0.50f), stroke, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.67f, h * 0.63f), Offset(w * 0.80f, h * 0.50f), stroke, StrokeCap.Round)
            }

            CarIconType.MENU -> {
                drawLine(tint, Offset(w * 0.18f, h * 0.28f), Offset(w * 0.82f, h * 0.28f), stroke, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.18f, h * 0.50f), Offset(w * 0.82f, h * 0.50f), stroke, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.18f, h * 0.72f), Offset(w * 0.82f, h * 0.72f), stroke, StrokeCap.Round)
            }

            CarIconType.SETTINGS -> {
                drawCircle(tint, radius = w * 0.16f, center = Offset(w * 0.50f, h * 0.50f), style = strokeStyle)
                drawCircle(tint, radius = w * 0.34f, center = Offset(w * 0.50f, h * 0.50f), style = strokeStyle)
            }

            CarIconType.STEERING -> {
                drawCircle(tint, radius = w * 0.36f, center = Offset(w * 0.50f, h * 0.50f), style = strokeStyle)
                drawLine(tint, Offset(w * 0.16f, h * 0.50f), Offset(w * 0.84f, h * 0.50f), stroke, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.50f, h * 0.50f), Offset(w * 0.50f, h * 0.86f), stroke, StrokeCap.Round)
            }

            CarIconType.CALIBRATE -> {
                drawCircle(tint, radius = w * 0.26f, center = Offset(w * 0.50f, h * 0.50f), style = strokeStyle)
                drawLine(tint, Offset(w * 0.50f, h * 0.12f), Offset(w * 0.50f, h * 0.28f), stroke, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.50f, h * 0.72f), Offset(w * 0.50f, h * 0.88f), stroke, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.12f, h * 0.50f), Offset(w * 0.28f, h * 0.50f), stroke, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.72f, h * 0.50f), Offset(w * 0.88f, h * 0.50f), stroke, StrokeCap.Round)
            }

            CarIconType.WIFI -> {
                drawArc(tint, -135f, 90f, false, Offset(w * 0.14f, h * 0.24f), Size(w * 0.72f, h * 0.72f), style = strokeStyle)
                drawArc(tint, -135f, 90f, false, Offset(w * 0.28f, h * 0.42f), Size(w * 0.44f, h * 0.44f), style = strokeStyle)
                drawLine(tint, Offset(w * 0.50f, h * 0.74f), Offset(w * 0.50f, h * 0.76f), stroke, StrokeCap.Round)
            }

            CarIconType.PEDALS -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.16f, h * 0.20f),
                    size = Size(w * 0.28f, h * 0.60f),
                    cornerRadius = CornerRadius(w * 0.06f),
                    style = strokeStyle,
                )
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.56f, h * 0.20f),
                    size = Size(w * 0.28f, h * 0.60f),
                    cornerRadius = CornerRadius(w * 0.06f),
                    style = strokeStyle,
                )
            }

            CarIconType.HAPTICS -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.34f, h * 0.16f),
                    size = Size(w * 0.32f, h * 0.68f),
                    cornerRadius = CornerRadius(w * 0.06f),
                    style = strokeStyle,
                )
                drawLine(tint, Offset(w * 0.16f, h * 0.32f), Offset(w * 0.22f, h * 0.44f), stroke, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.22f, h * 0.44f), Offset(w * 0.16f, h * 0.56f), stroke, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.84f, h * 0.32f), Offset(w * 0.78f, h * 0.44f), stroke, StrokeCap.Round)
                drawLine(tint, Offset(w * 0.78f, h * 0.44f), Offset(w * 0.84f, h * 0.56f), stroke, StrokeCap.Round)
            }

            CarIconType.DISPLAY -> {
                drawRoundRect(
                    color = tint,
                    topLeft = Offset(w * 0.14f, h * 0.22f),
                    size = Size(w * 0.72f, h * 0.52f),
                    cornerRadius = CornerRadius(w * 0.08f),
                    style = strokeStyle,
                )
                drawLine(tint, Offset(w * 0.34f, h * 0.82f), Offset(w * 0.66f, h * 0.82f), stroke, StrokeCap.Round)
            }
        }
    }
}
