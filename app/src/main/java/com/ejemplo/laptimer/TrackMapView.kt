package com.ejemplo.laptimer

import android.content.Context
import android.graphics.Canvas
import android.os.SystemClock
import android.util.AttributeSet
import android.view.View
import kotlin.math.cos
import kotlin.math.hypot

internal class Pt(val x: Float, val y: Float, val s: Int)

/**
 * Circuit map view. Fixes arrive at 25 Hz; the marker is interpolated between the two latest fixes
 * and repainted on vsync through [dirty] + postInvalidateOnAnimation() (no 100 ms throttle).
 */
class TrackMapView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {
    var circuit: Circuit? = null
        private set
    private val current = ArrayList<Pt>()
    private var outline: List<Pt> = emptyList()
    private var kinds: List<MarkKind?> = emptyList()
    private var currentMarks: List<SectorMark?> = emptyList()
    private var prevLat = 0.0; private var prevLon = 0.0; private var prevAt = 0L
    private var nextLat = 0.0; private var nextLon = 0.0; private var nextAt = 0L
    private var hasFix = false
    private var running = false
    private var dirty = true
    private var animating = false
    private var rotation = 0
    private var proj: TrackMapProjection? = null
    private var projCircuit: Circuit? = null
    private var projCenterline: List<LatLon>? = null
    private var projKey = ""
    private val prefs get() = context.getSharedPreferences("laptimer_prefs", Context.MODE_PRIVATE)
    private val driverCode get() = prefs.getString("driver_name", null)?.takeIf { it.isNotBlank() } ?: "CAR"

    init {
        isClickable = true
        setOnClickListener {
            val c = circuit ?: return@setOnClickListener
            rotation = (rotation + 90) % 360
            prefs.edit().putInt("track_map_rot_${c.name}", rotation).apply()
            requestFrame()
        }
    }

    fun setCircuit(c: Circuit?) {
        circuit = c
        rotation = c?.let { prefs.getInt("track_map_rot_${it.name}", 0) } ?: 0
        current.clear(); outline = emptyList(); kinds = emptyList()
        hasFix = false; running = false
        proj = null; projCircuit = null; projCenterline = null; projKey = ""
        requestFrame()
    }

    fun updateCenterline(c: Circuit) {
        circuit = c; proj = null; projCircuit = null; projCenterline = null; projKey = ""
        requestFrame()
    }

    fun updateCurrentMarks(marks: List<SectorMark?>) { currentMarks = marks; requestFrame() }

    fun onPosition(lat: Double, lon: Double, sector: Int, running: Boolean) {
        val now = SystemClock.elapsedRealtime()
        if (hasFix) {
            prevLat = nextLat; prevLon = nextLon; prevAt = nextAt
        } else {
            prevLat = lat; prevLon = lon; prevAt = now - FRAME_MS
        }
        nextLat = lat; nextLon = lon; nextAt = now
        hasFix = true; this.running = running
        if (running) appendPoint(lat, lon, proj?.geometry?.sectorIndexForPoint(lat, lon) ?: sector)
        requestFrame()
    }

    fun onLapDone(kind: Int, marks: List<SectorMark?>) {
        if (current.size >= 20 && (kind == 0 || outline.isEmpty())) {
            outline = ArrayList(current); kinds = marks.map { it?.kind }
        }
        current.clear(); requestFrame()
    }

    /** Adds a trail point only when it moves at least [MIN_STEP_M] real metres (not degrees). */
    private fun appendPoint(lat: Double, lon: Double, sector: Int) {
        val last = current.lastOrNull()
        if (last != null && distanceM(last.x.toDouble(), last.y.toDouble(), lon, lat) < MIN_STEP_M) return
        current.add(Pt(lon.toFloat(), lat.toFloat(), sector))
        if (current.size > MAX_POINTS) current.subList(0, TRIM_POINTS).clear()
    }

    private fun distanceM(lon1: Double, lat1: Double, lon2: Double, lat2: Double): Double {
        val dx = (lon2 - lon1) * cos(Math.toRadians(lat1)) * 111_320.0
        val dy = (lat2 - lat1) * 110_540.0
        return hypot(dx, dy)
    }

    /** Marks the view dirty and schedules one vsync-aligned frame; repeated calls coalesce. */
    private fun requestFrame() {
        if (dirty && animating) return
        dirty = true
        if (animating) return
        animating = true
        postInvalidateOnAnimation()
    }

    /** Interpolates the two latest fixes so the marker moves at display refresh rate. */
    private fun markerAt(now: Long): LatLon? {
        if (!hasFix) return null
        val span = (nextAt - prevAt).coerceAtLeast(1L)
        val alpha = ((now - nextAt).toDouble() / span).coerceIn(0.0, 1.0)
        return LatLon(prevLat + (nextLat - prevLat) * alpha, prevLon + (nextLon - prevLon) * alpha)
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        animating = false
        val c = circuit ?: return
        if (width <= 0 || height <= 0) return
        val density = resources.displayMetrics.density
        val key = "$width|$height|$density|$rotation"
        var p = proj
        if (p == null || projCircuit !== c || projCenterline !== c.centerline || projKey != key) {
            p = TrackMapProjection.of(c, if (c.hasCenterline) c.centerline else emptyList(), width, height, density, rotation)
            proj = p; projCircuit = c; projCenterline = c.centerline; projKey = key
        }
        val now = SystemClock.elapsedRealtime()
        TrackMapRenderer.draw(canvas, p, c, outline, current, markerAt(now), kinds, currentMarks, density, driverCode)
        dirty = false
        if (hasFix && (running || now - nextAt < IDLE_MS)) requestFrame()
    }

    private companion object {
        const val FRAME_MS = 40L
        const val IDLE_MS = 1500L
        const val MIN_STEP_M = 1.5
        const val MAX_POINTS = 6000
        const val TRIM_POINTS = 1000
    }
}
