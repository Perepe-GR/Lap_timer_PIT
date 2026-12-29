package com.ejemplo.laptimer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CircuitDemoPayloadTest {

    private fun baseCircuit(): Circuit = Circuit(
        name = "DemoTrack",
        finish = GatePoint(41.0, 2.0, 0.0),
        sectors = listOf(GatePoint(41.001, 2.001, 180.0))
    )

    @Test
    fun demoStateRoundTripsThroughSerializer() {
        val demo = CircuitDemoState(
            hasRealDemo = true,
            demoUpdatedAt = 1_700_000_000_000L,
            bestOverallLapMs = 94_321L
        )
        val circuit = baseCircuit().copy(demo = demo)

        val parsed = Circuit.fromJson(circuit.toJson())

        assertTrue(parsed.demo.hasRealDemo)
        assertEquals(1_700_000_000_000L, parsed.demo.demoUpdatedAt)
        assertEquals(94_321L, parsed.demo.bestOverallLapMs)
    }

    @Test
    fun defaultDemoStateIsPreservedWhenAbsent() {
        val parsed = Circuit.fromJson(baseCircuit().toJson())

        assertFalse(parsed.demo.hasRealDemo)
        assertEquals(0L, parsed.demo.demoUpdatedAt)
        assertNull(parsed.demo.bestOverallLapMs)
    }

    @Test
    fun demoStateWithoutBestLapRoundTrips() {
        val demo = CircuitDemoState(hasRealDemo = true, demoUpdatedAt = 42L, bestOverallLapMs = null)
        val parsed = Circuit.fromJson(baseCircuit().copy(demo = demo).toJson())

        assertTrue(parsed.demo.hasRealDemo)
        assertEquals(42L, parsed.demo.demoUpdatedAt)
        assertNull(parsed.demo.bestOverallLapMs)
    }

    @Test
    fun signatureIsUnchangedWhenDemoIsActive() {
        val base = baseCircuit()
        val withDemo = base.copy(
            demo = CircuitDemoState(true, 999L, 88_000L)
        )

        assertEquals(base.signature(), withDemo.signature())
    }
}
