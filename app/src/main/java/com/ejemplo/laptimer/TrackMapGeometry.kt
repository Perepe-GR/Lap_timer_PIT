package com.ejemplo.laptimer

import kotlin.math.cos

/**
 * Splits the centerline by arc length on the finish and sector gates: the loop is rotated so index
 * 0 is the finish projection and a vertex is inserted at every gate, so each sector slice ends
 * exactly on its gate line. Slices share the boundary vertex, so no gap is drawn between sectors.
 */
internal class TrackMapGeometry(circuit: Circuit, centerline: List<LatLon>) {
    val points: List<LatLon>
    val sectors: List<List<LatLon>>
    private val lat0: Double
    private val lon0: Double
    private val cosLat: Double
    private val xs: DoubleArray
    private val ys: DoubleArray
    private val bounds: IntArray

    init {
        val src = if (centerline.size >= 3) centerline else circuit.centerline
        val n = src.size
        if (n < 3) {
            points = src; sectors = emptyList(); bounds = intArrayOf(0)
            lat0 = 0.0; lon0 = 0.0; cosLat = 1.0; xs = DoubleArray(0); ys = DoubleArray(0)
        } else {
            lat0 = src.sumOf { it.lat } / n; lon0 = src.sumOf { it.lon } / n
            cosLat = cos(Math.toRadians(lat0)).coerceAtLeast(0.01)
            val ox = DoubleArray(n) { mx(src[it].lon) }; val oy = DoubleArray(n) { my(src[it].lat) }
            val f = project(ox, oy, mx(circuit.finish.lon), my(circuit.finish.lat), true)
            val finish = lerp(src[f.first], src[(f.first + 1) % n], f.second.coerceIn(1e-3, 1.0 - 1e-3))
            val loop = ArrayList<LatLon>(n + 2).apply {
                add(finish); for (k in 1..n) add(src[(f.first + k) % n]); add(finish)
            }
            val lx = DoubleArray(loop.size) { mx(loop[it].lon) }; val ly = DoubleArray(loop.size) { my(loop[it].lat) }
            val cuts = circuit.sectors.map { g ->
                val p = project(lx, ly, mx(g.lon), my(g.lat), false)
                val t = p.second.coerceIn(1e-3, 1.0 - 1e-3)
                Triple(p.first, t, lerp(loop[p.first], loop[p.first + 1], t))
            }.sortedWith(compareBy({ it.first }, { it.second }))
            val out = ArrayList<LatLon>(loop.size + cuts.size)
            val edges = ArrayList<Int>(cuts.size + 2)
            out.add(loop[0]); edges.add(0)
            var c = 0
            for (seg in 0 until loop.size - 1) {
                while (c < cuts.size && cuts[c].first == seg) { out.add(cuts[c++].third); edges.add(out.lastIndex) }
                out.add(loop[seg + 1])
            }
            edges.add(out.lastIndex)
            points = out; bounds = edges.toIntArray()
            sectors = (0 until bounds.size - 1).map { out.subList(bounds[it], bounds[it + 1] + 1).toList() }
            xs = DoubleArray(out.size) { mx(out[it].lon) }; ys = DoubleArray(out.size) { my(out[it].lat) }
        }
    }

    /** Sector index (0-based) of the loop point closest to the given position. */
    fun sectorIndexForPoint(lat: Double, lon: Double): Int {
        if (xs.size < 2 || bounds.size < 2) return 0
        val px = mx(lon); val py = my(lat)
        var best = Double.MAX_VALUE; var index = 0
        for (i in xs.indices) {
            val dx = px - xs[i]; val dy = py - ys[i]; val d = dx * dx + dy * dy
            if (d < best) { best = d; index = i }
        }
        for (k in 0 until bounds.size - 1) if (index <= bounds[k + 1]) return k
        return bounds.size - 2
    }

    private fun mx(lon: Double) = Math.toRadians(lon - lon0) * 6_371_000.0 * cosLat
    private fun my(lat: Double) = Math.toRadians(lat - lat0) * 6_371_000.0
    private fun lerp(a: LatLon, b: LatLon, t: Double) = LatLon(a.lat + (b.lat - a.lat) * t, a.lon + (b.lon - a.lon) * t)

    private fun project(xs: DoubleArray, ys: DoubleArray, px: Double, py: Double, closed: Boolean): Pair<Int, Double> {
        val count = if (closed) xs.size else xs.size - 1
        var best = Double.MAX_VALUE; var seg = 0; var bestT = 0.0
        for (i in 0 until count) {
            val j = (i + 1) % xs.size
            val dx = xs[j] - xs[i]; val dy = ys[j] - ys[i]; val len2 = dx * dx + dy * dy
            val t = if (len2 < 1e-9) 0.0 else (((px - xs[i]) * dx + (py - ys[i]) * dy) / len2).coerceIn(0.0, 1.0)
            val qx = xs[i] + t * dx - px; val qy = ys[i] + t * dy - py
            val d = qx * qx + qy * qy; if (d < best) { best = d; seg = i; bestT = t }
        }
        return seg to bestT
    }
}
