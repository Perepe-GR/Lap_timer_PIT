package com.ejemplo.laptimer.endurance.pilot

import android.os.Bundle
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.ejemplo.laptimer.NetSettings
import com.ejemplo.laptimer.PilotSessionRenderer
import com.ejemplo.laptimer.ThemeColors
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

class PilotSessionActivity : AppCompatActivity() {
    private val viewModel: PilotSessionViewModel by viewModels()
    private lateinit var rootLayout: LinearLayout
    private lateinit var txtHeader: TextView
    private lateinit var txtStatus: TextView
    private lateinit var txtCountdown: TextView
    private lateinit var btnInCar: TextView
    private lateinit var btnExitVehicle: TextView
    private lateinit var txtGpsStatus: TextView
    private var isInOutMode = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val settings = NetSettings(this)
        val teamCode = intent.getStringExtra("teamCode") ?: settings.ensureRoom()
        val pilotId = intent.getStringExtra("pilotId") ?: settings.deviceUid.ifBlank { "pilot-1" }
        val rendered = PilotSessionRenderer(this).render(teamCode, settings.driverName) {
            isInOutMode = true
            rootLayout.setBackgroundColor(ThemeColors.danger)
            txtCountdown.visibility = View.GONE
            btnInCar.visibility = View.GONE
            btnExitVehicle.visibility = View.GONE
            txtStatus.text = "RESTING · FINISHED (OUT OF CAR)"
            viewModel.leaveSession(teamCode, pilotId) {}
        }
        rootLayout = rendered.root
        txtHeader = rendered.header
        txtStatus = rendered.status
        txtCountdown = rendered.countdown
        btnInCar = rendered.inCar
        btnExitVehicle = rendered.exitVehicle
        txtGpsStatus = rendered.gpsStatus
        setContentView(rootLayout)
        viewModel.startSession(teamCode, pilotId)
        observeState(teamCode)
    }

    private fun observeState(teamCode: String) {
        lifecycleScope.launch {
            launch {
                viewModel.remainingSeconds.collectLatest { secs ->
                    val hrs = secs / 3600
                    val min = (secs % 3600) / 60
                    val sec = secs % 60
                    txtCountdown.text = if (hrs > 0) {
                        String.format(java.util.Locale.US, "%02d:%02d:%02d", hrs, min, sec)
                    } else {
                        String.format(java.util.Locale.US, "%02d:%02d", min, sec)
                    }
                }
            }
            launch {
                viewModel.uiState.collectLatest { state ->
                    if (state.ejected && !isInOutMode) {
                        Toast.makeText(this@PilotSessionActivity, "You have been removed from the team by the Crew Chief.", Toast.LENGTH_LONG).show()
                        finish()
                        return@collectLatest
                    }
                    if (state.pilotName.isNotBlank()) txtHeader.text = "Team: $teamCode · Driver: ${state.pilotName}"
                    if (!isInOutMode) {
                        txtStatus.text = if (state.isCurrentPilot) "YOUR STINT · TIME TO DRIVE!"
                        else "RESTING · Awaiting relay (~${state.estimatedStintMinutes} min)"
                    }
                    txtGpsStatus.text = if (!state.gpsValid) "GPS DISCONNECTED" else "GPS Active · ${state.syncStatus}"
                }
            }
        }
    }
}