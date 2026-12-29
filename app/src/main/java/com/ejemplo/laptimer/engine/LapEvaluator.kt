package com.ejemplo.laptimer.engine

import com.ejemplo.laptimer.Circuit
import com.ejemplo.laptimer.GapFlag
import com.ejemplo.laptimer.LapResult
import com.ejemplo.laptimer.LatLon
import com.ejemplo.laptimer.LocalFrame
import com.ejemplo.laptimer.MarkKind
import com.ejemplo.laptimer.RefSample
import com.ejemplo.laptimer.SectorMark

internal data class LapEvalResult(
    val isBest: Boolean,
    val canUpdateSessionBest: Boolean,
    val updatedCenterline: List<LatLon>?
)

/** Valida voltes tancades i sintetitza/refina l'eix central quan correspon. */
internal object LapEvaluator {

    fun evaluateNormalLap(
        n: Int,
        lapMs: Long,
        bestLapMs: Long?,
        splits: List<Long>,
        trace: List<RefSample>,
        refSamples: List<RefSample>?,
        lapInvalid: Boolean,
        hasGapInvalid: Boolean,
        hasGapWarning: Boolean,
        canSynthesizeCenterline: Boolean,
        centerlinePoints: List<LatLon>?,
        frame: LocalFrame,
        anchorCenterline: List<LatLon>? = null
    ): LapEvalResult {
        val allSectorsValid = splits.size == n && splits.all { it > 0L }
        val traceDist = TrackEnvelopeSynthesizer.traceDistanceM(trace)
        val minRequiredDist = refSamples?.let { TrackEnvelopeSynthesizer.traceDistanceM(it) * 0.9 } ?: 50.0
        val traceDistValid = trace.size >= 10 && traceDist >= minRequiredDist
        val noCriticalGaps = !lapInvalid && !hasGapInvalid && !hasGapWarning
        val canUpdateSessBest = !lapInvalid && !hasGapInvalid && allSectorsValid
        val isBest = noCriticalGaps && allSectorsValid && traceDistValid && (bestLapMs == null || lapMs < bestLapMs)

        val updatedCl = if (canSynthesizeCenterline && noCriticalGaps && allSectorsValid && trace.size >= 10 && traceDist >= 50.0) {
            TrackEnvelopeSynthesizer.synthesize(trace, frame, centerlinePoints, anchorCenterline).takeIf { it.size >= 3 }
        } else {
            null
        }
        return LapEvalResult(isBest, canUpdateSessBest, updatedCl)
    }

    fun buildCenterline(points: List<LatLon>?, frame: LocalFrame, circuit: Circuit): TrackCenterline? =
        if (points != null && points.size >= 3) TrackCenterline(points, frame, circuit.finish) else null

    fun buildSpecialResult(
        lapNumber: Int,
        lapMs: Long,
        splits: List<Long>,
        startMs: Long,
        endMs: Long,
        marks: Array<SectorMark?>,
        kind: Int,
        gapFlag: GapFlag
    ): LapResult {
        val mk = marks.toMutableList()
        if (kind == 1 && mk.isNotEmpty() && splits.isNotEmpty()) mk[0] = SectorMark(splits[0], MarkKind.NEUTRAL)
        if (kind == 2 && splits.isNotEmpty()) {
            val lastIdx = splits.size - 1
            if (lastIdx < mk.size) mk[lastIdx] = SectorMark(splits[lastIdx], MarkKind.NEUTRAL)
        }
        return LapResult(lapNumber, lapMs, splits, startMs, endMs, isBest = false, emptyList(), null, mk, kind, gapFlag)
    }
}
