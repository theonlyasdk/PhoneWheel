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

    fun triggerButtonPress() = trigger(settings.hapticType, 1.0f)

    fun triggerButtonRelease() {
        if (settings.hapticOnRelease) {
            trigger(HapticType.TICK, 0.55f)
        }
    }

    fun triggerSoftLockBump() = trigger(HapticType.HEAVY, 0.9f)

    fun triggerUiTap() = trigger(HapticType.TICK, 0.7f)

    fun triggerTest(type: HapticType = settings.hapticType) = trigger(type, 1.0f)

    @Suppress("DEPRECATION")
    private fun trigger(type: HapticType, scaleFactor: Float) {
        val vib = vibrator ?: return
        if (!vib.hasVibrator()) return
        val strength = settings.hapticStrength
        if (strength == HapticStrength.OFF) return

        val intensity = (strength.scale * scaleFactor).coerceIn(0.1f, 1.0f)
        val amplitude = (intensity * 255f).roundToInt().coerceIn(1, 255)

        try {
            val effect = when (type) {
                HapticType.TICK -> {
                    if (vib.hasAmplitudeControl()) {
                        VibrationEffect.createOneShot((10L + (10L * intensity).toLong()), amplitude)
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        VibrationEffect.createPredefined(VibrationEffect.EFFECT_TICK)
                    } else {
                        VibrationEffect.createOneShot(14L, VibrationEffect.DEFAULT_AMPLITUDE)
                    }
                }
                HapticType.CLICK -> {
                    if (vib.hasAmplitudeControl()) {
                        VibrationEffect.createOneShot((18L + (14L * intensity).toLong()), amplitude)
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        VibrationEffect.createPredefined(VibrationEffect.EFFECT_CLICK)
                    } else {
                        VibrationEffect.createOneShot(22L, VibrationEffect.DEFAULT_AMPLITUDE)
                    }
                }
                HapticType.HEAVY -> {
                    if (vib.hasAmplitudeControl()) {
                        VibrationEffect.createOneShot((28L + (22L * intensity).toLong()), amplitude)
                    } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        VibrationEffect.createPredefined(VibrationEffect.EFFECT_HEAVY_CLICK)
                    } else {
                        VibrationEffect.createOneShot(36L, VibrationEffect.DEFAULT_AMPLITUDE)
                    }
                }
                HapticType.DOUBLE -> {
                    val amp = if (vib.hasAmplitudeControl()) amplitude else VibrationEffect.DEFAULT_AMPLITUDE
                    val timings = longArrayOf(0L, 18L, 38L, 22L)
                    val amps = intArrayOf(0, amp, 0, amp)
                    VibrationEffect.createWaveform(timings, amps, -1)
                }
            }
            vib.vibrate(effect)
        } catch (_: SecurityException) {
        }
    }
}
