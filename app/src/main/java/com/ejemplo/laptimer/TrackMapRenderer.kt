package com.ejemplo.laptimer

import kotlin.math.max

import android.graphics.*

internal object TrackMapRenderer {
    private val cyan = Color.rgb(56, 189, 248)
    private val amber = Color.rgb(245, 165, 36)
    private val purple = Color.rgb(167, 139, 250)
    private val lime = Color.rgb(198, 244, 50)
    private val colors = intArrayOf(cyan, amber, purple)

    fun draw(canvas: Canvas, c: Circuit, projection: TrackMapProjection, base: List<Pt>, lap: List<Pt>, current: List<Pt>,
             position: Pt?, kinds: List<MarkKind?>, marks: List<SectorMark?>, density: Float, driver: String) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.MONOSPACE; textAlign = Paint.Align.CENTER; textSize = 10f * density }
        fun map(points: List<Pt>) = points.map { projection.toScreen(it.y.toDouble(), it.x.toDouble(), PointF()) }
        if (c.hasPaddock) {
            val path = Path(); c.paddock.forEachIndexed { i, p -> val q = projection.toScreen(p.lat, p.lon, PointF()); if (i == 0) path.moveTo(q.x, q.y) else path.lineTo(q.x, q.y) }
            path.close(); paint.color = Color.argb(35, 56, 189, 248); paint.style = Paint.Style.FILL; canvas.drawPath(path, paint)
        }
        val track = if (lap.size > 1) lap else base
        stroke(canvas, map(track), paint, Color.rgb(30, 41, 59), 8f * density)
        for (i in 1 until track.size) {
            paint.color = if (lap.size > 1) markColor(kinds.getOrNull(track[i].s)) else colors[(i * 3 / track.size.coerceAtLeast(1)).coerceIn(0, 2)]
            paint.strokeWidth = 3.5f * density
            val p = map(track.subList(i - 1, i + 1)); canvas.drawLine(p[0].x, p[0].y, p[1].x, p[1].y, paint)
        }
        for (i in 1 until current.size) {
            paint.color = markColor(marks.getOrNull(current[i].s)?.kind); paint.strokeWidth = 2.5f * density
            val p = map(current.subList(i - 1, i + 1)); canvas.drawLine(p[0].x, p[0].y, p[1].x, p[1].y, paint)
        }
        gate(canvas, c, c.finish, "FINISH", Color.WHITE, projection, paint, text, density, true)
        c.sectors.forEachIndexed { i, gate -> gate(canvas, c, gate, "S${i + 1}", colors[i.coerceAtMost(2)], projection, paint, text, density) }
        if (c.hasPitLane) {
            val a = projection.toScreen(c.pitIn!!.lat, c.pitIn.lon, PointF()); val b = projection.toScreen(c.pitOut!!.lat, c.pitOut.lon, PointF())
            paint.color = cyan; paint.strokeWidth = 2.5f * density; paint.pathEffect = DashPathEffect(floatArrayOf(7f * density, 5f * density), 0f); canvas.drawLine(a.x, a.y, b.x, b.y, paint); paint.pathEffect = null
            gate(canvas, c, c.pitIn, "PIT IN", cyan, projection, paint, text, density); gate(canvas, c, c.pitOut, "PIT OUT", cyan, projection, paint, text, density)
        }
        position?.let {
            val p = projection.toScreen(it.y.toDouble(), it.x.toDouble(), PointF()); val color = if (c.inPaddock(it.y.toDouble(), it.x.toDouble())) amber else lime
            paint.style = Paint.Style.FILL; paint.color = color; canvas.drawCircle(p.x, p.y, 12f * density, paint)
            paint.color = Color.rgb(11, 13, 16); paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f * density; canvas.drawCircle(p.x, p.y, 12f * density, paint)
            paint.style = Paint.Style.FILL; text.color = Color.rgb(11, 13, 16); text.textSize = 8f * density; canvas.drawText(driver.take(3).uppercase(), p.x, p.y + 3f * density, text)
        }
    }

    private fun gate(canvas: Canvas, c: Circuit, gate: GatePoint, label: String, color: Int, projection: TrackMapProjection,
                     paint: Paint, text: Paint, d: Float, finish: Boolean = false) {
        val (t, p) = projection.tangent(gate.lat, gate.lon, gate.headingDeg); val nx = -t.y; val ny = t.x
        val half = max(gate.leftM, gate.rightM).toFloat().coerceAtMost(if (finish) 18f else 14f) * d
        paint.style = Paint.Style.STROKE; paint.strokeWidth = (if (finish) 4f else 2f) * d
        if (finish) {
            paint.color = Color.rgb(30, 41, 59); canvas.drawLine(p.x - nx * half, p.y - ny * half, p.x + nx * half, p.y + ny * half, paint)
            for (i in 0..7) { paint.color = if (i % 2 == 0) Color.WHITE else Color.rgb(11, 13, 16); val x = p.x + nx * (i - 3.5f) * 3f * d; val y = p.y + ny * (i - 3.5f) * 3f * d; canvas.drawCircle(x, y, 1.5f * d, paint) }
        } else {
            paint.color = color; canvas.drawLine(p.x - nx * half, p.y - ny * half, p.x + nx * half, p.y + ny * half, paint)
            paint.style = Paint.Style.FILL; paint.color = Color.rgb(30, 41, 59); val x = p.x + nx * 19f * d; val y = p.y + ny * 19f * d
            val w = text.measureText(label) + 12f * d; canvas.drawRoundRect(x - w / 2, y - 8f * d, x + w / 2, y + 8f * d, 8f * d, 8f * d, paint)
            text.color = color; canvas.drawText(label, x, y + 3f * d, text)
        }
    }
    private fun stroke(canvas: Canvas, points: List<PointF>, paint: Paint, color: Int, width: Float) {
        if (points.size < 2) return
        val path = Path(); points.forEachIndexed { i, p -> if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y) }
        paint.style = Paint.Style.STROKE; paint.color = color; paint.strokeWidth = width; canvas.drawPath(path, paint)
    }
    private fun markColor(kind: MarkKind?) = when (kind) { MarkKind.PURPLE -> purple; MarkKind.GREEN -> lime; MarkKind.YELLOW -> amber; else -> Color.rgb(56, 189, 248) }
}
