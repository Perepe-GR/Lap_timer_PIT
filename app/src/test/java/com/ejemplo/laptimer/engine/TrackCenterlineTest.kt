package com.ejemplo.laptimer.engine

import com.ejemplo.laptimer.LatLon
import com.ejemplo.laptimer.LocalFrame
import com.ejemplo.laptimer.RefSample
import com.ejemplo.laptimer.ReferenceLap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Before
import org.junit.Test

class TrackCenterlineTest {

    private lateinit var frame: LocalFrame
    private lateinit var centerline: TrackCenterline

    @Before
    fun setUp() {
        frame = LocalFrame(41.0, 2.0)
        // Circuit rectangular senzill de 4 punts:
        // (0,0) -> (100,0) -> (100,100) -> (0,100) -> (0,0)
        val lat0 = frame.lat(0.0)
        val lon0 = frame.lon(0.0)
        val lat100 = frame.lat(100.0)
        val lon100 = frame.lon(100.0)

        val points = listOf(
            LatLon(lat0, lon0),
            LatLon(lat0, lon100),
            LatLon(lat100, lon100),
            LatLon(lat100, lon0)
        )
        centerline = TrackCenterline(points, frame)
    }

    @Test
    fun testCenterlineTotalLength() {
        // 4 costats de 100m = 400m
        assertEquals(400.0, centerline.totalLengthM, 0.5)
    }

    @Test
    fun testCurvilinearProjection() {
        // Un punt a (50, 0) està sobre el centre al metre 50 (s = 50, d = 0)
        val p1 = centerline.project(50.0, 0.0)
        assertEquals(50.0, p1.s, 0.5)
        assertEquals(0.0, p1.d, 0.5)
        assertEquals(0.0, p1.distanceMeters, 0.5)

        // Un punt a (50, 8.0) està 8 metres desplaçat lateralment (per l'exterior de la recta)
        // Però el seu progrés longitudinal s ha de continuar sent 50.0!
        val p2 = centerline.project(50.0, 8.0)
        assertEquals(50.0, p2.s, 0.5)
        assertEquals(8.0, p2.distanceMeters, 0.5)
    }

    @Test
    fun testReferenceLapWithCenterlineImmuneToLateralOffset() {
        // La referència va passar per la línia central a t = 10_000 ms en el punt (50, 0)
        val samples = listOf(
            RefSample(0L, 0.0, 0.0),
            RefSample(10_000L, 50.0, 0.0),
            RefSample(20_000L, 100.0, 0.0)
        )
        val ref = ReferenceLap(samples, centerline)

        // Si la volta actual passa pel centre exacte a (50, 0), el temps interpolat ha de ser ~10.000 ms
        val tCenter = ref.timeAt(50.0, 0.0)
        assertNotNull(tCenter)
        assertEquals(10_000.0, tCenter!!, 10.0)

        // Si la volta actual passa 6 metres més oberta (traçada per fora) a (50, 6.0),
        // amb la línia central el temps interpolat continua sent ~10.000 ms
        val tOffset = ref.timeAt(50.0, 6.0)
        assertNotNull(tOffset)
        assertEquals(10_000.0, tOffset!!, 10.0)
    }

    @Test
    fun testFinishAlignmentRotatesAndOrientsReverseLoop() {
        // Bucle que comença a (100,100) i va en sentit contrari a la meta (0,0) amb rumb 0° (Nord)
        val reversePoints = listOf(
            LatLon(frame.lat(100.0), frame.lon(100.0)),
            LatLon(frame.lat(0.0), frame.lon(100.0)),
            LatLon(frame.lat(0.0), frame.lon(0.0)),
            LatLon(frame.lat(100.0), frame.lon(0.0))
        )
        val finish = com.ejemplo.laptimer.GatePoint(frame.lat(0.0), frame.lon(0.0), 0.0)
        val aligned = TrackCenterline(reversePoints, frame, finish)

        // s = 0 ha de coincidir amb la meta (0, 0)
        val atFinish = aligned.project(0.0, 0.0)
        assertEquals(0.0, atFinish.s, 0.5)

        // Avançant cap al Nord (rumb 0°) fins a (0, 40), s ha de créixer fins a ~40 m
        val atNorth = aligned.project(0.0, 40.0)
        assertEquals(40.0, atNorth.s, 1.0)

        // Continuant cap a (50, 100), s ha de ser ~150 m
        val atTop = aligned.project(50.0, 100.0)
        assertEquals(150.0, atTop.s, 1.0)
    }
}
