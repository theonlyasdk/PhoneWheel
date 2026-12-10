package com.phonewheel.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phonewheel.app.R
import com.phonewheel.app.input.WheelStyle
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Detailed Mercedes/sport-style steering wheel inspired by real hardware,
 * drawn with crisp solid colors and rotated smoothly via graphicsLayer.
 */
@Composable
fun WheelGraphic(
    rotationDegProvider: () -> Float,
    displayAngleDeg: Float,
    showDegreeReadout: Boolean,
    wheelStyle: WheelStyle,
    modifier: Modifier = Modifier,
    size: Dp = 156.dp,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        if (wheelStyle == WheelStyle.REALISTIC) {
            Image(
                painter = painterResource(id = R.drawable.splash_wheel),
                contentDescription = "Realistic steering wheel",
                modifier = Modifier
                    .size(size)
                    .graphicsLayer {
                        rotationZ = rotationDegProvider()
                    },
            )
        } else {
            val accentColor = WheelPalette.Accent
            Canvas(
                modifier = Modifier
                    .size(size)
                    .graphicsLayer {
                        rotationZ = rotationDegProvider()
                    },
            ) {
            val w = this.size.width
            val h = this.size.height
            val cx = w / 2f
            val cy = h / 2f
            val center = Offset(cx, cy)
            val radius = this.size.minDimension * 0.43f
            val rimStroke = this.size.minDimension * 0.115f

            if (wheelStyle == WheelStyle.MINIMAL) {
                drawLine(
                    color = Color(0xFF2B2C34),
                    start = Offset(cx - radius, cy),
                    end = Offset(cx + radius, cy),
                    strokeWidth = rimStroke * 0.78f,
                    cap = StrokeCap.Round,
                )
                drawLine(
                    color = Color(0xFF2B2C34),
                    start = center,
                    end = Offset(cx, cy + radius),
                    strokeWidth = rimStroke * 0.78f,
                    cap = StrokeCap.Round,
                )
                drawCircle(
                    color = Color(0xFF3E404B),
                    radius = radius,
                    center = center,
                    style = Stroke(width = rimStroke),
                )
                drawLine(
                    color = accentColor,
                    start = Offset(cx, cy - radius - rimStroke * 0.45f),
                    end = Offset(cx, cy - radius + rimStroke * 0.45f),
                    strokeWidth = 4.dp.toPx(),
                    cap = StrokeCap.Round,
                )
                drawCircle(color = Color(0xFF1A1B20), radius = radius * 0.25f, center = center)
                return@Canvas
            }

            // 1. Horizontal left/right spoke backing + steering switch pods
            val spokePodH = radius * 0.24f
            drawRoundRect(
                color = Color(0xFF1E1F25),
                topLeft = Offset(cx - radius * 0.94f, cy - spokePodH * 0.56f),
                size = Size(radius * 1.88f, spokePodH * 1.12f),
                cornerRadius = CornerRadius(spokePodH * 0.35f),
            )

            // Tactile switch cluster details on left & right spokes
            val btnColor = Color(0xFF2F313B)
            val btnPadW = radius * 0.22f
            val btnPadH = spokePodH * 0.36f
            // Left switch cluster
            drawRoundRect(
                color = btnColor,
                topLeft = Offset(cx - radius * 0.80f, cy - btnPadH * 1.15f),
                size = Size(btnPadW, btnPadH),
                cornerRadius = CornerRadius(3.dp.toPx()),
            )
            drawRoundRect(
                color = btnColor,
                topLeft = Offset(cx - radius * 0.80f, cy + btnPadH * 0.15f),
                size = Size(btnPadW, btnPadH),
                cornerRadius = CornerRadius(3.dp.toPx()),
            )
            // Right switch cluster
            drawRoundRect(
                color = btnColor,
                topLeft = Offset(cx + radius * 0.80f - btnPadW, cy - btnPadH * 1.15f),
                size = Size(btnPadW, btnPadH),
                cornerRadius = CornerRadius(3.dp.toPx()),
            )
            drawRoundRect(
                color = btnColor,
                topLeft = Offset(cx + radius * 0.80f - btnPadW, cy + btnPadH * 0.15f),
                size = Size(btnPadW, btnPadH),
                cornerRadius = CornerRadius(3.dp.toPx()),
            )

            // 2. Sculpted brushed-silver lower V-spoke trim (like Mercedes wheel reference)
            val vOuter = Path().apply {
                moveTo(cx - radius * 0.50f, cy + radius * 0.14f)
                lineTo(cx - radius * 0.25f, cy + radius * 0.88f)
                lineTo(cx + radius * 0.25f, cy + radius * 0.88f)
                lineTo(cx + radius * 0.50f, cy + radius * 0.14f)
                lineTo(cx + radius * 0.34f, cy + radius * 0.14f)
                lineTo(cx + radius * 0.16f, cy + radius * 0.70f)
                lineTo(cx - radius * 0.16f, cy + radius * 0.70f)
                lineTo(cx - radius * 0.34f, cy + radius * 0.14f)
                close()
            }
            drawPath(vOuter, color = Color(0xFF757B87))

            // Horizontal silver accent strip linking side spokes into the V-spoke
            drawLine(
                color = Color(0xFF757B87),
                start = Offset(cx - radius * 0.54f, cy + spokePodH * 0.52f),
                end = Offset(cx - radius * 0.34f, cy + spokePodH * 0.52f),
                strokeWidth = 2.5.dp.toPx(),
                cap = StrokeCap.Round,
            )
            drawLine(
                color = Color(0xFF757B87),
                start = Offset(cx + radius * 0.34f, cy + spokePodH * 0.52f),
                end = Offset(cx + radius * 0.54f, cy + spokePodH * 0.52f),
                strokeWidth = 2.5.dp.toPx(),
                cap = StrokeCap.Round,
            )

            // 3. Continuous thick leather outer rim + inner stitching ring
            drawCircle(
                color = Color(0xFF15161A),
                radius = radius,
                center = center,
                style = Stroke(width = rimStroke + 2.dp.toPx()),
            )
            drawCircle(
                color = Color(0xFF3E4049),
                radius = radius,
                center = center,
                style = Stroke(width = rimStroke),
            )
            // Inner leather seam highlight ring (continuous, thin)
            drawCircle(
                color = Color(0xFF23242B),
                radius = radius - rimStroke * 0.30f,
                center = center,
                style = Stroke(width = 1.4.dp.toPx()),
            )

            // 4. Crisp 12-o'clock top-dead-center racing stripe cleanly inlaid into the rim
            drawLine(
                color = accentColor,
                start = Offset(cx, cy - radius - rimStroke * 0.45f),
                end = Offset(cx, cy - radius + rimStroke * 0.45f),
                strokeWidth = 4.dp.toPx(),
                cap = StrokeCap.Butt,
            )

            // 5. Contoured center airbag / horn pad (rounded shield shape)
            val padPath = Path().apply {
                val topY = cy - radius * 0.40f
                val midY = cy + radius * 0.04f
                val botY = cy + radius * 0.48f
                val topW = radius * 0.35f
                val midW = radius * 0.48f
                val botW = radius * 0.28f

                moveTo(cx - topW, topY)
                quadraticTo(cx, topY - radius * 0.08f, cx + topW, topY)
                quadraticTo(cx + midW, topY + radius * 0.14f, cx + midW, midY)
                quadraticTo(cx + midW * 0.92f, botY - radius * 0.08f, cx + botW, botY)
                quadraticTo(cx, botY + radius * 0.07f, cx - botW, botY)
                quadraticTo(cx - midW * 0.92f, botY - radius * 0.08f, cx - midW, midY)
                quadraticTo(cx - midW, topY + radius * 0.14f, cx - topW, topY)
                close()
            }
            drawPath(padPath, color = Color(0xFF212229))
            drawPath(
                padPath,
                color = Color(0xFF343640),
                style = Stroke(width = 1.5.dp.toPx(), join = StrokeJoin.Round),
            )

            // 6. Generic mechanical hex center-lock cap + inner ring (non-trademarked)
            val capR = radius * 0.21f
            val capCenter = Offset(cx, cy - radius * 0.02f)
            val hexPath = Path().apply {
                for (i in 0 until 6) {
                    val rad = Math.toRadians((i * 60 - 30).toDouble())
                    val px = capCenter.x + (capR * cos(rad)).toFloat()
                    val py = capCenter.y + (capR * sin(rad)).toFloat()
                    if (i == 0) moveTo(px, py) else lineTo(px, py)
                }
                close()
            }
            drawPath(hexPath, color = Color(0xFF17181D))
            drawPath(
                hexPath,
                color = Color(0xFF757B87),
                style = Stroke(width = 2.dp.toPx(), join = StrokeJoin.Round),
            )
            drawCircle(
                color = accentColor,
                radius = capR * 0.34f,
                center = capCenter,
                style = Stroke(width = 1.8.dp.toPx()),
            )
            drawCircle(color = Color(0xFFE4E4E7), radius = 2.dp.toPx(), center = capCenter)
            }
        }

        if (showDegreeReadout) {
            val rounded = displayAngleDeg.roundToInt()
            val angleText = when {
                rounded > 0 -> "+${rounded}°"
                rounded < 0 -> "${rounded}°"
                else -> "0°"
            }
            Text(
                text = angleText,
                style = TextStyle(
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 14.sp,
                    fontFeatureSettings = "tnum",
                    color = WheelPalette.TextPrimary,
                ),
            )
        }
    }
}
