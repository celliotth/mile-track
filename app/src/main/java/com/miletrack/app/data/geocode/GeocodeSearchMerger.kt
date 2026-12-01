package com.miletrack.app.data.geocode

import com.miletrack.app.domain.geocode.GeoDistance
import com.miletrack.app.domain.geocode.GeocodeKind
import com.miletrack.app.domain.geocode.GeocodeResult

object GeocodeSearchMerger {
    fun merge(
        results: List<GeocodeResult>,
        biasLat: Double?,
        biasLon: Double?,
        maxResults: Int,
    ): List<GeocodeResult> {
        val deduped = results
            .distinctBy { "${"%.4f".format(it.latitude)},${"%.4f".format(it.longitude)},${it.primaryTitle.lowercase()}" }
            .map { hit ->
                if (biasLat != null && biasLon != null) {
                    hit.withDistanceMeters(
                        GeoDistance.metersBetween(biasLat, biasLon, hit.latitude, hit.longitude),
                    )
                } else {
                    hit
                }
            }
        return deduped
            .sortedWith(
                compareBy<GeocodeResult> { it.kind != GeocodeKind.BUSINESS }
                    .thenBy { it.distanceMeters ?: Double.MAX_VALUE },
            )
            .take(maxResults)
    }
}