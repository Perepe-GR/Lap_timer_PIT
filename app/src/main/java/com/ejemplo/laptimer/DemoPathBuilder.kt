package com.ejemplo.laptimer

import kotlin.math.*

data class DemoPath(
    val frame: LocalFrame,
    val trackPoints: List<Pair<Double, Double>>,
    val cumDist: List<Double>,
    val speedsMs: List<Double>,
    val pitPoints: List<Pair<Double, Double>>,
    val pitCumDist: List<Double>,
    val hasPitLane: Boolean
)

/** Builds a sampled, closed local-metre path for demo playback. */
object DemoPathBuilder {
    fun build(c: Circuit): DemoPath {
        val frame = LocalFrame(c.finish.lat, c.finish.lon)
        fun point(p: LatLon) = Pair(frame.x(p.lon), frame.y(p.lat))
        fun gate(p: GatePoint) = Pair(frame.x(p.lon), frame.y(p.lat))
        val raw = if (c.hasCenterline) c.centerline.map(::point) else generated(c, ::gate)
        val closed = raw.toMutableList()
        if (closed.size < 3) closed.addAll(oval(c.finish, frame))
        if (dist(closed.first(), closed.last()) > 0.5) closed.add(closed.first())
        val nearest = (0 until closed.lastIndex).minByOrNull { dist(closed[it], gate(c.finish)) } ?: 0
        val ordered = (0 until closed.lastIndex).map { closed[(nearest + it) % closed.lastIndex] } +
            closed[nearest]
        val track = resample(ordered, 2.0)
        val cum = distances(track)
        val speeds = track.indices.map { i ->
            val before = track[(i - 1 + track.size) % track.size]
            val here = track[i]
            val after = track[(i + 1) % track.size]
            val a = atan2(here.second - before.second, here.first - before.first)
            val b = atan2(after.second - here.second, after.first - here.first)
            val turn = abs(atan2(sin(b - a), cos(b - a)))
            (31.0 - turn / PI * 19.0).coerceIn(12.0, 31.0)
        }
        val pit = if (c.hasPitLane) pitPath(c.pitIn!!, c.pitOut!!, frame) else emptyList()
        return DemoPath(frame, track, cum, speeds, pit, distances(pit), c.hasPitLane)
    }

    private fun generated(c: Circuit, gate: (GatePoint) -> Pair<Double, Double>): List<Pair<Double, Double>> {
        val gates = (listOf(c.finish) + c.sectors).map(gate)
        if (gates.size == 1) return oval(c.finish, LocalFrame(c.finish.lat, c.finish.lon))
        val points = ArrayList<Pair<Double, Double>>()
        val n = gates.size
        for (i in 0 until n) {
            val p0 = gates[i]; val p1 = gates[(i + 1) % n]
            val prev = gates[(i - 1 + n) % n]; val next = gates[(i + 2) % n]
            val len = dist(p0, p1)
            val steps = max(8, ceil(len / 3.0).toInt())
            for (j in 0 until steps) {
                val t = j.toDouble() / steps; val t2 = t * t; val t3 = t2 * t
                val x = 0.5 * ((2*p0.first) + (-prev.first+p1.first)*t + (2*prev.first-5*p0.first+4*p1.first-next.first)*t2 + (-prev.first+3*p0.first-3*p1.first+next.first)*t3)
                val y = 0.5 * ((2*p0.second) + (-prev.second+p1.second)*t + (2*prev.second-5*p0.second+4*p1.second-next.second)*t2 + (-prev.second+3*p0.second-3*p1.second+next.second)*t3)
                points.add(Pair(x, y))
            }
        }
        return points
    }

    private fun oval(g: GatePoint, f: LocalFrame): List<Pair<Double, Double>> {
        val center = Pair(f.x(g.lon), f.y(g.lat)); val h = Math.toRadians(g.headingDeg)
        val tx = sin(h); val ty = cos(h); val nx = ty; val ny = -tx
        return (0..240).map { i ->
            val a = 2 * PI * i / 240.0
            Pair(center.first + 71.6*cos(a)*tx + 71.6*sin(a)*nx,
                center.second + 71.6*cos(a)*ty + 71.6*sin(a)*ny)
        }
    }

    private fun pitPath(a: GatePoint, b: GatePoint, f: LocalFrame): List<Pair<Double, Double>> {
        val p = Pair(f.x(a.lon), f.y(a.lat)); val q = Pair(f.x(b.lon), f.y(b.lat))
        val len = max(2, ceil(dist(p, q) / 2.0).toInt())
        return (0..len).map { i -> val t = i.toDouble()/len; Pair(p.first+(q.first-p.first)*t, p.second+(q.second-p.second)*t) }
    }

    private fun resample(path: List<Pair<Double, Double>>, step: Double): List<Pair<Double, Double>> {
        val d = distances(path); val total = d.lastOrNull() ?: return path
        if (total <= 0.0) return path
        val out = ArrayList<Pair<Double, Double>>()
        var seg = 0; var s = 0.0
        while (s < total) {
            while (seg < d.size - 2 && d[seg + 1] < s) seg++
            val span = d[seg + 1] - d[seg]; val t = if (span == 0.0) 0.0 else (s-d[seg])/span
            out.add(Pair(path[seg].first+(path[seg+1].first-path[seg].first)*t, path[seg].second+(path[seg+1].second-path[seg].second)*t))
            s += step
        }
        out.add(out.first()); return out
    }

    private fun distances(p: List<Pair<Double, Double>>): List<Double> {
        val out = ArrayList<Double>(); var total = 0.0
        p.forEachIndexed { i, point -> if (i > 0) total += dist(p[i - 1], point); out.add(total) }
        return out
    }
    private fun dist(a: Pair<Double, Double>, b: Pair<Double, Double>) = hypot(a.first-b.first, a.second-b.second)
}