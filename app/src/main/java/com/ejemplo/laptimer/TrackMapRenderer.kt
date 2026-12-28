package com.ejemplo.laptimer

import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.PointF
import android.graphics.Typeface

/**
 * Draws the map from a cached [TrackMapProjection]: one cached Path per sector, the last/active
 * trails, the gate lines and the driver marker. Gate S{i+1} uses the colour of sector i, so every
 * line matches the segment arriving at it.
 */
internal object TrackMapRenderer {

    fun draw(canvas: Canvas, proj: TrackMapProjection, c: Circuit, lap: List<Pt>, current: List<Pt>,
             marker: LatLon?, kinds: List<MarkKind?>, marks: List<SectorMark?>, density: Float, driver: String) {
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND
        }
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            typeface = Typeface.MONOSPACE; textAlign = Paint.Align.CENTER; textSize = 10f * density
        }
        val palette = TrackMapPalette.sectorColors(proj.sectorPaths.size)
        proj.paddockPath?.let {
            paint.style = Paint.Style.FILL; paint.color = ThemeColors.paddockMapFill; canvas.drawPath(it, paint)
        }
        paint.style = Paint.Style.STROKE
        paint.color = ThemeColors.trackBase; paint.strokeWidth = 8f * density
        canvas.drawPath(proj.basePath, paint)
        paint.strokeWidth = 3.5f * density
        proj.sectorPaths.forEachIndexed { i, path ->
            paint.color = palette[i % palette.size]; canvas.drawPath(path, paint)
        }
        if (lap.size > 1) {
            drawTrail(canvas, proj, lap, { i -> TrackMapPalette.trailColor(kinds.getOrNull(lap[i].s)) }, 3.5f * density, paint)
        }
        if (current.size > 1) {
            drawTrail(canvas, proj, current, { i -> TrackMapPalette.trailColor(marks.getOrNull(current[i].s)?.kind) }, 2.5f * density, paint)
        }
        gate(canvas, proj.finish, "FINISH", ThemeColors.white, paint, text, density, true)
        proj.sectorGates.forEachIndexed { i, g ->
            gate(canvas, g, "S${i + 1}", palette[i % palette.size], paint, text, density)
        }
        val pitIn = proj.pitIn; val pitOut = proj.pitOut
        if (c.hasPitLane && pitIn != null && pitOut != null) {
            paint.color = ThemeColors.cyan; paint.strokeWidth = 2.5f * density
            paint.pathEffect = DashPathEffect(floatArrayOf(7f * density, 5f * density), 0f)
            canvas.drawLine(pitIn.x, pitIn.y, pitOut.x, pitOut.y, paint)
            paint.pathEffect = null
            gate(canvas, pitIn, "PIT IN", ThemeColors.cyan, paint, text, density)
            gate(canvas, pitOut, "PIT OUT", ThemeColors.cyan, paint, text, density)
        }
        marker?.let { drawMarker(canvas, proj, c, it, driver, paint, text, density) }
    }

    /** Projects the trail once into a reused buffer; Pt.s comes from sectorIndexForPoint(). */
    private fun drawTrail(canvas: Canvas, proj: TrackMapProjection, pts: List<Pt>, colorOf: (Int) -> Int,
                          width: Float, paint: Paint) {
        val n = pts.size
        if (n < 2) return
        val buf = proj.screenBuffer(n * 2)
        val tmp = PointF()
        for (i in 0 until n) {
            proj.toScreen(pts[i].y.toDouble(), pts[i].x.toDouble(), tmp)
            buf[i * 2] = tmp.x; buf[i * 2 + 1] = tmp.y
        }
        val path = proj.trailPath
        paint.style = Paint.Style.STROKE; paint.strokeWidth = width
        for (color in TrackMapPalette.trailColors()) {
            path.reset(); var open = false; var used = false
            for (i in 1 until n) {
                if (colorOf(i) != color) { open = false; continue }
                if (!open) { path.moveTo(buf[(i - 1) * 2], buf[(i - 1) * 2 + 1]); open = true; used = true }
                path.lineTo(buf[i * 2], buf[i * 2 + 1])
            }
            if (used) { paint.color = color; canvas.drawPath(path, paint) }
        }
    }

    private fun gate(canvas: Canvas, g: GateScreen, label: String, color: Int, paint: Paint, text: Paint,
                     d: Float, finish: Boolean = false) {
        val half = g.halfM.coerceAtMost(if (finish) 18f else 14f) * d
        val ax = g.x - g.nx * half; val ay = g.y - g.ny * half
        val bx = g.x + g.nx * half; val by = g.y + g.ny * half
        paint.style = Paint.Style.STROKE; paint.strokeWidth = (if (finish) 4f else 2f) * d
        if (finish) {
            paint.color = ThemeColors.trackBase; canvas.drawLine(ax, ay, bx, by, paint)
            for (i in 0..7) {
                paint.color = if (i % 2 == 0) ThemeColors.white else ThemeColors.onAccent
                val x = g.x + g.nx * (i - 3.5f) * 3f * d; val y = g.y + g.ny * (i - 3.5f) * 3f * d
                canvas.drawCircle(x, y, 1.5f * d, paint)
            }
        } else {
            paint.color = color; canvas.drawLine(ax, ay, bx, by, paint)
            paint.style = Paint.Style.FILL; paint.color = ThemeColors.trackBase
            val x = g.x + g.nx * 19f * d; val y = g.y + g.ny * 19f * d
            val w = text.measureText(label) + 12f * d
            canvas.drawRoundRect(x - w / 2, y - 8f * d, x + w / 2, y + 8f * d, 8f * d, 8f * d, paint)
            text.color = color; canvas.drawText(label, x, y + 3f * d, text)
        }
    }

    private fun drawMarker(canvas: Canvas, proj: TrackMapProjection, c: Circuit, marker: LatLon, driver: String,
                           paint: Paint, text: Paint, d: Float) {
        val p = proj.toScreen(marker.lat, marker.lon, PointF())
        val color = if (c.inPaddock(marker.lat, marker.lon)) ThemeColors.amber else ThemeColors.lime
        paint.style = Paint.Style.FILL; paint.color = color
        canvas.drawCircle(p.x, p.y, 12f * d, paint)
        paint.color = ThemeColors.onAccent; paint.style = Paint.Style.STROKE; paint.strokeWidth = 2f * d
        canvas.drawCircle(p.x, p.y, 12f * d, paint)
        paint.style = Paint.Style.FILL; text.color = ThemeColors.onAccent; text.textSize = 8f * d
        canvas.drawText(driver.take(3).uppercase(), p.x, p.y + 3f * d, text)
    }
}
