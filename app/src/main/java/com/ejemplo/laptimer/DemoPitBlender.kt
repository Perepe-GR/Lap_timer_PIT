package com.ejemplo.laptimer

import kotlin.math.min
import kotlin.math.sqrt

/** Pure pit-lane blender for real telemetry replay (DemoRealReplay + DemoCircuit). */
object DemoPitBlender {
    data class Pose(val lat: Double, val lon: Double, val speedKmh: Float, val courseDeg: Double)
    private enum class Phase { IDLE, ENTER, PIT, STOP, EXIT, MERGE }
    private const val PIT_V = 8.0; private const val ACCEL = 2.5; private const val DECEL = 3.0
    private const val ENTER_MS = 1500.0; private const val MERGE_MS = 1200.0; private const val MAX_DT = 1000L

    var active = false
        private set
    var entryIdx = -1
        private set
    var exitIdx = -1
        private set
    var resumeIndex = -1
        private set

    private var phase = Phase.IDLE; private var stopMs = 0L; private var elapsedMs = 0L
    private var stopElapsedMs = 0L; private var pitDist = 0.0; private var pitV = 0.0
    private var stopDist = 0.0; private var mergeT = 0.0; private var mergeIdx = 0
    private var enterFrom = Pose(0.0, 0.0, 0f, 0.0); private var mergeFrom = Pose(0.0, 0.0, 0f, 0.0)

    /** Starts a pit stop of [stopMs] ms using the replay samples nearest to pit entry/exit. */
    fun requestPit(stopMs: Long): Boolean {
        if (!DemoRealReplay.active || !DemoCircuit.hasPitLane) return false
        if (DemoRealReplay.size() < 2 || DemoCircuit.PIT_LENGTH <= 0.0) return false
        val pIn = pitPoseAt(0.0); val pOut = pitPoseAt(DemoCircuit.PIT_LENGTH)
        entryIdx = DemoRealReplay.nearestIndex(pIn.lat, pIn.lon)
        exitIdx = DemoRealReplay.nearestIndex(pOut.lat, pOut.lon)
        if (entryIdx < 0 || exitIdx < 0) return false
        this.stopMs = stopMs.coerceAtLeast(0L)
        stopDist = (DemoCircuit.PIT_LENGTH * 0.45).coerceIn(5.0, DemoCircuit.PIT_LENGTH)
        enterFrom = replayPose(entryIdx)
        elapsedMs = 0L; stopElapsedMs = 0L; pitDist = 0.0; pitV = PIT_V; mergeT = 0.0
        resumeIndex = -1; phase = Phase.ENTER; active = true
        return true
    }

    /** Advances the blender with the active replay dtMs; returns null when idle. */
    fun step(dtMs: Long): Pose? {
        if (!active) return null
        if (DemoRealReplay.size() < 2) { reset(); return null }
        val dt = if (phase == Phase.MERGE)
            DemoRealReplay.dtMs.getOrElse(mergeIdx) { dtMs }.coerceIn(1L, MAX_DT)
        else dtMs.coerceIn(1L, MAX_DT)
        return when (phase) {
            Phase.ENTER -> stepEnter(dt)
            Phase.PIT -> stepPit(dt)
            Phase.STOP -> stepStop(dt)
            Phase.EXIT -> stepExit(dt)
            Phase.MERGE -> stepMerge(dt)
            Phase.IDLE -> null
        }
    }

    fun reset() {
        active = false; phase = Phase.IDLE; entryIdx = -1; exitIdx = -1; resumeIndex = -1
        elapsedMs = 0L; stopElapsedMs = 0L; pitDist = 0.0; pitV = 0.0; mergeT = 0.0
    }

    private fun stepEnter(dt: Long): Pose {
        elapsedMs += dt
        val t = (elapsedMs / ENTER_MS).coerceIn(0.0, 1.0)
        val pose = lerp(enterFrom, pitPoseAt(0.0), t)
        if (t >= 1.0) { phase = Phase.PIT; pitDist = 0.0; pitV = min(PIT_V, enterFrom.speedKmh / 3.6) }
        return pose
    }

    private fun stepPit(dt: Long): Pose {
        val dtSec = dt / 1000.0
        val remaining = (stopDist - pitDist).coerceAtLeast(0.0)
        val target = min(PIT_V, sqrt(2.0 * DECEL * remaining))
        pitV = if (pitV > target) maxOf(target, pitV - 4.0 * dtSec) else minOf(target, pitV + 2.0 * dtSec)
        pitDist = min(stopDist, pitDist + pitV * dtSec)
        if (remaining <= 0.05 || pitDist >= stopDist - 0.05) {
            pitDist = stopDist; pitV = 0.0; stopElapsedMs = 0L; phase = Phase.STOP
        }
        return pitPoseAt(pitDist).copy(speedKmh = (pitV * 3.6).toFloat())
    }

    private fun stepStop(dt: Long): Pose {
        stopElapsedMs += dt
        if (stopElapsedMs >= stopMs) { phase = Phase.EXIT; pitV = 0.0 }
        return pitPoseAt(stopDist).copy(speedKmh = 0f)
    }

    private fun stepExit(dt: Long): Pose {
        val dtSec = dt / 1000.0
        pitV = min(PIT_V, pitV + ACCEL * dtSec)
        pitDist = min(DemoCircuit.PIT_LENGTH, pitDist + pitV * dtSec)
        val pose = pitPoseAt(pitDist).copy(speedKmh = (pitV * 3.6).toFloat())
        if (pitDist >= DemoCircuit.PIT_LENGTH - 0.05) {
            phase = Phase.MERGE; mergeT = 0.0; mergeFrom = pose; mergeIdx = exitIdx
        }
        return pose
    }

    private fun stepMerge(dt: Long): Pose {
        val n = DemoRealReplay.size()
        val target = replayPose(exitIdx)
        mergeT = (mergeT + dt / MERGE_MS).coerceIn(0.0, 1.0)
        mergeIdx = (mergeIdx + 1) % n
        if (mergeT < 1.0) return lerp(mergeFrom, target, mergeT)
        active = false; phase = Phase.IDLE; resumeIndex = exitIdx
        return target
    }

    private fun replayPose(index: Int): Pose {
        val n = DemoRealReplay.size(); val i = ((index % n) + n) % n
        return Pose(DemoRealReplay.lats[i], DemoRealReplay.lons[i], DemoRealReplay.kmhs[i], DemoRealReplay.courseDeg(i))
    }

    private fun pitPoseAt(u: Double): Pose {
        val p = DemoCircuit.pitPose(u)
        return Pose(DemoCircuit.frame.lat(p[1]), DemoCircuit.frame.lon(p[0]), (pitV * 3.6).toFloat(), p[2])
    }

    private fun lerp(a: Pose, b: Pose, t: Double): Pose {
        val f = t.coerceIn(0.0, 1.0)
        val d = ((b.courseDeg - a.courseDeg + 540.0) % 360.0) - 180.0
        return Pose(
            a.lat + (b.lat - a.lat) * f, a.lon + (b.lon - a.lon) * f,
            (a.speedKmh + (b.speedKmh - a.speedKmh) * f).toFloat(), (a.courseDeg + d * f + 360.0) % 360.0
        )
    }
}
