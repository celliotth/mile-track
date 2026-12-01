package com.miletrack.app.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.miletrack.app.data.local.PlaceEntity
import com.miletrack.app.domain.places.PlaceRadiusFormatter
import com.miletrack.app.map.MapLocationHelper
import com.miletrack.app.map.OsmdroidMapView
import com.miletrack.app.ui.LocalAppContainer
import com.miletrack.app.ui.components.MileTrackScaffold
import com.miletrack.app.ui.health.RefreshPermissionHealthOnResume
import com.miletrack.app.ui.places.AddPlaceSheet
import kotlinx.coroutines.launch
import org.osmdroid.util.GeoPoint

@Composable
fun PlacesScreen() {
    val container = LocalAppContainer.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val settings by container.settingsRepository.settings.collectAsState(
        initial = com.miletrack.app.data.settings.UserSettings(),
    )
    val places by container.repository.places.collectAsState(initial = emptyList())
    var showAdd by remember { mutableStateOf(false) }
    var draftLat by remember { mutableStateOf<Double?>(null) }
    var draftLng by remember { mutableStateOf<Double?>(null) }
    var userLocation by remember { mutableStateOf<GeoPoint?>(null) }
    var mapCenter by remember { mutableStateOf<GeoPoint?>(null) }
    var mapZoom by remember { mutableStateOf(14.5) }

    RefreshPermissionHealthOnResume(container.permissionHealthMonitor)

    LaunchedEffect(Unit) {
        val loc = MapLocationHelper.lastKnownGeoPoint(context)
        userLocation = loc
        if (places.isEmpty() && loc != null) {
            mapCenter = loc
            mapZoom = 14.5
        }
    }

    LaunchedEffect(places.size) {
        if (places.isNotEmpty()) {
            mapZoom = 13.0
            mapCenter = null
        }
    }

    MileTrackScaffold(
        title = "Places",
        floatingActionButton = {
            FloatingActionButton(onClick = { showAdd = true }) {
                Icon(Icons.Default.Add, contentDescription = "Add place")
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(240.dp)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            ) {
                OsmdroidMapView(
                    modifier = Modifier.fillMaxSize(),
                    mapInstanceKey = "places-main",
                    places = places,
                    userLocation = userLocation,
                    centerOn = if (places.isEmpty()) mapCenter else null,
                    zoomLevel = mapZoom,
                    fitPlacesBounds = places.isNotEmpty(),
                    onLongPress = { point ->
                        draftLat = point.latitude
                        draftLng = point.longitude
                        showAdd = true
                    },
                )
                SmallFloatingActionButton(
                    onClick = {
                        scope.launch {
                            val loc = MapLocationHelper.lastKnownGeoPoint(context) ?: return@launch
                            userLocation = loc
                            mapCenter = loc
                            mapZoom = 15.0
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(8.dp),
                    containerColor = MaterialTheme.colorScheme.primaryContainer,
                ) {
                    Icon(Icons.Default.MyLocation, contentDescription = "My location")
                }
            }

            Card(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    Text(
                        "Long-press the map to add a place",
                        style = MaterialTheme.typography.labelLarge,
                    )
                    if (places.isEmpty()) {
                        Text(
                            "No saved places yet. Add Home, Office, or client sites for classification rules.",
                            modifier = Modifier.padding(top = 4.dp),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (places.isNotEmpty()) {
                LazyColumn(modifier = Modifier.weight(1f)) {
                    items(places, key = { it.id }) { place ->
                        PlaceRow(place, settings.useMetric)
                    }
                }
            }
        }
    }

    AddPlaceSheet(
        visible = showAdd,
        initialLat = draftLat,
        initialLng = draftLng,
        onDismiss = {
            showAdd = false
            draftLat = null
            draftLng = null
        },
        onSaved = {
            showAdd = false
            draftLat = null
            draftLng = null
        },
    )
}

@Composable
private fun PlaceRow(place: PlaceEntity, useMetric: Boolean) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 6.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(place.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(place.displayAddress(), style = MaterialTheme.typography.bodyMedium)
            Text(
                "Radius: ${PlaceRadiusFormatter.sliderLabel(place.radiusMeters, useMetric)}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}