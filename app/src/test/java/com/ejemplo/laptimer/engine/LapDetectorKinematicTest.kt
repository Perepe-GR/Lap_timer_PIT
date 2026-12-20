package com.ejemplo.laptimer.engine

import com.ejemplo.laptimer.Circuit
import com.ejemplo.laptimer.GatePoint
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class LapDetectorKinematicTest {

    private lateinit var detector: LapDetector

    @Before
    fun setUp() {
        // Meta a lat=0, lon=0 apuntant a 0 graus (nord)
        val circuit = Circuit(
            name = "Test Circuit",
            finish = GatePoint(0.0, 0.0, 0.0, 15.0, 15.0),
            sectors = emptyList()
        )
        detector = LapDetector(circuit)
    }

    @Test
    fun testCrossingAngleTolerance() {
        val gate = detector.finishGate

        // Pas en direcció nord directa (angle 0 graus) -> vàlid
        val fNorth = detector.crossing(gate, 0.0, -10.0, 0.0, 10.0)
        assertNotNull(fNorth)

        // Pas en sentit contrari (sud) -> ha de ser null
        val fSouth = detector.crossing(gate, 0.0, 10.0, 0.0, -10.0)
        assertNull(fSouth)

        // Pas a 80 graus d'angle (diagonal quasi perpendicular a la pista) -> cos(80º) ~ 0.17 < 0.5 -> ha de ser null
        val fDiagonal = detector.crossing(gate, -15.0, -2.0, 15.0, 2.0)
        assertNull(fDiagonal)
    }

    @Test
    fun testKinematicCrossingInterpolation() {
        // 100 metres de distància, temps de 2000 ms
        // Vehicle accelerant de 72 km/h (20 m/s) a 144 km/h (40 m/s)
        // La línia de meta està a la meitat espacial (f = 0.5, és a dir a 50 metres)
        val t1 = 1000.0
        val t2 = 3000.0
        val v1Kmh = 72.0
        val v2Kmh = 144.0
        val x1 = 0.0
        val y1 = -50.0
        val x2 = 0.0
        val y2 = 50.0
        val f = 0.5 // Creua a y = 0.0

        val tc = detector.interpolateCrossingTime(t1, v1Kmh, t2, v2Kmh, x1, y1, x2, y2, f)

        // Amb velocitat constant a meitat espacial el temps seria 2000.0 ms.
        // Com que el vehicle accelera (comença a 20 m/s i augmenta la velocitat),
        // recorre els primers 50 m més a poc a poc que els segons 50 m.
        // Per tant triga més de la meitat del temps en fer els primers 50 m: tc > 2000 ms.
        assertTrue("En acceleració, el creuament a meitat de distància ha de ser posterior al punt mig temporal", tc > 2000.0)
        assertTrue("El temps de creuament ha de ser inferior a t2", tc < 3000.0)
    }
}
