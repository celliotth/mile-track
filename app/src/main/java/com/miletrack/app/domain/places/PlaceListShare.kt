package com.miletrack.app.domain.places

import com.miletrack.app.data.local.PlaceEntity
import com.miletrack.app.domain.geocode.GeoDistance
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
                    .put("organization", p.organization),
            )
        }
        return JSONObject()
            .put("format", FORMAT)
            .put("version", 1)
            .put("title", title)
            .put("places", arr)
            .toString(2)
    }

    /** Reads a shared list. Throws with a plain message when the file isn't one. */
    fun decode(json: String): List<PlaceEntity> {
        val root = runCatching { JSONObject(json) }.getOrElse { error("That file isn't a LocalMiles places list.") }
        if (root.optString("format") != FORMAT) error("That file isn't a LocalMiles places list.")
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
                formattedAddress = o.optString("address").take(300),
                latitude = lat,
                longitude = lng,
                radiusMeters = o.optDouble("radiusMeters", 200.0).coerceIn(25.0, 5000.0),
                organization = o.optString("organization").take(120),
            )
        }
    }
}

object PlaceImportMerger {
    data class Result(val toAdd: List<PlaceEntity>, val skipped: Int)

    /** Skips places already saved: within 75 m of one you have, or the same name and address. */
    fun merge(existing: List<PlaceEntity>, incoming: List<PlaceEntity>): Result {
        val kept = mutableListOf<PlaceEntity>()
        var skipped = 0
        for (p in incoming) {
            val dupe = (existing + kept).any { e ->
                GeoDistance.metersBetween(e.latitude, e.longitude, p.latitude, p.longitude) < 75.0 ||
                    (e.name.equals(p.name, ignoreCase = true) && e.formattedAddress.equals(p.formattedAddress, ignoreCase = true))
            }
            if (dupe) skipped++ else kept += p.copy(id = 0)
        }
        return Result(kept, skipped)
    }
}
