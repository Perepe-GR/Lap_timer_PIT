package com.ejemplo.laptimer.engine

class GpsFilter {
    companion object {
        private const val MAX_HDOP = 3.5
        private const val MAX_IMPLIED_SPEED_MS = 45.0
    }

    private var lastRaw: Long? = null
    private var dayOffset = 0L
    private var prevLat: Double? = null
    private var prevLon: Double? = null
    private var prevMs: Long? = null

    fun filterTime(rawTimeMs: Long): Long {
        val prevRaw = lastRaw
        if (prevRaw != null && rawTimeMs < prevRaw - 43_200_000L) dayOffset += 86_400_000L
        lastRaw = rawTimeMs
        return rawTimeMs + dayOffset
    }

    fun isFixPlausible(lat: Double, lon: Double, speedKmh: Double, timeMs: Long, hdop: Double = 0.0): Boolean {
        // Hard ceiling at 330.0 km/h
        if (speedKmh > 330.0) return false
        // Cold-start GNSS convergence guard: reject poor geometry fixes.
        if (hdop > 0.0 && hdop > MAX_HDOP) return false

        val lastLat = prevLat
        val lastLon = prevLon
        val lastT = prevMs
        if (lastLat != null && lastLon != null && lastT != null) {
            val dtMs = timeMs - lastT
            // Ignore duplicated or stale timestamps.
            if (dtMs <= 0L) return false
            if (dtMs <= 400L) {
                val dist = distanceM(lastLat, lastLon, lat, lon)
                // Cold-start guard: reject fixes whose implied speed between consecutive
                // samples exceeds maxOf(speedMs * 2.5, 45.0) m/s (~162 km/h).
                val impliedMs = dist / (dtMs / 1000.0)
                if (impliedMs > maxOf(speedKmh / 3.6 * 2.5, MAX_IMPLIED_SPEED_MS)) return false
                // Reject spatial teleportation jumps (> 42.0m in < 400ms, max physical movement at 330 km/h)
                if (dist > 42.0) return false
            }
        }
        prevLat = lat
        prevLon = lon
        prevMs = timeMs
        return true
    }

    fun reset() {
        lastRaw = null
        dayOffset = 0L
        prevLat = null
        prevLon = null
        prevMs = null
    }

    private fun distanceM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val R = 6371000.0
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = Math.sin(dLat / 2) * Math.sin(dLat / 2) +
                Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2)) *
                Math.sin(dLon / 2) * Math.sin(dLon / 2)
        val c = 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a))
        return R * c
    }
}
