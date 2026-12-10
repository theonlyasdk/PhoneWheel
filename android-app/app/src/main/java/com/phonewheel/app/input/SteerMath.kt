package com.phonewheel.app.input

import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.exp
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sqrt

enum class SteerPosture {
    WHEEL,
    FLAT,
}

enum class HapticStrength(val label: String, val scale: Float) {
    OFF("Off", 0f),
    LIGHT("Light", 0.35f),
    MEDIUM("Medium", 0.70f),
    STRONG("Strong", 1.0f),
}

enum class HapticType(val label: String) {
    TICK("Crisp Tick"),
    CLICK("Mechanical Click"),
    HEAVY("Heavy Bump"),
    DOUBLE("Double Pulse"),
}

enum class PedalWidthMode(val label: String, val widthDp: Int) {
    COMPACT("Compact", 104),
    STANDARD("Standard", 124),
    WIDE("Wide", 146),
}

enum class WheelStyle(val label: String) {
    SPORT("Detailed Vector"),
    REALISTIC("Realistic 3D"),
    MINIMAL("Simple Ring"),
}

enum class ThemeMode(val label: String, val subtitle: String) {
    SYSTEM("System", "Follow device light or dark mode"),
    DARK("Dark", "Always use dark theme"),
    LIGHT("Light", "Always use light theme"),
}

enum class GearboxMode(val label: String) {
    DCT("DCT / Sequential"),
    MANUAL("Manual (H-Shifter)"),
}

enum class ManualGearCount(val forwardGears: Int, val label: String) {
    FOUR(4, "4-Speed (+ R)"),
    FIVE(5, "5-Speed (+ R)"),
    SIX(6, "6-Speed (+ R)"),
    SEVEN(7, "7-Speed (+ R)"),
    EIGHT(8, "8-Speed (+ R)"),
    ;

    val columnCount: Int
        get() = when (this) {
            FOUR, FIVE -> 3
            SIX, SEVEN -> 4
            EIGHT -> 5
        }

    fun gateAt(col: Int, isTop: Boolean): Int? = when (this) {
        FOUR -> when (col) {
            0 -> if (isTop) 1 else 2
            1 -> if (isTop) 3 else 4
            2 -> if (isTop) null else -1
            else -> null
        }
        FIVE -> when (col) {
            0 -> if (isTop) 1 else 2
            1 -> if (isTop) 3 else 4
            2 -> if (isTop) 5 else -1
            else -> null
        }
        SIX -> when (col) {
            0 -> if (isTop) 1 else 2
            1 -> if (isTop) 3 else 4
            2 -> if (isTop) 5 else 6
            3 -> if (isTop) null else -1
            else -> null
        }
        SEVEN -> when (col) {
            0 -> if (isTop) 1 else 2
            1 -> if (isTop) 3 else 4
            2 -> if (isTop) 5 else 6
            3 -> if (isTop) 7 else -1
            else -> null
        }
        EIGHT -> when (col) {
            0 -> if (isTop) 1 else 2
            1 -> if (isTop) 3 else 4
            2 -> if (isTop) 5 else 6
            3 -> if (isTop) 7 else 8
            4 -> if (isTop) null else -1
            else -> null
        }
    }

    fun positionOf(gear: Int): Pair<Int, Boolean>? {
        for (c in 0 until columnCount) {
            if (gateAt(c, true) == gear) return c to true
            if (gateAt(c, false) == gear) return c to false
        }
        return null
    }
}

data class WheelVisualState(
    val liveNorm: Float = 0f,
    val resetOffset: Float = 0f,
    val displayNorm: Float = 0f,
    val lastResetEpoch: Long = 0L,
)

data class SteerSettings(
    val posture: SteerPosture = SteerPosture.WHEEL,
    val lockToLockDeg: Float = 180f,
    val deadzoneDeg: Float = 1.5f,
    val curveExponent: Float = 1.0f,
    val smoothingAlpha: Float = 0.15f,
    val velocityAdaptiveSmoothing: Boolean = true,
    val invert: Boolean = false,
    val flipLandscape: Boolean = false,
    val centerOffsetDeg: Float = 0f,
    val fullLockHapticBump: Boolean = true,
)

data class AppSettings(
    val hapticStrength: HapticStrength = HapticStrength.MEDIUM,
    val hapticType: HapticType = HapticType.CLICK,
    val hapticOnRelease: Boolean = false,
    val pedalCurveExponent: Float = 1.0f,
    val maxGasPercent: Int = 100,
    val swapPedals: Boolean = false,
    val autoClutchOnShift: Boolean = false,
    val exitHoldConfirm: Boolean = true,
    val wheelStyle: WheelStyle = WheelStyle.SPORT,
    val showTelemetryBar: Boolean = true,
    val showDegreeReadout: Boolean = true,
    val pedalWidth: PedalWidthMode = PedalWidthMode.STANDARD,
    val sendRateHz: Int = 100,
    val volumeKeyRecenter: Boolean = true,
    val gearboxMode: GearboxMode = GearboxMode.DCT,
    val manualGearCount: ManualGearCount = ManualGearCount.SIX,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
)

object SteerMath {
    private const val RAD_TO_DEG = (180.0 / Math.PI).toFloat()
    private const val MIN_PLANE_GRAVITY = 1.8f

    /**
     * Compute steering angle in degrees [-180, 180] from gravity vector (m/s^2).
     * Returns null when screen faces too flat in WHEEL posture so caller can hold last angle.
     */
    fun computePostureAngleDeg(
        gx: Float,
        gy: Float,
        gz: Float,
        posture: SteerPosture,
        flipLandscape: Boolean,
    ): Float? {
        val signFlip = if (flipLandscape) -1f else 1f
        return when (posture) {
            SteerPosture.WHEEL -> {
                val planeMag = sqrt(gx * gx + gy * gy)
                if (planeMag < MIN_PLANE_GRAVITY) {
                    null
                } else {
                    // Standard landscape upright: gravity points along +X (bottom of screen in landscape),
                    // and clockwise steering lifts +Y so -gy becomes positive.
                    val downX = gx * signFlip
                    val sideY = -gy * signFlip
                    atan2(sideY, downX) * RAD_TO_DEG
                }
            }
            SteerPosture.FLAT -> {
                val planeMag = sqrt(gy * gy + gz * gz)
                if (planeMag < MIN_PLANE_GRAVITY) {
                    null
                } else {
                    atan2(gy * signFlip, gz) * RAD_TO_DEG
                }
            }
        }
    }

    /** Wrap an angle difference into [-180, 180]. */
    fun wrapDeltaDeg(angleDeg: Float): Float {
        var d = angleDeg % 360f
        if (d > 180f) d -= 360f
        if (d < -180f) d += 360f
        return d
    }

    /**
     * Unwrap a new wrapped angle [-180, 180] relative to an existing continuous unwrapped angle.
     * Enables smooth multi-turn steering past +-180 degrees up to +-540 degrees without flips.
     */
    fun unwrapAngleDeg(prevContinuousDeg: Float, newWrappedDeg: Float): Float {
        val delta = wrapDeltaDeg(newWrappedDeg - prevContinuousDeg)
        return (prevContinuousDeg + delta).coerceIn(-540f, 540f)
    }

    /** Map continuous raw angle (deg) to normalized steering [-1.0, 1.0]. */
    fun mapAngleToNormalized(rawAngleDeg: Float, settings: SteerSettings): Float {
        val centered = rawAngleDeg - settings.centerOffsetDeg
        val halfRange = (settings.lockToLockDeg.coerceIn(40f, 900f)) / 2f
        val deadzone = settings.deadzoneDeg.coerceIn(0f, halfRange * 0.5f)

        val absDeg = abs(centered)
        if (absDeg <= deadzone) {
            return 0f
        }

        val effectiveSpan = (halfRange - deadzone).coerceAtLeast(1f)
        val linear = ((absDeg - deadzone) / effectiveSpan).coerceIn(0f, 1f)
        val curved = linear.pow(settings.curveExponent.coerceIn(0.5f, 3.0f))
        val signed = curved * sign(centered)
        return if (settings.invert) -signed else signed
    }

    /** Apply response curve and cap to a raw pedal fraction [0.0, 1.0]. */
    fun shapePedalFraction(rawFraction: Float, curveExponent: Float, maxPercent: Int): Float {
        val clamped = rawFraction.coerceIn(0f, 1f)
        val curved = clamped.pow(curveExponent.coerceIn(0.5f, 2.5f))
        val cap = (maxPercent.coerceIn(30, 100)) / 100f
        return (curved * cap).coerceIn(0f, 1f)
    }

    /** Convert normalized [-1.0, 1.0] steering to signed 16-bit integer [-32768, 32767]. */
    fun normalizedToInt16(normalized: Float): Int {
        val clamped = normalized.coerceIn(-1f, 1f)
        return if (clamped >= 0f) {
            (clamped * 32767f).roundToInt().coerceIn(0, 32767)
        } else {
            (clamped * 32768f).roundToInt().coerceIn(-32768, 0)
        }
    }

    /**
     * Frame-rate independent easing for UI controls returning to their resting value.
     * While [isActiveInput] is true (actively steering or dragging), returns [target] directly
     * to avoid introducing any input lag.
     */
    fun lerpWhenInactive(
        current: Float,
        target: Float,
        isActiveInput: Boolean,
        dtSeconds: Float,
        speed: Float = 16f,
        snapEpsilon: Float = 0.002f,
    ): Float {
        if (isActiveInput) return target
        val diff = target - current
        if (abs(diff) <= snapEpsilon) return target
        val alpha = (1f - exp(-speed * dtSeconds.coerceIn(0.001f, 0.05f))).coerceIn(0f, 1f)
        val next = current + diff * alpha
        return if (abs(target - next) <= snapEpsilon) target else next
    }

    /**
     * Advance the UI steering display uniformly across [-1, 1] without any center-zone cutoff
     * or threshold snapping, while smoothly gliding explicit recenter resets via an additive offset.
     */
    fun stepWheelVisual(
        state: WheelVisualState,
        targetNorm: Float,
        resetEpoch: Long,
        dtSeconds: Float,
    ): WheelVisualState {
        val nextOffsetBase = if (resetEpoch != state.lastResetEpoch) {
            (state.displayNorm - targetNorm).coerceIn(-2f, 2f)
        } else {
            state.resetOffset
        }
        val nextLive = lerpWhenInactive(
            current = state.liveNorm,
            target = targetNorm,
            isActiveInput = false,
            dtSeconds = dtSeconds,
            speed = 48f,
            snapEpsilon = 0.0002f,
        )
        val nextOffset = lerpWhenInactive(
            current = nextOffsetBase,
            target = 0f,
            isActiveInput = false,
            dtSeconds = dtSeconds,
            speed = 11f,
            snapEpsilon = 0.0008f,
        )
        return WheelVisualState(
            liveNorm = nextLive,
            resetOffset = nextOffset,
            displayNorm = (nextLive + nextOffset).coerceIn(-1f, 1f),
            lastResetEpoch = resetEpoch,
        )
    }
}
