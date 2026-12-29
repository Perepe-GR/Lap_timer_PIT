package com.ejemplo.laptimer.engine

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.Handler
import android.os.HandlerThread

/**
 * Android sensor plumbing: registers accelerometer, rotation vector and gyroscope on a
 * dedicated background thread and forwards raw events to [GForceTracker], which owns the
 * automatic zero calibration, gravity compensation, filtering and vehicle-frame projection.
 */
class ImuSensorManager(
    context: Context,
    cutoffHz: Float = ExponentialIirLowPassFilter.DEFAULT_CUTOFF_HZ,
    private val onTelemetryData: (ImuTelemetryData) -> Unit
) : SensorEventListener {

    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
    private val accelSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
    private val rotVectorSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
    private val gyroSensor: Sensor? = sensorManager.getDefaultSensor(Sensor.TYPE_GYROSCOPE)

    private val tracker = GForceTracker(cutoffHz) { data ->
        updateLapPeaks(data)
        onTelemetryData(data)
    }
    private val rotationMatrix = FloatArray(9)

    @Volatile private var lapYawMaxRadSec = 0f
    @Volatile private var lapLatMaxG = 0f
    @Volatile private var lapLongMaxG = 0f

    private var sensorThread: HandlerThread? = null
    private var sensorHandler: Handler? = null

    /** O(1) per-sample peak tracking (no allocations) for the per-lap IMU summary. */
    private fun updateLapPeaks(data: ImuTelemetryData) {
        val yaw = kotlin.math.abs(data.yawRateRadSec)
        val lat = kotlin.math.abs(data.gLateral)
        val lon = kotlin.math.abs(data.gLongitudinal)
        if (yaw > lapYawMaxRadSec) lapYawMaxRadSec = yaw
        if (lat > lapLatMaxG) lapLatMaxG = lat
        if (lon > lapLongMaxG) lapLongMaxG = lon
    }

    /** Returns the lap IMU peaks ("yawMax=deg/s,latMax=G,longMax=G") and resets them. */
    @Synchronized
    fun consumeLapImuSummary(): String {
        val yawDeg = Math.toDegrees(lapYawMaxRadSec.toDouble())
        val summary = String.format(
            java.util.Locale.US, "yawMax=%.1f,latMax=%.2f,longMax=%.2f",
            yawDeg, lapLatMaxG, lapLongMaxG
        )
        lapYawMaxRadSec = 0f; lapLatMaxG = 0f; lapLongMaxG = 0f
        return summary
    }

    /** Idempotent: safe to call from onCreate and onResume. */
    @Synchronized
    fun start(): Boolean {
        if (sensorThread != null) return true
        if (accelSensor == null) return false

        val thread = HandlerThread("ImuSensorThread").apply { start() }
        sensorThread = thread
        val handler = Handler(thread.looper)
        sensorHandler = handler

        val accelRegistered = sensorManager.registerListener(
            this, accelSensor, SensorManager.SENSOR_DELAY_GAME, handler
        )
        rotVectorSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME, handler)
        }
        gyroSensor?.let {
            sensorManager.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME, handler)
        }
        return accelRegistered
    }

    /** Idempotent: safe to call from onPause and onDestroy. */
    @Synchronized
    fun stop() {
        val thread = sensorThread ?: return
        try {
            sensorManager.unregisterListener(this)
        } catch (_: Exception) {
        }
        thread.quitSafely()
        sensorThread = null
        sensorHandler = null
    }

    fun setCutoffFrequency(cutoffHz: Float) = tracker.setCutoffFrequency(cutoffHz)

    /** [rotation] uses GForceTracker.ROTATION_* (same values as Surface.ROTATION_*). */
    fun setDisplayRotation(rotation: Int) = tracker.setDisplayRotation(rotation)

    /** GPS speed in km/h (0.0 when there is no fix yet). Feeds the automatic rest calibration. */
    fun onGpsSpeed(speedKmh: Double) = tracker.onGpsSpeed(speedKmh)

    /** Captures the current resting bias as zero (3-axis tare). */
    fun tare() = tracker.calibrateZero()

    fun resetTare() = tracker.resetCalibration()

    fun getLatestTelemetry(): ImuTelemetryData = tracker.getLatestTelemetry()

    override fun onSensorChanged(event: SensorEvent) {
        when (event.sensor.type) {
            Sensor.TYPE_ROTATION_VECTOR -> {
                SensorManager.getRotationMatrixFromVector(rotationMatrix, event.values)
                tracker.onRotationMatrix(rotationMatrix)
            }
            Sensor.TYPE_GYROSCOPE -> tracker.onGyroscope(event.values)
            Sensor.TYPE_ACCELEROMETER -> tracker.onAccelerometer(event.values, event.timestamp)
        }
    }

    override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
}
