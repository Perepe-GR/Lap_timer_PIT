package com.ejemplo.laptimer

import com.ejemplo.laptimer.engine.DeltaCalculator
import com.ejemplo.laptimer.engine.GapHandler
import com.ejemplo.laptimer.engine.GpsFilter
import com.ejemplo.laptimer.engine.GpsImuFusion
import com.ejemplo.laptimer.engine.ImuTelemetryData
import com.ejemplo.laptimer.engine.LapDetector
import com.ejemplo.laptimer.engine.LapEvaluator
import com.ejemplo.laptimer.engine.SectorCalculator
import java.util.concurrent.atomic.AtomicReference
import kotlin.math.roundToLong

/** Motor de cronometraje: detecta meta/sectores, fusió GPS+IMU, traza de referencia i delta en viu. */
class LapEngine(private val circuit: Circuit, initial: Persisted? = null) {

    companion object {
        const val MIN_LAP_MS = 10_000L
        const val MAX_GAP_MS = 3_000L
    }

    private val detector = LapDetector(circuit)
    private val gpsFilter = GpsFilter()
    private val deltaCalculator = DeltaCalculator()
    private val gapHandler = GapHandler()
    private val imuFusion = GpsImuFusion()
    private val latestImu = AtomicReference<ImuTelemetryData?>(null)
    private val n = detector.n

    private var hasPrev = false
    private var prevX = 0.0
    private var prevY = 0.0
    private var prevSpeedKmh = 0.0
    private var prevT = 0L

    private var lapStart: Double? = null
    private var lapInvalid = false
    private var expected = 0
    private var splitStart = 0.0
    private val currentSplits = ArrayList<Long>()
    private val trace = ArrayList<RefSample>()

    private var lapsCompleted = 0
    private var lastLapMs: Long? = null
    private var bestLapMs: Long? = null
    private val histBest = LongArray(n) { Long.MAX_VALUE }
    private val sessBest = LongArray(n) { Long.MAX_VALUE }
    private var marks = arrayOfNulls<SectorMark>(n)
    private var prevMarks = arrayOfNulls<SectorMark>(n)
    private var reference: ReferenceLap? = null
    private var refSamples: List<RefSample>? = null
    private var inPit = false
    private var special = 0
    private var currentLapHasGapWarning = false
    private var currentLapHasGapInvalid = false

    private val sectorCalculator = SectorCalculator(n, histBest, sessBest)
    private val canSynthesizeCenterline = !circuit.hasCenterline || circuit.centerlineAuto
    private var centerlinePoints: List<LatLon>? = if (circuit.hasCenterline) circuit.centerline else null
    private var trackCenterline = LapEvaluator.buildCenterline(centerlinePoints, detector.frame, circuit)

    var onLap: ((LapResult) -> Unit)? = null
    var onCenterlineUpdated: ((List<LatLon>) -> Unit)? = null
    @Volatile var outlapCounts = false
    @Volatile var inlapCounts = false
    var onBoundary: (() -> Unit)? = null
    var onPitIn: (() -> Unit)? = null
    var onPitOut: (() -> Unit)? = null

    init {
        if (initial != null) {
            val s = initial.stats
            if (s.bestSectors.size == n) for (i in 0 until n) histBest[i] = s.bestSectors[i]
            bestLapMs = s.bestLapMs
            val r = initial.ref
            if (r != null && r.size >= 2) { refSamples = r; reference = ReferenceLap(r, trackCenterline) }
        }
    }

    fun onImu(data: ImuTelemetryData) { latestImu.set(data) }

    @Synchronized fun isRunning(): Boolean = lapStart != null
    @Synchronized fun setInPit(v: Boolean) { inPit = v }
    @Synchronized fun invalidateCurrentLap() { if (lapStart != null) lapInvalid = true }

    @Synchronized
    fun resetSession() {
        special = 0; lapStart = null; lapInvalid = false; expected = 0; lapsCompleted = 0; lastLapMs = null
        for (i in 0 until n) sessBest[i] = Long.MAX_VALUE
        marks = arrayOfNulls(n); prevMarks = arrayOfNulls(n)
        hasPrev = false; inPit = false; prevSpeedKmh = 0.0
        currentLapHasGapWarning = false; currentLapHasGapInvalid = false
        trace.clear(); currentSplits.clear()
        latestImu.set(null); imuFusion.reset()
        reference?.reset(); gpsFilter.reset(); deltaCalculator.reset(); gapHandler.reset()
    }

    @Synchronized
    fun persistData(): PersistData = PersistData(bestLapMs, LongArray(n) { minOf(histBest[it], sessBest[it]) }, refSamples)

    @Synchronized
    fun onFix(lat: Double, lon: Double, speedKmh: Double, rawTimeMs: Long): EngineState {
        latestImu.getAndSet(null)?.let { imuFusion.onImuSample(it) }
        val t = gapHandler.adjust(gpsFilter.filterTime(rawTimeMs))
        val gapState = gapHandler.state()
        if (gapState == GapHandler.GapState.INVALID) { invalidateCurrentLap(); currentLapHasGapInvalid = true }
        else if (gapState == GapHandler.GapState.WARNING) currentLapHasGapWarning = true

        if (!gpsFilter.isFixPlausible(lat, lon, speedKmh, t)) {
            return buildState(lapStart?.let { (t - it).roundToLong() }, null, 0.0, speedKmh, t, gapState)
        }

        val fusedKmh = imuFusion.fuseGpsFix(speedKmh, t).speedKmh
        val x = detector.frame.x(lon)
        val y = detector.frame.y(lat)
        if (hasPrev && t > prevT && t - prevT <= MAX_GAP_MS) {
            processSegment(prevX, prevY, prevSpeedKmh, prevT.toDouble(), x, y, fusedKmh, t.toDouble())
        }
        hasPrev = true; prevX = x; prevY = y; prevSpeedKmh = fusedKmh; prevT = t

        var current: Long? = null
        var delta: Double? = null
        var rate = 0.0
        val start = lapStart
        if (start != null) {
            val rel = t - start
            current = rel.roundToLong()
            if (rel > 0.0) trace.add(RefSample(current, x, y))
            if (special == 0) {
                delta = deltaCalculator.calculate(rel, x, y, fusedKmh, reference, t)
                if (delta != null) rate = deltaCalculator.currentRate()
            }
        }
        return buildState(current, delta, rate, speedKmh, t, gapState)
    }

    private fun buildState(
        current: Long?, delta: Double?, rate: Double, speedKmh: Double, t: Long, gapState: GapHandler.GapState,
    ): EngineState = EngineState(
        running = lapStart != null, lapNumber = lapsCompleted + 1, sector = minOf(expected + 1, n),
        sectorCount = n, currentLapMs = current, lastLapMs = lastLapMs, bestLapMs = bestLapMs,
        optimalMs = sectorCalculator.optimal(), deltaSec = delta, speedKmh = speedKmh, gpsTimeMs = t,
        marks = (if (marks.any { it != null }) marks else prevMarks).toList(),
        isInvalid = lapInvalid, gapState = gapState, deltaRate = rate
    )

    private fun processSegment(x1: Double, y1: Double, v1Kmh: Double, t1: Double, x2: Double, y2: Double, v2Kmh: Double, t2: Double) {
        detector.checkPitCrossing(inPit, x1, y1, x2, y2)?.let { (entering, f) ->
            val tc = detector.interpolateCrossingTime(t1, v1Kmh, t2, v2Kmh, x1, y1, x2, y2, f)
            val xc = x1 + (x2 - x1) * f; val yc = y1 + (y2 - y1) * f
            if (entering) { inPit = true; endInLap(tc); onPitIn?.invoke() }
            else { inPit = false; startOutLap(tc, xc, yc); onPitOut?.invoke() }
        }
        detector.checkGateCrossing(lapStart != null, expected, x1, y1, x2, y2)?.let { (gateIdx, f) ->
            val tc = detector.interpolateCrossingTime(t1, v1Kmh, t2, v2Kmh, x1, y1, x2, y2, f)
            val xc = x1 + (x2 - x1) * f; val yc = y1 + (y2 - y1) * f
            if (gateIdx >= 0) onGate(tc, xc, yc, gateIdx) else startLap(tc, xc, yc)
        }
    }

    private fun startLap(tc: Double, xc: Double, yc: Double) {
        special = 0; lapStart = tc; lapInvalid = false; expected = 0; splitStart = tc
        currentLapHasGapWarning = false; currentLapHasGapInvalid = false
        currentSplits.clear(); trace.clear(); trace.add(RefSample(0L, xc, yc))
        prevMarks = marks; marks = arrayOfNulls(n); reference?.reset(); deltaCalculator.reset()
    }

    private fun startOutLap(tc: Double, xc: Double, yc: Double) { startLap(tc, xc, yc); special = 1 }

    private fun endInLap(tc: Double) {
        val start = lapStart
        if (start != null && special == 0) {
            val lap = (tc - start).roundToLong()
            if (lap >= MIN_LAP_MS) {
                val splits = ArrayList(currentSplits).apply { add((tc - splitStart).roundToLong()) }
                if (inlapCounts) lapsCompleted++
                onLap?.invoke(LapEvaluator.buildSpecialResult(if (inlapCounts) lapsCompleted else 0, lap, splits, start.roundToLong(), tc.roundToLong(), marks, 2, currentGapFlag()))
            }
        }
        lapStart = null; lapInvalid = false; special = 0; expected = 0; currentSplits.clear(); trace.clear(); deltaCalculator.reset()
    }

    private fun currentGapFlag() = when {
        currentLapHasGapInvalid || lapInvalid -> GapFlag.INVALID
        currentLapHasGapWarning -> GapFlag.WARNING
        else -> GapFlag.NONE
    }

    private fun onGate(tc: Double, xc: Double, yc: Double, hitIdx: Int = expected) {
        val hadSkipped = hitIdx > expected
        if (hadSkipped) {
            currentLapHasGapWarning = true
            for (s in expected until hitIdx) { currentSplits.add(0L); if (s < marks.size) marks[s] = SectorMark(0L, MarkKind.NEUTRAL) }
            expected = hitIdx
        }
        val split = (tc - splitStart).roundToLong()
        currentSplits.add(split)
        if (expected < marks.size) {
            val mk = if (hadSkipped || lapInvalid || currentLapHasGapInvalid) MarkKind.NEUTRAL else sectorCalculator.kindFor(expected, split)
            marks[expected] = SectorMark(split, mk)
        }
        splitStart = tc; expected++; onBoundary?.invoke()
        if (expected < n) return

        val start = lapStart ?: return
        val lap = (tc - start).roundToLong()
        val gapFlag = currentGapFlag()
        if (special == 1) {
            if (lap >= MIN_LAP_MS) {
                if (outlapCounts) lapsCompleted++
                onLap?.invoke(LapEvaluator.buildSpecialResult(if (outlapCounts) lapsCompleted else 0, lap, ArrayList(currentSplits), start.roundToLong(), tc.roundToLong(), marks, 1, gapFlag))
            }
            startLap(tc, xc, yc); return
        }
        if (lap >= MIN_LAP_MS) {
            lastLapMs = lap; lapsCompleted++; trace.add(RefSample(lap, xc, yc))
            val copy = ArrayList(trace); val deltaMs = bestLapMs?.let { lap - it }
            val (isBest, canUpdateSessBest, updatedCl) = LapEvaluator.evaluateNormalLap(
                n, lap, bestLapMs, currentSplits, copy, refSamples, lapInvalid,
                currentLapHasGapInvalid, currentLapHasGapWarning, canSynthesizeCenterline, centerlinePoints, detector.frame
            )
            if (canUpdateSessBest) for (i in currentSplits.indices) if (currentSplits[i] < sessBest[i]) sessBest[i] = currentSplits[i]
            updatedCl?.let { pts ->
                centerlinePoints = pts; trackCenterline = LapEvaluator.buildCenterline(pts, detector.frame, circuit)
                onCenterlineUpdated?.invoke(pts)
            }
            if (isBest) { bestLapMs = lap; refSamples = copy; reference = ReferenceLap(copy, trackCenterline) }
            else if (updatedCl != null) { refSamples?.let { reference = ReferenceLap(it, trackCenterline) } }
            onLap?.invoke(LapResult(lapsCompleted, lap, ArrayList(currentSplits), start.roundToLong(), tc.roundToLong(), isBest, copy, deltaMs, marks.toList(), 0, gapFlag))
        }
        startLap(tc, xc, yc)
    }
}
