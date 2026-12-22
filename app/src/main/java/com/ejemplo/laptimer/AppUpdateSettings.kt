package com.ejemplo.laptimer

import android.widget.TextView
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
