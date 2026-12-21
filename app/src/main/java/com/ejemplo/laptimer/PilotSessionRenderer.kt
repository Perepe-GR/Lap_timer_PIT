package com.ejemplo.laptimer

import android.app.Activity
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import com.ejemplo.laptimer.endurance.pilot.PilotSessionActivity

class PilotSessionRenderer(private val activity: PilotSessionActivity) {
    data class Views(
        val root: LinearLayout,
        val header: TextView,
        val status: TextView,
        val countdown: TextView,
        val inCar: TextView,
        val exitVehicle: TextView,
        val gpsStatus: TextView
    )

    fun render(teamCode: String, driverName: String, onExit: () -> Unit): Views {
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#16A34A"))
            setPadding(dp(20), dp(16), dp(20), dp(16))
        }
        val nav = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(12))
        }
        nav.addView(TextView(activity).apply {
            text = "‹  BACK"
            textSize = 15f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            setPadding(0, dp(6), dp(16), dp(6))
            setOnClickListener { activity.finish() }
        })
        nav.addView(TextView(activity).apply {
            text = "Driver Cockpit Standby"
            textSize = 20f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
        })
        root.addView(nav)

        val header = TextView(activity).apply {
            textSize = 18f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            text = "Team: $teamCode · Driver: $driverName"
        }
        root.addView(header)
        val status = TextView(activity).apply {
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
            setPadding(0, dp(6), dp(12), dp(6))
            text = "Awaiting relay · Time to kart"
        }
        root.addView(status)

        val countdown = TextView(activity).apply {
            textSize = 42f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(Color.WHITE)
            gravity = Gravity.CENTER
            setBackgroundColor(Color.parseColor("#16A34A"))
            setPadding(dp(12), dp(16), dp(12), dp(16))
        }
        root.addView(countdown, params(20))

        val inCar = button("I'M IN THE CAR / READY TO DRIVE", 16f, Color.parseColor("#0B0D10"), Color.parseColor("#C6F432"), 16) {
            activity.startActivity(Intent(activity, MainActivity::class.java).putExtra("pitlaneActive", true))
            activity.finish()
        }
        root.addView(inCar, params(16))

        val exit = button("I'VE EXITED THE VEHICLE / OUT OF CAR", 15f, Color.WHITE, Color.parseColor("#991B1B"), 14, onExit)
        root.addView(exit, params(16))
        val demo = button("TEST IN DEMO MODE (SIMULATOR)", 15f, Color.parseColor("#0B0D10"), Color.parseColor("#38BDF8"), 14) {
            activity.startActivity(Intent(activity, MainActivity::class.java).putExtra("demo", true).putExtra("pitlaneActive", true))
        }
        root.addView(demo, params(16))

        val gps = TextView(activity).apply {
            textSize = 14f
            gravity = Gravity.CENTER
            setTextColor(Color.WHITE)
        }
        root.addView(gps)
        return Views(root, header, status, countdown, inCar, exit, gps)
    }

    private fun button(textValue: String, size: Float, foreground: Int, background: Int, verticalPadding: Int, click: () -> Unit) =
        TextView(activity).apply {
            text = textValue
            gravity = Gravity.CENTER
            textSize = size
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(foreground)
            setBackgroundColor(background)
            setPadding(0, dp(verticalPadding), 0, dp(verticalPadding))
            setOnClickListener { click() }
        }

    private fun params(bottom: Int) = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    ).apply { bottomMargin = dp(bottom) }

    private fun dp(value: Int): Int = (value * activity.resources.displayMetrics.density).toInt()
}