package com.ejemplo.laptimer.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for [GForceTracker]: automatic rest calibration, speed-based gating and
 * vehicle-frame axes (BRAKE / ACCEL / L / R) for ROTATION_90 and ROTATION_270.
 */
class GForceTrackerTest {

    private val g = GForceTracker.GRAVITY_EARTH
    private val dtNs = 10_000_000L // 100 Hz

    // 30 deg tilt about Y: up = (-0.5, 0, 0.866), not flat (|up.z| < 0.92).
    private val tilt30 = floatArrayOf(0.8660254f, 0f, 0.5f, 0f, 1f, 0f, -0.5f, 0f, 0.8660254f)

    // Vertical phone: up = +X (screen top up for ROTATION_90) and up = -X (ROTATION_270).
    private val upX = floatArrayOf(0f, 0f, -1f, 0f, 1f, 0f, 1f, 0f, 0f)
    private val upMinusX = floatArrayOf(0f, 0f, 1f, 0f, 1f, 0f, -1f, 0f, 0f)
    private val flat = floatArrayOf(1f, 0f, 0f, 0f, 1f, 0f, 0f, 0f, 1f)

    private class Collector {
        val samples = mutableListOf<ImuTelemetryData>()
        val tracker = GForceTracker { samples.add(it) }
    }

    private fun collectorAt(rotation: Int, matrix: FloatArray, speedKmh: Double = 65.0): Collector {
        val c = Collector()
        c.tracker.setDisplayRotation(rotation)
        c.tracker.onRotationMatrix(matrix)
        c.tracker.onGpsSpeed(speedKmh)
        return c
    }

    private fun feed(tracker: GForceTracker, raw: FloatArray, count: Int) {
        var t = 0L
        repeat(count) {
            t += dtNs
            tracker.onAccelerometer(raw, t)
        }
    }

    /** Rest on the 30 deg tilted mount: gravity (G*u) plus a 0.2 G bias along forward. */
    private fun tiltedRestRaw(): FloatArray = floatArrayOf(
        g * (-0.5f + 0.2f * -0.8660254f),
        0f,
        g * (0.8660254f + 0.2f * -0.5f)
    )

    @Test
    fun autoCalibratesAtRestOnTiltedLandscapePhone() {
        val c = Collector()
        c.tracker.setDisplayRotation(GForceTracker.ROTATION_90)
        c.tracker.onRotationMatrix(tilt30)
        c.tracker.onGpsSpeed(0.0)
        feed(c.tracker, tiltedRestRaw(), 150)
        assertTrue(c.samples.isNotEmpty())
        assertEquals(0.2f, c.samples.first().gLongitudinal, 0.01f)
        assertEquals(0f, c.samples.last().gLongitudinal, 0.005f)
        assertEquals(0f, c.samples.last().gLateral, 0.005f)
        assertEquals(0f, c.samples.last().gVertical, 0.005f)
    }

    @Test
    fun doesNotAutoCalibrateWhileMoving() {
        val c = Collector()
        c.tracker.setDisplayRotation(GForceTracker.ROTATION_90)
        c.tracker.onRotationMatrix(tilt30)
        c.tracker.onGpsSpeed(60.0)
        feed(c.tracker, tiltedRestRaw(), 150)
        assertEquals(150, c.samples.size)
        assertEquals(0.2f, c.samples.last().gLongitudinal, 0.01f)
    }

    @Test
    fun rotation90MapsAccelBrakeLeftRight() {
        val right = collectorAt(GForceTracker.ROTATION_90, upX)
        right.tracker.onAccelerometer(floatArrayOf(g, -1f, 0f), dtNs)
        assertEquals(1f / g, right.samples.last().gLateral, 0.002f)
        assertEquals(0f, right.samples.last().gLongitudinal, 0.002f)

        val accel = collectorAt(GForceTracker.ROTATION_90, upX)
        accel.tracker.onAccelerometer(floatArrayOf(g, 0f, -1f), dtNs)
        assertEquals(1f / g, accel.samples.last().gLongitudinal, 0.002f)

        val brake = collectorAt(GForceTracker.ROTATION_90, upX)
        brake.tracker.onAccelerometer(floatArrayOf(g, 0f, 1f), dtNs)
        assertEquals(-1f / g, brake.samples.last().gLongitudinal, 0.002f)
    }

    @Test
    fun rotation270MapsAccelBrakeLeftRight() {
        val right = collectorAt(GForceTracker.ROTATION_270, upMinusX)
        right.tracker.onAccelerometer(floatArrayOf(-g, 1f, 0f), dtNs)
        assertEquals(1f / g, right.samples.last().gLateral, 0.002f)
        assertEquals(0f, right.samples.last().gLongitudinal, 0.002f)

        val accel = collectorAt(GForceTracker.ROTATION_270, upMinusX)
        accel.tracker.onAccelerometer(floatArrayOf(-g, 0f, -1f), dtNs)
        assertEquals(1f / g, accel.samples.last().gLongitudinal, 0.002f)

        val brake = collectorAt(GForceTracker.ROTATION_270, upMinusX)
        brake.tracker.onAccelerometer(floatArrayOf(-g, 0f, 1f), dtNs)
        assertEquals(-1f / g, brake.samples.last().gLongitudinal, 0.002f)
    }

    @Test
    fun flatMountFallsBackToScreenTopForRotation() {
        val c90 = collectorAt(GForceTracker.ROTATION_90, flat)
        c90.tracker.onAccelerometer(floatArrayOf(1f, 0f, g), dtNs)
        assertEquals(1f / g, c90.samples.last().gLongitudinal, 0.002f)

        val c270 = collectorAt(GForceTracker.ROTATION_270, flat)
        c270.tracker.onAccelerometer(floatArrayOf(-1f, 0f, g), dtNs)
        assertEquals(1f / g, c270.samples.last().gLongitudinal, 0.002f)
    }
}
