package com.miletrack.app.data.geocode

import android.content.Context
import android.location.Geocoder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

class AddressGeocoder(private val context: Context) {
    suspend fun resolve(latitude: Double, longitude: Double): String = withContext(Dispatchers.IO) {
        if (!Geocoder.isPresent()) {
            return@withContext formatCoordinates(latitude, longitude)
        }
        runCatching {
            val geocoder = Geocoder(context, Locale.getDefault())
            @Suppress("DEPRECATION")
            val results = geocoder.getFromLocation(latitude, longitude, 1)
            val addr = results?.firstOrNull()?.getAddressLine(0)
            if (addr.isNullOrBlank()) formatCoordinates(latitude, longitude) else addr
        }.getOrDefault(formatCoordinates(latitude, longitude))
    }

    fun formatCoordinates(latitude: Double, longitude: Double): String =
        "%.5f, %.5f".format(latitude, longitude)
}