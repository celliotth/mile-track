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
import com.miletrack.app.domain.model.DriveCategory
import com.miletrack.app.map.OsmdroidMapView
import com.miletrack.app.map.RouteOverlay
import com.miletrack.app.tracking.TrackingNotificationHelper
import com.miletrack.app.ui.LocalAppContainer
import com.miletrack.app.ui.components.DateTimePickerField
import com.miletrack.app.ui.components.MileTrackScaffold
import com.miletrack.app.domain.time.SystemTimeZone
import com.miletrack.app.ui.places.AddPlaceSheet
import kotlinx.coroutines.launch
import java.time.LocalDateTime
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
    var expanded by remember { mutableStateOf(false) }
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
    val appContext = LocalContext.current.applicationContext

    LaunchedEffect(Unit) {
        knownOrganizations = container.repository.distinctOrganizations()
    }

    LaunchedEffect(driveId) {
        if (driveId != null) {
            container.repository.getDrive(driveId)?.let { drive ->
                miles = formatMiles(drive.distanceMiles)
                originalMiles = drive.distanceMiles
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
    val placeLabels = remember(savedPlaces) {
        savedPlaces.map {
            com.miletrack.app.domain.places.PlaceLabelCandidate(it.name, it.latitude, it.longitude, it.radiusMeters)
        }
    }
    val startPlaceName = com.miletrack.app.domain.places.SavedPlaceLabel.nameAt(startLat, startLng, placeLabels)
    val endPlaceName = com.miletrack.app.domain.places.SavedPlaceLabel.nameAt(endLat, endLng, placeLabels)

    val hasRoute = (startLat != 0.0 || startLng != 0.0) && (endLat != 0.0 || endLng != 0.0)

    MileTrackScaffold(title = if (driveId == null) "Add drive" else "Trip detail") { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            if (hasRoute) {
                OsmdroidMapView(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(200.dp)
                        .padding(bottom = 12.dp),
                    route = RouteOverlay(startLat, startLng, endLat, endLng, routePath),
                )
            }
            OutlinedTextField(miles, { miles = it }, label = { Text("Miles") }, modifier = Modifier.fillMaxWidth())
            DateTimePickerField(
                label = "Start",
                dateTime = startDateTime,
                onDateTimePicked = { startDateTime = it },
                modifier = Modifier.fillMaxWidth(),
                zoneId = zone,
            )
            DateTimePickerField(
                label = "End",
                dateTime = endDateTime,
                onDateTimePicked = { endDateTime = it },
                modifier = Modifier.fillMaxWidth(),
                zoneId = zone,
            )
            OutlinedTextField(
                startAddress,
                { startAddress = it },
                label = { Text(startPlaceName?.let { "Start · $it" } ?: "Start address") },
                modifier = Modifier.fillMaxWidth(),
            )
            if (hasRoute && startPlaceName == null) {
                OutlinedButton(onClick = { showSaveStartPlace = true }, modifier = Modifier.padding(vertical = 4.dp)) {
                    Text("Save start as place")
                }
            }
            OutlinedTextField(
                endAddress,
                { endAddress = it },
                label = { Text(endPlaceName?.let { "End · $it" } ?: "End address") },
                modifier = Modifier.fillMaxWidth(),
            )
            if (hasRoute && endPlaceName == null) {
                OutlinedButton(onClick = { showSaveEndPlace = true }) { Text("Save end as place") }
            }
            OutlinedTextField(notes, { notes = it }, label = { Text("Purpose / notes") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(
                organization,
                { organization = it },
                label = { Text("Organization / client") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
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
            ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = !expanded }) {
                OutlinedTextField(
                    value = category.label,
                    onValueChange = {},
                    readOnly = true,
                    label = { Text("Category") },
                    trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .menuAnchor(),
                )
                ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    DriveCategory.entries.forEach {
                        DropdownMenuItem(
                            text = { Text(it.label) },
                            onClick = {
                                category = it
                                expanded = false
                            },
                        )
                    }
                }
            }
            // Save and Split trip sit side by side; on a narrow screen or with large text they wrap to two rows.
            com.miletrack.app.ui.components.EvenButtonRow(modifier = Modifier.fillMaxWidth().padding(top = 16.dp)) {
                Button(
                    onClick = {
                        scope.launch {
                            val start = startDateTime.atZone(zone).toInstant().toEpochMilli()
                            val end = endDateTime.atZone(zone).toInstant().toEpochMilli()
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
                ) { Text("Save") }
                if (driveId != null && com.miletrack.app.domain.split.TripSplit.canSplit(routePoints)) {
                    OutlinedButton(onClick = { showSplit = true }) {
                        Text("Split trip")
                    }
                }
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
