package com.miletrack.app.data.geocode

import com.miletrack.app.domain.geocode.GeocodeKind
import com.miletrack.app.domain.geocode.GeocodeResult
import com.miletrack.app.domain.geocode.GeocodeSource
import org.json.JSONObject

object PhotonResponseParser {
    fun parseSearchJson(json: String): List<GeocodeResult> {
        val root = JSONObject(json)
        val features = root.optJSONArray("features") ?: return emptyList()
        val results = mutableListOf<GeocodeResult>()
        for (i in 0 until features.length()) {
            val feature = features.getJSONObject(i)
            val props = feature.getJSONObject("properties")
            val geometry = feature.getJSONObject("geometry")
            val coords = geometry.getJSONArray("coordinates")
            val lon = coords.getDouble(0)
            val lat = coords.getDouble(1)
            if (!lat.isFinite() || !lon.isFinite()) continue
            val name = props.optString("name")
            val addressLine = buildAddressLine(props)
            val osmKey = props.optString("osm_key")
            val isBusiness = name.isNotBlank() && osmKey.isNotBlank() &&
                osmKey !in setOf("place", "boundary", "highway", "landuse")
            val kind = if (isBusiness) GeocodeKind.BUSINESS else GeocodeKind.ADDRESS
            val label = when {
                name.isNotBlank() && addressLine.isNotBlank() -> "$name, $addressLine"
                name.isNotBlank() -> name
                addressLine.isNotBlank() -> addressLine
                else -> continue
            }
            results += GeocodeResult(
                label = label,
                latitude = lat,
                longitude = lon,
                source = GeocodeSource.PHOTON,
                kind = kind,
                title = name,
                addressLine = addressLine,
            )
        }
        return results
    }

    private fun buildAddressLine(props: JSONObject): String {
        val parts = listOf(
            props.optString("housenumber"),
            props.optString("street"),
            props.optString("city"),
            props.optString("state"),
            props.optString("postcode"),
        ).map { it.trim() }.filter { it.isNotEmpty() }
        return parts.joinToString(", ")
    }
}