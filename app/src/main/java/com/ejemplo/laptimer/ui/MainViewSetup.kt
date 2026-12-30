package com.ejemplo.laptimer.ui

import com.ejemplo.laptimer.*

import android.view.WindowManager
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import com.ejemplo.laptimer.MainActivity
import com.ejemplo.laptimer.R
import com.ejemplo.laptimer.FirebaseRestLink
import com.ejemplo.laptimer.firebase.FirebaseAuthManager
import com.ejemplo.laptimer.util.DebugTelemetryLogger
import com.ejemplo.laptimer.logic.*
import com.ejemplo.laptimer.session.*

fun MainActivity.setupWindowAndDisplay() {
    window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    WindowInsetsControllerCompat(window, window.decorView).apply {
        systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        hide(WindowInsetsCompat.Type.systemBars())
    }
}

fun MainActivity.initializeMainScreen() {
    setContentView(R.layout.activity_main)
    if (BuildConfig.DEBUG) debugLogger.startSession()
    FirebaseAuthManager.checkIsBetaTester { active -> if (active) DebugTelemetryLogger.startSession(this) }
    setupWindowAndDisplay()
    bindings = com.ejemplo.laptimer.MainActivityBindings(this)
    setupGpsManagers()
    FirebaseAuthManager.checkIsAdmin { result -> isAdmin = result }

    store = CircuitStore(this)
    statsStore = StatsStore(this)
    sessionStore = SessionStore(this)
    raceStore = RaceStore(this)
    settings = NetSettings(this)
    recorder = SessionRecorder(sessionStore) { settings.saveTrace }
    stint = loadStint()
    resumeRace()

    circuit = store.loadActive()
    engine = circuit?.let { buildEngine(it, true) }
    link = FirebaseRestLink(
        settings, { buildTelemetry() },
        { msgs -> runOnUiThread { showPitMessages(msgs) } },
        { req -> runOnUiThread { onPanelCommand(req) } },
        { status -> runOnUiThread { netStatus = status; renderNet() } }
    )

    setupClickListeners()
    resetDisplay()
    applyThemeStyles()
    refreshTop()
    renderNet()
    renderBottom()
    ThemeManager.onThemeChanged = { runOnUiThread { applyThemeStyles() } }
    showTopBar()
}
