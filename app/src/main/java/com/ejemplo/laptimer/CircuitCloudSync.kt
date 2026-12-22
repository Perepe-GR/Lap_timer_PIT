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

    fun sync(onSynced: (updatedCount: Int) -> Unit) {
        Thread {
            var updatedCount = 0
            try {
                val settings = NetSettings(appContext)
                val dbUrl = settings.dbUrl.ifBlank {
                    "https://laptimer-pit-default-rtdb.europe-west1.firebasedatabase.app"
                }
                val token = runBlocking { FirebaseAuthManager.getIdToken() }
                val auth = if (!token.isNullOrBlank()) "?auth=${token}" else ""
                val connection = URL("${dbUrl.trimEnd('/')}/circuits.json$auth")
                    .openConnection() as HttpURLConnection
                try {
                    connection.requestMethod = "GET"
                    connection.connectTimeout = 5000
                    connection.readTimeout = 5000
                    if (connection.responseCode in 200..299) {
                        updatedCount = importCircuits(connection.inputStream.bufferedReader().use { it.readText() })
                    }
                } finally {
                    connection.disconnect()
                }
            } catch (_: Exception) {
                // Keep the local circuit list available when offline or unauthenticated.
            }
            mainHandler.post { onSynced(updatedCount) }
        }.start()
    }

    private fun importCircuits(response: String): Int {
        if (response.isBlank() || response.trim() == "null") return 0
        val root = JSONObject(response)
        val store = CircuitStore(appContext)
        val locals = store.list().associateBy { it.name }
        var updatedCount = 0
        val nodes = root.keys()
        while (nodes.hasNext()) {
            val node = root.optJSONObject(nodes.next()) ?: continue
            val geojson = node.optString("geojson", "")
            if (geojson.isBlank()) continue
            val parsed = runCatching { CircuitSerializer.fromJson(geojson) }.getOrNull() ?: continue
            val circuit = parsed.copy(
                ownerUid = node.optString("ownerUid").takeIf { it.isNotBlank() && it != "null" },
                official = node.optBoolean("official", false)
            )
            val local = locals[circuit.name]
            val remoteUpdatedAt = node.optLong("updatedAt", 0L)
            val localUpdatedAt = store.localLastModified(circuit.name)
            if (local == null || (local.signature() != circuit.signature() && remoteUpdatedAt > localUpdatedAt)) {
                store.saveLocal(circuit)
                updatedCount++
            }
        }
        return updatedCount
    }
}