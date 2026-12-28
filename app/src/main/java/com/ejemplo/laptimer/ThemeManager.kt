package com.ejemplo.laptimer

import android.content.Context
import android.graphics.Color
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AppTheme(
    val id: String,
    val name: String,
    val description: String,
    val accent: Int,
    val alert: Int,
    val cardBg: Int = Color.parseColor("#12161B"),
    val bg: Int = Color.parseColor("#0B0D10"),
    val muted: Int = Color.parseColor("#9AA3AE"),
    val text: Int = Color.parseColor("#F2F4F7"),
    val field: Int = Color.parseColor("#1E242B"),
    val onAccent: Int = Color.parseColor("#0B0D10")
)

/**
 * Centralised semantic palette. UI components must consume these tokens or [AppTheme] values
 * instead of hardcoded colors (see ui_contract.md §1).
 */
object ThemeColors {
    val white = Color.parseColor("#FFFFFF")
    val onAccent = Color.parseColor("#0B0D10")
    val textOnLight = Color.parseColor("#141413")
    val textSoft = Color.parseColor("#F2F4F7")
    val muted = Color.parseColor("#9AA3AE")
    val field = Color.parseColor("#1E242B")
    val lime = Color.parseColor("#C6F432")
    val success = Color.parseColor("#16A34A")
    val successBright = Color.parseColor("#22C55E")
    val teal = Color.parseColor("#34D399")
    val tealDark = Color.parseColor("#134E4A")
    val warning = Color.parseColor("#FACC15")
    val warningDark = Color.parseColor("#CA8A04")
    val amber = Color.parseColor("#F5A524")
    val amberSoft = Color.parseColor("#FBBF24")
    val danger = Color.parseColor("#EF4444")
    val dangerDark = Color.parseColor("#991B1B")
    val alertDeep = Color.parseColor("#C2410C")
    val purple = Color.parseColor("#A855F7")
    val purpleSoft = Color.parseColor("#A78BFA")
    val purpleDeep = Color.parseColor("#7E22CE")
    val cyan = Color.parseColor("#38BDF8")
    val cyanDark = Color.parseColor("#164E63")
    val cyanBright = Color.parseColor("#22D3EE")
    val cyanDeep = Color.parseColor("#082F49")
    val cyanLine = Color.parseColor("#06B6D4")
    val pink = Color.parseColor("#E879F9")
    val blue = Color.parseColor("#2563EB")
    val trackBase = Color.parseColor("#1E293B")
    val ring = Color.parseColor("#334155")
    val axis = Color.parseColor("#475569")
    val label = Color.parseColor("#94A3B8")
    val chartAxis = Color.parseColor("#3A424C")
    val gateIdle = Color.parseColor("#B8C0CC")
    val lightTrack = Color.parseColor("#F8FAFC")
    val overlayScrim = Color.parseColor("#880B0D10")
    val panelScrim = Color.parseColor("#CC0B0D10")
    val hintScrim = Color.parseColor("#EE0B0D10")
    val checkeredBg = Color.parseColor("#E6141413")
    val traceCyan = Color.parseColor("#CC00E5FF")
    val paddockFill = Color.parseColor("#33A78BFA")
    val paddockStroke = Color.parseColor("#A78BFA")
    val paddockMapFill = Color.argb(35, 56, 189, 248)

    /** Returns [color] with the given alpha channel (0..255). */
    fun withAlpha(color: Int, alpha: Int): Int =
        Color.argb(alpha, Color.red(color), Color.green(color), Color.blue(color))
}

object ThemeManager {
    val THEME_CLASSIC = AppTheme(
        id = "classic",
        name = "F1 Neon Lime (Original)",
        description = "Maximum contrast with circuit neon lime and pure red",
        accent = Color.parseColor("#C6F432"),
        alert = Color.parseColor("#FF0000")
    )

    val THEME_GR86 = AppTheme(
        id = "gr86",
        name = "Toyota GR86 Gazoo Racing",
        description = "Circuit Pack edition: Gazoo Racing red, pure white and carbon fiber background",
        accent = Color.parseColor("#E0041B"),
        alert = Color.parseColor("#FF0000"),
        cardBg = Color.parseColor("#15181C"),
        bg = Color.parseColor("#0A0B0D")
    )

    val THEME_RACING_BLUE = AppTheme(
        id = "racing_blue",
        name = "Racing Cyan / Gulf GT",
        description = "Classic endurance style: electric cyan blue and pure red racing accent",
        accent = Color.parseColor("#00E5FF"),
        alert = Color.parseColor("#FF0000")
    )

    val THEMES = listOf(THEME_CLASSIC, THEME_GR86, THEME_RACING_BLUE)

    private val _currentTheme = MutableStateFlow(THEME_CLASSIC)
    val currentTheme: StateFlow<AppTheme> = _currentTheme.asStateFlow()

    fun init(context: Context) {
        _currentTheme.value = getTheme(context)
    }

    fun getTheme(context: Context): AppTheme {
        val sp = context.getSharedPreferences("laptimer_prefs", Context.MODE_PRIVATE)
        val id = sp.getString("app_theme_id", "classic")
        return THEMES.firstOrNull { it.id == id } ?: THEME_CLASSIC
    }

    fun setTheme(context: Context, themeId: String) {
        val sp = context.getSharedPreferences("laptimer_prefs", Context.MODE_PRIVATE)
        sp.edit().putString("app_theme_id", themeId).apply()
        val t = THEMES.firstOrNull { it.id == themeId } ?: THEME_CLASSIC
        _currentTheme.value = t
        onThemeChanged?.invoke()
    }

    var onThemeChanged: (() -> Unit)? = null
}
