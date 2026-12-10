package com.phonewheel.app.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Matrix
import android.graphics.Paint
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.MutableFloatState
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.phonewheel.app.R
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign

private data class SteerSample(val deg: Float, val velocityDeg: Float)

private fun quinticEase(u: Float): Float {
    val x = u.coerceIn(0f, 1f)
    return x * x * x * (x * (x * 6f - 15f) + 10f)
}

private fun dQuinticEase(u: Float): Float {
    val x = u.coerceIn(0f, 1f)
    return 30f * x * x * (1f - x) * (1f - x)
}

private fun smoothStepSteer(p0: Float, p1: Float, u: Float): SteerSample {
    val h = quinticEase(u)
    val dh = dQuinticEase(u)
    return SteerSample(
        deg = p0 + (p1 - p0) * h,
        velocityDeg = (p1 - p0) * dh,
    )
}

/**
 * Evaluates a realistic counter-steer driving flick (entry turn-in -> explosive counter-steer
 * whip -> damped spring settle onto 12-o'clock center) across [0f..1f].
 */
private fun sampleDrivingFlick(s: Float): SteerSample = when {
    s < 0.24f -> smoothStepSteer(0f, -118f, s / 0.24f)
    s < 0.59f -> smoothStepSteer(-118f, 142f, (s - 0.24f) / 0.35f)
    s < 0.82f -> smoothStepSteer(142f, -16f, (s - 0.59f) / 0.23f)
    s < 0.93f -> smoothStepSteer(-16f, 4f, (s - 0.82f) / 0.11f)
    else -> smoothStepSteer(4f, 0f, (s - 0.93f) / 0.07f)
}

/**
 * Pre-generates an authentic optical rotational motion-blur texture once at startup
 * using weighted angular smear samples so 60/120Hz runtime frames pay zero shader cost.
 */
private fun buildRotationalBlurWheel(source: Bitmap, targetPx: Int = 256): ImageBitmap {
    val out = Bitmap.createBitmap(targetPx, targetPx, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(out)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val baseScale = targetPx.toFloat() / source.width.toFloat()
    val cx = targetPx / 2f
    val cy = targetPx / 2f
    val scx = source.width / 2f
    val scy = source.height / 2f
    val matrix = Matrix()
    val samples = 15
    for (i in 0 until samples) {
        val frac = (i / (samples - 1).toFloat()) * 2f - 1f // -1..+1
        val angle = frac * 24f
        val bell = (1f - abs(frac) * 0.65f)
        paint.alpha = ((bell / samples) * 320f).roundToInt().coerceIn(8, 255)
        matrix.reset()
        matrix.postTranslate(-scx, -scy)
        matrix.postScale(baseScale, baseScale)
        matrix.postRotate(angle)
        matrix.postTranslate(cx, cy)
        canvas.drawBitmap(source, matrix, paint)
    }
    return out.asImageBitmap()
}

/**
 * Pre-generates an optical radial zoom blur texture (warp streaks outward from wheel center)
 * once at startup so positive-Z fly-out looks smeared and photographic at full refresh rate.
 */
private fun buildRadialZoomBlurWheel(source: Bitmap, targetPx: Int = 256): ImageBitmap {
    val out = Bitmap.createBitmap(targetPx, targetPx, Bitmap.Config.ARGB_8888)
    val canvas = AndroidCanvas(out)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val baseScale = targetPx.toFloat() / source.width.toFloat()
    val cx = targetPx / 2f
    val cy = targetPx / 2f
    val scx = source.width / 2f
    val scy = source.height / 2f
    val matrix = Matrix()
    val samples = 13
    for (i in 0 until samples) {
        val frac = (i / (samples - 1).toFloat()) * 2f - 1f // -1..+1
        val zoom = 1f + frac * 0.19f
        val bell = 1f - abs(frac) * 0.55f
        paint.alpha = ((bell / samples) * 310f).roundToInt().coerceIn(8, 255)
        matrix.reset()
        matrix.postTranslate(-scx, -scy)
        matrix.postScale(baseScale * zoom, baseScale * zoom)
        matrix.postTranslate(cx, cy)
        canvas.drawBitmap(source, matrix, paint)
    }
    return out.asImageBitmap()
}

/**
 * Single launch splash synced directly to native display VSync (60/90/120+ Hz) with zero
 * recompositions and optical directional motion blur (rotational + radial zoom).
 */
@Composable
fun SplashZoomOverlay(
    revealState: MutableFloatState,
    onFinished: () -> Unit,
) {
    val context = LocalContext.current
    val (crispWheel, spinBlurWheel, zoomBlurWheel) = remember(context) {
        val raw = BitmapFactory.decodeResource(context.resources, R.drawable.splash_wheel)
        val crisp = raw.asImageBitmap()
        val spinBlur = buildRotationalBlurWheel(raw, targetPx = 256)
        val zoomBlur = buildRadialZoomBlurWheel(raw, targetPx = 256)
        Triple(crisp, spinBlur, zoomBlur)
    }

    val progressState = remember { mutableFloatStateOf(0f) }

    LaunchedEffect(Unit) {
        revealState.floatValue = 0f
        val startNs = withFrameNanos { it }
        val holdNs = 80_000_000L
        val durationNs = 1_260_000_000L

        while (true) {
            val done = withFrameNanos { frameNs ->
                val elapsed = frameNs - startNs
                if (elapsed < holdNs) {
                    progressState.floatValue = 0f
                    revealState.floatValue = 0f
                    false
                } else {
                    val t = ((elapsed - holdNs).toDouble() / durationNs.toDouble()).toFloat().coerceIn(0f, 1f)
                    progressState.floatValue = t
                    val fly = ((t - 0.56f) / 0.44f).coerceIn(0f, 1f)
                    val zoomT = ((fly - 0.22f) / 0.78f).coerceIn(0f, 1f)
                    revealState.floatValue = quinticEase(((zoomT - 0.12f) / 0.88f).coerceIn(0f, 1f))
                    t >= 1f
                }
            }
            if (done) break
        }
        revealState.floatValue = 1f
        onFinished()
    }

    val backdropColor = WheelPalette.Background

    Canvas(modifier = Modifier.fillMaxSize()) {
        val t = progressState.floatValue

        val steerPhase = (t / 0.58f).coerceIn(0f, 1f)
        val sample = if (t <= 0.58f) sampleDrivingFlick(steerPhase) else SteerSample(0f, 0f)
        val spinSpeedNorm = (abs(sample.velocityDeg) / 520f).coerceIn(0f, 1f)

        val flyT = ((t - 0.56f) / 0.44f).coerceIn(0f, 1f)
        val crouchT = (flyT / 0.22f).coerceIn(0f, 1f)
        val crouchEase = quinticEase(crouchT)
        val zoomT = ((flyT - 0.22f) / 0.78f).coerceIn(0f, 1f)
        val depthEase = zoomT.toDouble().pow(4.1).toFloat()

        val mainScale = when {
            flyT <= 0f -> 1f
            flyT <= 0.22f -> 1f - 0.18f * crouchEase
            else -> 0.82f + depthEase * 13.5f
        }

        val backdropAlpha = 1f - quinticEase(((zoomT - 0.22f) / 0.56f).coerceIn(0f, 1f))
        val mainAlpha = 1f - quinticEase(((zoomT - 0.44f) / 0.52f).coerceIn(0f, 1f))

        if (backdropAlpha > 0.005f) {
            drawRect(color = backdropColor, alpha = backdropAlpha)
        }
        if (mainAlpha <= 0.005f) return@Canvas

        val baseSidePx = 168.dp.toPx()
        val dstSize = IntSize(baseSidePx.roundToInt(), baseSidePx.roundToInt())
        val topLeft = IntOffset(
            x = (center.x - baseSidePx / 2f).roundToInt(),
            y = (center.y - baseSidePx / 2f).roundToInt(),
        )

        val isZooming = zoomT > 0.02f
        val spinTrailAlpha = if (!isZooming) (spinSpeedNorm * 0.46f).coerceIn(0f, 0.46f) else 0f
        val zTrailAlpha = (zoomT * (1f - zoomT) * 3.2f).coerceIn(0f, 0.48f)

        // 1. Optical rotational smear arc during fast counter-steer
        if (spinTrailAlpha > 0.01f) {
            val lagDir = -sign(sample.velocityDeg)
            withTransform({
                scale(mainScale, mainScale, center)
                rotate(sample.deg + lagDir * 16f * spinSpeedNorm, center)
            }) {
                drawImage(
                    image = spinBlurWheel,
                    dstOffset = topLeft,
                    dstSize = dstSize,
                    alpha = (spinTrailAlpha * 0.75f * mainAlpha).coerceIn(0f, 1f),
                )
            }
        }

        // 2. Optical radial zoom warp ghosts during positive-Z fly-out
        if (zTrailAlpha > 0.01f) {
            val s1 = mainScale * 0.72f
            withTransform({
                scale(s1, s1, center)
                rotate(sample.deg, center)
            }) {
                drawImage(
                    image = zoomBlurWheel,
                    dstOffset = topLeft,
                    dstSize = dstSize,
                    alpha = (zTrailAlpha * 0.52f * mainAlpha).coerceIn(0f, 1f),
                )
            }
            val s2 = mainScale * 0.85f
            withTransform({
                scale(s2, s2, center)
                rotate(sample.deg, center)
            }) {
                drawImage(
                    image = zoomBlurWheel,
                    dstOffset = topLeft,
                    dstSize = dstSize,
                    alpha = (zTrailAlpha * 0.82f * mainAlpha).coerceIn(0f, 1f),
                )
            }
        }

        // 3. Crisp wheel cross-faded cleanly into rotational or radial motion blur as speed builds
        val blurBlend = if (isZooming) {
            (depthEase * 1.4f + zoomT * 0.35f).coerceIn(0f, 1f)
        } else {
            (spinSpeedNorm * 0.82f).coerceIn(0f, 1f)
        }
        val activeBlurTex = if (isZooming) zoomBlurWheel else spinBlurWheel

        withTransform({
            scale(mainScale, mainScale, center)
            rotate(sample.deg, center)
        }) {
            if (blurBlend < 0.92f) {
                drawImage(
                    image = crispWheel,
                    dstOffset = topLeft,
                    dstSize = dstSize,
                    alpha = (mainAlpha * (1f - blurBlend * 0.82f)).coerceIn(0f, 1f),
                )
            }
            if (blurBlend > 0.03f) {
                drawImage(
                    image = activeBlurTex,
                    dstOffset = topLeft,
                    dstSize = dstSize,
                    alpha = (mainAlpha * blurBlend).coerceIn(0f, 1f),
                )
            }
        }
    }
}
