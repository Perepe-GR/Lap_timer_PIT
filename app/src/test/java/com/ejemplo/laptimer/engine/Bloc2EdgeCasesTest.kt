package com.ejemplo.laptimer.engine

import com.ejemplo.laptimer.Circuit
import com.ejemplo.laptimer.GapFlag
import com.ejemplo.laptimer.GatePoint
import com.ejemplo.laptimer.LapEngine
import com.ejemplo.laptimer.LapResult
import com.ejemplo.laptimer.LocalFrame
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Bloc2EdgeCasesTest {

    @Test
    fun testOsmFetcherExcludesPitLaneAndSelectsMainRacewayLoop() {
        val frame = LocalFrame(41.5, 2.2)
        fun ptJson(x: Double, y: Double) =
            """{"lat": ${frame.lat(y)}, "lon": ${frame.lon(x)}}"""

        // JSON Overpass amb:
        // 1) Pit lane etiquetat (ha de quedar exclòs)
        // 2) Pista d'atletisme leisure=track llunyana (ha de quedar exclosa si hi ha raceway)
        // 3) Circuit principal dividit en 2 segments (un d'ells invertit)
        val json = """
        {
          "elements": [
            {
              "type": "way",
              "tags": { "highway": "raceway", "service": "pit_lane", "name": "Pit Lane" },
              "geometry": [${ptJson(0.0, 0.0)}, ${ptJson(0.0, 50.0)}, ${ptJson(-15.0, 50.0)}]
            },
            {
              "type": "way",
              "tags": { "leisure": "track" },
              "geometry": [${ptJson(400.0, 400.0)}, ${ptJson(450.0, 400.0)}, ${ptJson(450.0, 450.0)}, ${ptJson(400.0, 450.0)}]
            },
            {
              "type": "way",
              "tags": { "highway": "raceway" },
              "geometry": [${ptJson(0.0, 0.0)}, ${ptJson(0.0, 100.0)}, ${ptJson(100.0, 100.0)}]
            },
            {
              "type": "way",
              "tags": { "highway": "raceway" },
              "geometry": [${ptJson(0.0, 0.0)}, ${ptJson(100.0, 0.0)}, ${ptJson(100.0, 100.0)}]
            }
          ]
        }
        """.trimIndent()

        val result = OsmCenterlineFetcher.parseOverpassResponse(json, frame.lat(0.0), frame.lon(0.0))
        assertNotNull(result)
        assertEquals(5, result!!.size)
        // Verificar que no s'ha colat cap punt de la pista d'atletisme (x ~ 400) ni del pit lane (x = -15)
        for (p in result) {
            val x = frame.x(p.lon)
            assertTrue("No ha de contenir punts del pit lane ni de la pista llunyana (x=$x)", x in -5.0..105.0)
        }
    }

    @Test
    fun testLapEngineDoesNotPoisonOptimalOnSkippedSectorOrInvalidLap() {
        val frame = LocalFrame(41.0, 2.0)
        val finish = GatePoint(frame.lat(0.0), frame.lon(0.0), 0.0)
        val sector = GatePoint(frame.lat(100.0), frame.lon(50.0), 180.0)
        val circuit = Circuit("GuardTest", finish, listOf(sector))

        val engine = LapEngine(circuit)
        val results = ArrayList<LapResult>()
        engine.onLap = { results.add(it) }

        // Volta 1: saltem el sector (passem per meta -> tornem cap a meta sense passar per (50, 100))
        val skippedLap = listOf(
            0.0 to -10.0,
            0.0 to 10.0,
            0.0 to 40.0,
            20.0 to 40.0,
            20.0 to -10.0,
            0.0 to -10.0,
            0.0 to 10.0
        )
        var t = 1_000_000L
        for ((x, y) in skippedLap) {
            engine.onFix(frame.lat(y), frame.lon(x), 50.0, t)
            t += 2_000L
        }

        assertEquals(1, results.size)
        assertFalse("Una volta amb sector saltat no pot ser best", results[0].isBest)
        assertEquals(0L, results[0].splits[0])

        // L'òptim NO pot quedar enverinat amb 0L -> ha de seguir sent null!
        val stAfterSkipped = engine.onFix(frame.lat(15.0), frame.lon(0.0), 50.0, t)
        assertNull("optimalMs no s'ha d'actualitzar amb un sector de 0 ms", stAfterSkipped.optimalMs)

        // Volta 2: passem pel sector però la volta queda invalidada per tall GPS (>= 5000 ms)
        t += 6_000L
        engine.onFix(frame.lat(50.0), frame.lon(0.0), 50.0, t)
        t += 1_000L
        val invalidLapPts = listOf(
            0.0 to 90.0,
            25.0 to 110.0,
            50.0 to 110.0,
            50.0 to 80.0,
            50.0 to 20.0,
            50.0 to -10.0,
            25.0 to -15.0,
            0.0 to -10.0,
            0.0 to 10.0
        )
        for ((x, y) in invalidLapPts) {
            engine.onFix(frame.lat(y), frame.lon(x), 50.0, t)
            t += 1_500L
        }

        assertEquals(2, results.size)
        assertEquals(GapFlag.INVALID, results[1].gapFlag)
        assertFalse("Una volta INVALID no pot ser best", results[1].isBest)
        val stAfterInvalid = engine.onFix(frame.lat(15.0), frame.lon(0.0), 50.0, t)
        assertNull("optimalMs no s'ha d'actualitzar amb una volta INVALID", stAfterInvalid.optimalMs)
    }
}
