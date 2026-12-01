package com.miletrack.app.domain.places

enum class PlaceRadiusPreset(val meters: Double, val label: String) {
    SMALL(100.0, "Small (~100 m)"),
    MEDIUM(200.0, "Medium (~200 m)"),
    LARGE(400.0, "Large (~400 m)"),
}

object PlaceRadiusFormatter {
    private const val METERS_PER_FOOT = 0.3048

    fun clampMeters(value: Double): Double = value.coerceIn(25.0, 2000.0)

    fun feetToMeters(feet: Double): Double = feet * METERS_PER_FOOT

    fun metersToFeet(meters: Double): Double = meters / METERS_PER_FOOT

    fun sliderLabel(meters: Double, useMetric: Boolean): String =
        if (useMetric) {
            "${meters.toInt()} m"
        } else {
            "${metersToFeet(meters).toInt()} ft (~${meters.toInt()} m)"
        }
}