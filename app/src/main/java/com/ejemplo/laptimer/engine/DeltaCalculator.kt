package com.ejemplo.laptimer.engine

import com.ejemplo.laptimer.ReferenceLap

class DeltaCalculator {
    private var lastDeltaSec: Double? = null
    private var lastTimestampMs: Long? = null
    private var lastRateSecPerSec: Double = 0.0

    /**
     * Calcula el delta en segons amb estimador cinemàtic adaptatiu i derivada dDelta/dt = 1 - (v / v_ref).
     * Elimina el retard (lag de fase) de 3-4 segons de l'antic filtre IIR rígid.
     */
    fun calculate(
        rel: Double,
        x: Double,
        y: Double,
        speedKmh: Double = 0.0,
        ref: ReferenceLap?,
        nowMs: Long = Math.round(rel)
    ): Double? {
        if (ref == null) return null
        val match = ref.matchAt(x, y) ?: return null
        val rawDeltaSec = (rel - match.timeMs) / 1000.0

        val prevDelta = lastDeltaSec
        val prevT = lastTimestampMs

        if (prevDelta == null || prevT == null) {
            lastDeltaSec = rawDeltaSec
            lastTimestampMs = nowMs
            lastRateSecPerSec = 0.0
            return rawDeltaSec
        }

        val dtSec = ((nowMs - prevT) / 1000.0).coerceIn(0.001, 2.0)

        // Derivada física: dDelta/dt = 1 - (v_actual / v_ref)
        val vAct = speedKmh.coerceAtLeast(1.0)
        val vRef = match.speedKmh.coerceAtLeast(1.0)
        val physicalRate = if (vRef > 5.0 && vAct > 5.0) {
            (1.0 - (vAct / vRef)).coerceIn(-2.0, 2.0)
        } else {
            0.0
        }

        // Predicció cinemàtica:
        val predictedDelta = prevDelta + physicalRate * dtSec

        // Correcció adaptativa: a 1 Hz augmentem la confiança en la mesura per no arrossegar lag,
        // a 10-25 Hz suavitza el jitter GPS d'alta freqüència.
        val alpha = if (dtSec >= 0.7) 0.85 else (0.35 + dtSec * 0.4).coerceIn(0.35, 0.85)

        val estimatedDelta = predictedDelta * (1.0 - alpha) + rawDeltaSec * alpha

        lastDeltaSec = estimatedDelta
        lastTimestampMs = nowMs
        lastRateSecPerSec = physicalRate

        return estimatedDelta
    }

    /** Permet a la interfície d'usuari predir el delta en viu a 30-60 Hz entre mostres GPS. */
    fun predictAt(nowMs: Long): Double? {
        val baseDelta = lastDeltaSec ?: return null
        val baseT = lastTimestampMs ?: return null
        val dtSec = (nowMs - baseT) / 1000.0
        return predict(baseDelta, lastRateSecPerSec, dtSec)
    }

    fun currentRate(): Double = lastRateSecPerSec

    fun reset() {
        lastDeltaSec = null
        lastTimestampMs = null
        lastRateSecPerSec = 0.0
    }

    companion object {
        fun predict(baseDeltaSec: Double, rateSecPerSec: Double, dtSec: Double): Double =
            baseDeltaSec + rateSecPerSec * dtSec.coerceIn(0.0, 1.5)
    }
}
