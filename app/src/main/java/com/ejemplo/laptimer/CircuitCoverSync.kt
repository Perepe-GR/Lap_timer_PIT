package com.ejemplo.laptimer

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.Handler
import android.os.Looper
import android.util.Base64
import android.widget.Toast
import com.ejemplo.laptimer.firebase.FirebaseAuthManager
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

class CircuitCoverSync(private val context: Context) {
    private val main = Handler(Looper.getMainLooper())

    fun upload(circuit: Circuit, bytes: ByteArray, onComplete: (Circuit) -> Unit) {
        Thread {
            try {
                if (bytes.isEmpty()) error("Could not read selected image")
                val cover = encode(bytes)
                val token = runBlocking { FirebaseAuthManager.getIdToken() }
                    ?.takeIf { it.isNotBlank() } ?: error("Authentication token unavailable")
                val base = NetSettings(context).dbUrl.ifBlank {
                    "https://laptimer-pit-default-rtdb.europe-west1.firebasedatabase.app"
                }
                val slug = circuit.name.lowercase().replace(Regex("[^a-z0-9]"), "_")
                val auth = java.net.URLEncoder.encode(token, "UTF-8")
                val connection = URL("${base.trimEnd('/')}/circuits/$slug.json?auth=$auth")
                    .openConnection() as HttpURLConnection
                connection.requestMethod = "PATCH"
                connection.doOutput = true
                connection.connectTimeout = 10000
                connection.readTimeout = 10000
                connection.setRequestProperty("Content-Type", "application/json")
                val payload = JSONObject().put("coverUrl", cover)
                    .put("updatedAt", System.currentTimeMillis()).toString()
                connection.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
                val status = connection.responseCode
                connection.disconnect()
                if (status !in 200..299) error("Cover upload failed (HTTP $status)")
                val updated = circuit.copy(coverUrl = cover)
                CircuitStore(context).saveLocal(updated)
                main.post { onComplete(updated) }
            } catch (error: Exception) {
                main.post {
                    Toast.makeText(context, "Cover upload failed: ${error.localizedMessage ?: "Network error"}", Toast.LENGTH_LONG).show()
                }
            }
        }.start()
    }

    private fun encode(bytes: ByteArray): String {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) error("Could not decode image")
        var sample = 1
        while (bounds.outWidth / sample > 960 || bounds.outHeight / sample > 540) sample *= 2
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = false; inSampleSize = sample }
        val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            ?: error("Could not decode image")
        val ratio = minOf(480f / bitmap.width, 270f / bitmap.height, 1f)
        val scaled = if (ratio < 1f) Bitmap.createScaledBitmap(
            bitmap, (bitmap.width * ratio).toInt().coerceAtLeast(1),
            (bitmap.height * ratio).toInt().coerceAtLeast(1), true
        ) else bitmap
        val bytes = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 75, bytes)
        if (scaled !== bitmap) scaled.recycle()
        bitmap.recycle()
        return "data:image/jpeg;base64," + Base64.encodeToString(bytes.toByteArray(), Base64.NO_WRAP)
    }
}