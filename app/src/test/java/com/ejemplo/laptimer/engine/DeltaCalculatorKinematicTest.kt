package com.ejemplo.laptimer.engine

import com.ejemplo.laptimer.RefSample
import com.ejemplo.laptimer.ReferenceLap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DeltaCalculatorKinematicTest {

    private lateinit var deltaCalculator: DeltaCalculator
    private lateinit var referenceLap: ReferenceLap

    @Before
    fun setUp() {
        deltaCalculator = DeltaCalculator()
        // Referència en línia recta a 100 km/h constant (27.77 m/s):
        // t=0 -> x=0, t=1000ms -> x=27.77m, t=2000ms -> x=55.55m
        val samples = listOf(
            RefSample(0L, 0.0, 0.0),
            RefSample(1000L, 27.77, 0.0),
            RefSample(2000L, 55.55, 0.0),
            RefSample(3000L, 83.33, 0.0)
        )
        referenceLap = ReferenceLap(samples)
    }

    @Test
    fun testInitialDeltaNoLag() {
        // Estem a x=27.77m però a t=1200ms (200ms més lents que la referència de 1000ms)
        val delta = deltaCalculator.calculate(
            rel = 1200.0,
            x = 27.77,
            y = 0.0,
            speedKmh = 100.0,
            ref = referenceLap,
            nowMs = 1200L
        )
        assertNotNull(delta)
        // Ha de ser exactament +0.2 segons a la primera mostra (sense lag d'arrencada IIR)
        assertEquals(0.2, delta!!, 0.01)
    }

    @Test
    fun testKinematicRateSpeedAdvantage() {
        // Mostra 1 a t=1000ms, x=27.77m (igual que la referència -> delta = 0.0s)
        deltaCalculator.calculate(
            rel = 1000.0,
            x = 27.77,
            y = 0.0,
            speedKmh = 100.0,
            ref = referenceLap,
            nowMs = 1000L
        )

        // Mostra 2 a t=1800ms però ja hem arribat a x=55.55m (la referència va trigar 2000ms).
        // Velocitat = 130 km/h (més ràpids que la referència de 100 km/h).
        val delta2 = deltaCalculator.calculate(
            rel = 1800.0,
            x = 55.55,
            y = 0.0,
            speedKmh = 130.0,
            ref = referenceLap,
            nowMs = 1800L
        )
        assertNotNull(delta2)
        // Com que hem anat més ràpid, el delta ha de ser negatiu (guanyant temps)
        assertTrue("El delta ha de ser negatiu indicant guany de temps", delta2!! < 0.0)
    }

    @Test
    fun testPredictAtHighFrequency() {
        // Mostra inicial
        deltaCalculator.calculate(
            rel = 1000.0,
            x = 27.77,
            y = 0.0,
            speedKmh = 120.0, // Anem a 120 km/h vs 100 km/h de la referència
            ref = referenceLap,
            nowMs = 1000L
        )

        // Predicció 200 ms després (entre mostres GPS)
        val pred = deltaCalculator.predictAt(1200L)
        assertNotNull(pred)
    }
}
