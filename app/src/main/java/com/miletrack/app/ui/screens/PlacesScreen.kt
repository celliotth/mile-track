package com.miletrack.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Place
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetScaffoldState
import androidx.compose.material3.rememberStandardBottomSheetState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import com.miletrack.app.data.geocode.AddressGeocoder
import com.miletrack.app.data.local.PlaceEntity
import com.miletrack.app.domain.geocode.GeocodeResult
import com.miletrack.app.data.settings.MapCameraPreferencesRepository
import com.miletrack.app.domain.map.MapRecenterPolicy
import com.miletrack.app.domain.places.PlacePrefillFields
import com.miletrack.app.domain.places.PlacePrefillMapper
import com.miletrack.app.domain.places.PlaceRadiusFormatter
import com.miletrack.app.map.MapLocationHelper
import com.miletrack.app.map.MapPinPreview
import com.miletrack.app.map.OsmdroidMapView
import com.miletrack.app.ui.LocalAppContainer
import com.miletrack.app.ui.LocalBottomBarInset
import com.miletrack.app.ui.components.GeocodeSuggestionList
import com.miletrack.app.ui.components.MapStatusBarScrim
import com.miletrack.app.ui.health.RefreshPermissionHealthOnResume
import com.miletrack.app.ui.navigation.launchMapDirections
import com.miletrack.app.ui.places.AddPlaceSheet
import com.miletrack.app.ui.places.PlacesSaveCandidateCard
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.osmdroid.util.GeoPoint

private data class BootMapCamera(val center: GeoPoint, val zoom: Double)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlacesScreen() {
    val container = LocalAppContainer.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val geocoder = remember { AddressGeocoder(context) }
    val settings by container.settingsRepository.settings.collectAsState(
        initial = com.miletrack.app.data.settings.UserSettings(),
    )
    val places by container.repository.places.collectAsState(initial = emptyList())
    val mapCameraRepo = container.mapCameraPreferencesRepository
    val bootCamera = remember {
        val saved = mapCameraRepo.readBlocking()
        val fused = MapLocationHelper.lastKnownGeoPointBlocking(context)
        val center = when {
            saved != null -> saved.toGeoPoint()
            fused != null -> fused
            else -> GeoPoint(39.5, -98.35)
        }
        val zoom = saved?.zoom ?: MapCameraPreferencesRepository.DEFAULT_ZOOM
        BootMapCamera(center, zoom)
    }
    var showAdd by remember { mutableStateOf(false) }
    var editingPlace by remember { mutableStateOf<PlaceEntity?>(null) }
    var deletingPlace by remember { mutableStateOf<PlaceEntity?>(null) }
    var draftName by remember { mutableStateOf("") }
    var draftAddress by remember { mutableStateOf("") }
    var draftLat by remember { mutableStateOf<Double?>(null) }
    var draftLng by remember { mutableStateOf<Double?>(null) }
    var saveCandidate by remember { mutableStateOf<PlacePrefillFields?>(null) }
    var userLocation by remember { mutableStateOf<GeoPoint?>(null) }
    var mapCenter by remember { mutableStateOf<GeoPoint?>(null) }
    var mapZoom by remember { mutableStateOf(bootCamera.zoom) }
    var animateCamera by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var searchSuggestions by remember { mutableStateOf<List<GeocodeResult>>(emptyList()) }
    var searchJob by remember { mutableStateOf<Job?>(null) }

    val sheetState = rememberStandardBottomSheetState(
        initialValue = SheetValue.PartiallyExpanded,
        skipHiddenState = true,
    )
    val scaffoldState = rememberBottomSheetScaffoldState(bottomSheetState = sheetState)

    RefreshPermissionHealthOnResume(container.permissionHealthMonitor)

    LaunchedEffect(Unit) {
        val fresh = MapLocationHelper.lastKnownGeoPoint(context)
        userLocation = fresh
        val shownCenter = mapCenter ?: bootCamera.center
        if (fresh != null) {
            if (MapRecenterPolicy.shouldRecenter(
                    shownCenter.latitude,
                    shownCenter.longitude,
                    fresh.latitude,
                    fresh.longitude,
                )
            ) {
                mapCenter = fresh
                mapZoom = MapCameraPreferencesRepository.DEFAULT_ZOOM
                animateCamera = false
            }
            mapCameraRepo.save(
                (mapCenter ?: fresh).latitude,
                (mapCenter ?: fresh).longitude,
                mapZoom,
            )
        }
    }

    fun clearSaveCandidate() {
        saveCandidate = null
    }

    fun clearSearch() {
        searchQuery = ""
        searchSuggestions = emptyList()
        searchJob?.cancel()
        clearSaveCandidate()
    }

    fun commitSearchPick(hit: GeocodeResult) {
        val prefill = PlacePrefillMapper.fromSearchResult(hit)
        saveCandidate = prefill
        searchQuery = hit.label
        searchSuggestions = emptyList()
        mapCenter = GeoPoint(prefill.latitude, prefill.longitude)
        mapZoom = PlacePrefillMapper.SEARCH_RESULT_ZOOM
        animateCamera = true
        focusManager.clearFocus()
    }

    fun jumpTo(lat: Double, lon: Double, zoom: Double = 15.0, animate: Boolean = true) {
        mapCenter = GeoPoint(lat, lon)
        mapZoom = zoom
        animateCamera = animate
        scope.launch {
            mapCameraRepo.save(lat, lon, zoom)
        }
    }

    fun searchBias(): Pair<Double?, Double?> {
        val center = mapCenter ?: userLocation
        return center?.latitude to center?.longitude
    }

    fun runSearch(text: String) {
        if (text.length < 3) {
            searchSuggestions = emptyList()
            return
        }
        searchJob?.cancel()
        val (biasLat, biasLon) = searchBias()
        searchJob = scope.launch {
            searchSuggestions = container.addressSearchService.search(
                query = text,
                biasLat = biasLat,
                biasLon = biasLon,
                maxResults = 8,
            )
        }
    }

    fun openAddFromCandidate(candidate: PlacePrefillFields) {
        draftName = candidate.name
        draftAddress = candidate.formattedAddress
        draftLat = candidate.latitude
        draftLng = candidate.longitude
        showAdd = true
    }

    val fabColor = MaterialTheme.colorScheme.primaryContainer
    val fabContentColor = MaterialTheme.colorScheme.onPrimaryContainer
    val bottomBarInset = LocalBottomBarInset.current
    val sheetPeekHeight = 88.dp + bottomBarInset
    val draftPin = saveCandidate?.let {
        MapPinPreview(it.latitude, it.longitude, isDraft = true)
    }

    BottomSheetScaffold(
        modifier = Modifier.fillMaxSize(),
        scaffoldState = scaffoldState,
        sheetPeekHeight = sheetPeekHeight,
        sheetShape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
        sheetContainerColor = MaterialTheme.colorScheme.surface,
        sheetDragHandle = { BottomSheetDefaults.DragHandle() },
        sheetContent = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                if (places.isEmpty()) {
                    Text(
                        "No saved places yet. Search, long-press the map, or tap + to add Home, Office, or client sites.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Text(
                        "${places.size} saved place${if (places.size == 1) "" else "s"}",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(bottom = 4.dp),
                    )
                    LazyColumn(
                        contentPadding = PaddingValues(bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(places, key = { it.id }) { place ->
                            PlaceRow(
                                place = place,
                                useMetric = settings.useMetric,
                                onTap = {
                                    clearSaveCandidate()
                                    jumpTo(place.latitude, place.longitude, 16.0)
                                },
                                onDirections = {
                                    context.launchMapDirections(
                                        place.latitude,
                                        place.longitude,
                                        label = place.name,
                                        address = place.displayAddress(),
                                    )
                                },
                                onEdit = {
                                    clearSaveCandidate()
                                    editingPlace = place
                                    showAdd = true
                                },
                                onDelete = { deletingPlace = place },
                            )
                        }
                    }
                }
            }
        },
        containerColor = Color.Transparent,
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(bottom = innerPadding.calculateBottomPadding()),
        ) {
            MapStatusBarScrim(modifier = Modifier.align(Alignment.TopCenter))

            OsmdroidMapView(
                modifier = Modifier.fillMaxSize(),
                mapInstanceKey = "places-main",
                places = places,
                pin = draftPin,
                userLocation = userLocation,
                centerOn = mapCenter,
                zoomLevel = mapZoom,
                initialCenter = bootCamera.center,
                initialZoom = bootCamera.zoom,
                animateCamera = animateCamera,
                followUserLocation = false,
                fitPlacesBounds = false,
                clipMapToRoundedRect = false,
                onLongPress = { point ->
                    scope.launch {
                        val address = geocoder.resolve(point.latitude, point.longitude)
                        val prefill = PlacePrefillMapper.fromReverseGeocodedPoint(
                            point.latitude,
                            point.longitude,
                            address,
                        )
                        saveCandidate = prefill
                        mapCenter = GeoPoint(prefill.latitude, prefill.longitude)
                        mapZoom = PlacePrefillMapper.SEARCH_RESULT_ZOOM
                        animateCamera = true
                        searchSuggestions = emptyList()
                        focusManager.clearFocus()
                    }
                },
            )

            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .padding(top = 12.dp, start = 16.dp, end = 16.dp)
                    .fillMaxWidth(),
            ) {
                Surface(
                    tonalElevation = 6.dp,
                    shadowElevation = 4.dp,
                    shape = RoundedCornerShape(28.dp),
                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.96f),
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { text ->
                            searchQuery = text
                            searchJob?.cancel()
                            if (text.length < 3) {
                                searchSuggestions = emptyList()
                                if (searchQuery.isEmpty()) {
                                    clearSaveCandidate()
                                }
                                return@OutlinedTextField
                            }
                            searchJob = scope.launch {
                                delay(400)
                                runSearch(text)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("Search an address or business") },
                        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                        trailingIcon = {
                            if (searchQuery.isNotEmpty()) {
                                IconButton(onClick = { clearSearch() }) {
                                    Icon(Icons.Default.Close, contentDescription = "Clear")
                                }
                            }
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                focusManager.clearFocus()
                                searchSuggestions.firstOrNull()?.let { commitSearchPick(it) }
                            },
                        ),
                    )
                }
                if (searchSuggestions.isNotEmpty()) {
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        shape = RoundedCornerShape(16.dp),
                        tonalElevation = 4.dp,
                        shadowElevation = 2.dp,
                    ) {
                        GeocodeSuggestionList(
                            suggestions = searchSuggestions,
                            useMetric = settings.useMetric,
                            onPick = { hit -> commitSearchPick(hit) },
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        )
                    }
                }
            }

            saveCandidate?.let { candidate ->
                PlacesSaveCandidateCard(
                    candidate = candidate,
                    onSaveAsPlace = { openAddFromCandidate(candidate) },
                    onDirections = {
                        context.launchMapDirections(
                            candidate.latitude,
                            candidate.longitude,
                            label = candidate.name,
                            address = candidate.formattedAddress,
                        )
                    },
                    onDismiss = { clearSaveCandidate() },
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                )
            }

            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = if (saveCandidate != null) 140.dp else 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.End,
            ) {
                FloatingActionButton(
                    onClick = {
                        scope.launch {
                            val loc = MapLocationHelper.lastKnownGeoPoint(context) ?: return@launch
                            userLocation = loc
                            clearSaveCandidate()
                            jumpTo(loc.latitude, loc.longitude, 15.0, animate = true)
                        }
                    },
                    containerColor = fabColor,
                    contentColor = fabContentColor,
                ) {
                    Icon(Icons.Default.MyLocation, contentDescription = "My location")
                }
                FloatingActionButton(
                    onClick = {
                        clearSaveCandidate()
                        draftName = ""
                        draftAddress = ""
                        draftLat = null
                        draftLng = null
                        showAdd = true
                    },
                    containerColor = fabColor,
                    contentColor = fabContentColor,
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Add place")
                }
            }
        }
    }

    AddPlaceSheet(
        visible = showAdd,
        initialName = draftName,
        initialAddress = draftAddress,
        initialLat = draftLat,
        initialLng = draftLng,
        editingPlace = editingPlace,
        onDismiss = {
            showAdd = false
            editingPlace = null
            draftName = ""
            draftAddress = ""
            draftLat = null
            draftLng = null
        },
        onSaved = {
            showAdd = false
            editingPlace = null
            draftName = ""
            draftAddress = ""
            draftLat = null
            draftLng = null
            clearSaveCandidate()
        },
    )

    deletingPlace?.let { place ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { deletingPlace = null },
            title = { Text("Delete ${place.name}?") },
            text = { Text("Trips already recorded stay as they are. Rules for this place are removed.") },
            confirmButton = {
                androidx.compose.material3.TextButton(
                    onClick = {
                        deletingPlace = null
                        scope.launch { container.repository.deletePlace(place) }
                    },
                ) { Text("Delete") }
            },
            dismissButton = {
                androidx.compose.material3.TextButton(onClick = { deletingPlace = null }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun PlaceRow(
    place: PlaceEntity,
    useMetric: Boolean,
    onTap: () -> Unit,
    onDirections: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    com.miletrack.app.ui.components.GlassCard(contentPadding = 0.dp) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onTap)
                .padding(start = 14.dp, end = 4.dp, top = 14.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            com.miletrack.app.ui.components.IconBadge(Icons.Default.Place, MaterialTheme.colorScheme.primary, size = 40.dp)
            Column(modifier = Modifier.weight(1f).padding(start = 12.dp)) {
                Text(place.name, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(place.displayAddress(), style = MaterialTheme.typography.bodyMedium)
                if (place.organization.isNotBlank()) {
                    Text(place.organization, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(
                    "Radius: ${PlaceRadiusFormatter.sliderLabel(place.radiusMeters, useMetric)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Default.MoreVert, contentDescription = "Place actions")
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    DropdownMenuItem(
                        text = { Text("Edit") },
                        onClick = {
                            menuOpen = false
                            onEdit()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Delete") },
                        onClick = {
                            menuOpen = false
                            onDelete()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Directions") },
                        onClick = {
                            menuOpen = false
                            onDirections()
                        },
                    )
                }
            }
        }
    }
}