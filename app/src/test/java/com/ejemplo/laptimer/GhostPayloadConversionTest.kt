package com.ejemplo.laptimer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Phase 3: verifies RefSample -> [dtMs, lat, lon, speedKmh] conversion and the bestOverall clean-lap filter. */
class GhostPayloadConversionTest {

    private val circuit = Circuit(
        name = "GhostTrack", finish = GatePoint(41.0, 2.0, 0.0),
        sectors = listOf(GatePoint(41.001, 2.001, 180.0))
    )

    private fun lap(
        lapMs: Long = 90_000L, isBest: Boolean = true, kind: Int = 0,
        gapFlag: GapFlag = GapFlag.NONE, splits: List<Long> = listOf(30_000L, 30_000L, 30_000L)
    ) = LapResult(
        number = 1, lapMs = lapMs, splits = splits, startMs = 0L, endMs = lapMs,
        isBest = isBest, trace = listOf(RefSample(0L, 0.0, 0.0), RefSample(1000L, 10.0, 0.0)),
        kind = kind, gapFlag = gapFlag
    )

    @Test
    fun refSamplesConvertToDeltaLatLonSpeedRows() {
        val trace = listOf(RefSample(0L, 0.0, 0.0), RefSample(1000L, 10.0, 0.0), RefSample(2000L, 20.0, 0.0))
        val frame = LocalFrame(41.0, 2.0)
        val points = CircuitTelemetrySync.buildPoints(circuit, trace)
        assertEquals(3, points.length())
        val first = points.getJSONArray(0)
        assertEquals(0L, first.getLong(0))
        assertEquals(41.0, first.getDouble(1), 1e-7)
        assertEquals(2.0, first.getDouble(2), 1e-7)
        assertEquals(0.0, first.getDouble(3), 1e-7)
        val second = points.getJSONArray(1)
        assertEquals(1000L, second.getLong(0))
        assertEquals(41.0, second.getDouble(1), 1e-7)
        assertEquals(frame.lon(10.0), second.getDouble(2), 1e-7)
        assertEquals(36.0, second.getDouble(3), 1e-7)
        val third = points.getJSONArray(2)
        assertEquals(1000L, third.getLong(0))
        assertEquals(frame.lon(20.0), third.getDouble(2), 1e-7)
        assertEquals(36.0, third.getDouble(3), 1e-7)
    }

    @Test
    fun sampleWithVerticalOffsetKeepsLatitudeOffset() {
        val trace = listOf(RefSample(0L, 0.0, 0.0), RefSample(500L, 0.0, 11.0574))
        val row = CircuitTelemetrySync.buildPoints(circuit, trace).getJSONArray(1)
        assertEquals(500L, row.getLong(0))
        assertEquals(LocalFrame(41.0, 2.0).lat(11.0574), row.getDouble(1), 1e-7)
        assertEquals(2.0, row.getDouble(2), 1e-7)
        assertEquals(79.61, row.getDouble(3), 0.01)
    }

    @Test
    fun cleanBestLapIsPublishedWhenNoOverallExists() {
        assertTrue(CircuitTelemetrySync.shouldPublishBestOverall(lap(), bestOverallLapMs = null))
    }

    @Test
    fun cleanLapFasterThanOverallIsPublished() {
        assertTrue(CircuitTelemetrySync.shouldPublishBestOverall(lap(lapMs = 89_000L), 90_000L))
    }

    @Test
    fun slowerOrEqualLapIsNotPublished() {
        assertFalse(CircuitTelemetrySync.shouldPublishBestOverall(lap(lapMs = 90_000L), 90_000L))
        assertFalse(CircuitTelemetrySync.shouldPublishBestOverall(lap(lapMs = 95_000L), 90_000L))
    }

    @Test
    fun nonCleanLapsAreFilteredOut() {
        assertFalse(CircuitTelemetrySync.shouldPublishBestOverall(lap(isBest = false), null))
        assertFalse(CircuitTelemetrySync.shouldPublishBestOverall(lap(gapFlag = GapFlag.WARNING), null))
        assertFalse(CircuitTelemetrySync.shouldPublishBestOverall(lap(gapFlag = GapFlag.INVALID), null))
        assertFalse(CircuitTelemetrySync.shouldPublishBestOverall(lap(kind = 1), null))
        assertFalse(CircuitTelemetrySync.shouldPublishBestOverall(lap(splits = listOf(0L, 45_000L, 45_000L)), null))
    }
}
