package com.miletrack.app.data.settings

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.osmdroid.util.GeoPoint

private val Context.mapCameraDataStore: DataStore<Preferences> by preferencesDataStore(name = "map_camera")

data class SavedMapCamera(
    val latitude: Double,
    val longitude: Double,
    val zoom: Double,
) {
    fun toGeoPoint(): GeoPoint = GeoPoint(latitude, longitude)
}

class MapCameraPreferencesRepository(private val context: Context) {
    suspend fun read(): SavedMapCamera? = withContext(Dispatchers.IO) {
        val prefs = context.mapCameraDataStore.data.first()
        val lat = prefs[Keys.LAT] ?: return@withContext null
        val lon = prefs[Keys.LON] ?: return@withContext null
        val zoom = prefs[Keys.ZOOM] ?: DEFAULT_ZOOM
        SavedMapCamera(lat, lon, zoom)
    }

    fun readBlocking(): SavedMapCamera? = runBlocking(Dispatchers.IO) { read() }

    suspend fun save(latitude: Double, longitude: Double, zoom: Double) {
        withContext(Dispatchers.IO) {
            context.mapCameraDataStore.edit { prefs ->
                prefs[Keys.LAT] = latitude
                prefs[Keys.LON] = longitude
                prefs[Keys.ZOOM] = zoom
            }
        }
    }

    private object Keys {
        val LAT = doublePreferencesKey("lat")
        val LON = doublePreferencesKey("lon")
        val ZOOM = doublePreferencesKey("zoom")
    }

    companion object {
        const val DEFAULT_ZOOM = 15.0
    }
}