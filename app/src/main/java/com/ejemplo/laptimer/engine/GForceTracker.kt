package com.ejemplo.laptimer.engine

import java.util.concurrent.atomic.AtomicReference
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.sqrt

/**
 * Pure-Kotlin 3D IMU calibration + vehicle-frame projection for a horizontal landscape mount.
 * Up u = rotation-vector row R[6..8] (low-pass gravity fallback); a_lin = raw - G*u. Forward f_hat
 * projects the back normal (0, 0, -1) onto the plane perpendicular to u (screen-top fallback for
 * the display rotation when flat), right r_hat = f_hat x u. The three G axes are IIR filtered.
 * Auto zero-calibration at rest (speed < 2 km/h, |yaw| < 0.08 rad/s, low variance for 0.8 s):
 * averages 25 samples into (tareLat, tareLong, tareVert) + calGravity; re-arms only when the
 * vehicle is stationary and the mount rotated > 15 deg. No Android imports (JVM testable).
 */
class GForceTracker(
    cutoffHz: Float = ExponentialIirLowPassFilter.DEFAULT_CUTOFF_HZ,
    private val onTelemetry: (ImuTelemetryData) -> Unit
) {
    companion object {
        const val GRAVITY_EARTH = 9.80665f
        /** Mirrors android.view.Surface.ROTATION_* (no Android imports here). */
        const val ROTATION_0 = 0; const val ROTATION_90 = 1; const val ROTATION_180 = 2; const val ROTATION_270 = 3
        private const val CALIBRATION_SAMPLES = 25; private const val VARIANCE_WINDOW = 20
        private const val REST_HOLD_SECONDS = 0.8f; private const val REST_SPEED_KMH = 2.0
        private const val REST_YAW_RAD_S = 0.08f; private const val REST_VARIANCE_MAX = 0.01f
        private const val MOUNT_ROTATION_DEG = 15f; private const val FLAT_UP_Z = 0.92f
        private const val GRAVITY_ALPHA = 0.05f
    }

    private val rot = FloatArray(9); private var hasRot = false
    private val gravityDev = FloatArray(3); private var hasGravity = false
    private val uDev = FloatArray(3); private val fwd = FloatArray(3); private val right = FloatArray(3)
    private val filterLong = ExponentialIirLowPassFilter(cutoffHz)
    private val filterLat = ExponentialIirLowPassFilter(cutoffHz)
    private val filterVert = ExponentialIirLowPassFilter(cutoffHz)
    private val accelWindow = FloatArray(VARIANCE_WINDOW); private var accelIdx = 0; private var accelCount = 0
    @Volatile private var gpsSpeedKmh = 0.0; @Volatile private var displayRotation = ROTATION_0
    @Volatile private var yawRate = 0f
    @Volatile private var tareLat = 0f; @Volatile private var tareLong = 0f; @Volatile private var tareVert = 0f
    @Volatile private var autoCalibrated = false; @Volatile private var calibrating = false
    private var calCount = 0; private val calSum = FloatArray(3); private val calSumU = FloatArray(3)
    private val calGravity = FloatArray(3); private var restTimer = 0f
    private var lastTimestampNanos = 0L
    private val latestTelemetry = AtomicReference(ImuTelemetryData())

    /** [rotation] uses the ROTATION_* constants (same values as Surface.ROTATION_*). */
    fun setDisplayRotation(rotation: Int) { if (rotation in ROTATION_0..ROTATION_270) displayRotation = rotation }
    fun setCutoffFrequency(hz: Float) { filterLong.cutoffHz = hz; filterLat.cutoffHz = hz; filterVert.cutoffHz = hz }
    /** Current GPS speed in km/h (0.0 when there is no fix yet). Drives the auto-calibration. */
    fun onGpsSpeed(speedKmh: Double) { gpsSpeedKmh = speedKmh }
    /** Forces an immediate 25-sample zero calibration, regardless of the resting conditions. */
    @Synchronized fun calibrateZero() { startCalibration() }

    @Synchronized
    fun resetCalibration() {
        calibrating = false; autoCalibrated = false; restTimer = 0f
        tareLat = 0f; tareLong = 0f; tareVert = 0f; calGravity[0] = 0f; calGravity[1] = 0f; calGravity[2] = 0f
        filterLong.reset(); filterLat.reset(); filterVert.reset(); accelIdx = 0; accelCount = 0
    }

    /** Row-major 3x3 device->earth matrix from SensorManager.getRotationMatrixFromVector. */
    @Synchronized fun onRotationMatrix(matrix: FloatArray) {
        if (matrix.size >= 9) { System.arraycopy(matrix, 0, rot, 0, 9); hasRot = true }
    }

    @Synchronized fun onGyroscope(values: FloatArray) {
        if (values.size >= 3) yawRate = if (hasRot) -(rot[6] * values[0] + rot[7] * values[1] + rot[8] * values[2]) else -values[2]
    }

    fun getLatestTelemetry(): ImuTelemetryData = latestTelemetry.get()

    @Synchronized
    fun onAccelerometer(values: FloatArray, timestampNanos: Long) {
        if (values.size < 3) return
        val dt = computeDeltaSec(timestampNanos)
        val rawX = values[0]; val rawY = values[1]; val rawZ = values[2]
        val magG = sqrt(rawX * rawX + rawY * rawY + rawZ * rawZ) / GRAVITY_EARTH
        updateUpVector(rawX, rawY, rawZ)
        updateVehicleAxes()
        val linX = rawX - GRAVITY_EARTH * uDev[0]
        val linY = rawY - GRAVITY_EARTH * uDev[1]
        val linZ = rawZ - GRAVITY_EARTH * uDev[2]
        val fLong = filterLong.filter((linX * fwd[0] + linY * fwd[1] + linZ * fwd[2]) / GRAVITY_EARTH, dt)
        val fLat = filterLat.filter((linX * right[0] + linY * right[1] + linZ * right[2]) / GRAVITY_EARTH, dt)
        val fVert = filterVert.filter((linX * uDev[0] + linY * uDev[1] + linZ * uDev[2]) / GRAVITY_EARTH, dt)
        if (calibrating) { accumulateCalibration(fLong, fLat, fVert); return }
        updateAutoCalibration(dt, updateVariance(magG))
        if (calibrating) return
        val data = ImuTelemetryData(timestampNanos, fLong - tareLong, fLat - tareLat, fVert - tareVert, yawRate)
        latestTelemetry.set(data)
        onTelemetry(data)
    }

    private fun updateUpVector(rawX: Float, rawY: Float, rawZ: Float) {
        if (hasRot) {
            uDev[0] = rot[6]; uDev[1] = rot[7]; uDev[2] = rot[8]
        } else {
            if (!hasGravity) { gravityDev[0] = rawX; gravityDev[1] = rawY; gravityDev[2] = rawZ; hasGravity = true }
            gravityDev[0] += GRAVITY_ALPHA * (rawX - gravityDev[0])
            gravityDev[1] += GRAVITY_ALPHA * (rawY - gravityDev[1])
            gravityDev[2] += GRAVITY_ALPHA * (rawZ - gravityDev[2])
            uDev[0] = gravityDev[0]; uDev[1] = gravityDev[1]; uDev[2] = gravityDev[2]
        }
        val len = sqrt(uDev[0] * uDev[0] + uDev[1] * uDev[1] + uDev[2] * uDev[2])
        if (len > 1e-4f) { uDev[0] /= len; uDev[1] /= len; uDev[2] /= len }
        else { uDev[0] = 0f; uDev[1] = 0f; uDev[2] = 1f }
    }

    private fun updateVehicleAxes() {
        val ux = uDev[0]; val uy = uDev[1]; val uz = uDev[2]
        var fx = 0f; var fy = 0f; var fz = 0f
        if (abs(uz) > FLAT_UP_Z) {
            when (displayRotation) {
                ROTATION_90 -> { fx = 1f; fy = 0f }
                ROTATION_270 -> { fx = -1f; fy = 0f }
                ROTATION_180 -> { fx = 0f; fy = -1f }
                else -> { fx = 0f; fy = 1f }
            }
            fz = 0f
            val dot = fx * ux + fy * uy
            fx -= dot * ux; fy -= dot * uy; fz -= dot * uz
        } else {
            fx = uz * ux; fy = uz * uy; fz = uz * uz - 1f
        }
        var len = sqrt(fx * fx + fy * fy + fz * fz)
        if (len < 1e-4f) { fx = 1f; fy = 0f; fz = 0f; len = 1f }
        fwd[0] = fx / len; fwd[1] = fy / len; fwd[2] = fz / len
        right[0] = fwd[1] * uz - fwd[2] * uy
        right[1] = fwd[2] * ux - fwd[0] * uz
        right[2] = fwd[0] * uy - fwd[1] * ux
        val rlen = sqrt(right[0] * right[0] + right[1] * right[1] + right[2] * right[2])
        if (rlen > 1e-4f) { right[0] /= rlen; right[1] /= rlen; right[2] /= rlen }
    }

    private fun updateVariance(magG: Float): Float {
        accelWindow[accelIdx] = magG; accelIdx = (accelIdx + 1) % accelWindow.size
        if (accelCount < accelWindow.size) accelCount++
        var sum = 0f; for (i in 0 until accelCount) sum += accelWindow[i]
        val mean = sum / accelCount; var sq = 0f
        for (i in 0 until accelCount) { val d = accelWindow[i] - mean; sq += d * d }
        return sq / accelCount
    }

    private fun updateAutoCalibration(dt: Float, variance: Float) {
        val stationary = gpsSpeedKmh < REST_SPEED_KMH && abs(yawRate) < REST_YAW_RAD_S && variance < REST_VARIANCE_MAX
        if (!stationary) { restTimer = 0f; return }
        restTimer += dt
        if (restTimer < REST_HOLD_SECONDS) return
        if (autoCalibrated && angleDeg(calGravity) <= MOUNT_ROTATION_DEG) return
        startCalibration()
    }

    private fun startCalibration() {
        calibrating = true; calCount = 0; restTimer = 0f
        calSum[0] = 0f; calSum[1] = 0f; calSum[2] = 0f; calSumU[0] = 0f; calSumU[1] = 0f; calSumU[2] = 0f
    }

    private fun accumulateCalibration(long: Float, lat: Float, vert: Float) {
        calSum[0] += long; calSum[1] += lat; calSum[2] += vert
        calSumU[0] += uDev[0]; calSumU[1] += uDev[1]; calSumU[2] += uDev[2]
        calCount++
        if (calCount < CALIBRATION_SAMPLES) return
        val n = calCount.toFloat()
        tareLong = calSum[0] / n; tareLat = calSum[1] / n; tareVert = calSum[2] / n
        val gx = calSumU[0] / n; val gy = calSumU[1] / n; val gz = calSumU[2] / n
        val glen = sqrt(gx * gx + gy * gy + gz * gz)
        if (glen > 1e-4f) { calGravity[0] = gx / glen; calGravity[1] = gy / glen; calGravity[2] = gz / glen }
        autoCalibrated = true; calibrating = false; calCount = 0
    }

    private fun angleDeg(cal: FloatArray): Float = Math.toDegrees(
        acos((uDev[0] * cal[0] + uDev[1] * cal[1] + uDev[2] * cal[2]).coerceIn(-1f, 1f)).toDouble()
    ).toFloat()
    private fun computeDeltaSec(timestampNanos: Long): Float {
        val dt = if (lastTimestampNanos > 0L) (timestampNanos - lastTimestampNanos) / 1_000_000_000.0f else 0.02f
        lastTimestampNanos = timestampNanos; return dt
    }
}
