package com.ejemplo.laptimer

import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.util.AttributeSet
import android.view.View
import java.util.Arrays
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Motorsport G-G diagram (friction circle): lateral acceleration on X, longitudinal on Y,
 * 0.5G/1.0G/1.5G rings and a 36-sector directional peak envelope. Strokes, text sizes and
 * margins scale with resources.displayMetrics.density; the G dot is clamped inside the 1.5G ring.
 */
class GForceCircleView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0
) : View(context, attrs, defStyleAttr) {

    private val accent = ThemeManager.getTheme(context).accent
    private val density = resources.displayMetrics.density

    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ThemeColors.ring; style = Paint.Style.STROKE; strokeWidth = 2f * density
    }
    private val axisPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ThemeColors.axis; style = Paint.Style.STROKE; strokeWidth = 1.5f * density
    }
    private val ringLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ThemeColors.label; textAlign = Paint.Align.CENTER; textSize = 9f * density
    }
    private val axisLabelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ThemeColors.label; textAlign = Paint.Align.CENTER; textSize = 11f * density
        isFakeBoldText = true
    }
    private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = accent; style = Paint.Style.FILL
    }
    private val dotGlowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ThemeColors.withAlpha(accent, 64); style = Paint.Style.FILL
    }
    private val peakPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = ThemeColors.danger; style = Paint.Style.STROKE; strokeWidth = 3f * density
        pathEffect = DashPathEffect(floatArrayOf(8f * density, 8f * density), 0f)
    }

    @Volatile
    var gLat = 0f

    @Volatile
    var gLong = 0f

    var maxG = 1.5f

    private val numSectors = 36
    private val sectorMaxGs = FloatArray(numSectors) { 0f }

    fun updateGForce(latG: Float, longG: Float) {
        gLat = latG
        gLong = longG
        val r = sqrt(latG * latG + longG * longG)
        if (r > 0.05f && r < maxG * 2f) {
            val idx = ((atan2(longG, latG) + Math.PI.toFloat()) / (2f * Math.PI.toFloat()) * numSectors)
                .toInt().coerceIn(0, numSectors - 1)
            if (r > sectorMaxGs[idx]) sectorMaxGs[idx] = r.coerceAtMost(maxG * 1.5f)
        }
        postInvalidateOnAnimation()
    }

    fun resetPeak() {
        Arrays.fill(sectorMaxGs, 0f)
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val radius = min(width, height) / 2f - 16f * density
        if (radius <= 0f) return

        canvas.drawCircle(cx, cy, radius * (0.5f / maxG), ringPaint)
        canvas.drawCircle(cx, cy, radius * (1.0f / maxG), ringPaint)
        canvas.drawCircle(cx, cy, radius, ringPaint)
        drawPeakEnvelope(canvas, cx, cy, radius)
        canvas.drawLine(cx - radius, cy, cx + radius, cy, axisPaint)
        canvas.drawLine(cx, cy - radius, cx, cy + radius, axisPaint)

        canvas.drawText("ACCEL", cx, cy - radius - 2f * density, axisLabelPaint)
        canvas.drawText("BRAKE", cx, cy + radius + 12f * density, axisLabelPaint)
        canvas.drawText("L", cx - radius - 8f * density, cy + 4f * density, axisLabelPaint)
        canvas.drawText("R", cx + radius + 8f * density, cy + 4f * density, axisLabelPaint)
        drawRingLabel(canvas, cx, cy, radius * (0.5f / maxG), "0.5G")
        drawRingLabel(canvas, cx, cy, radius * (1.0f / maxG), "1.0G")
        drawRingLabel(canvas, cx, cy, radius, String.format(Locale.US, "%.1fG", maxG))

        val px = cx + (gLat / maxG).coerceIn(-1f, 1f) * radius
        val py = cy - (gLong / maxG).coerceIn(-1f, 1f) * radius
        canvas.drawCircle(px, py, 12f * density, dotGlowPaint)
        canvas.drawCircle(px, py, 5f * density, dotPaint)
    }

    private fun drawRingLabel(canvas: Canvas, cx: Float, cy: Float, r: Float, label: String) {
        if (r <= 0f) return
        val diag = r * 0.70711f
        canvas.drawText(label, cx + diag, cy - diag, ringLabelPaint)
    }

    private fun drawPeakEnvelope(canvas: Canvas, cx: Float, cy: Float, radius: Float) {
        val path = Path()
        var hasPoints = false
        for (i in 0 until numSectors) {
            val maxR = sectorMaxGs[i]
            if (maxR > 0f) {
                val theta = (i.toFloat() / numSectors) * 2f * Math.PI.toFloat() - Math.PI.toFloat()
                val px = cx + cos(theta) * (maxR / maxG) * radius
                val py = cy - sin(theta) * (maxR / maxG) * radius
                if (hasPoints) path.lineTo(px, py) else { path.moveTo(px, py); hasPoints = true }
            }
        }
        if (hasPoints) { path.close(); canvas.drawPath(path, peakPaint) }
    }
}
