package com.ejemplo.laptimer

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.Gravity
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.recyclerview.widget.RecyclerView

class CircuitCarouselAdapter(
    private val activity: CircuitsActivity,
    private val select: (Circuit) -> Unit,
    private val clone: (Circuit) -> Unit,
    private val delete: (Circuit) -> Unit,
    private val chooseCover: (Circuit) -> Unit
) : RecyclerView.Adapter<CircuitCarouselAdapter.Holder>() {
    var circuits: List<Circuit> = emptyList(); set(value) { field = value; notifyDataSetChanged() }
    var activeName: String? = null
    var currentUid: String? = null
    var isAdmin: Boolean = false
    private val theme get() = ThemeManager.getTheme(activity)
    private val gestureHandler = Handler(Looper.getMainLooper())
    class Holder(val root: LinearLayout) : RecyclerView.ViewHolder(root)
    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder = Holder(LinearLayout(activity).apply {
        orientation = LinearLayout.VERTICAL; setPadding(activity.dp(14), activity.dp(12), activity.dp(14), activity.dp(12))
        background = GradientDrawable().apply { setColor(ThemeManager.getTheme(activity).cardBg); cornerRadius = activity.dp(14).toFloat() }
    })
    override fun getItemCount() = circuits.size
    override fun onBindViewHolder(holder: Holder, position: Int) {
        val c = circuits[position]; val selected = c.name == activeName; val root = holder.root
        bindGestures(holder.itemView, c)
        root.removeAllViews(); root.background = GradientDrawable().apply { setColor(theme.cardBg); cornerRadius = activity.dp(14).toFloat(); setStroke(activity.dp(1), if (selected) theme.accent else theme.cardBg) }
        root.addView(CircuitThumbnailView(activity, c), LinearLayout.LayoutParams(-1, activity.dp(120)))
        val badges = LinearLayout(activity).apply { gravity = Gravity.CENTER_VERTICAL }
        if (selected) badges.addView(pill("SELECTED", theme.accent, contrast(theme.accent)))
        val badge = when {
            c.official -> Triple("OFFICIAL", "#134E4A", "#34D399")
            !currentUid.isNullOrBlank() && c.ownerUid == currentUid -> Triple("MINE", "#164E63", "#38BDF8")
            else -> null
        }
        badge?.let { badges.addView(pill(it.first, Color.parseColor(it.second), Color.parseColor(it.third))) }
        root.addView(badges)
        root.addView(label(c.name, theme.text, 17f, true)); root.addView(label("Sectors: ${c.sectorCount}", theme.text, 12f, false))
        val actions = LinearLayout(activity).apply { gravity = Gravity.CENTER }
        if (isAdmin) action(actions, "COVER") { chooseCover(c) }
        root.addView(actions)
    }
    private fun bindGestures(view: View, circuit: Circuit) {
        var downX = 0f
        var downY = 0f
        var longTriggered = false
        val longPress = Runnable {
            longTriggered = true
            if (!circuit.official && !currentUid.isNullOrBlank() && circuit.ownerUid == currentUid) delete(circuit)
            else Toast.makeText(activity, "Official/shared circuits cannot be deleted. Double-tap to clone.", Toast.LENGTH_SHORT).show()
        }
        val detector = GestureDetector(activity, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                if (!longTriggered) select(circuit)
                return true
            }
            override fun onDoubleTap(e: MotionEvent): Boolean {
                gestureHandler.removeCallbacks(longPress)
                if (!longTriggered) clone(circuit)
                return true
            }
        })
        view.setOnTouchListener { v, event ->
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downX = event.x; downY = event.y; longTriggered = false
                    gestureHandler.removeCallbacks(longPress)
                    gestureHandler.postDelayed(longPress, 2000L)
                }
                MotionEvent.ACTION_MOVE -> if (kotlin.math.hypot((event.x - downX).toDouble(), (event.y - downY).toDouble()) > ViewConfiguration.get(activity).scaledTouchSlop) gestureHandler.removeCallbacks(longPress)
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> gestureHandler.removeCallbacks(longPress)
            }
            detector.onTouchEvent(event)
            if (event.actionMasked == MotionEvent.ACTION_UP || event.actionMasked == MotionEvent.ACTION_CANCEL) v.performClick()
            true
        }
    }
    private fun contrast(color: Int) = if ((Color.red(color) + Color.green(color) + Color.blue(color)) / 3 > 145) Color.BLACK else theme.text
    private fun label(text: String, color: Int, size: Float, bold: Boolean) = TextView(activity).apply { this.text = text; setTextColor(color); textSize = size; if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD); setPadding(0, activity.dp(6), 0, activity.dp(2)) }
    private fun pill(text: String, bg: Int, fg: Int) = TextView(activity).apply { this.text = text; setTextColor(fg); textSize = 10f; setPadding(activity.dp(8), activity.dp(4), activity.dp(8), activity.dp(4)); background = GradientDrawable().apply { setColor(bg); cornerRadius = 999f } }
    private fun action(row: LinearLayout, text: String, callback: () -> Unit) { row.addView(TextView(activity).apply { this.text = text; textSize = 10f; setTextColor(theme.accent); setPadding(activity.dp(5), activity.dp(8), activity.dp(5), activity.dp(8)); setOnClickListener { callback() } }) }
}