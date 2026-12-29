package com.ejemplo.laptimer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Phase 3: verifies that a pilot-refined local centerline (centerlineAuto = true) survives a
 * Firebase remote merge, while an unmodified local circuit adopts the remote centerline.
 */
class CircuitCenterlinePrecedenceTest {

    private fun circuit(name: String, centerline: List<LatLon>, auto: Boolean) = Circuit(
        name = name,
        finish = GatePoint(41.0, 2.0, 0.0),
        sectors = listOf(GatePoint(41.001, 2.001, 180.0)),
        centerline = centerline,
        centerlineAuto = auto
    )

    private val localPts = (0..3).map { LatLon(41.0 + it * 0.0005, 2.0) }
    private val remotePts = (0..3).map { LatLon(41.0, 2.0 + it * 0.0005) }

    /** Simulates the remote geojson payload arriving through Firebase. */
    private fun remoteCircuit(centerline: List<LatLon>, auto: Boolean = false): Circuit =
        Circuit.fromJson(circuit("TestTrack", centerline, auto).toJson())

    @Test
    fun localAutoCenterlineIsPreservedAfterRemoteMerge() {
        val local = circuit("TestTrack", localPts, auto = true)
        val remote = remoteCircuit(remotePts)

        val merged = resolveCenterlinePrecedence(remote, local)

        assertEquals(localPts, merged.centerline)
        assertTrue(merged.centerlineAuto)
        assertEquals("TestTrack", merged.name)
    }

    @Test
    fun unmodifiedLocalCircuitAdoptsRemoteCenterline() {
        val local = circuit("TestTrack", emptyList(), auto = false)
        val remote = remoteCircuit(remotePts)

        val merged = resolveCenterlinePrecedence(remote, local)

        assertEquals(remotePts, merged.centerline)
        assertFalse(merged.centerlineAuto)
    }

    @Test
    fun localWithOldManualCenterlineAdoptsRemoteUpdate() {
        val local = circuit("TestTrack", localPts, auto = false)
        val remote = remoteCircuit(remotePts)

        val merged = resolveCenterlinePrecedence(remote, local)

        assertEquals(remotePts, merged.centerline)
        assertFalse(merged.centerlineAuto)
    }

    @Test
    fun missingLocalCircuitAdoptsRemoteCenterline() {
        val remote = remoteCircuit(remotePts)

        val merged = resolveCenterlinePrecedence(remote, null)

        assertEquals(remotePts, merged.centerline)
        assertFalse(merged.centerlineAuto)
    }

    @Test
    fun remoteAutoFlagDoesNotOverwriteLocalRefinedCenterline() {
        val local = circuit("TestTrack", localPts, auto = true)
        val remote = remoteCircuit(remotePts, auto = true)

        val merged = resolveCenterlinePrecedence(remote, local)

        assertEquals(localPts, merged.centerline)
        assertTrue(merged.centerlineAuto)
    }
}
