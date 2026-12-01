package com.miletrack.app.ui.places

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.google.android.gms.location.LocationServices
import com.miletrack.app.data.local.PlaceEntity
import com.miletrack.app.domain.geocode.GeocodeResult
import com.miletrack.app.domain.places.PlaceRadiusFormatter
import com.miletrack.app.domain.places.PlaceRadiusPreset
import com.miletrack.app.map.MapLocationHelper
import com.miletrack.app.map.MapPinPreview
import com.miletrack.app.map.OsmdroidMapView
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
    val focusManager = LocalFocusManager.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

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
    var searchAttempted by remember { mutableStateOf(false) }
    var showAdvanced by remember { mutableStateOf(false) }
    var mapZoom by remember { mutableDoubleStateOf(15.0) }
    var mapEpoch by remember { mutableIntStateOf(0) }
    var userLocation by remember { mutableStateOf<GeoPoint?>(null) }
    var searchJob by remember { mutableStateOf<Job?>(null) }

    fun applyResult(hit: GeocodeResult) {
        selectedAddress = hit.label
        query = hit.label
        lat = hit.latitude
        lng = hit.longitude
        hasPoint = true
        mapZoom = 16.0
        mapEpoch++
        suggestions = emptyList()
        focusManager.clearFocus()
    }

    fun runSearch(text: String) {
        if (text.length < 3) {
            suggestions = emptyList()
            searchAttempted = false
            return
        }
        searchJob?.cancel()
        searchJob = scope.launch {
            searching = true
            searchAttempted = true
            suggestions = container.addressSearchService.search(text)
            searching = false
        }
    }

    LaunchedEffect(Unit) {
        val loc = MapLocationHelper.lastKnownGeoPoint(context)
        userLocation = loc
        if (!hasPoint && loc != null) {
            lat = loc.latitude
            lng = loc.longitude
            hasPoint = true
        }
        if (initialAddress.length >= 3) {
            runSearch(initialAddress)
        }
    }

    LaunchedEffect(query) {
        searchJob?.cancel()
        if (query.length < 3) {
            suggestions = emptyList()
            return@LaunchedEffect
        }
        searchJob = scope.launch {
            delay(450)
            runSearch(query)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        tonalElevation = 0.dp,
        scrimColor = MaterialTheme.colorScheme.scrim.copy(alpha = 0.45f),
    ) {
        Column(
            modifier = Modifier
                .navigationBarsPadding()
                .imePadding()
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
                    searchAttempted = false
                },
                label = { Text("Search address or place name") },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                singleLine = false,
                maxLines = 3,
                trailingIcon = {
                    IconButtonSearch { runSearch(query) }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { runSearch(query) }),
                supportingText = {
                    when {
                        searching -> Text("Searching…")
                        searchAttempted && suggestions.isEmpty() && query.length >= 3 ->
                            Text("No results — try a shorter place name or check network for OpenStreetMap fallback")
                        else -> Text("On-device geocoder, then OpenStreetMap (no API key)")
                    }
                },
            )

            if (searching) {
                CircularProgressIndicator(modifier = Modifier.padding(vertical = 8.dp))
            } else if (suggestions.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp)
                        .background(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.shapes.medium)
                        .padding(8.dp),
                ) {
                    suggestions.forEach { hit ->
                        Text(
                            hit.label,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { applyResult(hit) }
                                .padding(vertical = 10.dp),
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
            }

            OutlinedButton(
                onClick = {
                    scope.launch {
                        val loc = MapLocationHelper.lastKnownGeoPoint(context)
                            ?: return@launch
                        lat = loc.latitude
                        lng = loc.longitude
                        hasPoint = true
                        userLocation = loc
                        mapZoom = 15.0
                        mapEpoch++
                        val geocoder = com.miletrack.app.data.geocode.AddressGeocoder(context)
                        selectedAddress = geocoder.resolve(loc.latitude, loc.longitude)
                        query = selectedAddress
                    }
                },
                modifier = Modifier.padding(top = 8.dp),
            ) {
                Icon(Icons.Default.MyLocation, contentDescription = null)
                Text("Use current location", modifier = Modifier.padding(start = 8.dp))
            }

            OsmdroidMapView(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(200.dp)
                    .padding(vertical = 12.dp),
                mapInstanceKey = "add-place-sheet-${mapEpoch}",
                pin = if (hasPoint) {
                    MapPinPreview(lat, lng, radiusMeters)
                } else {
                    null
                },
                userLocation = userLocation,
                centerOn = if (hasPoint) GeoPoint(lat, lng) else userLocation,
                zoomLevel = mapZoom,
                onLongPress = { point ->
                    lat = point.latitude
                    lng = point.longitude
                    hasPoint = true
                    mapEpoch++
                    scope.launch {
                        selectedAddress = com.miletrack.app.data.geocode.AddressGeocoder(context)
                            .resolve(point.latitude, point.longitude)
                        query = selectedAddress
                    }
                },
            )
            Text(
                "Long-press map to move pin · circle shows arrival radius",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Text("Arrival radius", style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(top = 12.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PlaceRadiusPreset.entries.forEach { preset ->
                    FilterChip(
                        selected = radiusMeters == preset.meters,
                        onClick = {
                            radiusMeters = preset.meters
                            mapEpoch++
                        },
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
                onValueChange = {
                    radiusMeters = PlaceRadiusFormatter.clampMeters(it.toDouble())
                    mapEpoch++
                },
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

@Composable
private fun IconButtonSearch(onSearch: () -> Unit) {
    Icon(
        Icons.Default.Search,
        contentDescription = "Search",
        modifier = Modifier
            .clickable(onClick = onSearch)
            .padding(8.dp),
    )
}