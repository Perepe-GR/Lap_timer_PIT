package com.ejemplo.laptimer

import android.widget.TextView
import android.widget.Toast
import com.ejemplo.laptimer.firebase.FirebaseAuthManager
import com.ejemplo.laptimer.firebase.TesterLogUploader
import com.ejemplo.laptimer.util.DebugTelemetryLogger
import androidx.lifecycle.lifecycleScope
import com.ejemplo.laptimer.util.GitHubUpdater
import kotlinx.coroutines.launch

internal fun SessionSettingsActivity.addAppUpdateSection() {
    val section = card("App Update")
    label(section, "Current version: ${BuildConfig.VERSION_NAME}")
    lateinit var btn: TextView
    btn = button("CHECK FOR UPDATES") {
        btn.isEnabled = false
        btn.text = "Checking..."
        lifecycleScope.launch {
            try {
                GitHubUpdater(this@addAppUpdateSection).checkManual(this@addAppUpdateSection)
            } finally {
                btn.isEnabled = true
                btn.text = "CHECK FOR UPDATES"
            }
        }
    } as TextView
    addButton(section, btn)
}

/** Manual diagnostic CSV upload card, only visible for active beta testers. */
internal fun SessionSettingsActivity.addBetaTesterSection(settings: NetSettings) {
    if (!FirebaseAuthManager.isBetaTester) return
    val section = card("Beta Tester Diagnostics")
    label(section, "Send the recorded telemetry CSV to support.")
    addButton(section, button("UPLOAD SESSION LOG NOW") {
        if (DebugTelemetryLogger.snapshotSessionCsv() == null) {
            Toast.makeText(this@addBetaTesterSection, "No telemetry rows to upload", Toast.LENGTH_SHORT).show()
            return@button
        }
        TesterLogUploader.uploadCurrentSessionIfTester(this@addBetaTesterSection, settings.gpsSource, "", 0) { ok ->
            val msg = if (ok) "Diagnostic CSV uploaded" else "No telemetry rows to upload"
            runOnUiThread { Toast.makeText(this@addBetaTesterSection, msg, Toast.LENGTH_SHORT).show() }
        }
    })
}
