package com.ejemplo.laptimer

import android.content.Context
import com.ejemplo.laptimer.firebase.FirebaseAuthManager
import kotlinx.coroutines.runBlocking
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors
import kotlin.math.hypot

/**
 * Publishes admin-curated centerlines, official ghosts and best lap markers to Firebase.
 * All network work runs on a single background executor and never blocks the UI or the 25 Hz GPS thread.
 */
object CircuitTelemetrySync {
    private const val DEFAULT_DB_URL = "https://laptimer-pit-default-rtdb.europe-west1.firebasedatabase.app"
    private val executor = Executors.newSingleThreadExecutor()

    /** Pushes a refined centerline as the new official reference for every device. */
    fun publishAdminCenterline(ctx: Context, circuit: Circuit, refinedPts: List<LatLon>) {
        if (refinedPts.size < 4) return
        val officialCopy = circuit.copy(centerline = refinedPts, centerlineAuto = false)
        val payload = JSONObject().apply {
            put("geojson", CircuitSerializer.toJson(officialCopy))
            put("signature", officialCopy.signature())
            put("updatedAt", System.currentTimeMillis())
        }.toString()
        executor.execute {
            runCatching {
                send(ctx, "PATCH", "/circuits/${CircuitStore.keyOf(circuit.name)}.json", payload)
            }
        }
    }

    /** Uploads a reference lap ghost and records it as the circuit best overall lap. */
    fun publishAdminGhost(ctx: Context, circuit: Circuit, lapMs: Long, driver: String,
                          car: String, trace: List<RefSample>) {
        if (lapMs <= 0L || trace.size < 2) return
        val points = buildPoints(circuit, trace)
        val payload = JSONObject().apply {
            put("lapMs", lapMs)
            put("driver", driver)
            put("car", car)
            put("updatedAt", System.currentTimeMillis())
            put("points", points)
        }.toString()
        val bestPayload = JSONObject().put("bestOverallLapMs", lapMs).toString()
        executor.execute {
            runCatching {
                val key = CircuitStore.keyOf(circuit.name)
                send(ctx, "PUT", "/circuit_ghosts/$key.json", payload)
                send(ctx, "PATCH", "/circuits/$key.json", bestPayload)
            }
        }
    }

    /** True when a clean, best lap should replace the published best overall ghost. */
    internal fun shouldPublishBestOverall(r: LapResult, bestOverallLapMs: Long?): Boolean =
        r.isBest && r.kind == 0 && r.gapFlag == GapFlag.NONE && r.splits.all { it > 0L } &&
            (bestOverallLapMs == null || r.lapMs < bestOverallLapMs)

    /** Converts local-frame samples (t, x, y) into [dtMs, lat, lon, speedKmh] rows. */
    internal fun buildPoints(circuit: Circuit, trace: List<RefSample>): JSONArray {
        val frame = LocalFrame(circuit.finish.lat, circuit.finish.lon)
        val points = JSONArray()
        var prevT = trace.first().t
        var prevX = trace.first().x
        var prevY = trace.first().y
        for ((index, sample) in trace.withIndex()) {
            val dtMs = if (index == 0) 0L else (sample.t - prevT).coerceAtLeast(0L)
            val dist = if (index == 0) 0.0 else hypot(sample.x - prevX, sample.y - prevY)
            val speedKmh = if (dtMs > 0L) dist / (dtMs / 1000.0) * 3.6 else 0.0
            points.put(JSONArray().apply {
                put(dtMs)
                put(round(frame.lat(sample.y), 1e7))
                put(round(frame.lon(sample.x), 1e7))
                put(round(speedKmh, 100.0))
            })
            prevT = sample.t; prevX = sample.x; prevY = sample.y
        }
        return points
    }

    private fun round(value: Double, scale: Double): Double = Math.round(value * scale) / scale

    private fun send(ctx: Context, method: String, path: String, payload: String) {
        val token = runBlocking {
            runCatching {
                FirebaseAuthManager.ensureAuthenticated()
                FirebaseAuthManager.getIdToken(forceRefresh = true)
            }.getOrNull()
        }?.takeIf { it.isNotBlank() } ?: return
        val dbUrl = NetSettings(ctx).dbUrl.ifBlank { DEFAULT_DB_URL }.trimEnd('/')
        val auth = "?auth=${URLEncoder.encode(token, "UTF-8")}"
        val connection = URL("$dbUrl$path$auth").openConnection() as HttpURLConnection
        try {
            connection.requestMethod = method
            connection.connectTimeout = 5000
            connection.readTimeout = 5000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            connection.responseCode
        } finally {
            connection.disconnect()
        }
    }
}
