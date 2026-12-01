package com.miletrack.app.data.geocode

import com.miletrack.app.domain.geocode.GeocodeKind
import com.miletrack.app.domain.geocode.GeocodeResult
import com.miletrack.app.domain.geocode.GeocodeSource
import org.json.JSONArray
import org.json.JSONObject

object NominatimResponseParser {
    fun parseSearchJson(json: String): List<GeocodeResult> {
        val array = JSONArray(json)
        val results = mutableListOf<GeocodeResult>()
        for (i in 0 until array.length()) {
            val obj = array.getJSONObject(i)
            val name = obj.optString("display_name")
            if (name.isBlank()) continue
            val lat = obj.optString("lat").toDoubleOrNull() ?: continue
            val lon = obj.optString("lon").toDoubleOrNull() ?: continue
            val type = obj.optString("type")
            val className = obj.optString("class")
            val kind = if (isBusinessType(className, type)) GeocodeKind.BUSINESS else GeocodeKind.ADDRESS
            val title = obj.optString("name").ifBlank { extractTitle(name) }
            val addressLine = formatAddress(obj.optJSONObject("address"))
            results += GeocodeResult(
                label = name,
                latitude = lat,
                longitude = lon,
                source = GeocodeSource.NOMINATIM,
                kind = kind,
                title = title,
                addressLine = addressLine.ifBlank { name },
            )
        }
        return results
    }

    private fun isBusinessType(className: String, type: String): Boolean =
        className in setOf("shop", "amenity", "tourism", "office", "craft", "leisure") &&
            type !in setOf("administrative", "postcode", "city", "state")

    private fun extractTitle(displayName: String): String =
        displayName.substringBefore(',').trim()

    private fun formatAddress(address: JSONObject?): String {
        if (address == null) return ""
        val parts = listOf(
            address.optString("house_number"),
            address.optString("road"),
            address.optString("city").ifBlank { address.optString("town") },
            address.optString("state"),
            address.optString("postcode"),
        ).map { it.trim() }.filter { it.isNotEmpty() }
        return parts.joinToString(", ")
    }
}