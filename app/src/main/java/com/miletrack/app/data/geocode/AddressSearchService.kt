package com.miletrack.app.data.geocode

import android.content.Context
import android.location.Geocoder
import android.os.Build
import com.miletrack.app.BuildConfig
import com.miletrack.app.domain.geocode.GeocodeResult
import com.miletrack.app.domain.geocode.GeocodeSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.util.Locale
import kotlin.coroutines.resume

class AddressSearchService(
    private val context: Context,
    private val nominatimLimiter: NominatimRateLimiter = NominatimRateLimiter(),
) {
    suspend fun search(query: String, maxResults: Int = 5): List<GeocodeResult> {
        if (query.length < 3) return emptyList()
        val variants = AddressQueryVariants.build(query)
        val merged = mutableListOf<GeocodeResult>()
        for (variant in variants) {
            merged += searchDeviceGeocoder(variant, maxResults)
            if (merged.size >= maxResults) return merged.distinctByCoords().take(maxResults)
            val remote = searchNominatimFreeText(variant, maxResults - merged.size)
            merged += remote
            if (merged.size >= maxResults) return merged.distinctByCoords().take(maxResults)
        }
        val structured = AddressQueryVariants.parseStructured(query)
        if (structured != null && merged.isEmpty()) {
            merged += searchNominatimStructured(structured, maxResults)
        }
        return merged.distinctByCoords().take(maxResults)
    }

    private fun List<GeocodeResult>.distinctByCoords(): List<GeocodeResult> =
        distinctBy { "${"%.5f".format(it.latitude)},${"%.5f".format(it.longitude)}" }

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
                    GeocodeResult(line, addr.latitude, addr.longitude, GeocodeSource.DEVICE_GEOCODER)
                }
            }.getOrDefault(emptyList())
        }

    private suspend fun searchNominatimFreeText(query: String, max: Int): List<GeocodeResult> =
        nominatimGet("/search", "q=${encode(query)}&format=json&limit=$max&addressdetails=0")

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
            add("addressdetails=0")
        }.joinToString("&")
        return nominatimGet("/search", params)
    }

    private suspend fun nominatimGet(path: String, query: String): List<GeocodeResult> =
        withContext(Dispatchers.IO) {
            if (query.contains("limit=0")) return@withContext emptyList()
            nominatimLimiter.awaitSlot()
            runCatching {
                val uri = URI("https", "nominatim.openstreetmap.org", path, query, null)
                val conn = uri.toURL().openConnection() as HttpURLConnection
                conn.requestMethod = "GET"
                conn.setRequestProperty(
                    "User-Agent",
                    "MileTrack/${BuildConfig.VERSION_NAME} (com.miletrack.app; on-device mileage tracker)",
                )
                conn.connectTimeout = 8_000
                conn.readTimeout = 8_000
                val body = conn.inputStream.bufferedReader().readText()
                conn.disconnect()
                NominatimResponseParser.parseSearchJson(body)
            }.getOrDefault(emptyList())
        }

    private fun encode(value: String): String = URLEncoder.encode(value, Charsets.UTF_8.name())
}