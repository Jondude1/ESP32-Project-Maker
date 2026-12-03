package com.jondude.esp32projectmaker.runtime

/** The simulated world the bench lives in. Parts read these live. */
data class EnvironmentState(
    val temperatureC: Double = 24.0,
    val humidityPct: Double = 45.0,
    val distanceCm: Double = 80.0,
    /** 0–100. */
    val lightPct: Int = 50,
    val motion: Boolean = false,
    /** Potentiometer position, 0–100. */
    val potPct: Int = 50
)
