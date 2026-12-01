package com.miletrack.app.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.miletrack.app.data.local.PlaceEntity
import com.miletrack.app.domain.places.PlaceRadiusFormatter
import com.miletrack.app.map.OsmdroidMapView
import com.miletrack.app.ui.LocalAppContainer
import com.miletrack.app.ui.components.MileTrackScaffold
import com.miletrack.app.ui.health.RefreshPermissionHealthOnResume
import com.miletrack.app.ui.places.AddPlaceSheet
import org.osmdroid.util.GeoPoint

@Composable
fun PlacesScreen() {
    val container = LocalAppContainer.current
    val settings by container.settingsRepository.settings.collectAsState(
        initial = com.miletrack.app.data.settings.UserSettings(),
    )
    val places by container.repository.places.collectAsState(initial = emptyList())
    var showAdd by remember { mutableStateOf(false) }
    var draftLat by remember { mutableStateOf<Double?>(null) }
    var draftLng by remember { mutableStateOf<Double?>(null) }

    RefreshPermissionHealthOnResume(container.permissionHealthMonitor)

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
            OsmdroidMapView(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
                places = places,
                centerOn = places.firstOrNull()?.let { GeoPoint(it.latitude, it.longitude) },
                initialZoom = if (places.isEmpty()) 4.0 else 12.0,
                onLongPress = { point ->
                    draftLat = point.latitude
                    draftLng = point.longitude
                    showAdd = true
                },
            )
            Text(
                "Long-press the map to add a place",
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(horizontal = 16.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (places.isEmpty()) {
                Text(
                    "No saved places yet. Add Home, Office, or client sites for classification rules.",
                    modifier = Modifier.padding(16.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
            } else {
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