package com.ejemplo.laptimer

import com.ejemplo.laptimer.engine.TrackCenterline
import kotlin.math.hypot

data class RefMatch(val timeMs: Double, val speedKmh: Double)

/**
 * Vuelta de referencia (la mejor).
 * Si hay TrackCenterline disponible, interpola el tiempo según el progreso longitudinal s
 * de la pista, haciendo el delta inmune al radio o anchura de trazada.
 * De lo contrario, utiliza proyección ortogonal sobre la traza como fallback.
 */
class ReferenceLap(samples: List<RefSample>, private val centerline: TrackCenterline? = null) {
    private val n = samples.size
    private val xs = DoubleArray(n) { samples[it].x }
    private val ys = DoubleArray(n) { samples[it].y }
    private val ts = LongArray(n) { samples[it].t }
    private val cum = DoubleArray(n) // distancia acumulada a lo largo de la traza (m)
    private val vs = DoubleArray(n) // velocidad de referencia en km/h
    private val sCoord = if (centerline != null) DoubleArray(n) else null // progreso longitudinal s
    private var last = 0
    private var misses = 0

    init {
        for (i in 1 until n) {
            cum[i] = cum[i - 1] + hypot(xs[i] - xs[i - 1], ys[i] - ys[i - 1])
            val dtSec = (ts[i] - ts[i - 1]) / 1000.0
            val dsM = cum[i] - cum[i - 1]
            vs[i - 1] = if (dtSec > 0.001) (dsM / dtSec) * 3.6 else 0.0
        }
        if (n >= 2) vs[n - 1] = vs[n - 2]
        if (centerline != null && sCoord != null) {
            val len = centerline.totalLengthM
            for (i in 0 until n) {
                var s = centerline.project(xs[i], ys[i]).s
                if (i > n / 2 && len > 10.0 && s < sCoord[i - 1] - len * 0.5) {
                    s += len
                }
                sCoord[i] = s
            }
        }
    }

    fun reset() {
        last = 0
        misses = 0
    }

    fun timeAt(x: Double, y: Double): Double? = matchAt(x, y)?.timeMs

    fun matchAt(x: Double, y: Double): RefMatch? {
        if (n < 2) return null

        // 1. Projecció longitudinal curvilínia s si hi ha línia central definida
        val cl = centerline
        val sArr = sCoord
        if (cl != null && sArr != null) {
            val proj = cl.project(x, y, last)
            if (proj.distanceMeters > 45.0) {
                misses++
                return null
            }
            misses = 0
            var curS = proj.s
            val len = cl.totalLengthM
            if (len > 10.0) {
                if (last > n / 2 && curS < sArr[last] - len * 0.5) curS += len
                else if (last < n / 4 && curS > len * 0.8 && sArr[last] < len * 0.3) curS -= len
            }

            var lo = (last - 15).coerceAtLeast(0)
            var hi = (last + 35).coerceAtMost(n - 1)
            if (curS < sArr[lo] || curS > sArr[hi]) {
                lo = 0
                hi = n - 1
            }

            var bestIdx = lo
            var bestDiff = Double.MAX_VALUE
            for (i in lo until hi) {
                val s1 = sArr[i]
                val s2 = sArr[i + 1]
                if (curS in s1..s2) {
                    val ds = s2 - s1
                    val u = if (ds > 1e-6) (curS - s1) / ds else 0.0
                    last = i
                    val t = ts[i] + u * (ts[i + 1] - ts[i])
                    val v = vs[i] + u * (vs[i + 1] - vs[i])
                    return RefMatch(t, v)
                }
                val diff = Math.abs(curS - s1)
                if (diff < bestDiff) {
                    bestDiff = diff
                    bestIdx = i
                }
            }
            last = bestIdx
            return RefMatch(ts[bestIdx].toDouble(), vs[bestIdx])
        }

        // 2. Fallback: Projecció ortogonal sobre els segments de la referència
        var lo = last
        var hi = last
        if (misses > 50) {
            lo = 0
            hi = n - 2
        } else {
            while (lo > 0 && cum[last] - cum[lo - 1] < 15.0) lo--
            while (hi < n - 2 && cum[hi + 1] - cum[last] < 80.0) hi++
        }
        if (hi > n - 2) hi = n - 2

        var bestD = Double.MAX_VALUE
        var bestT = 0.0
        var bestV = 0.0
        var bestIdx = last
        for (i in lo..hi) {
            val sx = xs[i + 1] - xs[i]
            val sy = ys[i + 1] - ys[i]
            val len2 = sx * sx + sy * sy
            val u = if (len2 < 1e-9) 0.0
            else (((x - xs[i]) * sx + (y - ys[i]) * sy) / len2).coerceIn(0.0, 1.0)
            val px = xs[i] + u * sx
            val py = ys[i] + u * sy
            val d = hypot(x - px, y - py)
            if (d < bestD) {
                bestD = d
                bestT = ts[i] + u * (ts[i + 1] - ts[i])
                bestV = vs[i] + u * (vs[i + 1] - vs[i])
                bestIdx = i
            }
        }

        if (bestD > 40.0) {
            misses++
            return null
        }
        misses = 0
        last = bestIdx
        return RefMatch(bestT, bestV)
    }
}
