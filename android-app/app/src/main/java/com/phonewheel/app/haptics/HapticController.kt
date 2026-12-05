package com.phonewheel.app.haptics

import android.content.Context
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import com.phonewheel.app.input.AppSettings
import com.phonewheel.app.input.HapticStrength
import com.phonewheel.app.input.HapticType
import kotlin.math.roundToInt

/**
 * Centralized haptic feedback helper supporting configurable strength, pattern type, and full disable.
 */
class HapticController(context: Context) {
    @Suppress("DEPRECATION")
    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val mgr = context.getSystemService(Context.VIBRATOR_MANAGER_SERVICE) as? VibratorManager
        mgr?.defaultVibrator
    } else {
        context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator
    }

    @Volatile
    var settings: AppSettings = AppSettings()

    fun triggerButtonPress() = trigger(settings.hapticType, settings.hapticStrength, 1.0f)

    fun triggerButtonRelease() {
        if (settings.hapticOnRelease) {
            trigger(HapticType.TICK, settings.hapticStrength, 0.55f)
        }
    }

    fun triggerSoftLockBump() = trigger(HapticType.HEAVY, settings.hapticStrength, 0.9f)

    fun triggerUiTap() = trigger(HapticType.TICK, settings.hapticStrength, 0.7f)

    fun triggerTest(type: HapticType = settings.hapticType) =
        trigger(type, settings.hapticStrength, 1.0f)

    fun previewStrength(strength: HapticStrength) {
        if (strength == HapticStrength.OFF) return
        trigger(settings.hapticType, strength, 1.0f)
    }

    fun previewType(type: HapticType) {
        val effectiveStrength = if (settings.hapticStrength == HapticStrength.OFF) {
            HapticStrength.MEDIUM
        } else {
            settings.hapticStrength
        }
        trigger(type, effectiveStrength, 1.0f)
    }

    fun previewRelease() {
        val effectiveStrength = if (settings.hapticStrength == HapticStrength.OFF) {
            HapticStrength.MEDIUM
        } else {
            settings.hapticStrength
        }
        trigger(HapticType.TICK, effectiveStrength, 0.55f)
    }

    @Suppress("DEPRECATION")
    private fun trigger(type: HapticType, strength: HapticStrength, scaleFactor: Float) {
        val vib = vibrator ?: return
        if (!vib.hasVibrator()) return
        if (strength == HapticStrength.OFF) return

        val intensity = (strength.scale * scaleFactor).coerceIn(0.15f, 1.0f)
        val hasAmp = vib.hasAmplitudeControl()
        val amplitude = (intensity * 255f).roundToInt().coerceIn(1, 255)

        // Scale duration alongside amplitude so Light, Medium, and Strong remain distinct
        // even on Android motors that report hasAmplitudeControl() == false.
        val durationScale = 0.55f + 0.70f * intensity

        try {
            val effect = when (type) {
                HapticType.TICK -> {
                    val ms = (13f * durationScale).roundToInt().toLong().coerceIn(8L, 22L)
                    VibrationEffect.createOneShot(
                        ms,
                        if (hasAmp) amplitude else VibrationEffect.DEFAULT_AMPLITUDE,
                    )
                }
                HapticType.CLICK -> {
                    val ms = (24f * durationScale).roundToInt().toLong().coerceIn(14L, 38L)
                    VibrationEffect.createOneShot(
                        ms,
                        if (hasAmp) amplitude else VibrationEffect.DEFAULT_AMPLITUDE,
                    )
                }
                HapticType.HEAVY -> {
                    val ms = (42f * durationScale).roundToInt().toLong().coerceIn(24L, 62L)
                    VibrationEffect.createOneShot(
                        ms,
                        if (hasAmp) amplitude else VibrationEffect.DEFAULT_AMPLITUDE,
                    )
                }
                HapticType.DOUBLE -> {
                    val amp = if (hasAmp) amplitude else VibrationEffect.DEFAULT_AMPLITUDE
                    val p1 = (17f * durationScale).roundToInt().toLong().coerceIn(10L, 28L)
                    val p2 = (22f * durationScale).roundToInt().toLong().coerceIn(12L, 34L)
                    val timings = longArrayOf(0L, p1, 42L, p2)
                    val amps = intArrayOf(0, amp, 0, amp)
                    VibrationEffect.createWaveform(timings, amps, -1)
                }
            }
            vib.vibrate(effect)
        } catch (_: SecurityException) {
        }
    }
}
