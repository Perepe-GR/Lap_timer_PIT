package com.ejemplo.laptimer

import android.graphics.PointF
import kotlin.math.*

internal class TrackMapProjection(circuit: Circuit, private val path: List<LatLon>, width: Int, height: Int, density: Float, rotationOffset: Int) {
    private val points = buildList {
        addAll(if (circuit.hasCenterline) circuit.centerline else path)
        add(circuit.finish.toLatLon()); circuit.sectors.forEach { add(it.toLatLon()) }
        circuit.pitIn?.let { add(it.toLatLon()) }; circuit.pitOut?.let { add(it.toLatLon()) }; addAll(circuit.paddock)
    }
    private val lat0 = points.map { it.lat }.average()
    private val lon0 = points.map { it.lon }.average()
    private val cosLat = max(0.01, cos(Math.toRadians(lat0)))
    private val centerX = width / 2.0
    private val centerY = height / 2.0
    private val usableW = max(1.0, width - 48.0 * density)
    private val usableH = max(1.0, height - 48.0 * density)
    private val rotation: Double
    private val scale: Double
    private val midX: Double
    private val midY: Double

    init {
        val localPoints = points.map { local(it.lat, it.lon) }
        var bestScale = -1.0; var bestAngle = 0.0
        for (offset in listOf(0, 90, 180, 270)) for (deg in 0..179) {
            val angle = Math.toRadians((deg + rotationOffset + offset).toDouble())
            val b = bounds(localPoints, angle)
            val candidate = min(usableW / max(1e-9, b[1] - b[0]), usableH / max(1e-9, b[3] - b[2]))
            if (candidate > bestScale) { bestScale = candidate; bestAngle = angle }
        }
        rotation = bestAngle; scale = max(0.0, bestScale)
        val b = bounds(localPoints, rotation); midX = (b[0] + b[1]) / 2; midY = (b[2] + b[3]) / 2
    }

    fun toScreen(lat: Double, lon: Double, outPoint: PointF): PointF {
        val p = rotate(local(lat, lon), rotation)
        return outPoint.apply { set((centerX + (p.first - midX) * scale).toFloat(), (centerY - (p.second - midY) * scale).toFloat()) }
    }

    fun tangent(lat: Double, lon: Double, headingDeg: Double): Pair<PointF, PointF> {
        val position = toScreen(lat, lon, PointF())
        if (path.size < 2) {
            val a = Math.toRadians(headingDeg - 90.0) + rotation
            return PointF(cos(a).toFloat(), -sin(a).toFloat()) to position
        }
        var minDistance = Float.POSITIVE_INFINITY; var tangent = PointF(1f, 0f); var nearest = position
        for (i in 1 until path.size) {
            val a = toScreen(path[i - 1].lat, path[i - 1].lon, PointF()); val b = toScreen(path[i].lat, path[i].lon, PointF())
            val dx = b.x - a.x; val dy = b.y - a.y
            val t = (((position.x - a.x) * dx + (position.y - a.y) * dy) / (dx * dx + dy * dy).coerceAtLeast(1f)).coerceIn(0f, 1f)
            val q = PointF(a.x + t * dx, a.y + t * dy); val distance = hypot(position.x - q.x, position.y - q.y)
            if (distance < minDistance) { minDistance = distance; val length = hypot(dx, dy).coerceAtLeast(1f); tangent = PointF(dx / length, dy / length); nearest = q }
        }
        return tangent to nearest
    }

    private fun local(lat: Double, lon: Double) = Pair(Math.toRadians(lon - lon0) * 6371000.0 * cosLat, Math.toRadians(lat - lat0) * 6371000.0)
    private fun rotate(p: Pair<Double, Double>, angle: Double) = Pair(p.first * cos(angle) - p.second * sin(angle), p.first * sin(angle) + p.second * cos(angle))
    private fun bounds(points: List<Pair<Double, Double>>, angle: Double): DoubleArray {
        val rotated = points.map { rotate(it, angle) }
        return doubleArrayOf(rotated.minOf { it.first }, rotated.maxOf { it.first }, rotated.minOf { it.second }, rotated.maxOf { it.second })
    }
    private fun GatePoint.toLatLon() = LatLon(lat, lon)
}