package com.miletrack.app.data.geocode

import android.content.Context
import android.location.Geocoder
import android.os.Build
import com.miletrack.app.domain.geocode.GeocodeResult
import com.miletrack.app.domain.geocode.GeocodeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.net.URLEncoder
import java.util.Locale
import kotlin.coroutines.resume

class AddressSearchService(
    private val context: Context,
    private val nominatimLimiter: NominatimRateLimiter = NominatimRateLimiter(),
    private val photonLimiter: PhotonRateLimiter = PhotonRateLimiter(),
) {
    suspend fun search(
        query: String,
        biasLat: Double? = null,
        biasLon: Double? = null,
        maxResults: Int = 8,
    ): List<GeocodeResult> {
        if (query.length < 3) return emptyList()
        val trimmed = query.trim()
        val merged = mutableListOf<GeocodeResult>()

        if (StreetAddressHeuristics.isLikelyStreetAddress(trimmed)) {
            merged += searchDeviceGeocoder(trimmed, maxResults)
        }

        merged += searchPhoton(trimmed, biasLat, biasLon, maxResults)
        merged += searchNominatimBounded(trimmed, biasLat, biasLon, maxResults)

        if (merged.size < maxResults && !StreetAddressHeuristics.isLikelyStreetAddress(trimmed)) {
            merged += searchDeviceGeocoder(trimmed, maxResults - merged.size)
        }

        val variants = AddressQueryVariants.build(trimmed)
        for (variant in variants.drop(1)) {
            if (merged.size >= maxResults) break
            merged += searchNominatimBounded(variant, biasLat, biasLon, maxResults - merged.size)
            merged += searchPhoton(variant, biasLat, biasLon, maxResults - merged.size)
        }

        val structured = AddressQueryVariants.parseStructured(trimmed)
        if (structured != null && merged.isEmpty()) {
            merged += searchNominatimStructured(structured, maxResults)
        }

        return GeocodeSearchMerger.merge(merged, biasLat, biasLon, maxResults)
    }

    private suspend fun searchPhoton(
        query: String,
        biasLat: Double?,
        biasLon: Double?,
        max: Int,
    ): List<GeocodeResult> = withContext(Dispatchers.IO) {
        if (max <= 0) return@withContext emptyList()
        photonLimiter.awaitSlot()
        val params = buildList {
            add("q=${encode(query)}")
            add("limit=$max")
            if (biasLat != null && biasLon != null) {
                add("lat=$biasLat")
                add("lon=$biasLon")
            }
        }.joinToString("&")
        val body = GeocodeHttp.getText("https://photon.komoot.io/api/?$params") ?: return@withContext emptyList()
        PhotonResponseParser.parseSearchJson(body)
    }

    private suspend fun searchNominatimBounded(
        query: String,
        biasLat: Double?,
        biasLon: Double?,
        max: Int,
    ): List<GeocodeResult> {
        if (max <= 0) return emptyList()
        val viewbox = if (biasLat != null && biasLon != null) {
            NominatimViewBox.around(biasLat, biasLon)
        } else {
            null
        }
        val params = buildList {
            add("q=${encode(query)}")
            add("format=json")
            add("limit=$max")
            add("addressdetails=1")
            viewbox?.let {
                add("viewbox=$it")
                add("bounded=1")
            }
        }.joinToString("&")
        return nominatimGet("/search", params)
    }

    private suspend fun searchDeviceGeocoder(query: String, max: Int): List<GeocodeResult> =
        withContext(Dispatchers.IO) {
            if (!Geocoder.isPresent()) return@withContext emptyList()
            runCatching {
                val geocoder = Geocoder(context, Locale.getDefault())
                val addresses = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    suspendCancellableCoroutine { cont ->
                        geocoder.getFromLocationName(query, max) { list ->
                            cont.resume(list.orEmpty())
                        }
                    }
                } else {
                    @Suppress("DEPRECATION")
                    geocoder.getFromLocationName(query, max).orEmpty()
                }
                addresses.mapNotNull { addr ->
                    val line = addr.getAddressLine(0) ?: return@mapNotNull null
                    if (!addr.latitude.isFinite() || !addr.longitude.isFinite()) return@mapNotNull null
                    GeocodeResult(
                        label = line,
                        latitude = addr.latitude,
                        longitude = addr.longitude,
                        source = GeocodeSource.DEVICE_GEOCODER,
                        title = addr.featureName?.takeIf { it.isNotBlank() }.orEmpty(),
                        addressLine = line,
                    )
                }
            }.getOrDefault(emptyList())
        }

    private suspend fun searchNominatimStructured(
        structured: AddressQueryVariants.StructuredAddress,
        max: Int,
    ): List<GeocodeResult> {
        val params = buildList {
            structured.street?.let { add("street=${encode(it)}") }
            structured.city?.let { add("city=${encode(it)}") }
            structured.state?.let { add("state=${encode(it)}") }
            structured.postalCode?.let { add("postalcode=${encode(it)}") }
            add("format=json")
            add("limit=$max")
            add("addressdetails=1")
        }.joinToString("&")
        return nominatimGet("/search", params)
    }

    private suspend fun nominatimGet(path: String, query: String): List<GeocodeResult> =
        withContext(Dispatchers.IO) {
            if (query.contains("limit=0")) return@withContext emptyList()
            nominatimLimiter.awaitSlot()
            val body = GeocodeHttp.getText("https://nominatim.openstreetmap.org$path?$query")
                ?: return@withContext emptyList()
            NominatimResponseParser.parseSearchJson(body)
        }

    private fun encode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name())
}

object StreetAddressHeuristics {
    private val streetLead = Regex("^\\d+\\s+\\S+")
    fun isLikelyStreetAddress(query: String): Boolean =
        streetLead.containsMatchIn(query.trim()) || (query.contains(",") && query.any { it.isDigit() })
}

object NominatimViewBox {
    fun around(lat: Double, lon: Double, deltaDegrees: Double = 0.55): String {
        val minLon = lon - deltaDegrees
        val maxLon = lon + deltaDegrees
        val minLat = lat - deltaDegrees
        val maxLat = lat + deltaDegrees
        return "$minLon,$maxLat,$maxLon,$minLat"
    }
}