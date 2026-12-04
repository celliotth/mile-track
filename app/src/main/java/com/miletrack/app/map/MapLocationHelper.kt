package com.miletrack.app.map

import android.content.Context
import com.miletrack.app.location.DeviceLocation
import kotlinx.coroutines.runBlocking
import org.osmdroid.util.GeoPoint

object MapLocationHelper {
    fun lastKnownGeoPointBlocking(context: Context): GeoPoint? =
        runCatching { runBlocking { DeviceLocation.last(context) } }.getOrNull()?.let { GeoPoint(it.latitude, it.longitude) }

    suspend fun lastKnownGeoPoint(context: Context): GeoPoint? =
        DeviceLocation.last(context)?.let { GeoPoint(it.latitude, it.longitude) }
}
