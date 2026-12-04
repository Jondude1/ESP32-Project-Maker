package com.jondude.esp32projectmaker.runtime

enum class ControlKind { SLIDER, TOGGLE, VALUE }

/**
 * A named, settable control a placed part exposes on the bus (Wokwi's "part controls"): the same surface for the
 * World panel, the bench, and — in Phase 4 — the agent tools. Values are always Doubles; a TOGGLE is 0.0 / 1.0.
 * The global [EnvironmentState] stays the backing store for sensor values; [HardwareBus.setControl] is the interface.
 */
data class PartControl(
    val instanceId: String,
    val name: String,
    val label: String,
    val kind: ControlKind,
    val min: Double,
    val max: Double,
    val unit: String = "",
    val step: Double = 1.0
)

/** Which controls a part type exposes (name, label, kind, min, max, unit, step). */
internal fun controlSpecsFor(partId: String): List<PartControl> {
    fun c(name: String, label: String, kind: ControlKind, min: Double, max: Double, unit: String = "", step: Double = 1.0) =
        PartControl("", name, label, kind, min, max, unit, step)
    return when (partId) {
        "dht11", "dht22", "bme280" -> listOf(
            c("temperature", "Temperature", ControlKind.SLIDER, 0.0, 50.0, "°C", 0.1),
            c("humidity", "Humidity", ControlKind.SLIDER, 0.0, 100.0, "%", 1.0)
        )
        "pushbutton" -> listOf(c("pressed", "Pressed", ControlKind.TOGGLE, 0.0, 1.0))
        "pir-hcsr501" -> listOf(c("motion", "Motion", ControlKind.TOGGLE, 0.0, 1.0))
        "hc-sr04" -> listOf(c("distance", "Distance", ControlKind.SLIDER, 2.0, 400.0, "cm", 1.0))
        "ldr" -> listOf(c("light", "Light", ControlKind.SLIDER, 0.0, 100.0, "%", 1.0))
        "pot-10k" -> listOf(c("value", "Position", ControlKind.SLIDER, 0.0, 100.0, "%", 1.0))
        "ld2410c" -> listOf(
            c("presence", "Presence", ControlKind.TOGGLE, 0.0, 1.0),
            c("distance", "Target distance", ControlKind.SLIDER, 2.0, 400.0, "cm", 1.0)
        )
        "vl53l5cx" -> listOf(c("distance", "Distance", ControlKind.SLIDER, 2.0, 400.0, "cm", 1.0))
        "apds9960" -> listOf(c("gesture", "Gesture", ControlKind.VALUE, 0.0, 6.0, "", 1.0))
        "inmp441" -> listOf(c("sound", "Sound level", ControlKind.SLIDER, 0.0, 100.0, "%", 1.0))
        else -> emptyList()
    }
}
