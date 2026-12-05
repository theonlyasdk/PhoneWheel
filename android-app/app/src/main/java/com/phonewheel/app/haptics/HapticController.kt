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

    /** Crisp micro-detent as the H-shifter glides across neutral gate columns. */
    @Suppress("DEPRECATION")
    fun triggerShiftGateRail() {
        val vib = vibrator ?: return
        if (!vib.hasVibrator()) return
        val strength = settings.hapticStrength
        if (strength == HapticStrength.OFF) return
        val intensity = (strength.scale * 0.55f).coerceIn(0.2f, 0.85f)
        val amp = if (vib.hasAmplitudeControl()) (intensity * 255f).roundToInt().coerceIn(30, 220) else VibrationEffect.DEFAULT_AMPLITUDE
        val ms = (8f + 5f * intensity).roundToInt().toLong()
        try {
            vib.vibrate(VibrationEffect.createOneShot(ms, amp))
        } catch (_: SecurityException) {
        }
    }

    /** Mechanical spring release tick when pulling a latched gear back into Neutral. */
    @Suppress("DEPRECATION")
    fun triggerShiftNeutralRelease() {
        val vib = vibrator ?: return
        if (!vib.hasVibrator()) return
        val strength = settings.hapticStrength
        if (strength == HapticStrength.OFF) return
        val intensity = (strength.scale * 0.72f).coerceIn(0.25f, 0.95f)
        val amp = if (vib.hasAmplitudeControl()) (intensity * 255f).roundToInt().coerceIn(45, 240) else VibrationEffect.DEFAULT_AMPLITUDE
        val ms = (11f + 7f * intensity).roundToInt().toLong()
        try {
            vib.vibrate(VibrationEffect.createOneShot(ms, amp))
        } catch (_: SecurityException) {
        }
    }

    /** Multi-stage synchro bite + heavy mechanical lock clunk when slotting into gear (or R lockout). */
    @Suppress("DEPRECATION")
    fun triggerShiftGateEngage(isReverse: Boolean) {
        val vib = vibrator ?: return
        if (!vib.hasVibrator()) return
        val strength = settings.hapticStrength
        if (strength == HapticStrength.OFF) return
        val hasAmp = vib.hasAmplitudeControl()
        val fullScale = strength.scale.coerceIn(0.30f, 1.0f)
        val preAmp = if (hasAmp) (fullScale * 0.48f * 255f).roundToInt().coerceIn(40, 210) else VibrationEffect.DEFAULT_AMPLITUDE
        val lockAmp = if (hasAmp) (fullScale * 255f).roundToInt().coerceIn(90, 255) else VibrationEffect.DEFAULT_AMPLITUDE
        val durScale = 0.70f + 0.45f * fullScale

        try {
            val effect = if (isReverse) {
                // Reverse gate: crisp lockout micro-tap -> pause -> firm reverse lock
                val p1 = (10f * durScale).roundToInt().toLong().coerceIn(7L, 16L)
                val p2 = (12f * durScale).roundToInt().toLong().coerceIn(8L, 18L)
                val p3 = (32f * durScale).roundToInt().toLong().coerceIn(22L, 48L)
                VibrationEffect.createWaveform(
                    longArrayOf(0L, p1, 16L, p2, 22L, p3),
                    intArrayOf(0, preAmp, 0, preAmp, 0, lockAmp),
                    -1,
                )
            } else {
                // Forward gear: synchro collar resistance -> gap -> solid gate lock
                val p1 = (11f * durScale).roundToInt().toLong().coerceIn(8L, 18L)
                val p2 = (28f * durScale).roundToInt().toLong().coerceIn(18L, 42L)
                VibrationEffect.createWaveform(
                    longArrayOf(0L, p1, 18L, p2),
                    intArrayOf(0, preAmp, 0, lockAmp),
                    -1,
                )
            }
            vib.vibrate(effect)
        } catch (_: SecurityException) {
        }
    }

    /** Muted dead-stop bump when pushing into a blocked empty gate slot. */
    @Suppress("DEPRECATION")
    fun triggerShiftBlocked() {
        val vib = vibrator ?: return
        if (!vib.hasVibrator()) return
        val strength = settings.hapticStrength
        if (strength == HapticStrength.OFF) return
        val amp = if (vib.hasAmplitudeControl()) (strength.scale * 0.35f * 255f).roundToInt().coerceIn(30, 120) else VibrationEffect.DEFAULT_AMPLITUDE
        try {
            vib.vibrate(VibrationEffect.createOneShot(18L, amp))
        } catch (_: SecurityException) {
        }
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
