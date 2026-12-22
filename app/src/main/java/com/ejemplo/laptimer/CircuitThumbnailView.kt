package com.ejemplo.laptimer

import android.content.Context
import android.graphics.*
import android.view.View

class CircuitThumbnailView(context: Context, private val circuit: Circuit) : View(context) {
    private val theme = ThemeManager.getTheme(context)
    private val track = Paint(3).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND; strokeWidth = 3.5f * resources.displayMetrics.density }
    private val finishPaint = Paint(3).apply { style = Paint.Style.STROKE; strokeWidth = 2.5f * resources.displayMetrics.density; color = theme.accent }
    private val coverBitmap = CircuitCoverCache.bitmap(circuit.coverUrl)
    private val points: List<Pair<Double, Double>> = if (circuit.centerline.size >= 3) circuit.centerline.map { it.lat to it.lon } else
        (listOf(circuit.finish) + circuit.sectors + circuit.finish).map { it.lat to it.lon }
    private val bounds = (points + listOfNotNull(circuit.pitIn, circuit.pitOut).map { it.lat to it.lon })

    init { track.color = if (coverBitmap != null) Color.parseColor("#F8FAFC") else theme.text }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (coverBitmap != null) {
            val dst = Rect(0, 0, width, height)
            canvas.drawBitmap(coverBitmap, null, dst, null)
            canvas.drawColor(Color.parseColor("#880B0D10"))
        } else canvas.drawColor(theme.cardBg)
        if (points.size < 2 || bounds.isEmpty()) return
        val pad = 20f * resources.displayMetrics.density
        val lat0 = bounds.map { it.first }.average()
        val lon0 = bounds.map { it.second }.average()
        val cosLat = kotlin.math.cos(Math.toRadians(lat0))
        fun local(p: Pair<Double, Double>) = Pair((p.second - lon0) * cosLat * 111_000.0, (p.first - lat0) * 111_000.0)
        val projected = bounds.map(::local)
        var bestRad = 0.0
        var bestScale = -1.0
        for (deg in 0 until 180 step 2) {
            val rad = Math.toRadians(deg.toDouble())
            val rotated = projected.map { (x, y) -> Pair(x * kotlin.math.cos(rad) - y * kotlin.math.sin(rad), x * kotlin.math.sin(rad) + y * kotlin.math.cos(rad)) }
            val spanX = (rotated.maxOf { it.first } - rotated.minOf { it.first }).coerceAtLeast(0.00001)
            val spanY = (rotated.maxOf { it.second } - rotated.minOf { it.second }).coerceAtLeast(0.00001)
            val scale = minOf((width - pad * 2) / spanX, (height - pad * 2) / spanY)
            if (spanX >= spanY && scale > bestScale) { bestScale = scale; bestRad = rad }
        }
        if (bestScale < 0) bestRad = 0.0
        val cos = kotlin.math.cos(bestRad); val sin = kotlin.math.sin(bestRad)
        val rotatedBounds = projected.map { (x, y) -> Pair(x * cos - y * sin, x * sin + y * cos) }
        val midX = (rotatedBounds.minOf { it.first } + rotatedBounds.maxOf { it.first }) / 2
        val midY = (rotatedBounds.minOf { it.second } + rotatedBounds.maxOf { it.second }) / 2
        val spanX = (rotatedBounds.maxOf { it.first } - rotatedBounds.minOf { it.first }).coerceAtLeast(0.00001)
        val spanY = (rotatedBounds.maxOf { it.second } - rotatedBounds.minOf { it.second }).coerceAtLeast(0.00001)
        val scale = minOf((width - pad * 2) / spanX, (height - pad * 2) / spanY)
        fun pt(p: Pair<Double, Double>): PointF {
            val (x, y) = local(p)
            return PointF((width / 2f + (x * cos - y * sin - midX) * scale).toFloat(), (height / 2f - (x * sin + y * cos - midY) * scale).toFloat())
        }
        val path = Path().apply { points.map(::pt).forEachIndexed { i, p -> if (i == 0) moveTo(p.x, p.y) else lineTo(p.x, p.y) } }
        canvas.drawPath(path, track)
        val gate = circuit.finish
        val start = pt(gate.lat to gate.lon)
        val angle = Math.toRadians(gate.headingDeg + 90.0) + bestRad
        val left = PointF(start.x - (kotlin.math.cos(angle) * gate.leftM * scale).toFloat(), start.y + (kotlin.math.sin(angle) * gate.leftM * scale).toFloat())
        val right = PointF(start.x + (kotlin.math.cos(angle) * gate.rightM * scale).toFloat(), start.y - (kotlin.math.sin(angle) * gate.rightM * scale).toFloat())
        canvas.drawLine(left.x, left.y, right.x, right.y, finishPaint)
    }
}