package com.ejemplo.laptimer.engine

import com.ejemplo.laptimer.LatLon
import com.ejemplo.laptimer.LocalFrame
import com.ejemplo.laptimer.RefSample
import com.ejemplo.laptimer.ReferenceLap
import kotlin.math.hypot

/** Builds synthetic references and safely blends clean lap traces into a centerline. */
object CenterlineRefiner {
    /** Maximum lateral shift (m) allowed from the anchor centerline. */
    const val DEFAULT_MAX_SHIFT_M = 3.5
    /** Maximum gap (m) between the last and first centerline node. */
    const val MAX_CLOSURE_M = 1.0

    fun buildInitialReference(centerline: TrackCenterline, defaultSpeedMs: Double = 18.0): ReferenceLap {
        val spacing = 5.0
        val count = (centerline.totalLengthM / spacing).toInt().coerceAtLeast(2)
        val frame = centerline.frameForRefinement
        val speed = defaultSpeedMs.coerceAtLeast(0.1)
        val samples = (0..count).map { i ->
            val s = centerline.totalLengthM * i / count
            val (x, y) = centerline.pointAt(s)
            RefSample((s / speed * 1000.0).toLong(), x, y)
        }
        return ReferenceLap(samples, centerline)
    }

    fun refineBounded(base: List<LatLon>, lapSamples: List<LatLon>, alpha: Double = 0.20, maxShiftMeters: Double = DEFAULT_MAX_SHIFT_M): List<LatLon> {
        if (base.size < 3 || lapSamples.size < 2) return base.toList()
        val frame = LocalFrame(base.map { it.lat }.average(), base.map { it.lon }.average())
        val sampleXY = lapSamples.map { frame.x(it.lon) to frame.y(it.lat) }
        val sampleCum = DoubleArray(sampleXY.size)
        for (i in 1 until sampleXY.size)
            sampleCum[i] = sampleCum[i - 1] + hypot(sampleXY[i].first - sampleXY[i - 1].first, sampleXY[i].second - sampleXY[i - 1].second)
        if (sampleCum.last() < 1e-6) return base.toList()
        val weight = alpha.coerceIn(0.0, 1.0)
        val refined = base.mapIndexed { index, point ->
            val target = sampleCum.last() * index / base.size
            var seg = 0
            while (seg < sampleCum.lastIndex - 1 && sampleCum[seg + 1] < target) seg++
            val span = sampleCum[seg + 1] - sampleCum[seg]
            val u = if (span > 1e-9) (target - sampleCum[seg]) / span else 0.0
            val nx = sampleXY[seg].first + (sampleXY[seg + 1].first - sampleXY[seg].first) * u
            val ny = sampleXY[seg].second + (sampleXY[seg + 1].second - sampleXY[seg].second) * u
            shift(frame, point, frame.lon(nx), frame.lat(ny), weight, maxShiftMeters)
        }
        return closeLoop(frame, refined)
    }

    /** Clamps every node of [candidate] within [maxShiftMeters] from [anchor] and closes the loop. */
    fun clampToAnchor(anchor: List<LatLon>, candidate: List<LatLon>, maxShiftMeters: Double = DEFAULT_MAX_SHIFT_M): List<LatLon> {
        if (anchor.size < 3 || candidate.isEmpty()) return anchor.toList()
        val frame = LocalFrame(anchor.map { it.lat }.average(), anchor.map { it.lon }.average())
        val clamped = anchor.mapIndexed { idx, ref ->
            val ci = (idx.toLong() * candidate.size / anchor.size).toInt().coerceIn(0, candidate.lastIndex)
            shift(frame, ref, candidate[ci].lon, candidate[ci].lat, 1.0, maxShiftMeters)
        }
        return closeLoop(frame, clamped)
    }

    private fun shift(frame: LocalFrame, from: LatLon, targetLon: Double, targetLat: Double, weight: Double, limitM: Double): LatLon {
        val bx = frame.x(from.lon); val by = frame.y(from.lat)
        val dx = (frame.x(targetLon) - bx) * weight; val dy = (frame.y(targetLat) - by) * weight
        val dist = hypot(dx, dy)
        val limit = limitM.coerceAtLeast(0.0)
        val scale = if (dist > limit && dist > 0.0) limit / dist else 1.0
        return LatLon(frame.lat(by + dy * scale), frame.lon(bx + dx * scale))
    }

    private fun closeLoop(frame: LocalFrame, points: List<LatLon>): List<LatLon> {
        if (points.size < 3) return points
        val a = points.first(); val b = points.last()
        val gap = hypot(frame.x(b.lon) - frame.x(a.lon), frame.y(b.lat) - frame.y(a.lat))
        return if (gap < MAX_CLOSURE_M) points else points.dropLast(1) + a
    }
}