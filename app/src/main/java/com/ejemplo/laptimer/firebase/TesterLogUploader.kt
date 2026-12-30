package com.ejemplo.laptimer.firebase

import android.content.Context
import android.os.Build
import android.util.Log
import com.ejemplo.laptimer.BuildConfig
import com.ejemplo.laptimer.NetSettings
import com.ejemplo.laptimer.UsbSerialConfig
import com.ejemplo.laptimer.util.DebugTelemetryLogger
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

/**
 * Uploads the current black-box debug CSV session to Firebase for active beta testers.
 * Uploads are POSTed under /tester_uploads/{uid} so Firebase generates a unique $uploadId.
 * All network work runs on a single background executor and never blocks the UI thread.
 */
object TesterLogUploader {
    private const val TAG = "TesterLogUploader"
    private val executor = Executors.newSingleThreadExecutor()

    /** Uploads the open debug session CSV pair when the signed-in user is an active tester. */
    fun uploadCurrentSessionIfTester(
        ctx: Context,
        gpsSource: String,
        circuitName: String,
        lapsCount: Int,
        onDone: ((Boolean) -> Unit)? = null
    ) {
        if (!FirebaseAuthManager.isBetaTester) return
        val uid = FirebaseAuthManager.currentUid() ?: return
        val (telemetryCsv, eventsCsv) = DebugTelemetryLogger.snapshotSessionCsv() ?: return
        val dbUrl = NetSettings(ctx).dbUrl.ifBlank { FirebaseAuthManager.DB_URL }.trimEnd('/')
        executor.execute {
            val code = try {
                val token = runBlocking { FirebaseAuthManager.getIdToken() }
                if (token.isNullOrBlank()) -1 else {
                    val payload = JSONObject().apply {
                        put("createdAt", System.currentTimeMillis())
                        put("appVersion", BuildConfig.VERSION_NAME)
                        put("deviceModel", "${Build.MANUFACTURER} ${Build.MODEL}".trim())
                        put("gpsSource", gpsSource)
                        put("baudRate", UsbSerialConfig.BAUD_RATE)
                        put("circuit", circuitName)
                        put("lapsCount", lapsCount)
                        put("telemetryCsv", telemetryCsv)
                        put("eventsCsv", eventsCsv)
                    }.toString()
                    post(dbUrl, uid, token, payload)
                }
            } catch (e: Exception) {
                Log.e(TAG, "Tester upload failed: ${e.message}")
                -1
            }
            onDone?.invoke(code in 200..299)
        }
    }

    /** POSTs [payload] to /tester_uploads/{uid}.json and returns the HTTP status code. */
    private fun post(dbUrl: String, uid: String, token: String, payload: String): Int {
        val auth = "?auth=${URLEncoder.encode(token, "UTF-8")}"
        val connection = URL("$dbUrl/tester_uploads/$uid.json$auth")
            .openConnection() as HttpURLConnection
        return try {
            connection.requestMethod = "POST"
            connection.connectTimeout = 10000
            connection.readTimeout = 10000
            connection.doOutput = true
            connection.setRequestProperty("Content-Type", "application/json")
            connection.outputStream.use { it.write(payload.toByteArray(Charsets.UTF_8)) }
            connection.responseCode
        } finally {
            connection.disconnect()
        }
    }
}
