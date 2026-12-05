package com.phonewheel.app.sensor

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import com.phonewheel.app.haptics.HapticController
import com.phonewheel.app.input.SteerMath
import com.phonewheel.app.state.WheelStateHolder
import kotlin.math.abs
import kotlin.math.pow

/**
 * Reads device orientation at ~200 Hz (5,000 us) with continuous multi-turn angle unwrapping
 * and velocity-adaptive smoothing, writing steering directly into WheelStateHolder.
 */
class SteerSensorManager(
    context: Context,
    private val stateHolder: WheelStateHolder,
    private val haptics: HapticController,
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private var activeSensor: Sensor? = null
    private var activeType: Int = 0

    private val rotationMatrix = FloatArray(9)
    private val accelLP = FloatArray(3)
    private var hasAccelLP = false

    private var hasContinuousAngle = false
    private var continuousRawDeg = 0f
    private var smoothedNorm = 0f
    private var wasAtFullLock = false
    private var lastSensorTimestampNs = 0L

    val sensorName: String
        get() = activeSensor?.name ?: "None"

    fun start(): Boolean {
        stop()
        val gravity = sensorManager.getDefaultSensor(Sensor.TYPE_GRAVITY)
        val gameRot = sensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
        val accel = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)

        val chosen = gravity ?: gameRot ?: accel ?: return false
        activeSensor = chosen
        activeType = chosen.type
        hasAccelLP = false
        hasContinuousAngle = false
        smoothedNorm = stateHolder.steerNormalized
        wasAtFullLock = false
        lastSensorTimestampNs = 0L

        // 5,000 us (200 Hz max allowed without HIGH_SAMPLING_RATE_SENSORS) gives ultra-smooth motion
        return sensorManager.registerListener(this, chosen, 5_000)
    }

    fun stop() {
        sensorManager.unregisterListener(this)
        activeSensor = null
        activeType = 0
        hasContinuousAngle = false
    }

    fun resetUnwrapToCurrent(): Float {
        val current = stateHolder.lastRawAngleDeg
        val wrapped = SteerMath.wrapDeltaDeg(current)
        continuousRawDeg = wrapped
        return wrapped
    }

    override fun onSensorChanged(event: SensorEvent) {
        val gx: Float
        val gy: Float
        val gz: Float

        when (activeType) {
            Sensor.TYPE_GRAVITY -> {
                gx = event.values[0]
                gy = event.values[1]
                gz = event.values[2]
            }
            Sensor.TYPE_GAME_ROTATION_VECTOR -> {
                SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                gx = rotationMatrix[6] * SensorManager.GRAVITY_EARTH
                gy = rotationMatrix[7] * SensorManager.GRAVITY_EARTH
                gz = rotationMatrix[8] * SensorManager.GRAVITY_EARTH
            }
            else -> {
                val alpha = 0.2f
                if (!hasAccelLP) {
                    accelLP[0] = event.values[0]
                    accelLP[1] = event.values[1]
                    accelLP[2] = event.values[2]
                    hasAccelLP = true
                } else {
                    accelLP[0] += alpha * (event.values[0] - accelLP[0])
                    accelLP[1] += alpha * (event.values[1] - accelLP[1])
                    accelLP[2] += alpha * (event.values[2] - accelLP[2])
                }
                gx = accelLP[0]
                gy = accelLP[1]
                gz = accelLP[2]
            }
        }

        val settings = stateHolder.steerSettings
        val wrappedDeg = SteerMath.computePostureAngleDeg(
            gx = gx,
            gy = gy,
            gz = gz,
            posture = settings.posture,
            flipLandscape = settings.flipLandscape,
        ) ?: return

        continuousRawDeg = if (!hasContinuousAngle) {
            hasContinuousAngle = true
            SteerMath.unwrapAngleDeg(settings.centerOffsetDeg, wrappedDeg)
        } else {
            SteerMath.unwrapAngleDeg(continuousRawDeg, wrappedDeg)
        }

        stateHolder.lastRawAngleDeg = continuousRawDeg
        val targetNorm = SteerMath.mapAngleToNormalized(continuousRawDeg, settings)

        val dtSec = if (lastSensorTimestampNs == 0L || event.timestamp <= lastSensorTimestampNs) {
            0.005f
        } else {
            ((event.timestamp - lastSensorTimestampNs) / 1_000_000_000f).coerceIn(0.001f, 0.05f)
        }
        lastSensorTimestampNs = event.timestamp

        val baseSmooth = settings.smoothingAlpha.coerceIn(0f, 0.85f)
        val effectiveSmooth = if (settings.velocityAdaptiveSmoothing && baseSmooth > 0.01f) {
            // Fast movements reduce smoothing for crisp counter-steering; slow movements stay uniform
            val delta = abs(targetNorm - smoothedNorm)
            (baseSmooth * (1f - (delta * 5f).coerceIn(0f, 0.85f))).coerceIn(0f, 0.85f)
        } else {
            baseSmooth
        }

        // Normalize per-sample smoothing to a 200 Hz baseline so variable sensor rates stay linear
        smoothedNorm = if (effectiveSmooth <= 0.005f) {
            targetNorm
        } else {
            val steps = (dtSec * 200f).coerceIn(0.25f, 4.0f)
            val timeCorrectedRetention = effectiveSmooth.toDouble().pow(steps.toDouble()).toFloat()
            smoothedNorm * timeCorrectedRetention + targetNorm * (1f - timeCorrectedRetention)
        }

        val atFullLock = abs(smoothedNorm) >= 0.992f
        if (atFullLock && !wasAtFullLock && settings.fullLockHapticBump) {
            haptics.triggerSoftLockBump()
        }
        wasAtFullLock = atFullLock

        stateHolder.steerNormalized = smoothedNorm
        stateHolder.steerInt16.set(SteerMath.normalizedToInt16(smoothedNorm))
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
}
