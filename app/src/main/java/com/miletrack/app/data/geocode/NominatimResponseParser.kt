package com.miletrack.app.data.geocode

import com.miletrack.app.domain.geocode.GeocodeResult
import com.miletrack.app.domain.geocode.GeocodeSource
import org.json.JSONArray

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
            results += GeocodeResult(name, lat, lon, GeocodeSource.NOMINATIM)
        }
        return results
    }
}