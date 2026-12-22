package com.ejemplo.laptimer

import android.content.Context
import android.hardware.usb.UsbManager
import android.os.Bundle
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.ejemplo.laptimer.BuildConfig
import com.ejemplo.laptimer.util.GitHubUpdater
import com.hoho.android.usbserial.driver.UsbSerialProber
import kotlinx.coroutines.launch

/** Menú de inicio: se abre antes de las pantallas de vueltas. */
class HomeActivity : AppCompatActivity() {

    internal lateinit var store: CircuitStore
    internal lateinit var statsStore: StatsStore
    internal lateinit var settings: NetSettings
    internal lateinit var txtCircuit: TextView
    internal lateinit var txtAntenna: TextView
    internal lateinit var txtPit: TextView
    internal lateinit var txtMode: TextView

    internal val muted get() = ThemeManager.getTheme(this).muted
    internal val lime get() = ThemeManager.getTheme(this).accent
    internal val colBg get() = ThemeManager.getTheme(this).bg
    internal val colCard get() = ThemeManager.getTheme(this).cardBg
    internal val colText get() = ThemeManager.getTheme(this).text

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            hide(WindowInsetsCompat.Type.systemBars())
        }
        store = CircuitStore(this)
        statsStore = StatsStore(this)
        settings = NetSettings(this)
        setContentView(buildUi())
        checkForUpdates()
    }

    override fun onResume() {
        super.onResume()
        setContentView(buildUi())
        refreshStatus()
    }

    internal fun refreshStatus() {
        val c = store.loadActive()
        txtCircuit.text = "Circuito activo: " + (c?.name ?: "ninguno")
        if (settings.gpsSource == "usb") {
            val usb = getSystemService(Context.USB_SERVICE) as UsbManager
            val has = UsbSerialProber.getDefaultProber().findAllDrivers(usb).isNotEmpty()
            txtAntenna.text = "GPS: Antena USB (" + (if (has) "detectada" else "no detectada") + ")"
            txtAntenna.setTextColor(if (has) lime else muted)
        } else {
            txtAntenna.text = "GPS: " + settings.gpsSourceLabel()
            txtAntenna.setTextColor(lime)
        }
        txtPit.text = if (settings.enabled) {
            "Pit crew: activado · sala " + settings.room
        } else {
            "Pit crew: desactivado"
        }
        txtMode.text = "Modo: " + settings.raceModeLabel()
        txtMode.setTextColor(if (settings.isEndurance()) lime else muted)
    }

    private fun checkForUpdates() {
        lifecycleScope.launch {
            val updater = GitHubUpdater(this@HomeActivity)
            val update = updater.checkForUpdate(BuildConfig.VERSION_NAME)
            if (update == null && updater.checkError != null && !isFinishing) {
                android.widget.Toast.makeText(this@HomeActivity, "Update check failed: ${updater.checkError}", android.widget.Toast.LENGTH_LONG).show()
            }
            if (update != null && !isFinishing) {
                AlertDialog.Builder(this@HomeActivity)
                    .setTitle("Actualització disponible (${update.versionName})")
                    .setMessage("Hi ha una nova versió de LapTimer disponible.\n\nVols descarregar-la i instal·lar-la ara?\n\nNotes:\n${update.releaseNotes}")
                    .setPositiveButton("Actualitzar") { _, _ ->
                        showDownloadingDialog(updater, update.downloadUrl)
                    }
                    .setNegativeButton("Més tard", null)
                    .show()
            }
        }
    }

    private fun showDownloadingDialog(updater: GitHubUpdater, url: String) {
        val progressBar = android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            isIndeterminate = true
            setPadding(50, 30, 50, 30)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("Actualitzant LapTimer")
            .setMessage("Descarregant nova versió...")
            .setView(progressBar)
            .setCancelable(false)
            .create()
        dialog.show()

        lifecycleScope.launch {
            val success = updater.downloadAndInstall(
                downloadUrl = url,
                onProgress = { progress ->
                    progressBar.isIndeterminate = false
                    progressBar.progress = progress
                },
                onError = { errorMsg ->
                    dialog.dismiss()
                    android.widget.Toast.makeText(this@HomeActivity, "Error d'actualització: $errorMsg", android.widget.Toast.LENGTH_LONG).show()
                }
            )
            if (success) {
                dialog.dismiss()
            }
        }
    }
}
