package com.ejemplo.laptimer

/**
 * Demo lap state stored with a circuit.
 * [hasRealDemo] is true once a real telemetry demo lap was captured locally.
 */
data class CircuitDemoState(
    val hasRealDemo: Boolean = false,
    val demoUpdatedAt: Long = 0L,
    val bestOverallLapMs: Long? = null
)
