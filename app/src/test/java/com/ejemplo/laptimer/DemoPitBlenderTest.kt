package com.ejemplo.laptimer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.cos
import kotlin.math.sin

/**
 * Phase 2: verifies DemoPitBlender at 10 Hz (dtMs = 100) and 25 Hz (dtMs = 40) on a circuit
 * with pitIn/pitOut: stopMs stop and smooth re-incorporation to the real replay trace.
 */
class DemoPitBlenderTest {
    private val frame = LocalFrame(41.2, 2.1)
    private val radius = 100.0
    private val speedMs = 15.0
    private val phi1 = 1.0
    private val t1Ms = 10_000.0
    private val stopMs = 3_000L

    private fun pointAt(phi: Double, inset: Double): Pair<Double, Double> {
        val x = -radius + radius * cos(phi); val y = radius * sin(phi)
        return Pair(x - inset * cos(phi), y - inset * sin(phi))
    }

    private fun buildCircuit() {
        val a = pointAt(phi1, 8.0); val b = pointAt(phi1 + 0.45, 8.0)
        val circuit = Circuit(
            name = "PitDemo",
            finish = GatePoint(frame.lat(0.0), frame.lon(0.0), 0.0, 20.0, 20.0),
            sectors = emptyList(),
            pitIn = GatePoint(frame.lat(a.second), frame.lon(a.first), 0.0),
            pitOut = GatePoint(frame.lat(b.second), frame.lon(b.first), 0.0)
        )
        DemoCircuit.initWithCircuit(circuit)
    }

    private fun loadReplay(dt: Long) {
        val n = (25_000 / dt).toInt()
        val lat = DoubleArray(n); val lon = DoubleArray(n); val kmh = FloatArray(n)
        for (i in 0 until n) {
            val tMs = (i + 1.0) * dt
            val phi = phi1 + speedMs / radius * (tMs - t1Ms) / 1000.0
            val p = pointAt(phi, 0.0)
            lat[i] = frame.lat(p.second); lon[i] = frame.lon(p.first); kmh[i] = (speedMs * 3.6).toFloat()
        }
        DemoRealReplay.dtMs = LongArray(n) { dt }
        DemoRealReplay.lats = lat; DemoRealReplay.lons = lon; DemoRealReplay.kmhs = kmh
        DemoRealReplay.active = true
    }

    @Test
    fun blendsPitStopAndMergesSmoothlyAt10HzAnd25Hz() {
        for (dt in longArrayOf(100L, 40L)) {
            buildCircuit(); loadReplay(dt)
            assertTrue("requestPit should start at dt=$dt", DemoPitBlender.requestPit(stopMs))
            val exit = DemoPitBlender.exitIdx
            assertTrue("entry/exit indices must resolve", DemoPitBlender.entryIdx >= 0 && exit >= 0)
            var prev: DemoPitBlender.Pose? = null
            var last: DemoPitBlender.Pose? = null
            var zeroMs = 0L; var maxJump = 0.0; var guard = 0
            while (DemoPitBlender.active && guard++ < 3000) {
                val pose = DemoPitBlender.step(dt) ?: break
                if (pose.speedKmh == 0f) zeroMs += dt
                prev?.let { maxJump = maxOf(maxJump, distanceM(it.lat, it.lon, pose.lat, pose.lon)) }
                prev = pose; last = pose
            }
            assertFalse("Blender must finish at dt=$dt", DemoPitBlender.active)
            assertTrue("Stop too short at dt=$dt: $zeroMs ms", zeroMs >= stopMs)
            assertTrue("Stop too long at dt=$dt: $zeroMs ms", zeroMs <= stopMs + 3 * dt)
            assertTrue("Implicit jump at dt=$dt: $maxJump m", maxJump < 3.0)
            assertEquals("resumeIndex must point to replay exit", exit, DemoPitBlender.resumeIndex)
            assertEquals(DemoRealReplay.lats[exit], last!!.lat, 1e-7)
            assertEquals(DemoRealReplay.lons[exit], last!!.lon, 1e-7)
        }
    }
}
