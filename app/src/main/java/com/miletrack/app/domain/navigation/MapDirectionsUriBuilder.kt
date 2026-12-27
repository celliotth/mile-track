package com.miletrack.app.domain.navigation

import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.util.Locale

object MapDirectionsUriBuilder {
    const val GOOGLE_MAPS_PACKAGE = "com.google.android.apps.maps"

    fun navigationUri(latitude: Double, longitude: Double): String {
        return "google.navigation:q=${formatCoord(latitude)},${formatCoord(longitude)}"
    }

    /**
     * Web / generic handler fallback. `destination` always uses exact coordinates;
     * optional label or address is passed as `query` for display where Maps supports it.
     */
    fun webDirectionsUri(
        latitude: Double,
        longitude: Double,
        label: String? = null,
        address: String? = null,
    ): String {
        val destCoords = "${formatCoord(latitude)},${formatCoord(longitude)}"
        val encodedDest = urlEncode(destCoords)
        val builder = StringBuilder("https://www.google.com/maps/dir/?api=1&destination=")
            .append(encodedDest)
        val hint = label?.trim()?.takeIf { it.isNotEmpty() }
            ?: address?.trim()?.takeIf { it.isNotEmpty() }
        if (hint != null) {
            builder.append("&query=").append(urlEncode(hint))
        }
        return builder.toString()
    }

    /** Google Maps driving directions between two points, to look up a trip's miles. */
    fun drivingRouteUri(startLat: Double, startLng: Double, endLat: Double, endLng: Double): String =
        "https://www.google.com/maps/dir/?api=1" +
            "&origin=" + urlEncode("${formatCoord(startLat)},${formatCoord(startLng)}") +
            "&destination=" + urlEncode("${formatCoord(endLat)},${formatCoord(endLng)}") +
            "&travelmode=driving"

    fun formatCoord(value: Double): String =
        String.format(Locale.US, "%.6f", value)

    private fun urlEncode(value: String): String =
        URLEncoder.encode(value, StandardCharsets.UTF_8)
}