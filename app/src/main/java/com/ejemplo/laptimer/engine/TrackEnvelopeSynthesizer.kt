package com.ejemplo.laptimer.engine

import com.ejemplo.laptimer.LatLon
import com.ejemplo.laptimer.LocalFrame
import com.ejemplo.laptimer.RefSample
import kotlin.math.hypot

object TrackEnvelopeSynthesizer {

    /**
     * Sintetitza o refina la línia central de la pista mitjançant la tècnica de Track Envelope (envolupant de traçades).
     * Si no hi ha cap línia central, utilitza la primera traçada neta com a base.
     * Si ja n'hi ha una, analitza les desviacions laterals de la nova volta i ajusta l'eix cap al centre geomètric de l'asfalt.
     */
    fun synthesize(
        samples: List<RefSample>,
        frame: LocalFrame,
        existing: List<LatLon>? = null,
        anchor: List<LatLon>? = null
    ): List<LatLon> {
        if (samples.size < 5) return existing ?: emptyList()

        // First pass: when no centerline exists, build one from the filtered trace.
        if (existing == null || existing.size < 3) {
            val decimated = decimateTrace(samples, frame, minStepM = 8.0)
            return smoothPoints(decimated)
        }

        // Refine against the immutable anchor when available to avoid lateral drift.
        val base = anchor?.takeIf { it.size >= 3 } ?: existing
        val centerline = TrackCenterline(base, frame)
        val nBuckets = (centerline.totalLengthM / 10.0).toInt().coerceAtLeast(10)
        val bucketStep = centerline.totalLengthM / nBuckets

        val dMin = DoubleArray(nBuckets) { 0.0 }
        val dMax = DoubleArray(nBuckets) { 0.0 }
        val bucketCounts = IntArray(nBuckets) { 0 }

        for (sample in samples) {
            val proj = centerline.project(sample.x, sample.y)
            if (proj.distanceMeters > 30.0) continue // Ometre punts fora de pista o excursions

            val bIdx = (proj.s / bucketStep).toInt().coerceIn(0, nBuckets - 1)
            bucketCounts[bIdx]++
            if (proj.d < dMin[bIdx]) dMin[bIdx] = proj.d
            if (proj.d > dMax[bIdx]) dMax[bIdx] = proj.d
        }

        // Average lateral correction dOffset = (dMin + dMax) / 2 per bucket.
        val adjusted = ArrayList<LatLon>(base.size)
        for (pt in base) {
            val x = frame.x(pt.lon)
            val y = frame.y(pt.lat)
            val proj = centerline.project(x, y)
            val bIdx = (proj.s / bucketStep).toInt().coerceIn(0, nBuckets - 1)

            if (bucketCounts[bIdx] > 0) {
                val offset = (dMin[bIdx] + dMax[bIdx]) * 0.5 * 0.3 // Taxa d'aprenentatge suau (30%)
                val newX = x + proj.nx * offset
                val newY = y + proj.ny * offset
                adjusted.add(LatLon(frame.lat(newY), frame.lon(newX)))
            } else {
                adjusted.add(pt)
            }
        }

        val smoothed = smoothPoints(adjusted)
        return if (anchor != null && anchor.size >= 3) CenterlineRefiner.clampToAnchor(anchor, smoothed) else smoothed
    }

    fun traceDistanceM(samples: List<RefSample>): Double {
        var d = 0.0
        for (i in 1 until samples.size) {
            d += hypot(samples[i].x - samples[i - 1].x, samples[i].y - samples[i - 1].y)
        }
        return d
    }

    private fun decimateTrace(samples: List<RefSample>, frame: LocalFrame, minStepM: Double): List<LatLon> {
        val result = ArrayList<LatLon>()
        var lastX = samples.first().x
        var lastY = samples.first().y
        result.add(LatLon(frame.lat(lastY), frame.lon(lastX)))

        for (i in 1 until samples.size) {
            val s = samples[i]
            if (hypot(s.x - lastX, s.y - lastY) >= minStepM) {
                lastX = s.x
                lastY = s.y
                result.add(LatLon(frame.lat(lastY), frame.lon(lastX)))
            }
        }
        if (result.size >= 4) {
            val first = samples.first()
            if (hypot(lastX - first.x, lastY - first.y) < minStepM * 0.5) {
                result.removeAt(result.size - 1)
            }
        }
        return result
    }

    private fun smoothPoints(points: List<LatLon>): List<LatLon> {
        if (points.size < 4) return points
        val n = points.size
        val smoothed = ArrayList<LatLon>(n)

        for (i in 0 until n) {
            val prev = points[(i - 1 + n) % n]
            val curr = points[i]
            val next = points[(i + 1) % n]
            val lat = prev.lat * 0.25 + curr.lat * 0.5 + next.lat * 0.25
            val lon = prev.lon * 0.25 + curr.lon * 0.5 + next.lon * 0.25
            smoothed.add(LatLon(lat, lon))
        }
        return smoothed
    }
}
