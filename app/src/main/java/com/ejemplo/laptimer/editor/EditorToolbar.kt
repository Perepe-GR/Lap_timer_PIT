package com.ejemplo.laptimer.editor

import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import com.ejemplo.laptimer.ThemeColors
import com.ejemplo.laptimer.ThemeManager

class EditorToolbar(
    private val activity: MapEditorActivity,
    private val root: ViewGroup,
    private val viewModel: MapEditorViewModel,
    private val gestureHandler: EditorGestureHandler,
    private val hint: TextView
) {
    private var panel: LinearLayout? = null
    private val modeButtons = mutableMapOf<EditorMode, TextView>()
    private val contextual = mutableMapOf<String, TextView>()
    private lateinit var pitButton: TextView
    private lateinit var mapButton: TextView
    private val density get() = activity.resources.displayMetrics.density
    private val theme get() = ThemeManager.getTheme(activity)

    fun setupUI() {
        panel = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(5), dp(4), dp(5))
            setBackgroundColor(ThemeColors.panelScrim)
        }
        val tools = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        listOf("FINISH" to EditorMode.FINISH_POS, "SECTOR" to EditorMode.SECTOR_POS,
            "CENTERLINE" to EditorMode.CENTERLINE, "PADDOCK" to EditorMode.PADDOCK_ADD).forEach { (label, mode) ->
            modeButtons[mode] = tools.button(label) { selectMode(mode) }
        }
        pitButton = tools.button("PIT IN / OUT") {
            viewModel.mode = if (viewModel.pitIn == null || viewModel.pitOut != null) EditorMode.PITIN_POS else EditorMode.PITOUT_POS
            activity.updateHint(); refresh()
        }
        mapButton = tools.button("") { activity.toggleMapSource(); refresh() }
        val actions = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        contextual["- WIDTH"] = actions.button("- WIDTH") { gestureHandler.adjustWidth(-0.5) }
        contextual["+ WIDTH"] = actions.button("+ WIDTH") { gestureHandler.adjustWidth(0.5) }
        contextual["FLIP DIR"] = actions.button("FLIP DIR") { gestureHandler.flipDirection() }
        contextual["CLEAR LINE"] = actions.button("CLEAR LINE") { viewModel.clearCenterline(); activity.redraw(); activity.updateHint() }
        contextual["CLOSE POLY"] = actions.button("CLOSE POLY") {
            if (viewModel.paddock.size >= 3) viewModel.mode = EditorMode.IDLE else activity.toast("Add at least three paddock points")
            activity.redraw(); activity.updateHint(); refresh()
        }
        contextual["UNDO"] = actions.button("UNDO") {
            when (viewModel.mode) {
                EditorMode.PADDOCK_ADD -> viewModel.undoPaddock()
                EditorMode.CENTERLINE -> viewModel.undoCenterline()
                else -> viewModel.undoGate()
            }
            activity.redraw(); activity.updateHint(); refresh()
        }
        contextual["SAVE"] = actions.button("SAVE", primary = true) { activity.save() }
        panel!!.addView(row(tools)); panel!!.addView(row(actions))
        root.addView(panel, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        refresh()
    }

    fun refresh() {
        val selected = viewModel.getSel() != null
        modeButtons.forEach { (mode, view) -> style(view, viewModel.mode == mode) }
        style(pitButton, viewModel.mode == EditorMode.PITIN_POS || viewModel.mode == EditorMode.PITOUT_POS)
        mapButton.text = "${if (activity.isSatellite()) "SAT" else "MAP"} / ${if (activity.isSatellite()) "MAP" else "SAT"}"
        contextual.forEach { (label, view) ->
            view.visibility = when (label) {
                "- WIDTH", "+ WIDTH", "FLIP DIR" -> if (selected) View.VISIBLE else View.GONE
                "CLEAR LINE" -> if (!selected && viewModel.mode == EditorMode.CENTERLINE) View.VISIBLE else View.GONE
                "CLOSE POLY" -> if (!selected && viewModel.mode == EditorMode.PADDOCK_ADD) View.VISIBLE else View.GONE
                else -> View.VISIBLE
            }
        }
    }

    private fun selectMode(mode: EditorMode) {
        if (mode == EditorMode.SECTOR_POS && viewModel.points.isEmpty()) activity.toast("Place FINISH first")
        else { viewModel.mode = mode; activity.updateHint() }
        refresh()
    }

    private fun row(items: LinearLayout) = HorizontalScrollView(activity).apply {
        isHorizontalScrollBarEnabled = false
        addView(items, FrameLayout.LayoutParams(-2, -2))
    }

    private fun LinearLayout.button(label: String, primary: Boolean = false, action: () -> Unit): TextView {
        val view = TextView(activity).apply {
            text = label; textSize = 11f; typeface = Typeface.DEFAULT_BOLD; gravity = Gravity.CENTER
            setPadding(dp(10), dp(7), dp(10), dp(7)); isClickable = true; isFocusable = true
            setOnClickListener { action() }
        }
        addView(view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            setMargins(dp(3), dp(2), dp(3), dp(2))
        })
        if (primary) view.tag = "primary"
        style(view, false)
        return view
    }

    private fun style(view: TextView, active: Boolean) {
        val primary = view.tag == "primary"
        view.setTextColor(if (primary || active) theme.bg else theme.text)
        view.background = GradientDrawable().apply {
            setColor(if (primary || active) theme.accent else theme.cardBg)
            cornerRadius = dp(12).toFloat()
        }
    }

    private fun dp(value: Int) = (value * density).toInt()
}