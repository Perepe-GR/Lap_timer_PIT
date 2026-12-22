package com.ejemplo.laptimer

import androidx.lifecycle.lifecycleScope
import android.widget.TextView
import com.ejemplo.laptimer.util.GitHubUpdater
import kotlinx.coroutines.launch

internal fun SessionSettingsActivity.addAppUpdateSection() {
    val section = card("App Update")
    label(section, "Current version: ${BuildConfig.VERSION_NAME}")
    val checkButton: TextView = button("CHECK FOR UPDATES") {
        isEnabled = false
        text = "Checking..."
        lifecycleScope.launch {
            try {
                GitHubUpdater(this@addAppUpdateSection).checkManual(this@addAppUpdateSection)
            } finally {
                isEnabled = true
                text = "CHECK FOR UPDATES"
            }
        }
    }
    addButton(section, checkButton)
}
