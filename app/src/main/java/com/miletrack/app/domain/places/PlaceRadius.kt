package com.miletrack.app.domain.places

import kotlin.math.roundToInt

enum class PlaceRadiusPreset {
    SMALL,
    MEDIUM,
    LARGE,
    CUSTOM,
    ;

    fun defaultMeters(): Double? = when (this) {
        SMALL -> 100.0
        MEDIUM -> 200.0
        LARGE -> 400.0
        CUSTOM -> null
    }

    companion object {
        fun fromMeters(meters: Double): PlaceRadiusPreset =
            entries.firstOrNull { it != CUSTOM && it.defaultMeters() == meters } ?: CUSTOM
    }
}

object PlaceRadiusFormatter {
    private const val METERS_PER_FOOT = 0.3048

    fun clampMeters(value: Double): Double = value.coerceIn(25.0, 2000.0)

    fun feetToMeters(feet: Double): Double = feet * METERS_PER_FOOT

    fun metersToFeet(meters: Double): Double = meters / METERS_PER_FOOT

    fun presetChipLabel(preset: PlaceRadiusPreset, useMetric: Boolean): String =
        when (preset) {
            PlaceRadiusPreset.CUSTOM -> "Custom"
            else -> {
                val meters = preset.defaultMeters()!!
                val title = preset.name.lowercase().replaceFirstChar { it.uppercase() }
                if (useMetric) {
                    "$title (~${meters.toInt()} m)"
                } else {
                    "$title (~${formatRoundedFeet(meters)} ft)"
                }
            }
        }

    fun sliderLabel(meters: Double, useMetric: Boolean): String =
        if (useMetric) {
            "${meters.toInt()} m"
        } else {
            "${formatRoundedFeet(meters)} ft"
        }

    private fun formatRoundedFeet(meters: Double): String {
        val feet = metersToFeet(meters).roundToInt()
        val rounded = ((feet + 5) / 10) * 10
        return rounded.toString()
    }
}