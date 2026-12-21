package com.ejemplo.laptimer

import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sin
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path

internal class Pt(val x: Float, val y: Float, val s: Int)

internal fun buildBaseline(c: Circuit?, f: LocalFrame?): List<Pt> {
    if (c == null || f == null || !c.hasCenterline) return emptyList()
    val points = c.centerline.map { Pt(f.x(it.lon).toFloat(), f.y(it.lat).toFloat(), 0) }.toMutableList()
    if (points.size >= 3 && hypot(points.last().x - points.first().x, points.last().y - points.first().y) > 5f) {
        points.add(points.first())
    }
    return points
}

private data class MapTransform(val minX: Float, val maxY: Float, val scale: Float, val offsetX: Float, val offsetY: Float) {
    fun x(value: Float) = offsetX + (value - minX) * scale
    fun y(value: Float) = offsetY + (maxY - value) * scale
}

private fun mapTransform(points: List<Pt>, width: Int, height: Int, density: Float): MapTransform? {
    if (points.isEmpty()) return null
    val padX = 28f * density
    val padTop = 78f * density
    val w = width - 2 * padX
    val h = height - 152f * density
    if (w <= 10f || h <= 10f) return null
    val minX = points.minOf { it.x }
    val maxX = points.maxOf { it.x }
    val minY = points.minOf { it.y }
    val maxY = points.maxOf { it.y }
    val spanX = maxOf(maxX - minX, 30f)
    val spanY = maxOf(maxY - minY, 30f)
    val scale = min(w / spanX, h / spanY)
    return MapTransform(minX, maxY, scale, padX + (w - spanX * scale) / 2f,
        padTop + (h - spanY * scale) / 2f)
}

internal fun drawTrackMap(
    canvas: Canvas, c: Circuit, f: LocalFrame, baseLine: List<Pt>, outline: List<Pt>, current: List<Pt>, position: Pt?,
    kinds: List<MarkKind?>, currentMarks: List<SectorMark?>, paint: Paint, text: Paint, density: Float,
    width: Int, height: Int, neutral: Int, purple: Int, green: Int, yellow: Int
) {
    val gates = mutableListOf<Pair<String, FloatArray>>("F" to gateEnds(c.finish, f))
    c.sectors.forEachIndexed { i, gate -> gates.add("S${i + 1}" to gateEnds(gate, f)) }
    c.pitIn?.let { gates.add("IN" to gateEnds(it, f)) }
    c.pitOut?.let { gates.add("OUT" to gateEnds(it, f)) }
    val points = (baseLine + outline + current + listOfNotNull(position)).toMutableList()
    gates.forEach { (_, ends) -> points.add(Pt(ends[0], ends[1], 0)); points.add(Pt(ends[2], ends[3], 0)) }
    c.paddock.forEach { points.add(Pt(f.x(it.lon).toFloat(), f.y(it.lat).toFloat(), 0)) }
    val t = mapTransform(points, width, height, density) ?: return
    if (c.hasPaddock) {
        val path = Path()
        c.paddock.forEachIndexed { i, v ->
            val x = t.x(f.x(v.lon).toFloat()); val y = t.y(f.y(v.lat).toFloat())
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close(); paint.style = Paint.Style.FILL; paint.color = Color.argb(46, 250, 204, 21); canvas.drawPath(path, paint)
        paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f * density; paint.color = yellow; canvas.drawPath(path, paint)
        text.textSize = 11f * density; text.color = yellow
        val first = c.paddock.first(); canvas.drawText("PADDOCK", t.x(f.x(first.lon).toFloat()), t.y(f.y(first.lat).toFloat()) - 6f * density, text)
    }
    paint.style = Paint.Style.STROKE; paint.strokeWidth = 7f * density
    val track = if (outline.size >= 2) outline else baseLine
    for (i in 1 until track.size) {
        val a = track[i - 1]; val b = track[i]
        paint.color = if (outline.size >= 2) kindColor(kinds.getOrNull(b.s), purple, green, yellow, neutral) else Color.parseColor("#303844")
        canvas.drawLine(t.x(a.x), t.y(a.y), t.x(b.x), t.y(b.y), paint)
    }
    if (current.size >= 2) {
        paint.strokeWidth = (if (outline.size >= 2) 2.5f else 5f) * density
        for (i in 1 until current.size) {
            val a = current[i - 1]; val b = current[i]
            paint.color = kindColor(currentMarks.getOrNull(b.s)?.kind ?: kinds.getOrNull(b.s), purple, green, yellow, Color.parseColor("#C9D1DA"))
            canvas.drawLine(t.x(a.x), t.y(a.y), t.x(b.x), t.y(b.y), paint)
        }
    }
    if (outline.size < 2 && current.size < 2 && baseLine.size < 2) {
        text.textSize = 14f * density; text.color = Color.parseColor("#9AA3AE")
        canvas.drawText("Track layout appears after completing a lap", width / 2f, height / 2f, text)
    }
    gates.forEach { (name, e) ->
        paint.style = Paint.Style.STROKE; paint.strokeWidth = (if (name == "F") 4f else 3f) * density
        val color = when (name) { "F" -> Color.WHITE; "IN", "OUT" -> Color.parseColor("#38BDF8"); else -> Color.parseColor("#F5A524") }
        paint.color = color; canvas.drawLine(t.x(e[0]), t.y(e[1]), t.x(e[2]), t.y(e[3]), paint)
        text.textSize = 11f * density; text.color = color; canvas.drawText(name, t.x(e[0]), t.y(e[1]) - 5f * density, text)
    }
    position?.let {
        paint.style = Paint.Style.FILL; paint.color = Color.parseColor("#0B0D10"); canvas.drawCircle(t.x(it.x), t.y(it.y), 13f * density, paint)
        paint.color = Color.parseColor("#C6F432"); canvas.drawCircle(t.x(it.x), t.y(it.y), 9f * density, paint)
    }
}

internal fun kindColor(k: MarkKind?, colPurple: Int, colGreen: Int, colYellow: Int, colNeutral: Int): Int = when (k) {
    MarkKind.PURPLE -> colPurple
    MarkKind.GREEN -> colGreen
    MarkKind.YELLOW -> colYellow
    else -> colNeutral
}

internal fun gateEnds(g: GatePoint, f: LocalFrame): FloatArray {
    val x = f.x(g.lon)
    val y = f.y(g.lat)
    val h = Math.toRadians(g.headingDeg)
    val lx = sin(h - Math.PI / 2)
    val ly = cos(h - Math.PI / 2)
    return floatArrayOf(
        (x + lx * g.leftM).toFloat(), (y + ly * g.leftM).toFloat(),
        (x - lx * g.rightM).toFloat(), (y - ly * g.rightM).toFloat()
    )
}
