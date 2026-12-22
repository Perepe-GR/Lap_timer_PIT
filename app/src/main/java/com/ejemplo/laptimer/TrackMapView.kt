package com.ejemplo.laptimer

import android.content.Context
import android.graphics.Canvas
import android.util.AttributeSet
import android.view.View
import kotlin.math.hypot

internal class Pt(val x: Float, val y: Float, val s: Int)

class TrackMapView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    var circuit: Circuit? = null
        private set
    private val current = ArrayList<Pt>()
    private var outline: List<Pt> = emptyList()
    private var kinds: List<MarkKind?> = emptyList()
    private var currentMarks: List<SectorMark?> = emptyList()
    private var position: LatLon? = null
    private var lastInvalidate = 0L
    private var rotation = 0
    private val prefs get() = context.getSharedPreferences("laptimer_prefs", Context.MODE_PRIVATE)
    private val driverCode get() = prefs.getString("driver_name", null)?.takeIf { it.isNotBlank() } ?: "CAR"

    init {
        isClickable = true
        setOnClickListener {
            val c = circuit ?: return@setOnClickListener
            rotation = (rotation + 90) % 360
            prefs.edit().putInt("track_map_rot_${c.name}", rotation).apply()
            invalidate()
        }
    }

    fun setCircuit(c: Circuit?) {
        circuit = c
        rotation = c?.let { prefs.getInt("track_map_rot_${it.name}", 0) } ?: 0
        current.clear(); outline = emptyList(); kinds = emptyList(); position = null
        invalidate()
    }

    fun updateCenterline(c: Circuit) { circuit = c; postInvalidate() }
    fun updateCurrentMarks(marks: List<SectorMark?>) { currentMarks = marks; postInvalidate() }

    fun onPosition(lat: Double, lon: Double, sector: Int, running: Boolean) {
        position = LatLon(lat, lon)
        if (running) {
            val point = Pt(lon.toFloat(), lat.toFloat(), sector)
            val previous = current.lastOrNull()
            if (previous == null || hypot(point.x - previous.x, point.y - previous.y) > 2.5f) current.add(point)
            if (current.size > 6000) current.subList(0, 1000).clear()
        }
        val now = System.currentTimeMillis()
        if (now - lastInvalidate > 100L) { lastInvalidate = now; postInvalidate() }
    }

    fun onLapDone(kind: Int, marks: List<SectorMark?>) {
        if (current.size >= 20 && (kind == 0 || outline.isEmpty())) {
            outline = ArrayList(current); kinds = marks.map { it?.kind }
        }
        current.clear(); postInvalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val c = circuit ?: return
        val density = resources.displayMetrics.density
        val path = if (c.hasCenterline) c.centerline else emptyList()
        val projection = TrackMapProjection(c, path, width, height, density, rotation)
        val baseline = path.map { Pt(it.lon.toFloat(), it.lat.toFloat(), 0) }
        val lapPoints = outline
        val active = current
        val marker = position?.let { Pt(it.lon.toFloat(), it.lat.toFloat(), 0) }
        TrackMapRenderer.draw(canvas, c, projection, baseline, lapPoints, active, marker, kinds, currentMarks, density, driverCode)
    }
}