package com.ejemplo.laptimer.engine

import com.ejemplo.laptimer.LatLon
import com.ejemplo.laptimer.LocalFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

class CenterlineRefinerDriftTest {

    private fun circle(frame: LocalFrame, radius: Double, nodes: Int): List<LatLon> {
        val pts = ArrayList<LatLon>(nodes + 1)
        for (i in 0 until nodes) {
            val a = 2.0 * PI * i / nodes
            pts.add(LatLon(frame.lat(radius * cos(a)), frame.lon(radius * sin(a))))
        }
        pts.add(pts.first())
        return pts
    }

    private fun dist(frame: LocalFrame, a: LatLon, b: LatLon): Double =
        hypot(frame.x(a.lon) - frame.x(b.lon), frame.y(a.lat) - frame.y(b.lat))

    @Test
    fun fiftyLapsStayAnchoredAndClosed() {
        val frame = LocalFrame(41.0, 2.0)
        val anchor = circle(frame, 40.0, 36)
        val lap = circle(frame, 48.0, 120)

        var current = anchor
        repeat(50) { current = CenterlineRefiner.refineBounded(anchor, lap) }

        assertEquals(anchor.size, current.size)
        var maxShift = 0.0
        var maxRefined = 0.0
        for (i in anchor.indices) {
            val shift = dist(frame, anchor[i], current[i])
            maxShift = maxOf(maxShift, shift)
            assertTrue("Node $i drifted ${shift}m from anchor", shift <= 3.5 + 1e-3)
            maxRefined = maxOf(maxRefined, dist(frame, anchor[i], lap[i * lap.size / anchor.size]))
        }
        val closure = dist(frame, current.first(), current.last())
        assertTrue("Loop must close under 1.0m, got ${closure}m", closure < 1.0)
        assertTrue("Refinement should move nodes toward the driven lap", maxShift > 0.5)
        assertTrue("Reference lap is offset so a capped shift is expected", maxRefined > 3.5)
    }

    @Test
    fun clampToAnchorBoundsLargeCandidatesAndClosesLoop() {
        val frame = LocalFrame(41.0, 2.0)
        val anchor = circle(frame, 40.0, 24)
        val candidate = circle(frame, 60.0, 24)

        val clamped = CenterlineRefiner.clampToAnchor(anchor, candidate)

        assertEquals(anchor.size, clamped.size)
        for (i in anchor.indices) {
            assertTrue(dist(frame, anchor[i], clamped[i]) <= 3.5 + 1e-3)
        }
        assertTrue(dist(frame, clamped.first(), clamped.last()) < 1.0)
    }
}
