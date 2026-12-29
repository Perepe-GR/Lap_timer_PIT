package com.ejemplo.laptimer.engine

import com.ejemplo.laptimer.*
import kotlin.math.roundToLong

/** Session and timing state, independent from GPS sampling and gate detection. */
internal class LapStateTracker(
    private val n: Int,
    initial: Persisted?,
    private val canSynthesizeCenterline: Boolean,
    initialCenterline: List<LatLon>?,
    private val frame: LocalFrame,
    private val circuit: Circuit,
) {
    var lapStart: Double? = null; private set
    var invalid = false; private set
    var expected = 0; private set
    private var splitStart = 0.0
    val splits = ArrayList<Long>()
    val trace = ArrayList<RefSample>()
    var lapsCompleted = 0; private set
    var lastLapMs: Long? = null; private set
    var bestLapMs: Long? = null; private set
    private val histBest = LongArray(n) { Long.MAX_VALUE }
    private val sessBest = LongArray(n) { Long.MAX_VALUE }
    private var marks = arrayOfNulls<SectorMark>(n)
    private var prevMarks = arrayOfNulls<SectorMark>(n)
    var reference: ReferenceLap? = null; private set
    var refSamples: List<RefSample>? = null; private set
    var special = 0; private set
    var gapWarning = false; private set
    var gapInvalid = false; private set
    private var centerlinePoints = initialCenterline
    private val anchorCenterline: List<LatLon>? = initialCenterline?.toList()
    private var trackCenterline = LapEvaluator.buildCenterline(centerlinePoints, frame, circuit)
    private var syntheticReference = false
    private val sectorCalculator = SectorCalculator(n, histBest, sessBest)
    private val deltaCalculator = DeltaCalculator()

    init {
        initial?.let {
            if (it.stats.bestSectors.size == n) it.stats.bestSectors.copyInto(histBest)
            bestLapMs = it.stats.bestLapMs
            if (it.ref != null && it.ref.size >= 2) {
                refSamples = it.ref
                reference = ReferenceLap(it.ref, trackCenterline)
            }
        }
        if (reference == null && circuit.hasCenterline && !circuit.centerlineAuto && trackCenterline != null) {
            reference = CenterlineRefiner.buildInitialReference(trackCenterline!!)
            syntheticReference = true
        }
    }

    fun setGap(state: GapHandler.GapState) {
        if (state == GapHandler.GapState.INVALID) { invalidate(); gapInvalid = true }
        else if (state == GapHandler.GapState.WARNING) gapWarning = true
    }
    fun invalidate() { if (lapStart != null) invalid = true }
    fun gapFlag() = when { gapInvalid || invalid -> GapFlag.INVALID; gapWarning -> GapFlag.WARNING; else -> GapFlag.NONE }
    fun persist() = PersistData(bestLapMs, LongArray(n) { minOf(histBest[it], sessBest[it]) }, refSamples)
    fun reset() {
        special = 0; lapStart = null; invalid = false; expected = 0; lapsCompleted = 0; lastLapMs = null
        sessBest.fill(Long.MAX_VALUE); marks = arrayOfNulls(n); prevMarks = arrayOfNulls(n)
        gapWarning = false; gapInvalid = false; trace.clear(); splits.clear()
        reference?.reset(); deltaCalculator.reset()
    }
    fun state(current: Long?, delta: Double?, rate: Double, speed: Double, time: Long, gap: GapHandler.GapState): EngineState = EngineState(
        lapStart != null, lapsCompleted + 1, minOf(expected + 1, n), n, current, lastLapMs, bestLapMs,
        sectorCalculator.optimal(), delta, speed, time,
        (if (marks.any { it != null }) marks else prevMarks).toList(), invalid, gap, rate
    )
    fun currentMarks(): Array<SectorMark?> = marks
    fun startLap(time: Double, x: Double, y: Double) {
        special = 0; lapStart = time; invalid = false; expected = 0; splitStart = time
        gapWarning = false; gapInvalid = false; splits.clear(); trace.clear(); trace.add(RefSample(0L, x, y))
        prevMarks = marks; marks = arrayOfNulls(n); reference?.reset(); deltaCalculator.reset()
    }
    fun startOutLap(time: Double, x: Double, y: Double) { startLap(time, x, y); special = 1 }
    fun endInLap(time: Double, count: Boolean, emit: (LapResult) -> Unit) {
        val start = lapStart
        if (start != null && special == 0) {
            val lap = (time - start).roundToLong()
            if (lap >= LapEngine.MIN_LAP_MS) {
                val resultSplits = ArrayList(splits).apply { add((time - splitStart).roundToLong()) }
                if (count) lapsCompleted++
                emit(LapEvaluator.buildSpecialResult(if (count) lapsCompleted else 0, lap, resultSplits, start.roundToLong(), time.roundToLong(), marks, 2, gapFlag()))
            }
        }
        lapStart = null; invalid = false; special = 0; expected = 0; splits.clear(); trace.clear(); deltaCalculator.reset()
    }
    fun onGate(time: Double, x: Double, y: Double, hit: Int, outlapCounts: Boolean, onBoundary: () -> Unit, onCenterline: (List<LatLon>) -> Unit, emit: (LapResult) -> Unit) {
        val hadSkipped = hit > expected
        if (hadSkipped) {
            gapWarning = true
            for (s in expected until hit) { splits.add(0L); if (s < n) marks[s] = SectorMark(0L, MarkKind.NEUTRAL) }
            expected = hit
        }
        val split = (time - splitStart).roundToLong(); splits.add(split)
        if (expected < n) marks[expected] = SectorMark(split, if (hadSkipped || invalid || gapInvalid) MarkKind.NEUTRAL else sectorCalculator.kindFor(expected, split))
        splitStart = time; expected++; onBoundary()
        if (expected < n) return
        val start = lapStart ?: return
        val lap = (time - start).roundToLong(); val flag = gapFlag()
        if (special == 1) {
            if (lap >= LapEngine.MIN_LAP_MS) { if (outlapCounts) lapsCompleted++; emit(LapEvaluator.buildSpecialResult(if (outlapCounts) lapsCompleted else 0, lap, ArrayList(splits), start.roundToLong(), time.roundToLong(), marks, 1, flag)) }
            startLap(time, x, y); return
        }
        if (lap >= LapEngine.MIN_LAP_MS) finishNormalLap(start, time, lap, x, y, flag, onCenterline, emit)
        startLap(time, x, y)
    }
    private fun finishNormalLap(start: Double, time: Double, lap: Long, x: Double, y: Double, flag: GapFlag, onCenterline: (List<LatLon>) -> Unit, emit: (LapResult) -> Unit) {
        lastLapMs = lap; lapsCompleted++; trace.add(RefSample(lap, x, y))
        val copy = ArrayList(trace); val oldBest = bestLapMs; val deltaMs = oldBest?.let { lap - it }
        val (isBest, updateSectors, updatedCl) = LapEvaluator.evaluateNormalLap(n, lap, oldBest, splits, copy, refSamples, invalid, gapInvalid, gapWarning, canSynthesizeCenterline, centerlinePoints, frame, anchorCenterline)
        if (updateSectors) for (i in splits.indices) if (splits[i] < sessBest[i]) sessBest[i] = splits[i]
        updatedCl?.let { centerlinePoints = it; trackCenterline = LapEvaluator.buildCenterline(it, frame, circuit); onCenterline(it) }
        val cleanLap = !invalid && !gapInvalid && !gapWarning && splits.size == n && splits.all { it > 0L }
        if (cleanLap && special == 0 && circuit.hasCenterline && !circuit.centerlineAuto && centerlinePoints != null && copy.size >= 2) {
            val realLine = copy.map { LatLon(frame.lat(it.y), frame.lon(it.x)) }
            val refined = CenterlineRefiner.refineBounded(anchorCenterline ?: centerlinePoints!!, realLine)
            centerlinePoints = refined
            trackCenterline = LapEvaluator.buildCenterline(refined, frame, circuit)
            onCenterline(refined)
            if (syntheticReference) {
                refSamples = copy
                reference = ReferenceLap(copy, trackCenterline)
                syntheticReference = false
            }
        }
        if (isBest) { bestLapMs = lap; refSamples = copy; reference = ReferenceLap(copy, trackCenterline) }
        else if (updatedCl != null) refSamples?.let { reference = ReferenceLap(it, trackCenterline) }
        emit(LapResult(lapsCompleted, lap, ArrayList(splits), start.roundToLong(), time.roundToLong(), isBest, copy, deltaMs, marks.toList(), 0, flag))
    }
    fun updateDelta(rel: Double, x: Double, y: Double, speed: Double, time: Long): Pair<Double?, Double> {
        if (special != 0) return null to 0.0
        val delta = deltaCalculator.calculate(rel, x, y, speed, reference, time)
        return delta to if (delta != null) deltaCalculator.currentRate() else 0.0
    }
}