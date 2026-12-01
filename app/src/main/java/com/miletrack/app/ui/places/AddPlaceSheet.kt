package com.miletrack.app.ui.places

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.miletrack.app.data.local.PlaceEntity
import com.miletrack.app.domain.geocode.GeocodeResult
import com.miletrack.app.domain.places.PlaceRadiusFormatter
import com.miletrack.app.domain.places.PlaceRadiusPreset
import com.miletrack.app.map.OsmdroidMapView
import com.miletrack.app.map.RouteOverlay
import com.miletrack.app.ui.LocalAppContainer
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.osmdroid.util.GeoPoint

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AddPlaceSheet(
    visible: Boolean,
    initialName: String = "",
    initialAddress: String = "",
    initialLat: Double? = null,
    initialLng: Double? = null,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    if (!visible) return
    val container = LocalAppContainer.current
    val settings by container.settingsRepository.settings.collectAsState(
        initial = com.miletrack.app.data.settings.UserSettings(),
    )
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    var name by remember(initialName) { mutableStateOf(initialName) }
    var query by remember(initialAddress) { mutableStateOf(initialAddress) }
    var selectedAddress by remember(initialAddress) { mutableStateOf(initialAddress) }
    var lat by remember(initialLat) { mutableDoubleStateOf(initialLat ?: 0.0) }
    var lng by remember(initialLng) { mutableDoubleStateOf(initialLng ?: 0.0) }
    var hasPoint by remember(initialLat, initialLng) {
        mutableStateOf(initialLat != null && initialLng != null && (initialLat != 0.0 || initialLng != 0.0))
    }
    var radiusMeters by remember { mutableDoubleStateOf(PlaceRadiusPreset.MEDIUM.meters) }
    var suggestions by remember { mutableStateOf<List<GeocodeResult>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var showAdvanced by remember { mutableStateOf(false) }
    var searchJob by remember { mutableStateOf<Job?>(null) }

    LaunchedEffect(query) {
        searchJob?.cancel()
        if (query.length < 3) {
            suggestions = emptyList()
            return@LaunchedEffect
        }
        searchJob = scope.launch {
            delay(400)
            searching = true
            suggestions = container.addressSearchService.search(query)
            searching = false
        }
    }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 8.dp),
        ) {
            Text("New place", style = MaterialTheme.typography.headlineSmall)
            OutlinedTextField(
                value = name,
                onValueChange = { name = it },
                label = { Text("Label (Home, Office, …)") },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp),
            )
            OutlinedTextField(
                value = query,
                onValueChange = {
                    query = it
                    selectedAddress = it
                },
                label = { Text("Search address or place name") },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                supportingText = {
                    Text(if (searching) "Searching…" else "On-device geocoder, then OpenStreetMap if needed")
                },
            )
            if (suggestions.isNotEmpty()) {
                LazyColumn(modifier = Modifier.height(140.dp).padding(top = 4.dp)) {
                    items(suggestions) { hit ->
                        Text(
                            hit.label,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    selectedAddress = hit.label
                                    query = hit.label
                                    lat = hit.latitude
                                    lng = hit.longitude
                                    hasPoint = true
                                    suggestions = emptyList()
                                }
                                .padding(vertical = 8.dp),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }
            OutlinedButton(
                onClick = {
                    val fused = LocationServices.getFusedLocationProviderClient(context)
                    if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION)
                        != PackageManager.PERMISSION_GRANTED
                    ) {
                        return@OutlinedButton
                    }
                    fused.lastLocation.addOnSuccessListener { loc ->
                        if (loc != null) {
                            lat = loc.latitude
                            lng = loc.longitude
                            hasPoint = true
                            scope.launch {
                                val geocoder = com.miletrack.app.data.geocode.AddressGeocoder(context)
                                selectedAddress = geocoder.resolve(loc.latitude, loc.longitude)
                                query = selectedAddress
                            }
                        }
                    }
                },
                modifier = Modifier.padding(top = 8.dp),
            ) {
                Icon(Icons.Default.MyLocation, contentDescription = null)
                Text("Use current location", modifier = Modifier.padding(start = 8.dp))
            }
            if (hasPoint) {
                OsmdroidMapView(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(180.dp)
                        .padding(vertical = 8.dp),
                    route = RouteOverlay(lat, lng, lat, lng),
                    centerOn = GeoPoint(lat, lng),
                    initialZoom = 16.0,
                    onLongPress = { point ->
                        lat = point.latitude
                        lng = point.longitude
                        hasPoint = true
                        scope.launch {
                            selectedAddress = com.miletrack.app.data.geocode.AddressGeocoder(context)
                                .resolve(point.latitude, point.longitude)
                            query = selectedAddress
                        }
                    },
                )
                Text(
                    "Long-press map to move pin",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Text("Arrival radius", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PlaceRadiusPreset.entries.forEach { preset ->
                    FilterChip(
                        selected = radiusMeters == preset.meters,
                        onClick = { radiusMeters = preset.meters },
                        label = { Text(preset.label) },
                    )
                }
            }
            Text(
                PlaceRadiusFormatter.sliderLabel(radiusMeters, settings.useMetric),
                modifier = Modifier.padding(top = 4.dp),
            )
            Slider(
                value = radiusMeters.toFloat(),
                onValueChange = { radiusMeters = PlaceRadiusFormatter.clampMeters(it.toDouble()) },
                valueRange = 25f..800f,
            )
            androidx.compose.foundation.layout.Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text("Show coordinates", style = MaterialTheme.typography.bodyMedium)
                Switch(checked = showAdvanced, onCheckedChange = { showAdvanced = it })
            }
            if (showAdvanced && hasPoint) {
                Text(
                    "%.5f, %.5f".format(lat, lng),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Button(
                onClick = {
                    if (!hasPoint || name.isBlank()) return@Button
                    scope.launch {
                        container.repository.savePlace(
                            PlaceEntity(
                                name = name.trim(),
                                formattedAddress = selectedAddress.ifBlank { query }.trim(),
                                latitude = lat,
                                longitude = lng,
                                radiusMeters = radiusMeters,
                            ),
                        )
                        onSaved()
                        onDismiss()
                    }
                },
                enabled = hasPoint && name.isNotBlank(),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 16.dp),
            ) { Text("Save place") }
        }
    }
}