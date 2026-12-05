package com.phonewheel.app.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SteerMathTest {
    @Test
    fun deadzoneZeroesSmallAngles() {
        val settings = SteerSettings(lockToLockDeg = 90f, deadzoneDeg = 2f)
        assertEquals(0f, SteerMath.mapAngleToNormalized(1.5f, settings), 1e-4f)
        assertEquals(0f, SteerMath.mapAngleToNormalized(-1.9f, settings), 1e-4f)
    }

    @Test
    fun rangeAndCurveAndInvert() {
        val linear = SteerSettings(lockToLockDeg = 90f, deadzoneDeg = 0f, curveExponent = 1.0f)
        assertEquals(1f, SteerMath.mapAngleToNormalized(45f, linear), 1e-4f)
        assertEquals(0.5f, SteerMath.mapAngleToNormalized(22.5f, linear), 1e-4f)
        assertEquals(-1f, SteerMath.mapAngleToNormalized(-60f, linear), 1e-4f)

        val inverted = linear.copy(invert = true)
        assertEquals(-0.5f, SteerMath.mapAngleToNormalized(22.5f, inverted), 1e-4f)

        val curved = linear.copy(curveExponent = 2.0f)
        assertEquals(0.25f, SteerMath.mapAngleToNormalized(22.5f, curved), 1e-4f)
    }

    @Test
    fun calibrationCenterOffset() {
        val centered = SteerSettings(lockToLockDeg = 90f, deadzoneDeg = 2f, centerOffsetDeg = 12f)
        assertEquals(0f, SteerMath.mapAngleToNormalized(12f, centered), 1e-4f)
        assertEquals(1f, SteerMath.mapAngleToNormalized(57f, centered), 1e-4f)
    }

    @Test
    fun wheelPostureHoldsWhenScreenFacesUp() {
        val flatUp = SteerMath.computePostureAngleDeg(0f, 0f, 9.81f, SteerPosture.WHEEL, false)
        assertNull(flatUp)

        // Standard Android landscape upright: gravity points along +X -> 0 degrees
        val upright = SteerMath.computePostureAngleDeg(9.81f, 0f, 0f, SteerPosture.WHEEL, false)
        assertTrue(upright != null && kotlin.math.abs(upright) < 0.1f)

        // Turning clockwise 45 deg tilts -Y downward -> +45 degrees
        val right45 = SteerMath.computePostureAngleDeg(6.93f, -6.93f, 0f, SteerPosture.WHEEL, false)
        assertTrue(right45 != null && kotlin.math.abs(right45 - 45f) < 0.5f)
    }

    @Test
    fun int16Bounds() {
        assertEquals(32767, SteerMath.normalizedToInt16(1f))
        assertEquals(-32768, SteerMath.normalizedToInt16(-1f))
        assertEquals(0, SteerMath.normalizedToInt16(0f))
    }

    @Test
    fun continuousAngleUnwrapSupportsMultiTurn() {
        var angle = 170f
        angle = SteerMath.unwrapAngleDeg(angle, -175f)
        assertEquals(185f, angle, 1e-4f)
        angle = SteerMath.unwrapAngleDeg(angle, -160f)
        assertEquals(200f, angle, 1e-4f)
        angle = SteerMath.unwrapAngleDeg(angle, 175f)
        assertEquals(175f, angle, 1e-4f)
    }

    @Test
    fun pedalShapingRespectsCurveAndMaxCap() {
        assertEquals(0.8f, SteerMath.shapePedalFraction(1.0f, 1.0f, 80), 1e-4f)
        assertEquals(0.25f, SteerMath.shapePedalFraction(0.5f, 2.0f, 100), 1e-4f)
    }

    @Test
    fun lerpWhenInactiveSkipsSmoothingDuringActiveInputAndEasesOnReset() {
        // Active input jumps immediately to target with zero lag
        val active = SteerMath.lerpWhenInactive(
            current = 0.1f,
            target = 0.85f,
            isActiveInput = true,
            dtSeconds = 0.016f,
        )
        assertEquals(0.85f, active, 1e-4f)

        // Inactive reset smoothly eases toward resting value (strictly between current and target)
        val releasedStep = SteerMath.lerpWhenInactive(
            current = 0.85f,
            target = 0f,
            isActiveInput = false,
            dtSeconds = 0.016f,
            speed = 18f,
        )
        assertTrue(releasedStep > 0.1f && releasedStep < 0.85f)

        // Snaps cleanly when inside epsilon
        val snapped = SteerMath.lerpWhenInactive(
            current = 0.001f,
            target = 0f,
            isActiveInput = false,
            dtSeconds = 0.016f,
        )
        assertEquals(0f, snapped, 1e-6f)
    }

    @Test
    fun stepWheelVisualTracksCenterSmoothlyAndEasesResets() {
        var state = WheelVisualState(liveNorm = -0.12f, displayNorm = -0.12f, lastResetEpoch = 1L)

        // Sweeping steadily through center (-10 deg -> +10 deg normalized region) has monotonic steps
        val targets = listOf(-0.08f, -0.04f, -0.01f, 0.0f, 0.01f, 0.04f, 0.08f)
        var prev = state.displayNorm
        for (target in targets) {
            state = SteerMath.stepWheelVisual(state, targetNorm = target, resetEpoch = 1L, dtSeconds = 0.016f)
            assertTrue("Expected smooth positive progress past $prev -> ${state.displayNorm}", state.displayNorm > prev)
            assertEquals(0f, state.resetOffset, 1e-5f)
            prev = state.displayNorm
        }

        // Bumping resetEpoch captures offset cleanly without snapping back to 0 in one frame
        state = SteerMath.stepWheelVisual(state, targetNorm = 0f, resetEpoch = 2L, dtSeconds = 0.016f)
        assertTrue(state.displayNorm > 0.02f && state.resetOffset > 0.02f)
    }

    @Test
    fun manualGearLayoutsMapAllForwardGearsAndReverse() {
        for (mode in ManualGearCount.entries) {
            for (g in 1..mode.forwardGears) {
                assertTrue("Expected gear $g in ${mode.label}", mode.positionOf(g) != null)
            }
            assertTrue("Expected reverse gear in ${mode.label}", mode.positionOf(-1) != null)
            assertNull("Should not contain gear ${mode.forwardGears + 1}", mode.positionOf(mode.forwardGears + 1))
        }
        // Check 4-speed & 6-speed blocked upper reverse column slots
        assertNull(ManualGearCount.FOUR.gateAt(2, true))
        assertNull(ManualGearCount.SIX.gateAt(3, true))
        assertEquals(7, ManualGearCount.SEVEN.gateAt(3, true))
        assertEquals(-1, ManualGearCount.SEVEN.gateAt(3, false))
    }
}
