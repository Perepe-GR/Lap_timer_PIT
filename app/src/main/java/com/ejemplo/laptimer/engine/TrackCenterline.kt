package com.ejemplo.laptimer.engine

import com.ejemplo.laptimer.GatePoint
import com.ejemplo.laptimer.LatLon
import com.ejemplo.laptimer.LocalFrame
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

data class CurvilinearPoint(
    val s: Double,
    val d: Double,
    val distanceMeters: Double,
    val nx: Double = 0.0,
    val ny: Double = 0.0
)

/**
 * Representació geomètrica de la línia central del circuit en coordenades de Frenet-Serret (s, d).
 * Permet projectar qualsevol posició GPS a la distància longitudinal s al llarg de la pista,
 * fent que el delta sigui completament independent de la traçada lateral (ràdio en corba).
 * Si rep un GatePoint de meta, alinea s = 0 amb la línia de meta i orienta el recorregut en el seu sentit.
 */
class TrackCenterline(
    points: List<LatLon>,
    frame: LocalFrame,
    finish: GatePoint? = null
) {

    private val n: Int
    private val xs: DoubleArray
    private val ys: DoubleArray
    val cum: DoubleArray
    val totalLengthM: Double

    init {
        require(points.size >= 3) { "La línia central requereix un mínim de 3 punts" }
        val raw = ArrayList<Pair<Double, Double>>(points.size)
        for (pt in points) {
            val px = frame.x(pt.lon)
            val py = frame.y(pt.lat)
            if (raw.isEmpty() || hypot(px - raw.last().first, py - raw.last().second) >= 0.5) {
                raw.add(px to py)
            }
        }
        if (raw.size >= 4 && hypot(raw.last().first - raw.first().first, raw.last().second - raw.first().second) <= 5.0) {
            raw.removeAt(raw.size - 1)
        }

        val aligned = if (finish != null && raw.size >= 3) alignToFinish(raw, frame, finish) else raw
        val closed = ArrayList(aligned)
        if (hypot(closed.last().first - closed.first().first, closed.last().second - closed.first().second) > 1.0) {
            closed.add(closed.first())
        }

        n = closed.size
        xs = DoubleArray(n) { closed[it].first }
        ys = DoubleArray(n) { closed[it].second }
        cum = DoubleArray(n)

        for (i in 1 until n) {
            cum[i] = cum[i - 1] + hypot(xs[i] - xs[i - 1], ys[i] - ys[i - 1])
        }
        totalLengthM = cum[n - 1]
    }

    private fun alignToFinish(
        ring: List<Pair<Double, Double>>,
        frame: LocalFrame,
        finish: GatePoint
    ): List<Pair<Double, Double>> {
        val m = ring.size
        val fx = frame.x(finish.lon)
        val fy = frame.y(finish.lat)

        var bestIdx = 0
        var bestU = 0.0
        var bestPx = ring[0].first
        var bestPy = ring[0].second
        var bestDist = Double.MAX_VALUE

        for (i in 0 until m) {
            val a = ring[i]
            val b = ring[(i + 1) % m]
            val sx = b.first - a.first
            val sy = b.second - a.second
            val len2 = sx * sx + sy * sy
            if (len2 < 1e-9) continue
            val u = (((fx - a.first) * sx + (fy - a.second) * sy) / len2).coerceIn(0.0, 1.0)
            val px = a.first + u * sx
            val py = a.second + u * sy
            val d = hypot(fx - px, fy - py)
            if (d < bestDist) {
                bestDist = d
                bestIdx = i
                bestU = u
                bestPx = px
                bestPy = py
            }
        }

        val rotated = ArrayList<Pair<Double, Double>>(m + 1)
        when {
            bestU < 0.05 -> {
                for (k in 0 until m) rotated.add(ring[(bestIdx + k) % m])
            }
            bestU > 0.95 -> {
                val start = (bestIdx + 1) % m
                for (k in 0 until m) rotated.add(ring[(start + k) % m])
            }
            else -> {
                rotated.add(bestPx to bestPy)
                for (k in 1..m) rotated.add(ring[(bestIdx + k) % m])
            }
        }

        val h = Math.toRadians(finish.headingDeg)
        val hx = sin(h)
        val hy = cos(h)
        var tx = 0.0
        var ty = 0.0
        val origin = rotated[0]
        for (k in 1 until rotated.size) {
            val dx = rotated[k].first - origin.first
            val dy = rotated[k].second - origin.second
            if (hypot(dx, dy) >= 2.0 || k == rotated.size - 1) {
                tx = dx
                ty = dy
                break
            }
        }
        if (tx * hx + ty * hy < 0.0) {
            val reversed = ArrayList<Pair<Double, Double>>(rotated.size)
            reversed.add(origin)
            for (k in rotated.size - 1 downTo 1) reversed.add(rotated[k])
            return reversed
        }
        return rotated
    }

    /**
     * Projecta ortogonalment el punt (x, y) sobre la línia central.
     * Retorna el progrés longitudinal s (0..totalLengthM) i la desviació lateral signada d.
     */
    fun project(x: Double, y: Double, hintIndex: Int = -1): CurvilinearPoint {
        var lo = 0
        var hi = n - 2

        // Finestra de cerca si tenim un índex aproximat
        if (hintIndex in 0..(n - 2)) {
            lo = (hintIndex - 15).coerceAtLeast(0)
            hi = (hintIndex + 30).coerceAtMost(n - 2)
        }

        var bestDist = Double.MAX_VALUE
        var bestS = 0.0
        var bestD = 0.0
        var bestNx = 0.0
        var bestNy = 0.0

        fun checkRange(start: Int, end: Int) {
            for (i in start..end) {
                val sx = xs[i + 1] - xs[i]
                val sy = ys[i + 1] - ys[i]
                val len2 = sx * sx + sy * sy
                if (len2 < 1e-9) continue

                val u = (((x - xs[i]) * sx + (y - ys[i]) * sy) / len2).coerceIn(0.0, 1.0)
                val px = xs[i] + u * sx
                val py = ys[i] + u * sy
                val dx = x - px
                val dy = y - py
                val dist = hypot(dx, dy)

                if (dist < bestDist) {
                    bestDist = dist
                    bestS = cum[i] + u * (cum[i + 1] - cum[i])
                    val segLen = hypot(sx, sy)
                    // Normal unitària cap a l'esquerra (-sy, sx)
                    val nx = -sy / segLen
                    val ny = sx / segLen
                    bestD = dx * nx + dy * ny
                    bestNx = nx
                    bestNy = ny
                }
            }
        }

        checkRange(lo, hi)

        // Si la distància és alta i la cerca era local, fem cerca global per seguretat
        if (bestDist > 25.0 && (lo > 0 || hi < n - 2)) {
            checkRange(0, n - 2)
        }

        return CurvilinearPoint(bestS, bestD, bestDist, bestNx, bestNy)
    }
}
