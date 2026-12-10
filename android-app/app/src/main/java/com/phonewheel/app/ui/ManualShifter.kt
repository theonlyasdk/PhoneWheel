package com.phonewheel.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.systemGestureExclusion
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.phonewheel.app.haptics.HapticController
import com.phonewheel.app.input.ManualGearCount
import com.phonewheel.app.input.SteerMath
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

private fun formatGearLabel(gear: Int): String = when (gear) {
    -1 -> "R"
    0 -> "N"
    else -> gear.toString()
}

/**
 * Monochrome OLED-clean gated H-pattern manual gear shifter matching in-game HUD geometry.
 * Uses stable pointerInput keying + relative grab feel so rapid throws (such as 1 -> 2)
 * never detach from your finger or stall in Neutral.
 */
@Composable
fun ManualHShifter(
    gearCount: ManualGearCount,
    currentGear: Int,
    haptics: HapticController,
    enabled: Boolean,
    onGearSelected: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val cols = gearCount.columnCount
    val shifterWidth = when (cols) {
        3 -> 184.dp
        4 -> 208.dp
        else -> 228.dp
    }
    val shifterHeight = 212.dp

    val initialPos = remember(gearCount) {
        if (currentGear == 0) {
            (cols - 1) / 2f to 0f
        } else {
            val found = gearCount.positionOf(currentGear)
            if (found != null) found.first.toFloat() to (if (found.second) -1f else 1f) else (cols - 1) / 2f to 0f
        }
    }

    var targetColF by remember(gearCount) { mutableFloatStateOf(initialPos.first) }
    var targetRowF by remember(gearCount) { mutableFloatStateOf(initialPos.second) }
    var visualColF by remember(gearCount) { mutableFloatStateOf(initialPos.first) }
    var visualRowF by remember(gearCount) { mutableFloatStateOf(initialPos.second) }
    var isDragging by remember { mutableStateOf(false) }
    var lastRailCol by remember(gearCount) { mutableIntStateOf(initialPos.first.roundToInt()) }
    var warnedBlocked by remember { mutableStateOf(false) }
    var areaWidthPx by remember { mutableIntStateOf(1) }
    var areaHeightPx by remember { mutableIntStateOf(1) }

    // Keep latest callbacks/state via rememberUpdatedState so pointerInput never restarts mid-drag
    val latestGear by rememberUpdatedState(currentGear)
    val latestOnGearSelected by rememberUpdatedState(onGearSelected)
    val latestEnabled by rememberUpdatedState(enabled)

    val textMeasurer = rememberTextMeasurer()

    LaunchedEffect(currentGear, gearCount) {
        if (!isDragging) {
            if (currentGear == 0) {
                targetRowF = 0f
            } else {
                gearCount.positionOf(currentGear)?.let { (c, isTop) ->
                    targetColF = c.toFloat()
                    targetRowF = if (isTop) -1f else 1f
                }
            }
        }
    }

    LaunchedEffect(gearCount) {
        var prevNs = 0L
        while (true) {
            withFrameNanos { ns ->
                val dt = if (prevNs == 0L) 0.016f else ((ns - prevNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
                prevNs = ns
                val followSpeed = if (isDragging) 48f else 24f
                visualColF = SteerMath.lerpWhenInactive(visualColF, targetColF, false, dt, followSpeed, 0.002f)
                visualRowF = SteerMath.lerpWhenInactive(visualRowF, targetRowF, false, dt, followSpeed, 0.002f)
            }
        }
    }

    val bgColor = WheelPalette.Background
    val textPrimary = WheelPalette.TextPrimary
    val knobStrokeColor = textPrimary

    Box(
        modifier = modifier
            .size(width = shifterWidth, height = shifterHeight)
            .systemGestureExclusion()
            .onSizeChanged { sz ->
                areaWidthPx = sz.width.coerceAtLeast(1)
                areaHeightPx = sz.height.coerceAtLeast(1)
            }
            .pointerInput(gearCount) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    if (!latestEnabled) return@awaitEachGesture
                    down.consume()

                    isDragging = true
                    warnedBlocked = false
                    val downTimeNs = System.nanoTime()
                    val startPos = down.position
                    var lastPos = down.position
                    var totalDragDist = 0f

                    val w = areaWidthPx.toFloat().coerceAtLeast(1f)
                    val colStep = w / cols
                    val pocketRadius = if (cols >= 5) 18.dp.toPx() else 20.5.dp.toPx()
                    val padY = pocketRadius + 5.dp.toPx()
                    val centerY = areaHeightPx / 2f
                    val halfRowSpan = ((areaHeightPx - padY * 2f) / 2f).coerceAtLeast(1f)

                    // Initialize unconstrained logical cursor at the knob's current resting gate
                    var activeGear = latestGear
                    var anchoredCol = if (activeGear == 0) {
                        targetColF.roundToInt().coerceIn(0, cols - 1)
                    } else {
                        gearCount.positionOf(activeGear)?.first ?: targetColF.roundToInt().coerceIn(0, cols - 1)
                    }
                    var freeColF = targetColF.coerceIn(0f, (cols - 1).toFloat())
                    var freeRowF = targetRowF.coerceIn(-1f, 1f)

                    var activeId = down.id

                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == activeId }
                            ?: event.changes.firstOrNull { it.pressed }
                        if (change == null || !change.pressed || event.type == PointerEventType.Release) {
                            isDragging = false
                            val elapsedMs = (System.nanoTime() - downTimeNs) / 1_000_000L
                            if (totalDragDist < 16.dp.toPx() && elapsedMs < 250L) {
                                // Quick-tap directly selects the tapped circle (or Neutral center)
                                val tappedCol = ((startPos.x / colStep) - 0.5f)
                                    .roundToInt()
                                    .coerceIn(0, cols - 1)
                                val tappedRow = (startPos.y - centerY) / halfRowSpan
                                val tappedGear = when {
                                    abs(tappedRow) < 0.30f -> 0
                                    tappedRow < 0f -> gearCount.gateAt(tappedCol, true)
                                    else -> gearCount.gateAt(tappedCol, false)
                                }
                                if (tappedGear == null) {
                                    haptics.triggerShiftBlocked()
                                } else if (tappedGear == 0 && activeGear != 0) {
                                    targetRowF = 0f
                                    haptics.triggerShiftNeutralRelease()
                                    latestOnGearSelected(0)
                                } else if (tappedGear != activeGear) {
                                    targetColF = tappedCol.toFloat()
                                    targetRowF = if (tappedGear == 0) 0f else if (tappedRow < 0f) -1f else 1f
                                    if (tappedGear == 0) {
                                        haptics.triggerShiftNeutralRelease()
                                    } else {
                                        haptics.triggerShiftGateEngage(isReverse = tappedGear == -1)
                                    }
                                    latestOnGearSelected(tappedGear)
                                }
                            } else {
                                // Smoothly seat into the active gate or rest back on Neutral center bar
                                if (activeGear != 0) {
                                    gearCount.positionOf(activeGear)?.let { (c, top) ->
                                        targetColF = c.toFloat()
                                        targetRowF = if (top) -1f else 1f
                                    }
                                } else {
                                    targetColF = anchoredCol.toFloat()
                                    targetRowF = 0f
                                }
                            }
                            break
                        }

                        activeId = change.id
                        change.consume()
                        val dx = change.position.x - lastPos.x
                        val dy = change.position.y - lastPos.y
                        totalDragDist += hypot(dx, dy)
                        lastPos = change.position

                        // Apply comfortable 1.25x swipe responsiveness so fast throws (1 -> 2) feel effortless
                        freeColF = (freeColF + (dx / colStep) * 1.15f).coerceIn(0f, (cols - 1).toFloat())
                        freeRowF = (freeRowF + (dy / halfRowSpan) * 1.25f).coerceIn(-1f, 1f)

                        // Column switching hysteresis: in Neutral crossbar, allow free horizontal glide;
                        // inside a vertical leg (|row| > 0.28), stay magnetized unless dragged > 0.62 cols sideways
                        val absColDiff = abs(freeColF - anchoredCol)
                        if (activeGear == 0 && abs(freeRowF) < 0.34f) {
                            if (absColDiff >= 0.50f) {
                                anchoredCol = freeColF.roundToInt().coerceIn(0, cols - 1)
                            }
                            if (anchoredCol != lastRailCol) {
                                lastRailCol = anchoredCol
                                haptics.triggerShiftGateRail()
                            }
                            targetColF = freeColF
                            targetRowF = freeRowF * 0.40f
                        } else {
                            if (abs(freeRowF) < 0.36f && absColDiff >= 0.62f) {
                                anchoredCol = freeColF.roundToInt().coerceIn(0, cols - 1)
                                if (anchoredCol != lastRailCol) {
                                    lastRailCol = anchoredCol
                                    haptics.triggerShiftGateRail()
                                }
                            }
                            val wantTop = freeRowF < 0f
                            val gateCandidate = gearCount.gateAt(anchoredCol, wantTop)
                            if (gateCandidate == null && abs(freeRowF) > 0.28f) {
                                if (!warnedBlocked) {
                                    haptics.triggerShiftBlocked()
                                    warnedBlocked = true
                                }
                                freeRowF = if (wantTop) -0.22f else 0.22f
                                targetColF = anchoredCol.toFloat()
                                targetRowF = freeRowF
                            } else {
                                if (abs(freeRowF) <= 0.28f) warnedBlocked = false
                                targetColF = anchoredCol.toFloat()
                                targetRowF = freeRowF
                            }
                        }

                        // Hysteretic gear state transitions: pass smoothly 1 -> N -> 2 with zero stalling!
                        if (activeGear != 0) {
                            val inOppositeHalf = (activeGear.let { g ->
                                gearCount.positionOf(g)?.second?.let { wasTop ->
                                    if (wasTop) freeRowF > 0.44f else freeRowF < -0.44f
                                } ?: false
                            })
                            if (inOppositeHalf) {
                                // Direct fast swipe across Neutral straight into opposite gate (e.g. 1 -> 2)
                                val oppCandidate = gearCount.gateAt(anchoredCol, freeRowF < 0f)
                                if (oppCandidate != null && oppCandidate != activeGear) {
                                    activeGear = oppCandidate
                                    warnedBlocked = false
                                    haptics.triggerShiftGateEngage(isReverse = oppCandidate == -1)
                                    latestOnGearSelected(oppCandidate)
                                }
                            } else if (abs(freeRowF) < 0.24f) {
                                activeGear = 0
                                freeColF = anchoredCol.toFloat()
                                lastRailCol = anchoredCol
                                haptics.triggerShiftNeutralRelease()
                                latestOnGearSelected(0)
                            }
                        } else if (abs(freeRowF) >= 0.44f) {
                            val candidate = gearCount.gateAt(anchoredCol, freeRowF < 0f)
                            if (candidate != null) {
                                activeGear = candidate
                                warnedBlocked = false
                                haptics.triggerShiftGateEngage(isReverse = candidate == -1)
                                latestOnGearSelected(candidate)
                            }
                        }
                    }
                }
            },
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val colStep = size.width / cols
            val colXs = List(cols) { c -> colStep * (c + 0.5f) }
            val pocketRadius = if (cols >= 5) 18.dp.toPx() else 20.5.dp.toPx()
            val padY = pocketRadius + 5.dp.toPx()
            val cy = size.height / 2f
            val halfH = ((size.height - padY * 2f) / 2f).coerceAtLeast(1f)
            val lineColor = textPrimary.copy(alpha = 0.27f)
            val lineStroke = 2.dp.toPx()
            val ringStroke = 2.dp.toPx()

            // 1. Horizontal Neutral crossbar connecting first to last gate column
            drawLine(
                color = lineColor,
                start = Offset(colXs.first(), cy),
                end = Offset(colXs.last(), cy),
                strokeWidth = lineStroke,
                cap = StrokeCap.Round,
            )

            // 2. Vertical gate legs
            for (c in 0 until cols) {
                val x = colXs[c]
                val hasTop = gearCount.gateAt(c, true) != null
                val hasBot = gearCount.gateAt(c, false) != null
                val yStart = if (hasTop) cy - halfH else cy
                val yEnd = if (hasBot) cy + halfH else cy
                if (yEnd > yStart) {
                    drawLine(
                        color = lineColor,
                        start = Offset(x, yStart),
                        end = Offset(x, yEnd),
                        strokeWidth = lineStroke,
                        cap = StrokeCap.Round,
                    )
                }
            }

            // 3. Minimal monochrome gear pocket circles matching HUD aesthetic
            val gateLabelStyle = TextStyle(
                fontFamily = InterFontFamily,
                fontWeight = FontWeight.Medium,
                fontSize = if (cols >= 5) 15.sp else 16.sp,
            )
            for (c in 0 until cols) {
                for (isTop in listOf(true, false)) {
                    val g = gearCount.gateAt(c, isTop) ?: continue
                    val center = Offset(colXs[c], if (isTop) cy - halfH else cy + halfH)
                    drawCircle(
                        color = bgColor,
                        radius = pocketRadius,
                        center = center,
                    )
                    drawCircle(
                        color = textPrimary.copy(alpha = 0.28f),
                        radius = pocketRadius,
                        center = center,
                        style = Stroke(width = ringStroke),
                    )
                    val measured = textMeasurer.measure(
                        text = formatGearLabel(g),
                        style = gateLabelStyle.copy(
                            color = textPrimary.copy(alpha = 0.66f),
                        ),
                    )
                    drawText(
                        textLayoutResult = measured,
                        topLeft = Offset(
                            center.x - measured.size.width / 2f,
                            center.y - measured.size.height / 2f,
                        ),
                    )
                }
            }

            // 4. Movable pure-white shift knob ring with active gear/N centered inside
            val kx = colStep * (visualColF.coerceIn(0f, (cols - 1).toFloat()) + 0.5f)
            val ky = cy + (visualRowF.coerceIn(-1f, 1f) * halfH)
            val knobCenter = Offset(kx, ky)
            val knobRadius = pocketRadius + 2.5.dp.toPx()

            drawCircle(
                color = bgColor,
                radius = knobRadius,
                center = knobCenter,
            )
            drawCircle(
                color = knobStrokeColor,
                radius = knobRadius,
                center = knobCenter,
                style = Stroke(width = 2.6.dp.toPx()),
            )

            val activeLabel = formatGearLabel(currentGear)
            val knobMeasured = textMeasurer.measure(
                text = activeLabel,
                style = TextStyle(
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.Bold,
                    fontSize = if (cols >= 5) 17.sp else 19.sp,
                    color = knobStrokeColor,
                ),
            )
            drawText(
                textLayoutResult = knobMeasured,
                topLeft = Offset(
                    knobCenter.x - knobMeasured.size.width / 2f,
                    knobCenter.y - knobMeasured.size.height / 2f,
                ),
            )
        }
    }
}
