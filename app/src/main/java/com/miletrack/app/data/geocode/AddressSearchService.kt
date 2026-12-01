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
import org.json.JSONArray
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
        val trimmed = query.trim()
        val device = searchDeviceGeocoder(trimmed, maxResults)
        if (device.size >= maxResults) return device
        val remote = searchNominatim(trimmed, maxResults - device.size)
        return (device + remote).distinctBy { "${it.latitude},${it.longitude}" }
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
                    GeocodeResult(line, addr.latitude, addr.longitude, GeocodeSource.DEVICE_GEOCODER)
                }
            }.getOrDefault(emptyList())
        }

    private suspend fun searchNominatim(query: String, max: Int): List<GeocodeResult> =
        withContext(Dispatchers.IO) {
            if (max <= 0) return@withContext emptyList()
            if (!nominatimLimiter.canRequestNow()) {
                nominatimLimiter.awaitSlot()
            } else {
                nominatimLimiter.awaitSlot()
            }
            runCatching {
                val encoded = URLEncoder.encode(query, Charsets.UTF_8.name())
                val uri = URI(
                    "https",
                    "nominatim.openstreetmap.org",
                    "/search",
                    "q=$encoded&format=json&limit=$max&addressdetails=0",
                    null,
                )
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
                parseNominatim(body)
            }.getOrDefault(emptyList())
        }

    private fun parseNominatim(json: String): List<GeocodeResult> {
        val array = JSONArray(json)
        val results = mutableListOf<GeocodeResult>()
        for (i in 0 until array.length()) {
            val obj = array.getJSONObject(i)
            val name = obj.optString("display_name")
            val lat = obj.optString("lat").toDoubleOrNull() ?: continue
            val lon = obj.optString("lon").toDoubleOrNull() ?: continue
            results += GeocodeResult(name, lat, lon, GeocodeSource.NOMINATIM)
        }
        return results
    }
}