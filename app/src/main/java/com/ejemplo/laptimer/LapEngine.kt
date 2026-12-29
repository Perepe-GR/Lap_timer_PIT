package com.ejemplo.laptimer

import com.ejemplo.laptimer.engine.*
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToLong

/** Motor de cronometraje: adapta fixes GPS, detecta cruces y delega el estado de vuelta. */
class LapEngine(private val circuit: Circuit, initial: Persisted? = null) {
    companion object { const val MIN_LAP_MS = 10_000L; const val MAX_GAP_MS = 3_000L }

    private val detector = LapDetector(circuit)
    private val gpsFilter = GpsFilter()
    private val gapHandler = GapHandler()
    private val imuFusion = GpsImuFusion()
    private val latestImu = AtomicReference<ImuTelemetryData?>(null)
    private val tracker = LapStateTracker(detector.n, initial, !circuit.hasCenterline || circuit.centerlineAuto,
        if (circuit.hasCenterline) circuit.centerline else null, detector.frame, circuit)
    private var hasPrev = false
    private var prevX = 0.0; private var prevY = 0.0; private var prevSpeedKmh = 0.0; private var prevT = 0L
    private var inPit = false

    var onLap: ((LapResult) -> Unit)? = null
    var onCenterlineUpdated: ((List<LatLon>) -> Unit)? = null
    @Volatile var outlapCounts = false
    @Volatile var inlapCounts = false
    var onBoundary: (() -> Unit)? = null
    var onPitIn: (() -> Unit)? = null
    var onPitOut: (() -> Unit)? = null

    fun onImu(data: ImuTelemetryData) { latestImu.set(data) }
    @Synchronized fun isRunning() = tracker.lapStart != null
    @Synchronized fun setInPit(v: Boolean) { inPit = v }
    @Synchronized fun invalidateCurrentLap() { tracker.invalidate() }

    @Synchronized fun resetSession() {
        tracker.reset(); hasPrev = false; inPit = false; prevSpeedKmh = 0.0
        latestImu.set(null); imuFusion.reset(); gpsFilter.reset(); gapHandler.reset()
    }

    @Synchronized fun persistData(): PersistData = tracker.persist()

    @Synchronized
    fun onFix(lat: Double, lon: Double, speedKmh: Double, rawTimeMs: Long, hdop: Double = 0.0): EngineState {
        latestImu.getAndSet(null)?.let { imuFusion.onImuSample(it) }
        val time = gapHandler.adjust(gpsFilter.filterTime(rawTimeMs)); val gap = gapHandler.state()
        tracker.setGap(gap)
        if (!gpsFilter.isFixPlausible(lat, lon, speedKmh, time, hdop)) {
            val current = tracker.lapStart?.let { (time - it).roundToLong() }
            return tracker.state(current, null, 0.0, speedKmh, time, gap)
        }
        val fused = imuFusion.fuseGpsFix(speedKmh, time).speedKmh
        val x = detector.frame.x(lon); val y = detector.frame.y(lat)
        if (hasPrev && time > prevT && time - prevT <= MAX_GAP_MS)
            processSegment(prevX, prevY, prevSpeedKmh, prevT.toDouble(), x, y, fused, time.toDouble())
        hasPrev = true; prevX = x; prevY = y; prevSpeedKmh = fused; prevT = time
        val start = tracker.lapStart
        var current: Long? = null; var delta: Double? = null; var rate = 0.0
        if (start != null) {
            val rel = time - start; current = rel.roundToLong()
            if (rel > 0.0) tracker.trace.add(RefSample(current, x, y))
            val result = tracker.updateDelta(rel, x, y, fused, time); delta = result.first; rate = result.second
        }
        return tracker.state(current, delta, rate, speedKmh, time, gap)
    }

    private fun processSegment(x1: Double, y1: Double, v1: Double, t1: Double, x2: Double, y2: Double, v2: Double, t2: Double) {
        detector.checkPitCrossing(inPit, x1, y1, x2, y2)?.let { (entering, f) ->
            val tc = crossingTime(t1, v1, t2, v2, x1, y1, x2, y2, f); val x = x1 + (x2 - x1) * f; val y = y1 + (y2 - y1) * f
            if (entering) { inPit = true; tracker.endInLap(tc, inlapCounts) { onLap?.invoke(it) }; onPitIn?.invoke() }
            else { inPit = false; tracker.startOutLap(tc, x, y); onPitOut?.invoke() }
        }
        detector.checkGateCrossing(tracker.lapStart != null, tracker.expected, x1, y1, x2, y2)?.let { (idx, f) ->
            val tc = crossingTime(t1, v1, t2, v2, x1, y1, x2, y2, f); val x = x1 + (x2 - x1) * f; val y = y1 + (y2 - y1) * f
            if (idx >= 0) tracker.onGate(tc, x, y, idx, outlapCounts, { onBoundary?.invoke() }, { onCenterlineUpdated?.invoke(it) }) { onLap?.invoke(it) }
            else tracker.startLap(tc, x, y)
        }
    }

    private fun crossingTime(t1: Double, v1: Double, t2: Double, v2: Double, x1: Double, y1: Double, x2: Double, y2: Double, f: Double) =
        detector.interpolateCrossingTime(t1, v1, t2, v2, x1, y1, x2, y2, f)
}