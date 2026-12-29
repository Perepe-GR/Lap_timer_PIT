package com.ejemplo.laptimer

import com.ejemplo.laptimer.engine.GpsFilter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

/**
 * Phase 2: verifies native replay cadences (1/5/10/20/25 Hz plus variable dtMs) at
 * factor 1 and 4: clockMs matches the cumulative dtMs and LapEngine registers clean laps.
 */
class DemoMultiHzCadenceTest {
    private val frame = LocalFrame(41.2, 2.1)
    private val radius = 80.0
    private val speedMs = 15.0
    private val lapMs = 2 * PI * radius / speedMs * 1000.0
    private val baseClock = 43_200_000L

    private fun circuit() = Circuit(
        name = "MultiHz",
        finish = GatePoint(frame.lat(0.0), frame.lon(0.0), 0.0, 20.0, 20.0),
        sectors = emptyList()
    )

    private fun loadTrace(dtProvider: (Int) -> Long) {
        val dts = ArrayList<Long>(); val times = ArrayList<Long>()
        var t = 0L
        while (t < lapMs * 3.5) { val dt = dtProvider(dts.size); dts.add(dt); t += dt; times.add(t) }
        val n = dts.size
        val lat = DoubleArray(n); val lon = DoubleArray(n); val kmh = FloatArray(n)
        for (i in 0 until n) {
            val phi = -0.29 + (times[i] / 1000.0) * speedMs / radius
            lat[i] = frame.lat(radius * sin(phi))
            lon[i] = frame.lon(-radius + radius * cos(phi))
            kmh[i] = (speedMs * 3.6).toFloat()
        }
        DemoRealReplay.dtMs = dts.toLongArray()
        DemoRealReplay.lats = lat; DemoRealReplay.lons = lon; DemoRealReplay.kmhs = kmh
        DemoRealReplay.active = true
    }

    private fun runReplay(factor: Int): LongArray {
        val engine = LapEngine(circuit())
        val laps = ArrayList<LapResult>()
        engine.onLap = { laps.add(it) }
        val filter = GpsFilter()
        var clock = baseClock; var wall = 0L
        for (i in 0 until DemoRealReplay.size()) {
            val dt = DemoRealReplay.dtMs[i].coerceAtLeast(10L)
            clock += dt; wall += maxOf(5L, dt / factor)
            val lat = DemoRealReplay.lats[i]; val lon = DemoRealReplay.lons[i]
            val kmh = DemoRealReplay.kmhs[i].toDouble()
            assertTrue("GpsFilter rejected fix #$i (dt=$dt)", filter.isFixPlausible(lat, lon, kmh, clock))
            engine.onFix(lat, lon, kmh, clock)
        }
        assertEquals("clockMs must match cumulative dtMs", baseClock + DemoRealReplay.dtMs.sum(), clock)
        assertTrue("Expected at least 3 laps, got ${laps.size}", laps.size >= 3)
        for (lap in laps.take(3))
            assertTrue("Lap ${lap.lapMs} ms off native ${lapMs.toLong()} ms", abs(lap.lapMs.toDouble() - lapMs) < 1200.0)
        return longArrayOf(wall, clock)
    }

    @Test
    fun replaysNativeCadencesAtFactor1And4() {
        for (rate in longArrayOf(1000L, 200L, 100L, 50L, 40L)) {
            for (factor in intArrayOf(1, 4)) {
                loadTrace { rate }
                val out = runReplay(factor)
                val n = DemoRealReplay.size()
                assertEquals("rate=$rate factor=$factor wall ms", (rate / factor) * n, out[0])
            }
        }
    }

    @Test
    fun replaysVariableNativeDtAtFactor1And4() {
        val pattern = longArrayOf(1000L, 200L, 50L, 40L, 100L, 250L, 40L, 500L)
        for (factor in intArrayOf(1, 4)) {
            loadTrace { idx -> pattern[idx % pattern.size] }
            runReplay(factor)
        }
    }
}
