package com.ejemplo.laptimer

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.ejemplo.laptimer.firebase.FirebaseAuthManager
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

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
                }
                val auth = "?auth=${java.net.URLEncoder.encode(token, "UTF-8")}"
                val connection = URL("${dbUrl.trimEnd('/')}/circuits.json$auth")
                    .openConnection() as HttpURLConnection
                try {
                    connection.requestMethod = "GET"
                    connection.connectTimeout = 5000
                    connection.readTimeout = 5000
                    val responseCode = connection.responseCode
                    if (responseCode == HttpURLConnection.HTTP_OK) {
                        updatedCount = importCircuits(connection.inputStream.bufferedReader().use { it.readText() })
                    } else failure = "Cloud sync failed (HTTP $responseCode)"
                } finally {
                    connection.disconnect()
                }
            } catch (e: Exception) {
                failure = e.localizedMessage?.takeIf { it.isNotBlank() } ?: "Network or permission error"
            }
            mainHandler.post {
                onSynced(updatedCount)
                failure?.let(onError)
            }
        }.start()
    }

    private fun importCircuits(response: String): Int {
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
            val merged = parsed.copy(official = isOfficial, ownerUid = owner, coverUrl = cover)
            val matchingLocal = locals[merged.name]
            // Never let a cloud sync overwrite a pilot-refined local centerline.
            val keepLocalCenterline = matchingLocal?.centerlineAuto == true && !merged.centerlineAuto
            val target = if (keepLocalCenterline && matchingLocal != null)
                merged.copy(centerline = matchingLocal.centerline, centerlineAuto = true) else merged
            val remoteUpdatedAt = node.optLong("updatedAt", 0L)
            val localUpdatedAt = store.localLastModified(target.name)
            val changed = matchingLocal == null ||
                (!keepLocalCenterline && remoteUpdatedAt > localUpdatedAt) ||
                matchingLocal.signature() != target.signature() || matchingLocal.official != target.official ||
                matchingLocal.ownerUid != target.ownerUid || matchingLocal.coverUrl != target.coverUrl
            if (changed) {
                store.saveLocal(target)
                updatedCount++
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

    private fun normalizedKey(value: String): String =
        NetSettings.keyOf(value).replace('-', '_')
}