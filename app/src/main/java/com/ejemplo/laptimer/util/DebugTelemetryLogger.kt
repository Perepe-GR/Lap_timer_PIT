package com.ejemplo.laptimer.util

import android.content.Context
import android.os.SystemClock
import android.util.Log
import com.ejemplo.laptimer.BuildConfig
import java.io.BufferedWriter
import java.io.File
import java.io.FileOutputStream
import java.io.OutputStreamWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Black-box diagnostic telemetry logger recording high-frequency GPS, NMEA, IMU, USB errors,
 * and lap/sector event milestones to structured CSV files.
 *
 * Active on DEBUG builds only (or with [FORCE_IN_RELEASE]). Rows are buffered in memory and
 * flushed every [FLUSH_EVERY_ROWS] samples instead of on every write, so the 25 Hz GPS
 * pipeline never blocks on synchronous disk I/O.
 */
class DebugTelemetryLogger(private val context: Context) {
    companion object {
        private const val TAG = "DebugTelemetryLogger"
        private const val BUFFER_CHARS = 16 * 1024
        private const val FLUSH_EVERY_ROWS = 25
        /** Explicit opt-in switch, disabled by default so release builds never log. */
        private const val FORCE_IN_RELEASE = false
    }

    private var telemetryWriter: BufferedWriter? = null
    private var eventWriter: BufferedWriter? = null
    private var isRecording = false
    private var sessionTag = ""
    private var pendingRows = 0

    private fun isEnabled(): Boolean = BuildConfig.DEBUG || FORCE_IN_RELEASE

    @Synchronized
    fun startSession() {
        if (isRecording || !isEnabled()) return
        try {
            sessionTag = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
            val dir = File(context.getExternalFilesDir(null), "debug_logs").apply { mkdirs() }

            telemetryWriter = openWriter(
                File(dir, "debug_telemetry_$sessionTag.csv"),
                "ElapsedRealtimeMs,TimestampUtc,Lat,Lon,Kmh,Sats,Hdop,AccuracyMeters,GLong,GLat,GVert,Source\n"
            )
            eventWriter = openWriter(
                File(dir, "debug_events_$sessionTag.csv"),
                "ElapsedRealtimeMs,TimestampUtc,Category,Message\n"
            )
            pendingRows = 0
            isRecording = true
            Log.i(TAG, "Started black-box debug session: $sessionTag")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start debug session: ${e.message}", e)
        }
    }

    /** Opens a buffered UTF-8 CSV writer and writes the header into the in-memory buffer. */
    private fun openWriter(file: File, header: String): BufferedWriter {
        val writer = BufferedWriter(
            OutputStreamWriter(FileOutputStream(file, false), Charsets.UTF_8),
            BUFFER_CHARS
        )
        writer.write(header)
        return writer
    }

    @Synchronized
    fun logRow(
        lat: Double,
        lon: Double,
        kmh: Double,
        sats: Int,
        hdop: Double,
        accuracy: Float,
        gLong: Float,
        gLat: Float,
        gVert: Float,
        source: String
    ) {
        if (!isRecording || !isEnabled()) return
        val writer = telemetryWriter ?: return
        try {
            val elapsed = SystemClock.elapsedRealtime()
            val utc = System.currentTimeMillis()
            writer.write("$elapsed,$utc,$lat,$lon,$kmh,$sats,$hdop,$accuracy,$gLong,$gLat,$gVert,$source\n")
            if (++pendingRows >= FLUSH_EVERY_ROWS) {
                pendingRows = 0
                writer.flush()
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error writing debug telemetry row: ${e.message}")
        }
    }

    @Synchronized
    fun logEvent(category: String, message: String) {
        if (!isRecording || !isEnabled()) return
        val writer = eventWriter ?: return
        try {
            val elapsed = SystemClock.elapsedRealtime()
            val utc = System.currentTimeMillis()
            val cleanMsg = message.replace(",", ";").replace("\n", " ")
            writer.write("$elapsed,$utc,$category,$cleanMsg\n")
            writer.flush()
            // Milestone events also flush buffered telemetry rows so the context stays aligned.
            telemetryWriter?.flush()
            Log.w(TAG, "[$category] $message")
        } catch (e: Exception) {
            Log.e(TAG, "Error writing debug event: ${e.message}")
        }
    }

    @Synchronized
    fun stopSession() {
        if (!isRecording) return
        try {
            telemetryWriter?.apply { flush(); close() }
            eventWriter?.apply { flush(); close() }
            telemetryWriter = null
            eventWriter = null
            pendingRows = 0
            isRecording = false
            Log.i(TAG, "Stopped black-box debug session: $sessionTag")
        } catch (e: Exception) {
            Log.e(TAG, "Error stopping debug session: ${e.message}")
        }
    }
}
