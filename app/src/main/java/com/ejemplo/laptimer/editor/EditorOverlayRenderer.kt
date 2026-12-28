package com.ejemplo.laptimer.editor

import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Typeface
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.Overlay
import org.osmdroid.views.overlay.Polygon
import org.osmdroid.views.overlay.Polyline
import com.ejemplo.laptimer.GatePoint
import com.ejemplo.laptimer.LatLon
import com.ejemplo.laptimer.LocalFrame
import com.ejemplo.laptimer.ThemeColors

/** Draws circuit geometry overlays independently from the activity lifecycle. */
class EditorOverlayRenderer(
    private val map: MapView,
    private val overlays: ArrayList<Overlay>,
    private val density: Float,
    private val viewModel: MapEditorViewModel,
    private val redraw: () -> Unit
) {
    private fun line(points: List<GeoPoint>, color: Int, width: Float, dashed: Boolean = false) {
        val polyline = Polyline(map).apply {
            setPoints(points)
            outlinePaint.color = color
            outlinePaint.strokeWidth = width * density
            if (dashed) outlinePaint.pathEffect = DashPathEffect(floatArrayOf(8f * density, 6f * density), 0f)
        }
        add(polyline)
    }

    private fun add(overlay: Overlay) { overlays.add(overlay); map.overlays.add(overlay) }

    fun drawGate(gate: GatePoint, label: String, color: Int, finish: Boolean = false) {
        val frame = LocalFrame(gate.lat, gate.lon)
        val heading = Math.toRadians(gate.headingDeg)
        val left = GeoPoint(frame.lat(Math.cos(heading) * gate.leftM), frame.lon(-Math.sin(heading) * gate.leftM))
        val right = GeoPoint(frame.lat(-Math.cos(heading) * gate.rightM), frame.lon(Math.sin(heading) * gate.rightM))
        if (finish) {
            line(listOf(left, right), ThemeColors.teal, 11f)
            line(listOf(left, right), ThemeColors.onAccent, 7f)
            line(listOf(left, right), ThemeColors.white, 5f, true)
        } else line(listOf(left, right), color, 4f)
        val marker = Marker(map).apply {
            position = GeoPoint(gate.lat, gate.lon)
            title = label
            setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
            icon = gateIcon(label, color)
            isDraggable = true
            setOnMarkerClickListener { _, _ ->
                viewModel.selected = when (label) {
                    "FINISH" -> 0
                    "PIT IN" -> MapEditorViewModel.SEL_PIT_IN
                    "PIT OUT" -> MapEditorViewModel.SEL_PIT_OUT
                    else -> label.removePrefix("S").toIntOrNull() ?: MapEditorViewModel.SEL_NONE
                }
                viewModel.mode = EditorMode.IDLE
                map.post(redraw)
                true
            }
        }
        add(marker)
    }

    private fun gateIcon(label: String, color: Int): android.graphics.drawable.Drawable {
        val text = when (label) { "FINISH" -> "F"; "PIT IN" -> "IN"; "PIT OUT" -> "OUT"; else -> label }
        return icon(text, 32, ThemeColors.onAccent, color, 8f)
    }

    fun drawGates() {
        viewModel.points.forEachIndexed { index, gate ->
            if (index == 0) drawGate(gate, "FINISH", ThemeColors.teal, true)
            else drawGate(gate, "S$index", ThemeColors.amberSoft)
        }
        viewModel.pitIn?.let { drawGate(it, "PIT IN", ThemeColors.cyan) }
        viewModel.pitOut?.let { drawGate(it, "PIT OUT", ThemeColors.cyan) }
        if (viewModel.pitIn != null && viewModel.pitOut != null) {
            line(listOf(GeoPoint(viewModel.pitIn!!.lat, viewModel.pitIn!!.lon),
                GeoPoint(viewModel.pitOut!!.lat, viewModel.pitOut!!.lon)), ThemeColors.cyan, 2f, true)
        }
    }

    fun drawPaddock(points: List<LatLon>) {
        if (points.size < 3) return
        add(Polygon(map).apply {
            this.points = points.map { GeoPoint(it.lat, it.lon) }
            fillPaint.color = ThemeColors.paddockFill
            outlinePaint.color = ThemeColors.paddockStroke
            outlinePaint.strokeWidth = 2f * density
        })
    }

    fun drawCenterline(points: List<LatLon>) {
        if (points.size < 2) return
        val coords = points.map { GeoPoint(it.lat, it.lon) }
        val closed = if (points.size >= 3 && points.first() != points.last()) coords + coords.first() else coords
        line(closed, ThemeColors.white, 5f)
        line(closed, ThemeColors.cyanBright, 3f)
        points.forEachIndexed { index, point ->
            val marker = Marker(map).apply {
                position = GeoPoint(point.lat, point.lon)
                title = "C${index + 1}"
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                icon = centerlineIcon("C${index + 1}")
                isDraggable = true
                setOnMarkerClickListener { _, _ -> true }
                setOnMarkerDragListener(object : Marker.OnMarkerDragListener {
                    override fun onMarkerDrag(marker: Marker?) {}
                    override fun onMarkerDragStart(marker: Marker?) {}
                    override fun onMarkerDragEnd(marker: Marker?) {
                        val moved = marker?.position ?: return
                        if (index in viewModel.centerline.indices) viewModel.centerline[index] = LatLon(moved.latitude, moved.longitude)
                        map.post(redraw)
                    }
                })
            }
            add(marker)
        }
    }

    fun drawPaddockMarkers() {
        viewModel.paddock.forEachIndexed { index, point ->
            add(Marker(map).apply {
                position = GeoPoint(point.lat, point.lon)
                title = "P${index + 1}"
                setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_CENTER)
                icon = centerlineIcon("P${index + 1}")
                isDraggable = true
                setOnMarkerDragListener(object : Marker.OnMarkerDragListener {
                    override fun onMarkerDrag(marker: Marker?) {}
                    override fun onMarkerDragStart(marker: Marker?) {}
                    override fun onMarkerDragEnd(marker: Marker?) {
                        val moved = marker?.position ?: return
                        if (index in viewModel.paddock.indices) viewModel.paddock[index] = LatLon(moved.latitude, moved.longitude)
                        map.post(redraw)
                    }
                })
            })
        }
    }

    private fun centerlineIcon(label: String): android.graphics.drawable.Drawable {
        return icon(label, 24, ThemeColors.cyanDeep, ThemeColors.cyanBright, 9f)
    }

    private fun icon(label: String, diameter: Int, fill: Int, ring: Int, textSize: Float): android.graphics.drawable.Drawable {
        val size = (diameter * density).toInt()
        val bitmap = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888); val canvas = android.graphics.Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = fill }
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint)
        paint.color = ring
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = 2f * density
        canvas.drawCircle(size / 2f, size / 2f, size / 2f - density, paint)
        paint.style = Paint.Style.FILL
        paint.color = ThemeColors.white
        paint.textAlign = Paint.Align.CENTER
        paint.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); paint.textSize = textSize * density
        canvas.drawText(label, size / 2f, size / 2f + paint.textSize * 0.35f, paint)
        return android.graphics.drawable.BitmapDrawable(map.context.resources, bitmap)
    }
}