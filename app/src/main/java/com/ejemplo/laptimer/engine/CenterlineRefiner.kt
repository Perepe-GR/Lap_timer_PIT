package com.ejemplo.laptimer.engine

import com.ejemplo.laptimer.LatLon
import com.ejemplo.laptimer.LocalFrame
import com.ejemplo.laptimer.RefSample
import com.ejemplo.laptimer.ReferenceLap
import kotlin.math.hypot

/** Builds synthetic references and safely blends clean lap traces into a centerline. */
object CenterlineRefiner {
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

    fun refineBounded(
        base: List<LatLon>,
        lapSamples: List<LatLon>,
        alpha: Double = 0.20,
        maxShiftMeters: Double = 3.0
    ): List<LatLon> {
        if (base.size < 3 || lapSamples.size < 2) return base.toList()
        val frame = LocalFrame(base.map { it.lat }.average(), base.map { it.lon }.average())
        val sampleXY = lapSamples.map { frame.x(it.lon) to frame.y(it.lat) }
        val sampleCum = DoubleArray(sampleXY.size)
        for (i in 1 until sampleXY.size) {
            sampleCum[i] = sampleCum[i - 1] + hypot(sampleXY[i].first - sampleXY[i - 1].first, sampleXY[i].second - sampleXY[i - 1].second)
        }
        if (sampleCum.last() < 1e-6) return base.toList()
        val weight = alpha.coerceIn(0.0, 1.0)
        val limit = maxShiftMeters.coerceAtLeast(0.0)
        return base.mapIndexed { index, point ->
            val target = sampleCum.last() * index / base.size
            var segment = 0
            while (segment < sampleCum.lastIndex - 1 && sampleCum[segment + 1] < target) segment++
            val span = sampleCum[segment + 1] - sampleCum[segment]
            val u = if (span > 1e-9) (target - sampleCum[segment]) / span else 0.0
            val nearest = (sampleXY[segment].first + (sampleXY[segment + 1].first - sampleXY[segment].first) * u) to
                (sampleXY[segment].second + (sampleXY[segment + 1].second - sampleXY[segment].second) * u)
            val bx = frame.x(point.lon)
            val by = frame.y(point.lat)
            val dx = (nearest.first - bx) * weight
            val dy = (nearest.second - by) * weight
            val shift = hypot(dx, dy)
            val scale = if (shift > limit && shift > 0.0) limit / shift else 1.0
            LatLon(frame.lat(by + dy * scale), frame.lon(bx + dx * scale))
        }
    }
}