package com.ejemplo.laptimer

import android.content.Context
import java.io.File

/**
 * Replays a captured real telemetry lap using its native per-row dtMs.
 * CSV format: dtMs,lat,lon,speedKmh (header row is ignored).
 */
object DemoRealReplay {
    var active: Boolean = false
    var dtMs: LongArray = LongArray(0)
    var lats: DoubleArray = DoubleArray(0)
    var lons: DoubleArray = DoubleArray(0)
    var kmhs: FloatArray = FloatArray(0)

    /** Loads circuit_demos/<key>.csv (or the Castelloli raw asset) for [circuit]. */
    fun loadForCircuit(ctx: Context, circuit: Circuit): Boolean {
        val key = CircuitStore.keyOf(circuit.name)
        val local = File(ctx.filesDir, "circuit_demos/$key.csv")
        val text = when {
            local.isFile -> runCatching { local.readText() }.getOrNull()
            key == "karting_castelloli" -> readRaw(ctx, "castelloli_real_demo")
            else -> null
        }
        if (text.isNullOrBlank()) { clear(); return false }
        return parse(text)
    }

    private fun readRaw(ctx: Context, name: String): String? {
        val id = ctx.resources.getIdentifier(name, "raw", ctx.packageName)
        if (id == 0) return null
        return runCatching {
            ctx.resources.openRawResource(id).bufferedReader().use { it.readText() }
        }.getOrNull()
    }

    private fun parse(text: String): Boolean {
        val dt = ArrayList<Long>()
        val lat = ArrayList<Double>()
        val lon = ArrayList<Double>()
        val kmh = ArrayList<Float>()
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val p = line.split(',', ';', '\t')
            if (p.size < 4) continue
            val d = parseDt(p[0]) ?: continue
            val la = p[1].trim().toDoubleOrNull() ?: continue
            val lo = p[2].trim().toDoubleOrNull() ?: continue
            val k = p[3].trim().toFloatOrNull() ?: continue
            dt.add(d); lat.add(la); lon.add(lo); kmh.add(k)
        }
        if (dt.size < 2) { clear(); return false }
        dtMs = dt.toLongArray()
        lats = lat.toDoubleArray()
        lons = lon.toDoubleArray()
        kmhs = kmh.toFloatArray()
        active = true
        return true
    }

    private fun parseDt(raw: String): Long? {
        val s = raw.trim()
        return s.toLongOrNull() ?: s.toDoubleOrNull()?.toLong()
    }

    fun clear() {
        active = false
        dtMs = LongArray(0)
        lats = DoubleArray(0)
        lons = DoubleArray(0)
        kmhs = FloatArray(0)
    }

    fun size(): Int = lats.size

    /** Course 0..360 towards the next sample, wrapping around the loop. */
    fun courseDeg(index: Int): Double {
        val n = size()
        if (n < 2) return 0.0
        val i = ((index % n) + n) % n
        val j = (i + 1) % n
        return bearingDeg(lats[i], lons[i], lats[j], lons[j])
    }

    /** Index of the sample closest to ([lat], [lon]), or -1 when empty. */
    fun nearestIndex(lat: Double, lon: Double): Int {
        val n = size()
        if (n == 0) return -1
        val f = LocalFrame(lat, lon)
        var best = 0
        var bestD = Double.MAX_VALUE
        for (i in 0 until n) {
            val dx = f.x(lons[i])
            val dy = f.y(lats[i])
            val d = dx * dx + dy * dy
            if (d < bestD) { bestD = d; best = i }
        }
        return best
    }
}
