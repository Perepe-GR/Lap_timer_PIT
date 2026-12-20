package com.ejemplo.laptimer.engine

import kotlin.math.cos
import kotlin.math.sin

data class FusedKinematics(
    val speedKmh: Double,
    val accelMs2: Double
)

/**
 * Fusió complementària GPS + IMU (acceleròmetre longitudinal i taxa de guiñada/yaw).
 * - Autocalibra el biaix longitudinal de la IMU comparant amb dV/dt del GPS.
 * - Suavitza el retard de velocitat en receptors GPS d'1-5 Hz combinant la integració inercial.
 * - Permet estimar velocitat i desplaçament durant micro-talls entre fixes GPS (<= 1.5 s).
 */
class GpsImuFusion {
    companion object {
        private const val G_MS2 = 9.80665
        private const val MAX_ACCEL_MS2 = 25.0
        private const val MAX_PREDICT_SEC = 1.5
    }

    private var hasPrevGps = false
    private var prevGpsSpeedMs = 0.0
    private var prevGpsTimeMs = 0L
    private var fusedSpeedMs = 0.0

    private var biasLongMs2 = 0.0
    private var lastImuAccelMs2 = 0.0
    private var hasImu = false
    private var lastImuTimeNanos = 0L
    private var yawIntegralRad = 0.0

    fun onImuSample(data: ImuTelemetryData) {
        val rawMs2 = (data.gLongitudinal * G_MS2).coerceIn(-MAX_ACCEL_MS2, MAX_ACCEL_MS2)
        if (lastImuTimeNanos > 0L && data.timestampNanos > lastImuTimeNanos) {
            val dtSec = ((data.timestampNanos - lastImuTimeNanos) / 1_000_000_000.0).coerceIn(0.0, 0.2)
            yawIntegralRad += data.yawRateRadSec * dtSec
        }
        lastImuTimeNanos = data.timestampNanos
        lastImuAccelMs2 = rawMs2
        hasImu = true
    }

    fun fuseGpsFix(gpsSpeedKmh: Double, gpsTimeMs: Long): FusedKinematics {
        val gpsSpeedMs = (gpsSpeedKmh / 3.6).coerceAtLeast(0.0)
        if (!hasPrevGps || gpsTimeMs <= prevGpsTimeMs) {
            hasPrevGps = true
            prevGpsSpeedMs = gpsSpeedMs
            prevGpsTimeMs = gpsTimeMs
            fusedSpeedMs = gpsSpeedMs
            yawIntegralRad = 0.0
            return FusedKinematics(gpsSpeedKmh, correctedAccelMs2())
        }

        val dtSec = ((gpsTimeMs - prevGpsTimeMs) / 1000.0).coerceIn(0.001, 3.0)
        val gpsAccelMs2 = ((gpsSpeedMs - prevGpsSpeedMs) / dtSec).coerceIn(-MAX_ACCEL_MS2, MAX_ACCEL_MS2)

        if (hasImu) {
            val imuBiasEstimate = lastImuAccelMs2 - gpsAccelMs2
            val biasAlpha = if (gpsSpeedMs > 2.5) 0.12 else 0.05
            biasLongMs2 = (biasLongMs2 + biasAlpha * (imuBiasEstimate - biasLongMs2)).coerceIn(-6.0, 6.0)
        }

        val netAccel = if (hasImu) correctedAccelMs2() else gpsAccelMs2
        val inertialPredMs = (fusedSpeedMs + netAccel * dtSec).coerceAtLeast(0.0)

        val gpsGain = if (dtSec >= 0.5) 0.72 else 0.85
        val fused = (gpsGain * gpsSpeedMs + (1.0 - gpsGain) * inertialPredMs)
            .coerceIn((gpsSpeedMs - 2.5).coerceAtLeast(0.0), gpsSpeedMs + 2.5)

        prevGpsSpeedMs = gpsSpeedMs
        prevGpsTimeMs = gpsTimeMs
        fusedSpeedMs = fused
        yawIntegralRad = 0.0

        return FusedKinematics(fused * 3.6, netAccel)
    }

    fun predictStep(dtSecRaw: Double, headingDeg: Double): DoubleArray {
        val dt = dtSecRaw.coerceIn(0.0, MAX_PREDICT_SEC)
        val a = if (hasImu) correctedAccelMs2() else 0.0
        val v0 = fusedSpeedMs
        val vEnd = (v0 + a * dt).coerceAtLeast(0.0)
        val dist = v0 * dt + 0.5 * a * dt * dt
        val headingRad = Math.toRadians(headingDeg) + yawIntegralRad * 0.5
        return doubleArrayOf(sin(headingRad) * dist, cos(headingRad) * dist, vEnd * 3.6)
    }

    fun correctedAccelMs2(): Double =
        if (hasImu) (lastImuAccelMs2 - biasLongMs2).coerceIn(-MAX_ACCEL_MS2, MAX_ACCEL_MS2) else 0.0

    fun reset() {
        hasPrevGps = false
        prevGpsSpeedMs = 0.0
        prevGpsTimeMs = 0L
        fusedSpeedMs = 0.0
        biasLongMs2 = 0.0
        lastImuAccelMs2 = 0.0
        hasImu = false
        lastImuTimeNanos = 0L
        yawIntegralRad = 0.0
    }
}
