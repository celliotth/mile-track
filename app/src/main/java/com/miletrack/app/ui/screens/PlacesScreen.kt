package com.miletrack.app.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBars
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
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.BottomSheetScaffold
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SmallFloatingActionButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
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
import com.miletrack.app.data.local.PlaceEntity
import com.miletrack.app.domain.geocode.GeocodeResult
import com.miletrack.app.domain.places.PlaceRadiusFormatter
import com.miletrack.app.map.MapLocationHelper
import com.miletrack.app.map.OsmdroidMapView
import com.miletrack.app.ui.LocalAppContainer
import com.miletrack.app.ui.LocalBottomBarInset
import com.miletrack.app.ui.components.GeocodeSuggestionList
import com.miletrack.app.ui.components.MapStatusBarScrim
import com.miletrack.app.ui.health.RefreshPermissionHealthOnResume
import com.miletrack.app.ui.places.AddPlaceSheet
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.osmdroid.util.GeoPoint

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PlacesScreen() {
    val container = LocalAppContainer.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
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

    fun jumpTo(lat: Double, lon: Double, zoom: Double = 15.0) {
        mapCenter = GeoPoint(lat, lon)
        mapZoom = zoom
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

    val fabColor = MaterialTheme.colorScheme.primaryContainer
    val fabContentColor = MaterialTheme.colorScheme.onPrimaryContainer
    val bottomBarInset = LocalBottomBarInset.current
    val sheetPeekHeight = 88.dp + bottomBarInset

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
                        "No saved places yet. Tap + or long-press the map to add Home, Office, or client sites.",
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
                            PlaceRow(place, settings.useMetric) {
                                jumpTo(place.latitude, place.longitude, 16.0)
                            }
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
                userLocation = userLocation,
                centerOn = mapCenter,
                zoomLevel = mapZoom,
                fitPlacesBounds = places.isNotEmpty() && mapCenter == null,
                clipMapToRoundedRect = false,
                onLongPress = { point ->
                    draftLat = point.latitude
                    draftLng = point.longitude
                    showAdd = true
                },
            )

            TopAppBar(
                title = { Text("Places") },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = Color.Transparent,
                    scrolledContainerColor = MaterialTheme.colorScheme.surface.copy(alpha = 0.92f),
                    titleContentColor = MaterialTheme.colorScheme.onSurface,
                ),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.statusBars),
                windowInsets = WindowInsets(0, 0, 0, 0),
            )

            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .padding(top = 64.dp, start = 16.dp, end = 16.dp)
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
                                IconButton(onClick = {
                                    searchQuery = ""
                                    searchSuggestions = emptyList()
                                }) {
                                    Icon(Icons.Default.Close, contentDescription = "Clear")
                                }
                            }
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                focusManager.clearFocus()
                                val first = searchSuggestions.firstOrNull()
                                if (first != null) {
                                    jumpTo(first.latitude, first.longitude, 16.0)
                                    searchQuery = first.label
                                    searchSuggestions = emptyList()
                                }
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
                            onPick = { hit ->
                                jumpTo(hit.latitude, hit.longitude, 16.0)
                                searchQuery = hit.label
                                searchSuggestions = emptyList()
                                focusManager.clearFocus()
                            },
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        )
                    }
                }
            }

            Column(
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.End,
            ) {
                SmallFloatingActionButton(
                    onClick = {
                        scope.launch {
                            val loc = MapLocationHelper.lastKnownGeoPoint(context) ?: return@launch
                            userLocation = loc
                            jumpTo(loc.latitude, loc.longitude, 15.0)
                        }
                    },
                    containerColor = fabColor,
                    contentColor = fabContentColor,
                ) {
                    Icon(Icons.Default.MyLocation, contentDescription = "My location")
                }
                FloatingActionButton(
                    onClick = { showAdd = true },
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
private fun PlaceRow(place: PlaceEntity, useMetric: Boolean, onTap: () -> Unit) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onTap),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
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