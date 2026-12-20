package com.ejemplo.laptimer.engine

import com.ejemplo.laptimer.Circuit
import com.ejemplo.laptimer.GapFlag
import com.ejemplo.laptimer.GatePoint
import com.ejemplo.laptimer.LapEngine
import com.ejemplo.laptimer.LapResult
import com.ejemplo.laptimer.LocalFrame
import com.ejemplo.laptimer.RefSample
import com.ejemplo.laptimer.StatsStore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class EndToEndTimingIntegrationTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private fun buildThreeSectorCircuit(frame: LocalFrame): Circuit {
        // Circuit rectangular 200m x 100m (perímetre 600m) amb Meta + 2 Sectors (3 sectors totals)
        val finish = GatePoint(frame.lat(0.0), frame.lon(0.0), 0.0)
        val s1 = GatePoint(frame.lat(200.0), frame.lon(50.0), 90.0)
        val s2 = GatePoint(frame.lat(0.0), frame.lon(100.0), 180.0)
        return Circuit("E2ECircuit", finish, listOf(s1, s2))
    }

    private fun driveLap(
        engine: LapEngine,
        frame: LocalFrame,
        startT: Long,
        dtS1: Long,
        dtS2: Long,
        dtS3: Long,
        includeStartCrossing: Boolean = false
    ): Long {
        var t = startT
        if (includeStartCrossing) {
            engine.onFix(frame.lat(-10.0), frame.lon(0.0), 60.0, t)
            t += 1_000L
            engine.onFix(frame.lat(10.0), frame.lon(0.0), 60.0, t)
            t += dtS1
        }
        val seg1 = listOf(0.0 to 70.0, 0.0 to 140.0, 0.0 to 200.0, 40.0 to 200.0, 60.0 to 200.0)
        for ((x, y) in seg1) {
            engine.onFix(frame.lat(y), frame.lon(x), 70.0, t)
            t += dtS1
        }
        val seg2 = listOf(100.0 to 200.0, 100.0 to 130.0, 100.0 to 60.0, 100.0 to 10.0, 100.0 to -10.0)
        for ((x, y) in seg2) {
            engine.onFix(frame.lat(y), frame.lon(x), 60.0, t)
            t += dtS2
        }
        val seg3 = listOf(60.0 to -10.0, 20.0 to -10.0, 0.0 to -10.0, 0.0 to 10.0)
        for ((x, y) in seg3) {
            engine.onFix(frame.lat(y), frame.lon(x), 65.0, t)
            t += dtS3
        }
        return t
    }

    @Test
    fun testLapEngineAndStatsStoreCrossSessionRoundTrip() {
        val frame = LocalFrame(41.2, 2.1)
        val circuit = buildThreeSectorCircuit(frame)
        val statsStore = StatsStore(tempFolder.newFolder("stats"))

        val engine1 = LapEngine(circuit)
        val laps1 = ArrayList<LapResult>()
        engine1.onLap = { r ->
            laps1.add(r)
            statsStore.update(circuit, "", r)
        }

        // Volta 1 (base)
        var t = driveLap(engine1, frame, 1_000_000L, dtS1 = 1_500L, dtS2 = 1_500L, dtS3 = 1_500L, includeStartCrossing = true)
        // Volta 2 (S1 més ràpid 1_000ms, però S2 i S3 més lents 2_200ms -> millora S1 òptim però NO és bestLap)
        t = driveLap(engine1, frame, t, dtS1 = 1_000L, dtS2 = 2_200L, dtS3 = 2_200L)
        // Volta 3 (més ràpida globalment: 1_100ms per pas)
        driveLap(engine1, frame, t, dtS1 = 1_100L, dtS2 = 1_100L, dtS3 = 1_100L)

        assertEquals(3, laps1.size)
        assertTrue(laps1[0].isBest)
        assertFalse(laps1[1].isBest)
        assertTrue(laps1[2].isBest)
        assertTrue(laps1[2].deltaMs!! < 0L)

        // Carregar sessió 2 des de StatsStore
        val persisted = statsStore.load(circuit, "")
        assertNotNull(persisted)
        assertEquals(laps1[2].lapMs, persisted!!.stats.bestLapMs)
        assertNotNull(persisted.ref)
        assertTrue(persisted.ref!!.size >= 10)

        val engine2 = LapEngine(circuit, persisted)
        // Primera mostra de la sessió 2 ja té bestLapMs i optimalMs històrics
        val stInit = engine2.onFix(frame.lat(-10.0), frame.lon(0.0), 60.0, 2_000_000L)
        assertEquals(laps1[2].lapMs, stInit.bestLapMs)
        assertNotNull(stInit.optimalMs)

        // Creuar meta i fer un punt dins S1 amb velocitat lenta ha de produir un delta no nul respecte la ref carregada
        engine2.onFix(frame.lat(10.0), frame.lon(0.0), 60.0, 2_001_000L)
        val stMid = engine2.onFix(frame.lat(70.0), frame.lon(0.0), 40.0, 2_006_000L)
        assertNotNull("El delta en sessió 2 ha de funcionar des del primer metre amb la ref carregada", stMid.deltaSec)
        assertTrue("Anant molt més lent (5s vs ~1.1s), el delta ha de ser positiu", stMid.deltaSec!! > 0.5)
    }

    @Test
    fun testStatsStoreRejectsInvalidLapAndZeroSector() {
        val frame = LocalFrame(41.2, 2.1)
        val circuit = buildThreeSectorCircuit(frame)
        val statsStore = StatsStore(tempFolder.newFolder("stats_guard"))

        val validTrace = (0..12).map { RefSample(it * 1500L, it * 10.0, 0.0) }
        val goodLap = LapResult(1, 24_000L, listOf(8_000L, 8_000L, 8_000L), 0L, 24_000L, true, validTrace, null, emptyList(), 0, GapFlag.NONE)
        statsStore.update(circuit, "", goodLap)

        // Intentar corrompre amb volta INVALID més ràpida
        val invalidFast = LapResult(2, 18_000L, listOf(6_000L, 6_000L, 6_000L), 24_000L, 42_000L, false, validTrace, null, emptyList(), 0, GapFlag.INVALID)
        statsStore.update(circuit, "", invalidFast)

        // Intentar corrompre amb sector saltat (0L)
        val skippedSector = LapResult(3, 21_000L, listOf(0L, 11_000L, 10_000L), 42_000L, 63_000L, false, validTrace, null, emptyList(), 0, GapFlag.WARNING)
        statsStore.update(circuit, "", skippedSector)

        val loaded = statsStore.load(circuit, "")!!
        assertEquals(24_000L, loaded.stats.bestLapMs)
        assertEquals(8_000L, loaded.stats.bestSectors[0])
        assertEquals(8_000L, loaded.stats.bestSectors[1])
        assertEquals(8_000L, loaded.stats.bestSectors[2])
    }

    @Test
    fun testGpsImuFusionBiasCalibrationAndDeadReckoning() {
        val fusion = GpsImuFusion()
        // Simulem biaix constant de muntatge (+0.2 G) mentre el GPS circula a velocitat constant (72 km/h = 20 m/s)
        var tMs = 1_000L
        var tNs = 1_000_000_000L
        repeat(25) {
            fusion.onImuSample(ImuTelemetryData(timestampNanos = tNs, gLongitudinal = 0.2f))
            fusion.fuseGpsFix(72.0, tMs)
            tMs += 500L
            tNs += 500_000_000L
        }
        // Després d'autocalibrar-se, l'acceleració neta corregida ha d'estar propera a 0 m/s^2
        assertTrue("El biaix IMU s'ha d'autocalibrar cap a ~0, obtingut=${fusion.correctedAccelMs2()}", kotlin.math.abs(fusion.correctedAccelMs2()) < 0.35)

        // Ara apliquem una acceleració real forta (+0.6 G extra sobre el biaix) i fem predicció de micro-tall (0.5 s)
        fusion.onImuSample(ImuTelemetryData(timestampNanos = tNs, gLongitudinal = 0.8f, yawRateRadSec = 0.2f))
        val step = fusion.predictStep(0.5, 0.0)
        // A ~20 m/s durant 0.5 s amb acceleració positiva ha de recórrer > 10 m i superar 72 km/h
        assertTrue("Desplaçament esperat > 10 m, obtingut=${step[1]}", step[1] > 10.0)
        assertTrue("Velocitat predita ha de créixer per sobre de 72 km/h, obtinguda=${step[2]}", step[2] > 72.0)
    }
}
