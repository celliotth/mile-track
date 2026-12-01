package com.miletrack.app.domain.geocode

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

object GeoDistance {
    private const val EARTH_RADIUS_M = 6_371_000.0

    fun metersBetween(
        lat1: Double,
        lon1: Double,
        lat2: Double,
        lon2: Double,
    ): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLon = Math.toRadians(lon2 - lon1)
        val a = sin(dLat / 2).pow(2) +
            cos(Math.toRadians(lat1)) * cos(Math.toRadians(lat2)) * sin(dLon / 2).pow(2)
        return 2 * EARTH_RADIUS_M * atan2(sqrt(a), sqrt(1 - a))
    }

    fun formatDistanceImperial(meters: Double): String {
        val miles = meters / 1609.344
        return if (miles < 0.1) {
            "${meters.toInt()} m"
        } else {
            "%.1f mi".format(miles)
        }
    }

    fun formatDistance(meters: Double, useMetric: Boolean): String =
        if (useMetric) {
            if (meters < 1000) "${meters.toInt()} m" else "%.1f km".format(meters / 1000)
        } else {
            formatDistanceImperial(meters)
        }
}