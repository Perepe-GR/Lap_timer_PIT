package com.ejemplo.laptimer.engine

import com.ejemplo.laptimer.Circuit
import com.ejemplo.laptimer.GatePoint
import com.ejemplo.laptimer.LapEngine
import com.ejemplo.laptimer.LatLon
import com.ejemplo.laptimer.LocalFrame
import com.ejemplo.laptimer.RefSample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TrackEnvelopeSynthesizerTest {

    @Test
    fun testSynthesizeInitialAndRefineAlongTrackNormal() {
        val frame = LocalFrame(41.0, 2.0)
        // Pista rectangular orientada Nord -> Est -> Sud -> Oest
        val existing = listOf(
            LatLon(frame.lat(0.0), frame.lon(0.0)),
            LatLon(frame.lat(50.0), frame.lon(0.0)),
            LatLon(frame.lat(100.0), frame.lon(0.0)),
            LatLon(frame.lat(100.0), frame.lon(50.0)),
            LatLon(frame.lat(0.0), frame.lon(50.0))
        )

        // Volta conduïda 4m a l'esquerra de la recta Nord (x = -4.0)
        val samples = listOf(
            RefSample(0L, -4.0, 10.0),
            RefSample(1000L, -4.0, 30.0),
            RefSample(2000L, -4.0, 50.0),
            RefSample(3000L, -4.0, 70.0),
            RefSample(4000L, -4.0, 90.0)
        )

        val refined = TrackEnvelopeSynthesizer.synthesize(samples, frame, existing)
        assertEquals(existing.size, refined.size)

        // El punt mitjà de la recta Nord (índex 1, abans x=0, y=50) s'ha de desplaçar cap a l'Oest (x < 0)
        // i no cap a l'Est (+lon) com passava abans
        val midX = frame.x(refined[1].lon)
        assertTrue("El desplaçament lateral ha d'anar cap a x < 0, trobat x=$midX", midX < -0.1)
    }

    @Test
    fun testCircuitSignatureUnchangedWithCenterlineAuto() {
        val base = Circuit(
            name = "TestTrack",
            finish = GatePoint(41.0, 2.0, 0.0),
            sectors = listOf(GatePoint(41.001, 2.001, 180.0))
        )
        val withCl = base.copy(
            centerline = listOf(LatLon(41.0, 2.0), LatLon(41.001, 2.0), LatLon(41.001, 2.001)),
            centerlineAuto = true
        )

        assertEquals(base.signature(), withCl.signature())

        val parsed = Circuit.fromJson(withCl.toJson())
        assertTrue(parsed.hasCenterline)
        assertTrue(parsed.centerlineAuto)
        assertEquals(3, parsed.centerline.size)
        assertFalse(Circuit.fromJson(base.toJson()).centerlineAuto)
    }

    @Test
    fun testLapEngineSynthesizesCenterlineOnFirstValidLap() {
        val frame = LocalFrame(41.0, 2.0)
        val finish = GatePoint(frame.lat(0.0), frame.lon(0.0), 0.0)
        val sector = GatePoint(frame.lat(100.0), frame.lon(50.0), 180.0)
        val circuit = Circuit("AutoCL", finish, listOf(sector))

        val engine = LapEngine(circuit)
        var updatedCenterline: List<LatLon>? = null
        engine.onCenterlineUpdated = { updatedCenterline = it }

        // Simulem una volta rectangular completa:
        // (0,-10) -> (0,100) -> (50,100) -> (50,-10) -> (0,-10) -> (0,10)
        val waypoints = listOf(
            0.0 to -10.0,
            0.0 to 10.0,
            0.0 to 40.0,
            0.0 to 70.0,
            0.0 to 100.0,
            25.0 to 110.0,
            50.0 to 110.0,
            50.0 to 80.0,
            50.0 to 50.0,
            50.0 to 20.0,
            50.0 to -10.0,
            25.0 to -15.0,
            0.0 to -10.0,
            0.0 to 10.0
        )

        var t = 1_000_000L
        for ((x, y) in waypoints) {
            engine.onFix(frame.lat(y), frame.lon(x), 60.0, t)
            t += 2_000L
        }

        assertNotNull("LapEngine ha de sintetitzar la centerline després d'una volta vàlida", updatedCenterline)
        assertTrue("La centerline ha de tenir >= 3 punts", updatedCenterline!!.size >= 3)
    }

    @Test
    fun testDeltaCalculatorPredictCompanionMatchesPredictAt() {
        val calc = DeltaCalculator()
        val ref = com.ejemplo.laptimer.ReferenceLap(
            listOf(
                RefSample(0L, 0.0, 0.0),
                RefSample(1000L, 27.77, 0.0),
                RefSample(2000L, 55.55, 0.0)
            )
        )
        calc.calculate(1000.0, 27.77, 0.0, 100.0, ref, 1000L)
        val d2 = calc.calculate(1800.0, 55.55, 0.0, 120.0, ref, 1800L)!!

        val viaMethod = calc.predictAt(2050L)!!
        val viaCompanion = DeltaCalculator.predict(d2, calc.currentRate(), 0.25)
        assertEquals(viaMethod, viaCompanion, 1e-6)
    }
}
