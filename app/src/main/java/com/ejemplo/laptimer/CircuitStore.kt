package com.ejemplo.laptimer

import android.content.Context
import org.json.JSONObject
import java.io.File
import com.ejemplo.laptimer.firebase.FirebaseAuthManager

/** Stores circuits locally and syncs with the global Firebase /circuits repository. */
class CircuitStore(private val context: Context) {
    private val dir = File(context.filesDir, "circuits").apply { mkdirs() }
    private val prefs = context.getSharedPreferences("laptimer", Context.MODE_PRIVATE)
    private fun fileFor(name: String) = File(dir, name.replace(Regex("[^A-Za-z0-9_-]"), "_") + ".json")

    fun save(c: Circuit) { saveLocalOnly(c); syncCircuitToFirebase(c) }
    fun saveLocal(c: Circuit) = saveLocalOnly(c)
    private fun saveLocalOnly(c: Circuit) { fileFor(c.name).writeText(CircuitSerializer.toJson(c)) }
    internal fun localLastModified(name: String): Long = fileFor(name).lastModified()

    private fun syncCircuitToFirebase(c: Circuit) {
        val settings = NetSettings(context)
        val dbUrl = settings.dbUrl.ifBlank { "https://laptimer-pit-default-rtdb.europe-west1.firebasedatabase.app" }
        val key = c.name.lowercase().replace(Regex("[^a-z0-9]"), "_")
        val payload = JSONObject().apply {
            put("name", c.name); put("signature", c.signature()); put("sectorCount", c.sectorCount)
            put("geojson", CircuitSerializer.toJson(c)); put("updatedAt", System.currentTimeMillis())
            put("ownerUid", c.ownerUid ?: FirebaseAuthManager.currentUid()); put("official", c.official)
        }.toString()
        Thread {
            try {
                val token = kotlinx.coroutines.runBlocking { try { com.ejemplo.laptimer.firebase.FirebaseAuthManager.getIdToken() } catch (_: Exception) { null } }
                val auth = if (!token.isNullOrBlank()) "?auth=$token" else ""
                val conn = java.net.URL("${dbUrl.trimEnd('/')}/circuits/$key.json$auth").openConnection() as java.net.HttpURLConnection
                conn.requestMethod = "PUT"; conn.doOutput = true; conn.setRequestProperty("Content-Type", "application/json")
                conn.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }; conn.responseCode; conn.disconnect()
            } catch (_: Exception) { /* Ignore offline network failures gracefully. */ }
        }.start()
    }

    fun startAutoSync(onUpdated: (() -> Unit)? = null) {
        syncFromFirebase(onUpdated)
        try {
            val url = NetSettings(context).dbUrl.ifBlank { "https://laptimer-pit-default-rtdb.europe-west1.firebasedatabase.app" }
            com.google.firebase.database.FirebaseDatabase.getInstance(url).getReference("circuits")
                .addValueEventListener(object : com.google.firebase.database.ValueEventListener {
                    override fun onDataChange(snapshot: com.google.firebase.database.DataSnapshot) {
                        var changed = false
                        for (child in snapshot.children) {
                            val geo = child.child("geojson").value?.toString()
                            val raw = geo ?: child.value?.let { (it as? Map<*, *>)?.let { m -> JSONObject(m).toString() } }
                            val cover = child.child("coverUrl").value?.toString()
                            acceptCircuit(raw, child.hasChild("finish"), cover, child.child("official").value as? Boolean) { changed = true }
                        }
                        if (changed) onUpdated?.invoke()
                    }
                    override fun onCancelled(error: com.google.firebase.database.DatabaseError) {}
                })
        } catch (_: Exception) { /* Fallback to HTTP sync. */ }
    }

    private fun acceptCircuit(raw: String?, allowLegacy: Boolean, coverUrl: String? = null,
                              remoteOfficial: Boolean? = null, changed: () -> Unit) {
        if (raw.isNullOrBlank()) return
        runCatching {
            val parsed = CircuitSerializer.fromJson(raw)
            val local = list().firstOrNull { it.name == parsed.name }
            val official = remoteOfficial ?: if (local?.official == true) true else parsed.official
            val c = parsed.copy(official = official, coverUrl = coverUrl?.takeIf { it.isNotBlank() } ?: parsed.coverUrl)
            if (allowLegacy || raw.isNotBlank()) {
                val f = fileFor(c.name); val json = CircuitSerializer.toJson(c)
                if (!f.exists() || f.readText() != json) { saveLocalOnly(c); changed() }
            }
        }
    }

    fun syncFromFirebase(onUpdated: (() -> Unit)? = null) {
        val dbUrl = NetSettings(context).dbUrl.ifBlank { "https://laptimer-pit-default-rtdb.europe-west1.firebasedatabase.app" }
        Thread {
            try {
                val token = kotlinx.coroutines.runBlocking { try { com.ejemplo.laptimer.firebase.FirebaseAuthManager.getIdToken() } catch (_: Exception) { null } }
                val auth = if (!token.isNullOrBlank()) "?auth=$token" else ""
                val conn = java.net.URL("${dbUrl.trimEnd('/')}/circuits.json$auth").openConnection() as java.net.HttpURLConnection
                conn.requestMethod = "GET"; conn.connectTimeout = 5000; conn.readTimeout = 5000
                var changed = false
                if (conn.responseCode in 200..299) {
                    val text = conn.inputStream.bufferedReader().use { it.readText() }
                    if (text.isNotBlank() && text != "null" && text.trim().startsWith("{")) {
                        val root = JSONObject(text); val keys = root.keys()
                        while (keys.hasNext()) {
                            val obj = root.optJSONObject(keys.next()) ?: continue
                            val geo = obj.optString("geojson", "")
                            val cover = obj.optString("coverUrl", "").takeIf { it.isNotBlank() && it != "null" }
                            acceptCircuit(geo.ifBlank { if (obj.has("finish")) obj.toString() else null }, obj.has("finish"), cover, obj.optBoolean("official").takeIf { obj.has("official") }) { changed = true }
                        }
                    }
                }
                conn.disconnect(); if (changed) onUpdated?.invoke()
            } catch (_: Exception) { /* Ignore offline network failures gracefully. */ }
        }.start()
    }

    fun delete(name: String) { deleteLocalOnly(name) }
    fun deleteLocalOnly(name: String) {
        fileFor(name).delete()
        if (activeName == name) activeName = null
    }
    fun loadAll(): List<Circuit> = list()
    /** Deletes local data and removes only non-official circuits owned by this user or unclaimed. */
    fun deleteFromFirebase(name: String, isAdmin: Boolean, onFailure: (String) -> Unit = {}): Boolean {
        val circuit = list().firstOrNull { it.name == name } ?: return false
        deleteLocalOnly(name)
        val uid = FirebaseAuthManager.currentUid()
        if (circuit.official || (circuit.ownerUid != null && circuit.ownerUid != uid)) return false
        val dbUrl = NetSettings(context).dbUrl.ifBlank { "https://laptimer-pit-default-rtdb.europe-west1.firebasedatabase.app" }
                val key = name.lowercase().replace(Regex("[^a-z0-9]"), "_")
        Thread {
            try {
                val token = kotlinx.coroutines.runBlocking { FirebaseAuthManager.getIdToken() }
                    ?.takeIf { it.isNotBlank() } ?: throw IllegalStateException("Authentication token unavailable")
                val auth = "?auth=${java.net.URLEncoder.encode(token, "UTF-8")}"
                val conn = java.net.URL("${dbUrl.trimEnd('/')}/circuits/$key.json$auth").openConnection() as java.net.HttpURLConnection
                conn.requestMethod = "GET"; conn.connectTimeout = 5000; conn.readTimeout = 5000
                val responseCode = conn.responseCode
                val response = if (responseCode in 200..299) conn.inputStream.bufferedReader().use { it.readText() } else ""
                conn.disconnect()
                if (responseCode !in 200..299) throw IllegalStateException("Firebase rejected deletion (HTTP $responseCode)")
                val remote = JSONObject(response)
                val remoteOwner = remote.optString("ownerUid").takeIf { it.isNotBlank() && it != "null" }
                if (!remote.optBoolean("official", false) && (remoteOwner == null || remoteOwner == uid)) {
                    val deletion = java.net.URL("${dbUrl.trimEnd('/')}/circuits/$key.json$auth").openConnection() as java.net.HttpURLConnection
                    deletion.requestMethod = "DELETE"; deletion.connectTimeout = 5000; deletion.readTimeout = 5000
                    val deleteCode = deletion.responseCode
                    deletion.disconnect()
                    if (deleteCode !in 200..299) throw IllegalStateException("Firebase rejected deletion (HTTP $deleteCode)")
                } else {
                    throw IllegalStateException("Firebase rejected deletion: circuit is not owned by this account")
                }
            } catch (e: Exception) {
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    onFailure(e.localizedMessage?.takeIf { it.isNotBlank() } ?: "Cloud deletion failed")
                }
            }
        }.start()
        return true
    }

    fun list(): List<Circuit> {
        val files = dir.listFiles() ?: return emptyList()
        return files.filter { it.extension == "json" }
            .mapNotNull { f -> runCatching { CircuitSerializer.fromJson(f.readText()) }.getOrNull() }
            .sortedBy { it.name.lowercase() }
    }

    /** Nearest saved circuit within maxM meters, or null. */
    fun nearest(lat: Double, lon: Double, maxM: Double): Circuit? {
        var best: Circuit? = null; var bestD = maxM
        for (c in list()) { val d = distanceM(lat, lon, c.finish.lat, c.finish.lon); if (d < bestD) { bestD = d; best = c } }
        return best
    }

    fun saveLastPosition(lat: Double, lon: Double) { prefs.edit().putString("lastLat", lat.toString()).putString("lastLon", lon.toString()).apply() }
    fun lastPosition(): Pair<Double, Double>? {
        val a = prefs.getString("lastLat", null)?.toDoubleOrNull() ?: return null
        val b = prefs.getString("lastLon", null)?.toDoubleOrNull() ?: return null
        return Pair(a, b)
    }
    var activeName: String?
        get() = prefs.getString("activo", null)
        set(value) { prefs.edit().putString("activo", value).apply() }
    fun loadActive(): Circuit? { val n = activeName ?: return null; return list().firstOrNull { it.name == n } }

    companion object {
        /** Normalizes a circuit name into the Firebase/local demo key. */
        fun keyOf(name: String): String =
            name.lowercase().replace(Regex("[^a-z0-9]"), "_").ifBlank { "circuit" }
    }
}