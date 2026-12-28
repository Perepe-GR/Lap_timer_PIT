package com.ejemplo.laptimer

import android.graphics.Path
import android.graphics.PointF
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Screen-space gate line: centre point, unit normal and half width in metres. */
internal class GateScreen(val x: Float, val y: Float, val nx: Float, val ny: Float, val halfM: Float)

/**
 * Cached map scene for one (signature, centerline, size, density, rotation) tuple: the projection
 * fit, the screen centerline, one Path per sector, the paddock and every gate normal are computed
 * once, so onDraw() only strokes cached geometry.
 */
internal class TrackMapProjection(
    circuit: Circuit, path: List<LatLon>, width: Int, height: Int, density: Float, rotationOffset: Int
) {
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
    private val rotCos: Double
    private val rotSin: Double
    private val scale: Double
    private val midX: Double
    private val midY: Double
    private val centerScreen: List<PointF>
    val geometry = TrackMapGeometry(circuit, path)
    val basePath: Path
    val sectorPaths: List<Path>
    val paddockPath: Path?
    val finish: GateScreen
    val sectorGates: List<GateScreen>
    val pitIn: GateScreen?
    val pitOut: GateScreen?
    val trailPath = Path()
    private var buffer = FloatArray(0)

    init {
        val local = points.map { local(it.lat, it.lon) }
        var best = -1.0; var bestDeg = 0
        val scan = { deg: Int -> fit(bounds(local, Math.toRadians((deg + rotationOffset).toDouble()))) }
        for (deg in 0 until 360 step 6) { val f = scan(deg); if (f > best) { best = f; bestDeg = deg } }
        val coarse = bestDeg
        for (d in -5..5) { val f = scan(coarse + d); if (f > best) { best = f; bestDeg = coarse + d } }
        rotation = Math.toRadians((bestDeg + rotationOffset).toDouble())
        rotCos = cos(rotation); rotSin = sin(rotation); scale = max(0.0, best)
        val b = bounds(local, rotation); midX = (b[0] + b[1]) / 2; midY = (b[2] + b[3]) / 2
        centerScreen = path.map { toScreen(it.lat, it.lon, PointF()) }
        basePath = pathOf(geometry.points)
        sectorPaths = geometry.sectors.map { pathOf(it) }
        paddockPath = if (circuit.hasPaddock) pathOf(circuit.paddock, true) else null
        finish = gateScreen(circuit.finish)
        sectorGates = circuit.sectors.map { gateScreen(it) }
        pitIn = circuit.pitIn?.let { gateScreen(it) }
        pitOut = circuit.pitOut?.let { gateScreen(it) }
    }

    fun toScreen(lat: Double, lon: Double, out: PointF): PointF {
        val lx = Math.toRadians(lon - lon0) * 6_371_000.0 * cosLat
        val ly = Math.toRadians(lat - lat0) * 6_371_000.0
        val x = lx * rotCos - ly * rotSin; val y = lx * rotSin + ly * rotCos
        return out.apply { set((centerX + (x - midX) * scale).toFloat(), (centerY - (y - midY) * scale).toFloat()) }
    }

    /** Reused scratch buffer so trail projection allocates nothing per frame. */
    fun screenBuffer(size: Int): FloatArray {
        if (buffer.size < size) buffer = FloatArray(size)
        return buffer
    }

    private fun gateScreen(gate: GatePoint): GateScreen {
        val pos = toScreen(gate.lat, gate.lon, PointF())
        var best = Float.POSITIVE_INFINITY; var tx = 1f; var ty = 0f; var px = pos.x; var py = pos.y
        for (i in 1 until centerScreen.size) {
            val a = centerScreen[i - 1]; val b = centerScreen[i]
            val dx = b.x - a.x; val dy = b.y - a.y; val len2 = (dx * dx + dy * dy).coerceAtLeast(1e-6f)
            val t = (((pos.x - a.x) * dx + (pos.y - a.y) * dy) / len2).coerceIn(0f, 1f)
            val qx = a.x + t * dx; val qy = a.y + t * dy; val d = hypot(pos.x - qx, pos.y - qy)
            if (d < best) { best = d; val len = hypot(dx, dy).coerceAtLeast(1f); tx = dx / len; ty = dy / len; px = qx; py = qy }
        }
        if (centerScreen.size < 2) { val a = Math.toRadians(gate.headingDeg - 90.0) + rotation; tx = cos(a).toFloat(); ty = -sin(a).toFloat() }
        return GateScreen(px, py, -ty, tx, max(gate.leftM, gate.rightM).toFloat())
    }

    private fun pathOf(points: List<LatLon>, closed: Boolean = false): Path {
        val path = Path()
        points.forEachIndexed { i, p ->
            val q = toScreen(p.lat, p.lon, PointF())
            if (i == 0) path.moveTo(q.x, q.y) else path.lineTo(q.x, q.y)
        }
        if (closed) path.close()
        return path
    }

    private fun local(lat: Double, lon: Double) =
        Pair(Math.toRadians(lon - lon0) * 6_371_000.0 * cosLat, Math.toRadians(lat - lat0) * 6_371_000.0)

    private fun fit(b: DoubleArray) = min(usableW / max(1e-9, b[1] - b[0]), usableH / max(1e-9, b[3] - b[2]))

    private fun bounds(points: List<Pair<Double, Double>>, angle: Double): DoubleArray {
        val c = cos(angle); val s = sin(angle)
        val xs = points.map { it.first * c - it.second * s }; val ys = points.map { it.first * s + it.second * c }
        return doubleArrayOf(xs.minOf { it }, xs.maxOf { it }, ys.minOf { it }, ys.maxOf { it })
    }

    private fun GatePoint.toLatLon() = LatLon(lat, lon)

    companion object {
        private var cached: TrackMapProjection? = null
        private var cachedKey = ""

        /** Cached scene: rebuilt only when signature, centerline, size, density or rotation change. */
        fun of(circuit: Circuit, path: List<LatLon>, width: Int, height: Int, density: Float, rotation: Int): TrackMapProjection {
            val key = "${circuit.signature()}|${path.hashCode()}|$width|$height|$density|$rotation"
            cached?.let { if (cachedKey == key) return it }
            return TrackMapProjection(circuit, path, width, height, density, rotation).also { cached = it; cachedKey = key }
        }
    }
}
