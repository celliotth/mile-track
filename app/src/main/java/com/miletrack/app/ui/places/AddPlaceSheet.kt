package com.miletrack.app.ui.places

import android.Manifest
import android.content.pm.PackageManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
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
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.miletrack.app.data.local.PlaceEntity
import com.miletrack.app.domain.geocode.GeocodeKind
import com.miletrack.app.domain.geocode.GeocodeResult
import com.miletrack.app.ui.components.FIELD_SHAPE
import com.miletrack.app.ui.components.GeocodeSuggestionList
import com.miletrack.app.ui.components.LabeledField
import com.miletrack.app.domain.places.PlaceLocationSource
import com.miletrack.app.domain.model.DriveCategory
import com.miletrack.app.domain.places.PlaceRadiusFormatter
import com.miletrack.app.domain.places.PlaceRadiusPreset
import com.miletrack.app.domain.places.PlaceSearchSelectionReducer
import com.miletrack.app.domain.places.PlaceSearchSelectionState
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
    /** When set, the sheet edits this place instead of adding a new one. */
    editingPlace: PlaceEntity? = null,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
) {
    if (!visible) return
    val container = LocalAppContainer.current
    val settings by container.settingsRepository.settings.collectAsState(
        initial = com.miletrack.app.data.settings.UserSettings(),
    )
    val isPro = com.miletrack.app.ui.settings.rememberIsPro()
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var name by remember { mutableStateOf(initialName) }
    var organization by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(DriveCategory.UNCLASSIFIED) }
    var selection by remember { mutableStateOf(PlaceSearchSelectionState()) }
    var radiusPreset by remember { mutableStateOf(PlaceRadiusPreset.MEDIUM) }
    var radiusMeters by remember {
        mutableDoubleStateOf(PlaceRadiusPreset.MEDIUM.defaultMeters() ?: 200.0)
    }
    var suggestions by remember { mutableStateOf<List<GeocodeResult>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var searchAttempted by remember { mutableStateOf(false) }
    var showAdvanced by remember { mutableStateOf(false) }
    var mapZoom by remember { mutableDoubleStateOf(15.0) }
    var mapEpoch by remember { mutableIntStateOf(0) }
    var userLocation by remember { mutableStateOf<GeoPoint?>(null) }
    var searchJob by remember { mutableStateOf<Job?>(null) }
    var saveAttempted by remember { mutableStateOf(false) }

    val lat = selection.latitude
    val lng = selection.longitude
    val hasCommittedPoint = selection.hasCommittedPoint

    fun applyResult(hit: GeocodeResult) {
        searchJob?.cancel()
        selection = PlaceSearchSelectionReducer.applySearchResult(selection, hit)
        if (name.isBlank() && hit.kind == GeocodeKind.BUSINESS && hit.title.isNotBlank()) {
            name = hit.title
        }
        suggestions = emptyList()
        searchAttempted = false
        searching = false
        mapZoom = 16.0
        mapEpoch++
        focusManager.clearFocus()
    }

    fun searchBias(): Pair<Double?, Double?> {
        val lat = selection.latitude
        val lng = selection.longitude
        if (lat != null && lng != null) return lat to lng
        return userLocation?.latitude to userLocation?.longitude
    }

    fun runSearch(text: String) {
        if (selection.searchLocked) return
        if (text.length < 3) {
            suggestions = emptyList()
            searchAttempted = false
            return
        }
        searchJob?.cancel()
        val (biasLat, biasLon) = searchBias()
        searchJob = scope.launch {
            searching = true
            searchAttempted = true
            suggestions = container.addressSearchService.search(
                query = text,
                biasLat = biasLat,
                biasLon = biasLon,
                maxResults = 8,
            )
            searching = false
        }
    }

    LaunchedEffect(visible, initialName, initialAddress, initialLat, initialLng, editingPlace) {
        if (!visible) return@LaunchedEffect
        userLocation = MapLocationHelper.lastKnownGeoPoint(context)
        if (editingPlace != null) {
            name = editingPlace.name
            organization = editingPlace.organization
            category = editingPlace.category
            selection = PlaceSearchSelectionState(
                query = editingPlace.displayAddress(),
                formattedAddress = editingPlace.formattedAddress,
                latitude = editingPlace.latitude,
                longitude = editingPlace.longitude,
                locationSource = PlaceLocationSource.MAP_PIN,
                searchLocked = true,
            )
            radiusPreset = PlaceRadiusPreset.fromMeters(editingPlace.radiusMeters)
            radiusMeters = editingPlace.radiusMeters
            mapZoom = 16.0
            mapEpoch++
            suggestions = emptyList()
            searchAttempted = false
            saveAttempted = false
            return@LaunchedEffect
        }
        name = initialName
        selection = when {
            initialLat != null && initialLng != null -> PlaceSearchSelectionState(
                query = initialAddress.ifBlank { initialName },
                formattedAddress = initialAddress.ifBlank { initialName },
                latitude = initialLat,
                longitude = initialLng,
                locationSource = PlaceLocationSource.MAP_PIN,
                searchLocked = true,
            )
            initialAddress.isNotBlank() -> PlaceSearchSelectionState(query = initialAddress)
            else -> PlaceSearchSelectionState()
        }
        mapZoom = if (initialLat != null && initialLng != null) 16.0 else 15.0
        mapEpoch++
        suggestions = emptyList()
        searchAttempted = false
        saveAttempted = false
        if (initialAddress.length >= 3 && initialLat == null && !selection.searchLocked) {
            runSearch(initialAddress)
        }
    }

    LaunchedEffect(selection.query, selection.searchLocked) {
        searchJob?.cancel()
        if (!PlaceSearchSelectionReducer.shouldRunDebouncedSearch(selection, selection.query.length)) {
            if (selection.searchLocked) {
                suggestions = emptyList()
                searchAttempted = false
            }
            return@LaunchedEffect
        }
        searchJob = scope.launch {
            delay(400)
            if (!selection.searchLocked) {
                runSearch(selection.query)
            }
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
            Text(if (editingPlace != null) "Edit place" else "New place", style = MaterialTheme.typography.headlineSmall)
            LabeledField("Name", Modifier.padding(top = 16.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    placeholder = { Text("Home, Office, …") },
                    singleLine = true,
                    shape = FIELD_SHAPE,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            LabeledField("Address", Modifier.padding(top = 20.dp)) { OutlinedTextField(
                value = selection.query,
                onValueChange = { text ->
                    selection = PlaceSearchSelectionReducer.onQueryEdited(selection, text)
                    searchAttempted = false
                },
                placeholder = { Text("Search an address or business") },
                shape = FIELD_SHAPE,
                modifier = Modifier.fillMaxWidth(),
                singleLine = false,
                maxLines = 3,
                trailingIcon = {
                    when {
                        selection.searchLocked && hasCommittedPoint ->
                            Icon(Icons.Default.Check, contentDescription = "Address selected")
                        else -> IconButtonSearch { runSearch(selection.query) }
                    }
                },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(
                    onSearch = {
                        if (!selection.searchLocked) runSearch(selection.query)
                    },
                ),
                // Says something only when there is something to say; a picked address has its check mark.
                supportingText = when {
                    searching -> { { Text("Searching…") } }
                    PlaceSearchSelectionReducer.shouldShowNoResults(
                        selection,
                        searchAttempted,
                        suggestions.isEmpty(),
                        selection.query.length,
                    ) -> { { Text("Nothing found. Try a shorter name, or check your internet connection.") } }
                    else -> null
                },
            ) }

            if (searching) {
                CircularProgressIndicator(modifier = Modifier.padding(vertical = 8.dp))
            } else if (!selection.searchLocked && suggestions.isNotEmpty()) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceVariant,
                ) {
                    GeocodeSuggestionList(
                        suggestions = suggestions,
                        useMetric = settings.useMetric,
                        onPick = { applyResult(it) },
                        modifier = Modifier.padding(8.dp),
                    )
                }
            }

            OutlinedButton(
                onClick = {
                    scope.launch {
                        val loc = MapLocationHelper.lastKnownGeoPoint(context)
                            ?: return@launch
                        userLocation = loc
                        val geocoder = com.miletrack.app.data.geocode.AddressGeocoder(context)
                        val address = geocoder.resolve(loc.latitude, loc.longitude)
                        selection = PlaceSearchSelectionReducer.applyCurrentLocation(
                            selection,
                            loc.latitude,
                            loc.longitude,
                            address,
                        )
                        mapZoom = 15.0
                        mapEpoch++
                        suggestions = emptyList()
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
                pin = if (hasCommittedPoint && lat != null && lng != null) {
                    MapPinPreview(lat, lng, radiusMeters)
                } else {
                    null
                },
                userLocation = userLocation,
                centerOn = if (hasCommittedPoint && lat != null && lng != null) {
                    GeoPoint(lat, lng)
                } else {
                    userLocation
                },
                zoomLevel = mapZoom,
                onLongPress = { point ->
                    scope.launch {
                        val address = com.miletrack.app.data.geocode.AddressGeocoder(context)
                            .resolve(point.latitude, point.longitude)
                        selection = PlaceSearchSelectionReducer.applyMapPin(
                            selection,
                            point.latitude,
                            point.longitude,
                            address,
                        )
                        mapZoom = 16.0
                        mapEpoch++
                        suggestions = emptyList()
                    }
                },
            )
            Text(
                "Long-press the map to move the pin.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            LabeledField("Organization or client", Modifier.padding(top = 20.dp)) {
                OutlinedTextField(
                    value = organization,
                    onValueChange = { organization = it },
                    placeholder = { Text("Optional") },
                    supportingText = { Text("Added to every trip to or from here") },
                    singleLine = true,
                    shape = FIELD_SHAPE,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            Text("Trips here are usually", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 20.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    DriveCategory.UNCLASSIFIED,
                    DriveCategory.BUSINESS,
                    DriveCategory.PERSONAL,
                    DriveCategory.VOLUNTEER,
                ).forEach { choice ->
                    FilterChip(
                        selected = category == choice,
                        enabled = isPro,
                        onClick = { category = choice },
                        label = { Text(if (choice == DriveCategory.UNCLASSIFIED) "Not set" else choice.label) },
                    )
                }
            }
            if (!isPro) {
                com.miletrack.app.ui.settings.ProUpsellCard(
                    "Mark a place as Business, Personal or Volunteer, and its trips come marked for you to confirm.",
                    Modifier.padding(vertical = 8.dp),
                )
            } else Text(
                "You still confirm each trip under Review.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 8.dp),
            )
            Text("How close counts as here", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.padding(top = 20.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                PlaceRadiusPreset.entries.forEach { preset ->
                    FilterChip(
                        selected = radiusPreset == preset,
                        onClick = {
                            radiusPreset = preset
                            preset.defaultMeters()?.let { radiusMeters = it }
                            mapEpoch++
                        },
                        label = { Text(PlaceRadiusFormatter.presetChipLabel(preset, settings.useMetric)) },
                    )
                }
            }
            if (radiusPreset == PlaceRadiusPreset.CUSTOM) {
                Text(
                    PlaceRadiusFormatter.sliderLabel(radiusMeters, settings.useMetric),
                    modifier = Modifier.padding(top = 8.dp),
                    style = MaterialTheme.typography.bodyMedium,
                )
                Slider(
                    value = radiusMeters.toFloat(),
                    onValueChange = {
                        radiusMeters = PlaceRadiusFormatter.clampMeters(it.toDouble())
                        mapEpoch++
                    },
                    valueRange = 25f..800f,
                )
            }
            androidx.compose.foundation.layout.Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            ) {
                Text("Show coordinates", style = MaterialTheme.typography.bodyLarge)
                Switch(checked = showAdvanced, onCheckedChange = { showAdvanced = it })
            }
            if (showAdvanced && hasCommittedPoint && lat != null && lng != null) {
                Text(
                    "%.5f, %.5f".format(lat, lng),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            val saveReason = selection.saveBlockedReason
            if (saveAttempted && saveReason != null) {
                Text(
                    saveReason,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            Button(
                onClick = {
                    saveAttempted = true
                    if (!hasCommittedPoint || name.isBlank() || lat == null || lng == null) return@Button
                    scope.launch {
                        val place = PlaceEntity(
                            id = editingPlace?.id ?: 0,
                            name = name.trim(),
                            formattedAddress = selection.formattedAddress.ifBlank { selection.query }.trim(),
                            latitude = lat,
                            longitude = lng,
                            radiusMeters = radiusMeters,
                            organization = organization.trim(),
                            category = category,
                        )
                        if (editingPlace != null) {
                            container.repository.updatePlace(place)
                        } else {
                            container.repository.savePlace(place)
                        }
                        onSaved()
                        onDismiss()
                    }
                },
                enabled = hasCommittedPoint && name.isNotBlank(),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 16.dp)
                    .height(56.dp),
            ) { Text("Save place", style = MaterialTheme.typography.titleMedium) }
            Spacer(modifier = Modifier.height(48.dp))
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