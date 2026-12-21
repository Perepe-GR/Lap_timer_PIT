package com.ejemplo.laptimer

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.util.AttributeSet
import android.view.View
import kotlin.math.hypot

/**
 * Tercera vista: el trazado del circuito dibujado en grande con tu posición en tiempo real.
 * El trazado sale de tu propia lap (la última lap normal completada; mientras no haya ninguna, de lo que llevas
 * recorrido) y se colorea por sectores con los colores F1 de la última lap. Dibuja las líneas de FINISH, sectores,
 * PIT IN / PIT OUT y la zona PADDOCK, todo en el mismo plano local en metros.
 */
class TrackMapView @JvmOverloads constructor(context: Context, attrs: AttributeSet? = null) : View(context, attrs) {

    var circuit: Circuit? = null
        private set
    private var frame: LocalFrame? = null
    private val cur = ArrayList<Pt>()
    private var baseLine: List<Pt> = emptyList()
    private var outline: List<Pt> = emptyList()
    private var kinds: List<MarkKind?> = emptyList()
    private var currentMarks: List<SectorMark?> = emptyList()
    private var pos: Pt? = null
    private var lastInvalidate = 0L

    private val d = resources.displayMetrics.density
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply { typeface = Typeface.DEFAULT_BOLD; textAlign = Paint.Align.CENTER }

    private val colNeutral = Color.parseColor("#6B7683")
    private val colPurple = Color.parseColor("#A855F7")
    private val colGreen get() = ThemeManager.getTheme(context).accent
    private val colYellow = Color.parseColor("#FACC15")

    fun setCircuit(c: Circuit?) {
        circuit = c
        frame = c?.let { LocalFrame(it.finish.lat, it.finish.lon) }
        baseLine = buildBaseline(c, frame)
        cur.clear()
        outline = emptyList()
        kinds = emptyList()
        pos = null
        invalidate()
    }

    fun updateCenterline(c: Circuit) {
        circuit = c
        baseLine = buildBaseline(c, frame)
        postInvalidate()
    }

    fun updateCurrentMarks(marks: List<SectorMark?>) {
        currentMarks = marks
        postInvalidate()
    }

    /** Posición actual; sector es el índice (0..) del sector en curso. Solo se traza si hay una lap en marcha. */
    fun onPosition(lat: Double, lon: Double, sector: Int, running: Boolean) {
        val f = frame ?: return
        val p = Pt(f.x(lon).toFloat(), f.y(lat).toFloat(), sector)
        pos = p
        if (running) {
            val last = cur.lastOrNull()
            if (last == null || hypot(p.x - last.x, p.y - last.y) > 2.5f) {
                cur.add(p)
                if (cur.size > 6000) cur.subList(0, 1000).clear()
            }
        }
        val now = System.currentTimeMillis()
        if (now - lastInvalidate > 100L) {
            lastInvalidate = now
            postInvalidate()
        }
    }

    /** Al cerrar una lap: la lap normal pasa a ser el trazado dibujado; una OUT LAP/IN LAP solo si aún no hay trazado. */
    fun onLapDone(kind: Int, marks: List<SectorMark?>) {
        if (cur.size >= 20 && (kind == 0 || outline.isEmpty())) {
            outline = ArrayList(cur)
            kinds = marks.map { it?.kind }
        }
        cur.clear()
        postInvalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val c = circuit
        val f = frame
        if (c == null || f == null) return
        drawTrackMap(canvas, c, f, baseLine, outline, cur, pos, kinds, currentMarks,
            paint, text, d, width, height, colNeutral, colPurple, colGreen, colYellow)
    }
}
