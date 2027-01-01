package com.miletrack.app.domain.places

import com.miletrack.app.data.local.PlaceEntity
import com.miletrack.app.domain.geocode.GeoDistance
import com.miletrack.app.domain.model.DriveCategory
import org.json.JSONArray
import org.json.JSONObject

/**
 * A shareable list of saved places, so one person can set up a company's locations and
 * everyone else can import them. Only places travel: no trips, rules or settings.
 */
object PlaceListShare {
    const val FORMAT = "miletrack-places"
    const val MIME = "application/json"

    fun encode(places: List<PlaceEntity>, title: String): String {
        val arr = JSONArray()
        places.forEach { p ->
            arr.put(
                JSONObject()
                    .put("name", p.name)
                    .put("address", p.formattedAddress)
                    .put("latitude", p.latitude)
                    .put("longitude", p.longitude)
                    .put("radiusMeters", p.radiusMeters)
                    .put("organization", p.organization)
                    .put("category", p.category.name),
            )
        }
        return JSONObject()
            .put("format", FORMAT)
            .put("version", 1)
            .put("title", title)
            .put("places", arr)
            .toString(2)
    }

    /**
     * Reads the places in a shared list or in a whole LocalMiles backup, leaving out exact repeats.
     * Throws with a plain message when the file is neither.
     */
    fun decode(json: String): List<PlaceEntity> {
        val root = runCatching { JSONObject(json) }.getOrNull()
        val isBackup = root != null && root.has("schemaVersion") && root.has("places")
        if (root == null || (root.optString("format") != FORMAT && !isBackup)) {
            error("That file isn't a LocalMiles places list or backup.")
        }
        val arr = root.optJSONArray("places") ?: JSONArray()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val lat = o.optDouble("latitude", Double.NaN)
            val lng = o.optDouble("longitude", Double.NaN)
            val name = o.optString("name").trim()
            if (lat.isNaN() || lng.isNaN() || name.isBlank()) return@mapNotNull null
            if (lat !in -90.0..90.0 || lng !in -180.0..180.0) return@mapNotNull null
            PlaceEntity(
                name = name.take(120),
                formattedAddress = o.optString(if (isBackup) "formattedAddress" else "address").take(300),
                latitude = lat,
                longitude = lng,
                radiusMeters = o.optDouble("radiusMeters", 200.0).coerceIn(25.0, 5000.0),
                organization = o.optString("organization").take(120),
                category = DriveCategory.parse(o.optString("category")),
            )
        }.distinct()
    }
}

object PlaceImportMatcher {
    /** Already saved: within 75 m of a place in [existing], or the same name and address. */
    fun isSaved(existing: List<PlaceEntity>, place: PlaceEntity): Boolean = existing.any { e ->
        GeoDistance.metersBetween(e.latitude, e.longitude, place.latitude, place.longitude) < 75.0 ||
            (e.name.equals(place.name, ignoreCase = true) && e.formattedAddress.equals(place.formattedAddress, ignoreCase = true))
    }
}
