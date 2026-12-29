package com.ejemplo.laptimer

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.ejemplo.laptimer.firebase.FirebaseAuthManager
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** A pilot-refined local centerline always prevails; otherwise the remote centerline is adopted. */
internal fun resolveCenterlinePrecedence(merged: Circuit, local: Circuit?): Circuit =
    if (local?.centerlineAuto == true) merged.copy(centerline = local.centerline, centerlineAuto = true)
    else merged

/** Pulls shared circuits without invoking CircuitStore's upload path. */
class CircuitCloudSync(context: Context) {
    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    fun sync(onSynced: (updatedCount: Int) -> Unit, onError: (String) -> Unit = {}) {
        Thread {
            var updatedCount = 0
            var failure: String? = null
            try {
                runBlocking { FirebaseAuthManager.ensureAuthenticated() }
                val token = runBlocking { FirebaseAuthManager.getIdToken(forceRefresh = true) }
                    ?.takeIf { it.isNotBlank() } ?: throw IllegalStateException("Authentication token unavailable")
                val settings = NetSettings(appContext)
                val dbUrl = settings.dbUrl.ifBlank {
                    "https://laptimer-pit-default-rtdb.europe-west1.firebasedatabase.app"
                }.trimEnd('/')
                val auth = "?auth=${URLEncoder.encode(token, "UTF-8")}"
                updatedCount = importCircuits(fetch("$dbUrl/circuits.json$auth"), dbUrl, auth)
            } catch (e: Exception) {
                failure = e.localizedMessage?.takeIf { it.isNotBlank() } ?: "Network or permission error"
            }
            mainHandler.post {
                onSynced(updatedCount)
                failure?.let(onError)
            }
        }.start()
    }

    private fun fetch(url: String): String {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "GET"
            connection.connectTimeout = 5000
            connection.readTimeout = 5000
            val responseCode = connection.responseCode
            if (responseCode != HttpURLConnection.HTTP_OK) {
                throw IllegalStateException("Cloud sync failed (HTTP $responseCode)")
            }
            return connection.inputStream.bufferedReader().use { it.readText() }
        } finally {
            connection.disconnect()
        }
    }

    private fun importCircuits(response: String, dbUrl: String, auth: String): Int {
        if (response.isBlank()) return 0
        val root = if (response.trim() == "null") JSONObject() else
            runCatching { JSONObject(response) }.getOrNull() ?: return 0
        val store = CircuitStore(appContext)
        val locals = store.list().associateBy { it.name }
        var updatedCount = 0
        val remoteKeys = mutableSetOf<String>()
        val nodes = root.keys()
        while (nodes.hasNext()) {
            val slug = nodes.next()
            remoteKeys.add(normalizedKey(slug))
            val node = root.optJSONObject(slug) ?: continue
            val remoteName = node.optString("name").takeIf { it.isNotBlank() && it != "null" }
            remoteName?.let { remoteKeys.add(normalizedKey(it)) }
            val geojson = node.optString("geojson", "")
            if (geojson.isBlank()) continue
            val parsed = runCatching { CircuitSerializer.fromJson(geojson) }.getOrNull() ?: continue
            remoteKeys.add(normalizedKey(parsed.name))
            val local = locals[parsed.name]
            val isOfficial = when {
                node.has("official") -> node.optBoolean("official", parsed.official)
                local?.official == true -> true
                else -> parsed.official
            }
            val owner = if (node.has("ownerUid") && !node.isNull("ownerUid"))
                node.optString("ownerUid").ifBlank { null } else parsed.ownerUid
            val cover = node.optString("coverUrl", "").takeIf { it.isNotBlank() && it != "null" } ?: parsed.coverUrl
            val merged = parsed.copy(
                official = isOfficial, ownerUid = owner, coverUrl = cover,
                demo = readDemoState(node, parsed)
            )
            val matchingLocal = locals[merged.name]
            val keepLocalCenterline = matchingLocal?.centerlineAuto == true
            val target = resolveCenterlinePrecedence(merged, matchingLocal)
            val remoteUpdatedAt = node.optLong("updatedAt", 0L)
            val localUpdatedAt = store.localLastModified(target.name)
            val changed = matchingLocal == null ||
                (!keepLocalCenterline && remoteUpdatedAt > localUpdatedAt) ||
                matchingLocal.signature() != target.signature() || matchingLocal.official != target.official ||
                matchingLocal.ownerUid != target.ownerUid || matchingLocal.coverUrl != target.coverUrl ||
                matchingLocal.demo != target.demo
            if (changed) {
                store.saveLocal(target)
                updatedCount++
            }
            if (target.demo.hasRealDemo) {
                cacheDemoCsv(dbUrl, auth, target.name, target.demo.demoUpdatedAt)
            }
        }
        store.loadAll().forEach { local ->
            if (normalizedKey(local.name) !in remoteKeys) {
                store.deleteLocalOnly(local.name)
                updatedCount++
            }
        }
        return updatedCount
    }

    /** Reads demo metadata from the parent circuit node, falling back to the embedded geojson demo block. */
    private fun readDemoState(node: JSONObject, parsed: Circuit): CircuitDemoState {
        val nested = node.optJSONObject("demo")
        val fallback = parsed.demo
        val hasRealDemo = when {
            node.has("hasRealDemo") -> node.optBoolean("hasRealDemo", false)
            nested?.has("hasRealDemo") == true -> nested.optBoolean("hasRealDemo", false)
            else -> fallback.hasRealDemo
        }
        val demoUpdatedAt = when {
            node.has("demoUpdatedAt") -> node.optLong("demoUpdatedAt", 0L)
            nested?.has("demoUpdatedAt") == true -> nested.optLong("demoUpdatedAt", 0L)
            else -> fallback.demoUpdatedAt
        }
        val bestOverallLapMs = when {
            node.has("bestOverallLapMs") && !node.isNull("bestOverallLapMs") -> node.optLong("bestOverallLapMs")
            nested?.has("bestOverallLapMs") == true && !nested.isNull("bestOverallLapMs") -> nested.optLong("bestOverallLapMs")
            else -> fallback.bestOverallLapMs
        }
        return CircuitDemoState(hasRealDemo, demoUpdatedAt, bestOverallLapMs)
    }

    /** Mirrors circuit_demos/<key>.json into a local CSV so real demo laps replay fully offline. */
    private fun cacheDemoCsv(dbUrl: String, auth: String, circuitName: String, updatedAt: Long) {
        val key = CircuitStore.keyOf(circuitName)
        val csv = File(appContext.filesDir, "circuit_demos/$key.csv")
        if (csv.isFile && csv.lastModified() >= updatedAt) return
        val body = runCatching { fetch("$dbUrl/circuit_demos/$key.json$auth") }.getOrNull() ?: return
        val obj = runCatching { JSONObject(body) }.getOrNull() ?: return
        val points = obj.optJSONArray("points") ?: return
        if (points.length() < 2) return
        val text = StringBuilder("dtMs,lat,lon,speedKmh\n")
        for (i in 0 until points.length()) {
            val p = points.optJSONArray(i) ?: continue
            if (p.length() < 4) continue
            text.append(p.optLong(0)).append(',').append(p.optDouble(1)).append(',')
                .append(p.optDouble(2)).append(',').append(p.optDouble(3)).append('\n')
        }
        val stamp = obj.optLong("updatedAt", 0L).takeIf { it > 0L } ?: updatedAt
        runCatching {
            csv.parentFile?.mkdirs()
            csv.writeText(text.toString())
            if (stamp > 0L) csv.setLastModified(stamp)
        }
    }

    private fun normalizedKey(value: String): String =
        NetSettings.keyOf(value).replace('-', '_')
}