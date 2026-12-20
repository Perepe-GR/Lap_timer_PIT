package com.ejemplo.laptimer.engine

import com.ejemplo.laptimer.*
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

class LapDetector(private val circuit: Circuit) {
    internal val frame = LocalFrame(circuit.finish.lat, circuit.finish.lon)
    internal val finishGate = makeGate(circuit.finish)
    internal val pitInGate: Gate? = if (circuit.hasPitLane) circuit.pitIn?.let { makeGate(it) } else null
    internal val pitOutGate: Gate? = if (circuit.hasPitLane) circuit.pitOut?.let { makeGate(it) } else null
    internal val sequence: List<Gate> = circuit.sectors.map { makeGate(it) } + finishGate
    internal val n = sequence.size

    internal fun makeGate(p: GatePoint): Gate {
        // Tolerància ajustada (+20% o mínim +2m de marge GPS) per evitar falsos creuaments de vials adjacents
        val leftMargin = p.leftM * 1.2 + 2.0
        val rightMargin = p.rightM * 1.2 + 2.0
        val x = frame.x(p.lon)
        val y = frame.y(p.lat)
        val h = Math.toRadians(p.headingDeg)
        val dx = sin(h)
        val dy = cos(h)
        val lx = -dy * leftMargin
        val ly = dx * leftMargin
        val rx = dy * rightMargin
        val ry = -dx * rightMargin
        return Gate(x + lx, y + ly, x + rx, y + ry, dx, dy)
    }

    internal fun crossing(g: Gate, x1: Double, y1: Double, x2: Double, y2: Double): Double? {
        val rx = x2 - x1
        val ry = y2 - y1
        val sx = g.bx - g.ax
        val sy = g.by - g.ay
        val den = rx * sy - ry * sx
        if (abs(den) < 1e-9) return null
        val t = ((g.ax - x1) * sy - (g.ay - y1) * sx) / den
        val u = ((g.ax - x1) * ry - (g.ay - y1) * rx) / den
        if (t < 0.0 || t > 1.0 || u < 0.0 || u > 1.0) return null
        val dot = rx * g.dx + ry * g.dy
        if (dot <= 0.0) return null

        // Angle d'atac: validar que el vector de moviment entri en un con de +/- 60 graus respecte a la pista
        val rLen = Math.hypot(rx, ry)
        val gLen = Math.hypot(g.dx, g.dy)
        if (rLen > 1e-6 && gLen > 1e-6) {
            val cosAngle = dot / (rLen * gLen)
            if (cosAngle < 0.5) return null
        }
        return t
    }

    private var lastPitCrossingMs = 0L

    fun checkPitCrossing(inPit: Boolean, x1: Double, y1: Double, x2: Double, y2: Double, nowMs: Long = System.currentTimeMillis()): Pair<Boolean, Double>? {
        if (nowMs - lastPitCrossingMs < 3000L) return null
        val pin = pitInGate ?: return null
        val pout = pitOutGate ?: return null
        if (!inPit) {
            val fIn = crossing(pin, x1, y1, x2, y2)
            if (fIn != null) {
                lastPitCrossingMs = nowMs
                return Pair(true, fIn)
            }
        } else {
            val fOut = crossing(pout, x1, y1, x2, y2)
            if (fOut != null) {
                lastPitCrossingMs = nowMs
                return Pair(false, fOut)
            }
        }
        return null
    }

    fun checkGateCrossing(running: Boolean, expected: Int, x1: Double, y1: Double, x2: Double, y2: Double): Pair<Int, Double>? {
        if (!running) {
            val f = crossing(finishGate, x1, y1, x2, y2)
            if (f != null) return Pair(-1, f)
            return null
        }

        if (expected in 0 until n) {
            val f = crossing(sequence[expected], x1, y1, x2, y2)
            if (f != null) return Pair(expected, f)
        }

        for (i in (expected + 1) until (n - 1)) {
            val f = crossing(sequence[i], x1, y1, x2, y2)
            if (f != null) return Pair(i, f)
        }

        if (expected < n - 1) {
            val f2 = crossing(finishGate, x1, y1, x2, y2)
            if (f2 != null) return Pair(n - 1, f2)
        }

        return null
    }

    /** Interpolació cinemàtica de segon ordre si hi ha acceleració significativa, o lineal com a fallback. */
    fun interpolateCrossingTime(
        t1: Double, v1Kmh: Double,
        t2: Double, v2Kmh: Double,
        x1: Double, y1: Double,
        x2: Double, y2: Double,
        f: Double
    ): Double {
        val dtSec = (t2 - t1) / 1000.0
        val totalDist = Math.hypot(x2 - x1, y2 - y1)
        val targetDist = f * totalDist
        if (dtSec > 0.001 && totalDist > 0.01) {
            val v1 = v1Kmh / 3.6
            val v2 = v2Kmh / 3.6
            val a = (v2 - v1) / dtSec
            if (Math.abs(a) >= 0.05 && v1 > 0.1) {
                val disc = v1 * v1 + 2.0 * a * targetDist
                if (disc >= 0.0) {
                    val dtCrossing = (-v1 + Math.sqrt(disc)) / a
                    if (dtCrossing in 0.0..dtSec) {
                        return t1 + dtCrossing * 1000.0
                    }
                }
            }
        }
        return t1 + (t2 - t1) * f
    }
}
