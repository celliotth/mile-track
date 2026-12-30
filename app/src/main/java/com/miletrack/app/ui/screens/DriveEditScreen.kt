package com.miletrack.app.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.miletrack.app.data.local.DriveEntity
import com.miletrack.app.data.settings.UserSettings
import com.miletrack.app.domain.miles.MilesSuggestion
import com.miletrack.app.domain.miles.TripPoint
import com.miletrack.app.domain.model.DriveCategory
import com.miletrack.app.map.OsmdroidMapView
import com.miletrack.app.map.RouteOverlay
import com.miletrack.app.tracking.TrackingNotificationHelper
import com.miletrack.app.ui.LocalAppContainer
import com.miletrack.app.ui.components.BackCrumb
import com.miletrack.app.ui.components.DateTimePickerField
import com.miletrack.app.ui.components.FIELD_SHAPE
import com.miletrack.app.ui.components.LabeledField
import androidx.compose.foundation.layout.navigationBarsPadding
import com.miletrack.app.ui.components.MileTrackScaffold
import com.miletrack.app.ui.components.MilesSuggestionCard
import com.miletrack.app.ui.components.TripAddressField
import com.miletrack.app.domain.time.SystemTimeZone
import com.miletrack.app.ui.places.AddPlaceSheet
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.Locale
import org.osmdroid.util.GeoPoint

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DriveEditScreen(driveId: Long?, onDone: () -> Unit) {
    val container = LocalAppContainer.current
    val scope = rememberCoroutineScope()
    var miles by remember { mutableStateOf("0") }
    var notes by remember { mutableStateOf("") }
    var organization by remember { mutableStateOf("") }
    var knownOrganizations by remember { mutableStateOf<List<String>>(emptyList()) }
    var startAddress by remember { mutableStateOf("") }
    var endAddress by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(DriveCategory.UNCLASSIFIED) }
    val zone = SystemTimeZone.currentZoneId()
    var startDateTime by remember { mutableStateOf(LocalDateTime.now().minusHours(1)) }
    var endDateTime by remember { mutableStateOf(LocalDateTime.now()) }
    var startLat by remember { mutableDoubleStateOf(0.0) }
    var startLng by remember { mutableDoubleStateOf(0.0) }
    var endLat by remember { mutableDoubleStateOf(0.0) }
    var endLng by remember { mutableDoubleStateOf(0.0) }
    var showSaveStartPlace by remember { mutableStateOf(false) }
    var showSaveEndPlace by remember { mutableStateOf(false) }
    var routePath by remember { mutableStateOf<List<GeoPoint>>(emptyList()) }
    var routePoints by remember { mutableStateOf<List<com.miletrack.app.domain.split.RoutePoint>>(emptyList()) }
    var showSplit by remember { mutableStateOf(false) }
    // Exact stored distance, so opening and saving a trip without touching Miles doesn't round it.
    var originalMiles by remember { mutableStateOf<Double?>(null) }
    /** The trip as it was opened, to leave what the user didn't touch exactly as recorded. */
    var original by remember { mutableStateOf<DriveEntity?>(null) }
    var suggestion by remember { mutableStateOf<MilesSuggestion?>(null) }
    var suggestionJob by remember { mutableStateOf<Job?>(null) }
    val appContext = LocalContext.current.applicationContext

    LaunchedEffect(Unit) {
        knownOrganizations = container.repository.distinctOrganizations()
    }

    LaunchedEffect(driveId) {
        if (driveId != null) {
            container.repository.getDrive(driveId)?.let { drive ->
                miles = formatMiles(drive.distanceMiles)
                originalMiles = drive.distanceMiles
                original = drive
                notes = drive.purposeNotes
                organization = drive.organization
                startAddress = drive.startAddress
                endAddress = drive.endAddress
                category = drive.category
                startLat = drive.startLatitude
                startLng = drive.startLongitude
                endLat = drive.endLatitude
                endLng = drive.endLongitude
                startDateTime = LocalDateTime.ofInstant(
                    java.time.Instant.ofEpochMilli(drive.startTimeMillis),
                    zone,
                )
                endDateTime = LocalDateTime.ofInstant(
                    java.time.Instant.ofEpochMilli(drive.endTimeMillis),
                    zone,
                )
            }
            val route = container.repository.getRoute(driveId)
            routePath = route.map { GeoPoint(it.latitude, it.longitude) }
            routePoints = route.map { com.miletrack.app.domain.split.RoutePoint(it.latitude, it.longitude, it.timestampMillis) }
        }
    }

    val savedPlaces by container.repository.places.collectAsState(initial = emptyList())
    val isPro = com.miletrack.app.ui.settings.rememberIsPro()
    val placeLabels = remember(savedPlaces) {
        savedPlaces.map {
            com.miletrack.app.domain.places.PlaceLabelCandidate(it.name, it.latitude, it.longitude, it.radiusMeters)
        }
    }
    val startPlaceName = com.miletrack.app.domain.places.SavedPlaceLabel.nameAt(startLat, startLng, placeLabels)
    val endPlaceName = com.miletrack.app.domain.places.SavedPlaceLabel.nameAt(endLat, endLng, placeLabels)

    val hasRoute = (startLat != 0.0 || startLng != 0.0) && (endLat != 0.0 || endLng != 0.0)

    val settings by container.settingsRepository.settings.collectAsState(initial = UserSettings())

    /** After an address was picked: work out what the miles should be, and offer that if it differs. */
    fun suggestMiles() {
        suggestionJob?.cancel()
        suggestion = null
        if ((startLat == 0.0 && startLng == 0.0) || (endLat == 0.0 && endLng == 0.0)) return
        val from = TripPoint(startLat, startLng)
        val to = TripPoint(endLat, endLng)
        suggestionJob = scope.launch {
            suggestion = container.repository.suggestMiles(driveId, from, to)
        }
    }

    MileTrackScaffold(
        title = if (driveId == null) "Add a trip" else "Trip detail",
        leading = { BackCrumb("Trips", onDone) },
        bottomBar = {
            // Stays in reach while the form scrolls. The buttons wrap to two rows with large text.
            androidx.compose.material3.Surface(color = MaterialTheme.colorScheme.surface, shadowElevation = 8.dp) {
                com.miletrack.app.ui.components.EvenButtonRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    spacing = 12.dp,
                ) {
                    if (driveId != null && com.miletrack.app.domain.split.TripSplit.canSplit(routePoints)) {
                        OutlinedButton(
                            onClick = { showSplit = true },
                            modifier = Modifier.height(56.dp),
                            colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onSurface),
                        ) { Text("Split trip", style = MaterialTheme.typography.titleMedium) }
                    }
                    Button(
                        modifier = Modifier.height(56.dp),
                        onClick = {
                            // On the main thread after saving too: going back to the list requires it.
                            scope.launch(Dispatchers.Main.immediate) {
                                val start = millisOf(startDateTime, zone, original?.startTimeMillis)
                                val end = millisOf(endDateTime, zone, original?.endTimeMillis)
                                val entity = DriveEntity(
                                    id = driveId ?: 0,
                                    startTimeMillis = start,
                                    endTimeMillis = end,
                                    startLatitude = startLat,
                                    startLongitude = startLng,
                                    endLatitude = endLat,
                                    endLongitude = endLng,
                                    startAddress = startAddress,
                                    endAddress = endAddress,
                                    distanceMiles = originalMiles
                                        ?.takeIf { miles == formatMiles(it) }
                                        ?: miles.toDoubleOrNull()
                                        ?: 0.0,
                                    category = category,
                                    purposeNotes = notes,
                                    organization = organization.trim(),
                                    isManual = driveId == null,
                                )
                                container.repository.upsertManual(entity)
                                if (driveId != null && category != DriveCategory.UNCLASSIFIED) {
                                    TrackingNotificationHelper.dismissDriveComplete(appContext, driveId)
                                }
                                onDone()
                            }
                        },
                    ) { Text(if (driveId == null) "Add trip" else "Save trip", style = MaterialTheme.typography.titleMedium) }
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (hasRoute) {
                OsmdroidMapView(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(200.dp),
                    route = RouteOverlay(startLat, startLng, endLat, endLng, routePath),
                )
            }
            val recorded = original?.milesRecorded?.let { formatMiles(it) }
            LabeledField("Category") {
                com.miletrack.app.ui.components.EvenButtonRow(Modifier.fillMaxWidth()) {
                    listOf(DriveCategory.PERSONAL, DriveCategory.BUSINESS, DriveCategory.VOLUNTEER).forEach { c ->
                        com.miletrack.app.ui.components.CategoryButton(
                            c,
                            // Tapping the picked one again puts the trip back under Review.
                            onClick = { category = if (category == c) DriveCategory.UNCLASSIFIED else c },
                            selected = category == c,
                        )
                    }
                }
            }
            val placeSuggestion = com.miletrack.app.domain.places.PlaceCategory
                .suggest(startLat, startLng, endLat, endLng, savedPlaces)
            if (isPro && placeSuggestion != null && category == DriveCategory.UNCLASSIFIED) {
                // Not filled in by itself: saving a note shouldn't confirm a category unseen.
                SuggestionChip(
                    onClick = { category = placeSuggestion.category },
                    label = { Text("Use ${placeSuggestion.category.label} (${placeSuggestion.placeName})") },
                )
            }
            LabeledField("Miles") { OutlinedTextField(
                miles,
                { miles = it },
                shape = FIELD_SHAPE,
                supportingText = if (recorded != null && recorded != miles) {
                    { Text("Recorded: $recorded") }
                } else {
                    null
                },
                modifier = Modifier.fillMaxWidth(),
            ) }
            DateTimePickerField(
                label = "Started",
                dateTime = startDateTime,
                onDateTimePicked = { startDateTime = it },
                modifier = Modifier.fillMaxWidth(),
                zoneId = zone,
            )
            TripAddressField(
                value = startAddress,
                label = startPlaceName?.let { "From · $it" } ?: "From",
                places = savedPlaces,
                near = nearPoint(startLat, startLng) ?: nearPoint(endLat, endLng),
                useMetric = settings.useMetric,
                onTextChange = { startAddress = it },
                onPick = { address, point ->
                    startAddress = address
                    startLat = point.latitude
                    startLng = point.longitude
                    suggestMiles()
                },
                modifier = Modifier.fillMaxWidth(),
            )
            if (hasRoute && startPlaceName == null) {
                OutlinedButton(onClick = { showSaveStartPlace = true }, modifier = Modifier) {
                    Text("Save start as place")
                }
            }
            DateTimePickerField(
                label = "Ended",
                dateTime = endDateTime,
                onDateTimePicked = { endDateTime = it },
                modifier = Modifier.fillMaxWidth(),
                zoneId = zone,
            )
            TripAddressField(
                value = endAddress,
                label = endPlaceName?.let { "To · $it" } ?: "To",
                places = savedPlaces,
                near = nearPoint(endLat, endLng) ?: nearPoint(startLat, startLng),
                useMetric = settings.useMetric,
                onTextChange = { endAddress = it },
                onPick = { address, point ->
                    endAddress = address
                    endLat = point.latitude
                    endLng = point.longitude
                    suggestMiles()
                },
                modifier = Modifier.fillMaxWidth(),
            )
            if (hasRoute && endPlaceName == null) {
                OutlinedButton(onClick = { showSaveEndPlace = true }) { Text("Save end as place") }
            }
            suggestion?.let { s ->
                val suggested = formatMiles(s.miles)
                if (suggested == miles) {
                    Text(
                        "The miles still fit the new address.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                } else {
                    MilesSuggestionCard(
                        suggestedMiles = suggested,
                        currentMiles = miles.ifBlank { "0" },
                        explanation = s.source.explanation,
                        start = TripPoint(startLat, startLng),
                        end = TripPoint(endLat, endLng),
                        onUse = {
                            miles = suggested
                            suggestion = null
                        },
                        onKeep = { suggestion = null },
                        modifier = Modifier.padding(vertical = 8.dp),
                    )
                }
            }
            LabeledField("Organization or client") {
                OutlinedTextField(
                    organization,
                    { organization = it },
                    placeholder = { Text("Optional") },
                    singleLine = true,
                    shape = FIELD_SHAPE,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            val orgSuggestions = knownOrganizations
                .filter { it != organization && it.contains(organization.trim(), ignoreCase = true) }
                .take(4)
            if (orgSuggestions.isNotEmpty()) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                ) {
                    orgSuggestions.forEach { suggestion ->
                        SuggestionChip(onClick = { organization = suggestion }, label = { Text(suggestion) })
                    }
                }
            }
            LabeledField("Notes") {
                OutlinedTextField(notes, { notes = it }, placeholder = { Text("What the trip was for") }, shape = FIELD_SHAPE, modifier = Modifier.fillMaxWidth())
            }
        }
    }

    if (showSplit && driveId != null) {
        SplitTripDialog(
            points = routePoints,
            totalMiles = originalMiles ?: miles.toDoubleOrNull() ?: 0.0,
            onDismiss = { showSplit = false },
            onSplit = { index ->
                showSplit = false
                scope.launch {
                    container.repository.splitDrive(driveId, index)
                    onDone()
                }
            },
        )
    }

    AddPlaceSheet(
        visible = showSaveStartPlace,
        initialName = suggestPlaceName(startAddress),
        initialAddress = startAddress,
        initialLat = if (hasRoute) startLat else null,
        initialLng = if (hasRoute) startLng else null,
        onDismiss = { showSaveStartPlace = false },
        onSaved = { showSaveStartPlace = false },
    )
    AddPlaceSheet(
        visible = showSaveEndPlace,
        initialName = suggestPlaceName(endAddress),
        initialAddress = endAddress,
        initialLat = if (hasRoute) endLat else null,
        initialLng = if (hasRoute) endLng else null,
        onDismiss = { showSaveEndPlace = false },
        onSaved = { showSaveEndPlace = false },
    )
}

private fun suggestPlaceName(address: String): String =
    address.substringBefore(',').ifBlank { "Place" }

/** 0,0 means the trip has no location there. */
private fun nearPoint(latitude: Double, longitude: Double): TripPoint? =
    if (latitude == 0.0 && longitude == 0.0) null else TripPoint(latitude, longitude)

/** The picked time, or exactly [recorded] when it wasn't changed (the hour a clock change repeats has two). */
private fun millisOf(picked: LocalDateTime, zone: ZoneId, recorded: Long?): Long =
    recorded?.takeIf { LocalDateTime.ofInstant(Instant.ofEpochMilli(it), zone) == picked }
        ?: picked.atZone(zone).toInstant().toEpochMilli()

/** One decimal place, like the odometer — 5.575124501209343 → "5.6". */
private fun formatMiles(miles: Double): String = String.format(Locale.US, "%.1f", miles)

@Composable
private fun SplitTripDialog(
    points: List<com.miletrack.app.domain.split.RoutePoint>,
    totalMiles: Double,
    onDismiss: () -> Unit,
    onSplit: (Int) -> Unit,
) {
    val split = com.miletrack.app.domain.split.TripSplit
    val range = split.splitRange(points)
    var index by remember { mutableStateOf(split.suggestedIndex(points)) }
    val preview = split.preview(points, index, totalMiles)
    val context = LocalContext.current
    val time = android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(preview.splitTimeMillis))
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Split trip") },
        text = {
            androidx.compose.foundation.layout.Column {
                Text("Use this when one trip was really two (for example, you stopped and the app kept recording). Slide to where the first trip ended. It starts at your longest stop.")
                Text(
                    "Split at $time",
                    style = androidx.compose.material3.MaterialTheme.typography.titleMedium,
                    modifier = Modifier.padding(top = 12.dp),
                )
                if (range.first < range.last) {
                    androidx.compose.material3.Slider(
                        value = index.toFloat(),
                        onValueChange = { index = it.toInt().coerceIn(range) },
                        valueRange = range.first.toFloat()..range.last.toFloat(),
                    )
                }
                Text("First trip: ${formatMiles(preview.firstMiles)} mi")
                Text("Second trip: ${formatMiles(preview.secondMiles)} mi")
                Text(
                    "Both trips keep this trip's category and organization. You can change either afterwards.",
                    style = androidx.compose.material3.MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        },
        confirmButton = { TextButton(onClick = { onSplit(index) }) { Text("Split") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
