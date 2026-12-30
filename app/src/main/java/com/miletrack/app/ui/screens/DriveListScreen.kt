package com.miletrack.app.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.material.icons.filled.AirlineSeatReclineNormal
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.filled.Delete
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.miletrack.app.ui.time.AndroidMileTrackTimeFormat
import com.miletrack.app.data.local.DriveEntity
import com.miletrack.app.domain.model.DriveCategory
import com.miletrack.app.ui.theme.color
import com.miletrack.app.ui.LocalAppContainer
import com.miletrack.app.ui.components.CategoryChip
import com.miletrack.app.ui.components.MilesBadge
import com.miletrack.app.ui.LocalHealthActions
import com.miletrack.app.ui.components.PermissionHealthBanner
import com.miletrack.app.tracking.ActiveDriveMonitor
import com.miletrack.app.tracking.TrackingNotificationHelper
import com.miletrack.app.ui.health.RefreshPermissionHealthOnResume
import com.miletrack.app.ui.navigation.DriveListFilterState
import androidx.compose.material.icons.filled.Check
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.luminance
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DriveListScreen(
    onAddManual: () -> Unit,
    onEditDrive: (Long) -> Unit,
    onOpenRules: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val container = LocalAppContainer.current
    val settings by container.settingsRepository.settings.collectAsState(
        initial = com.miletrack.app.data.settings.UserSettings(),
    )
    val health by container.permissionHealthMonitor.report.collectAsState()
    val healthActions = LocalHealthActions.current
    val drives by container.repository.drives.collectAsState(initial = emptyList())
    val savedPlaces by container.repository.places.collectAsState(initial = emptyList())
    val isPro = com.miletrack.app.ui.settings.rememberIsPro()
    val placeLabels = remember(savedPlaces) {
        savedPlaces.map {
            com.miletrack.app.domain.places.PlaceLabelCandidate(it.name, it.latitude, it.longitude, it.radiusMeters)
        }
    }
    val organizations = remember(drives, savedPlaces) {
        (drives.map { it.organization } + savedPlaces.map { it.organization })
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .groupingBy { it }
            .eachCount()
            .entries
            .sortedByDescending { it.value } // most used first
            .map { it.key }
    }
    val activeDrive by ActiveDriveMonitor.active.collectAsState()
    val liveCategory by container.settingsRepository.liveCategory.collectAsState(initial = null)
    val scope = rememberCoroutineScope()
    val appContext = LocalContext.current.applicationContext
    var mergeSelectMode by remember { mutableStateOf(false) }
    var selectedForMerge by remember { mutableStateOf(setOf<Long>()) }
    // Kept while a trip is open, so coming back from it still shows only the trips to review.
    var categoryFilter by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf<DriveCategory?>(null) }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    var askPassenger by remember { mutableStateOf(false) }
    // Re-check every minute so a timed passenger mode disappears when it ends.
    var minuteTick by remember { mutableStateOf(0L) }
    LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(60_000L)
            minuteTick++
        }
    }
    val passengerOn = remember(settings.passenger, minuteTick) { settings.passenger.isOn(System.currentTimeMillis()) }
    fun setPassenger(state: com.miletrack.app.domain.passenger.PassengerState) {
        scope.launch { container.settingsRepository.update { it.copy(passenger = state) } }
    }
    if (askPassenger) {
        com.miletrack.app.ui.components.PassengerModeDialog(
            driving = activeDrive != null,
            onPick = { choice ->
                askPassenger = false
                setPassenger(com.miletrack.app.domain.passenger.PassengerState.start(choice, java.time.ZonedDateTime.now()))
            },
            onDismiss = { askPassenger = false },
        )
    }

    LaunchedEffect(DriveListFilterState.pendingCategory) {
        DriveListFilterState.pendingCategory?.let {
            categoryFilter = it
            DriveListFilterState.pendingCategory = null
        }
    }

    // The review button goes away with the last trip to review, so go back to all trips then.
    LaunchedEffect(drives, categoryFilter) {
        if (categoryFilter == DriveCategory.UNCLASSIFIED && drives.isNotEmpty() &&
            drives.none { it.category == DriveCategory.UNCLASSIFIED }
        ) {
            listState.scrollToItem(0)
            categoryFilter = null
        }
    }

    var roadTripSuggestions by remember { mutableStateOf<List<List<DriveEntity>>>(emptyList()) }
    LaunchedEffect(drives, settings.dismissedMergeSuggestions) {
        roadTripSuggestions = container.repository.roadTripSuggestions(drives, settings.dismissedMergeSuggestions)
    }

    val visibleDrives = remember(drives, categoryFilter) {
        if (categoryFilter == null) drives else drives.filter { it.category == categoryFilter }
    }

    fun exitMergeMode() {
        mergeSelectMode = false
        selectedForMerge = emptySet()
    }

    RefreshPermissionHealthOnResume(container.permissionHealthMonitor)
    val snackbarHostState = remember { androidx.compose.material3.SnackbarHostState() }

    Scaffold(
        snackbarHost = { androidx.compose.material3.SnackbarHost(snackbarHostState) },
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            val totalMiles = visibleDrives.sumOf { it.distanceMiles } * if (settings.useMetric) 1.60934 else 1.0
            val unclassifiedCount = drives.count { it.category == DriveCategory.UNCLASSIFIED }
            com.miletrack.app.ui.components.MileHeader(
                title = when {
                    mergeSelectMode -> "Pick trips"
                    else -> "Trips"
                },
                subtitle = when {
                    mergeSelectMode && selectedForMerge.isEmpty() -> "Tap every trip to join into one"
                    mergeSelectMode -> {
                        val miles = drives.filter { it.id in selectedForMerge }.sumOf { it.distanceMiles }
                        "${selectedForMerge.size} picked · %.1f %s".format(
                            if (settings.useMetric) miles * 1.60934 else miles,
                            if (settings.useMetric) "km" else "mi",
                        )
                    }
                    else -> "${visibleDrives.size} ${if (visibleDrives.size == 1) "trip" else "trips"}${if (categoryFilter == DriveCategory.UNCLASSIFIED) " to review" else ""} · %.0f %s".format(totalMiles, if (settings.useMetric) "km" else "mi")
                },
                middle = {
                    if (unclassifiedCount > 0) {
                        val reviewing = categoryFilter == DriveCategory.UNCLASSIFIED
                        ReviewButton(reviewing, unclassifiedCount) {
                            categoryFilter = if (reviewing) null else DriveCategory.UNCLASSIFIED
                            scope.launch { listState.scrollToItem(0) }
                        }
                    }
                },
                actions = {
                    if (mergeSelectMode) {
                        TextButton(onClick = { exitMergeMode() }) { Text("Cancel") }
                        TextButton(
                            enabled = selectedForMerge.size >= 2,
                            onClick = {
                                val ids = selectedForMerge.toList()
                                exitMergeMode()
                                scope.launch { container.repository.mergeAll(ids) }
                            },
                        ) { Text("Merge") }
                    } else {
                        TextButton(
                            enabled = drives.size >= 2,
                            onClick = {
                                mergeSelectMode = true
                                selectedForMerge = emptySet()
                            },
                        ) { Text("Merge") }
                        TextButton(onClick = onOpenRules) { Text("Rules") }
                        if (!passengerOn) {
                            androidx.compose.material3.IconButton(onClick = { askPassenger = true }) {
                                Icon(
                                    Icons.Default.AirlineSeatReclineNormal,
                                    contentDescription = "Passenger mode",
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            if (!mergeSelectMode) {
                FloatingActionButton(
                    onClick = onAddManual,
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp),
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Add drive")
                }
            }
        },
    ) { padding ->
        if (drives.isEmpty() && activeDrive == null) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                PermissionHealthBanner(
                    report = health,
                    onFix = healthActions.onFixKind,
                    onOpenSettings = onOpenSettings,
                )
                Text("No drives yet", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 8.dp))
                Text(
                    "LocalMiles records trips automatically when you drive. " +
                        "Grant background location and disable battery optimization in Settings.",
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(top = 4.dp, bottom = 88.dp),
            ) {
                item {
                    PermissionHealthBanner(
                        report = health,
                        onFix = healthActions.onFixKind,
                        onOpenSettings = onOpenSettings,
                    )
                }
                if (passengerOn) {
                    item {
                        com.miletrack.app.ui.components.PassengerModeCard(
                            state = settings.passenger,
                            onTurnOff = { setPassenger(com.miletrack.app.domain.passenger.PassengerState.OFF) },
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        )
                    }
                }
                activeDrive?.let { live ->
                    item {
                        ActiveDriveBanner(
                            live,
                            settings.useMetric,
                            passenger = passengerOn,
                            picked = com.miletrack.app.domain.model.LiveCategory.forDrive(liveCategory, live.startTimeMillis),
                            onPick = { category ->
                                scope.launch { container.settingsRepository.setLiveCategory(live.startTimeMillis, category) }
                            },
                            onPassenger = { askPassenger = true },
                            onTrackAnyway = { setPassenger(com.miletrack.app.domain.passenger.PassengerState.OFF) },
                        )
                    }
                }
                if (!mergeSelectMode && categoryFilter == null) {
                    items(roadTripSuggestions.take(3), key = { group -> "roadtrip-" + group.joinToString("-") { it.id.toString() } }) { group ->
                        RoadTripSuggestionCard(
                            group = group,
                            useMetric = settings.useMetric,
                            onMerge = {
                                scope.launch { container.repository.mergeAll(group.map { it.id }) }
                            },
                            onDismiss = {
                                val pairs = group.zipWithNext { a, b ->
                                    com.miletrack.app.domain.detection.RoadTripPolicy.pairKey(a.id, b.id)
                                }
                                scope.launch {
                                    container.settingsRepository.update { s ->
                                        s.copy(dismissedMergeSuggestions = s.dismissedMergeSuggestions + pairs)
                                    }
                                }
                            },
                        )
                    }
                }
                items(visibleDrives, key = { it.id }) { drive ->
                    val selected = selectedForMerge.contains(drive.id)
                    DriveRow(
                        drive = drive,
                        startLabel = com.miletrack.app.domain.places.SavedPlaceLabel
                            .nameAt(drive.startLatitude, drive.startLongitude, placeLabels) ?: drive.startAddress,
                        endLabel = com.miletrack.app.domain.places.SavedPlaceLabel
                            .nameAt(drive.endLatitude, drive.endLongitude, placeLabels) ?: drive.endAddress,
                        mergeSelectMode = mergeSelectMode,
                        organizations = organizations,
                        suggestion = if (isPro && drive.category == DriveCategory.UNCLASSIFIED) {
                            com.miletrack.app.domain.places.PlaceCategory.suggest(
                                drive.startLatitude,
                                drive.startLongitude,
                                drive.endLatitude,
                                drive.endLongitude,
                                savedPlaces,
                            )
                        } else {
                            null
                        },
                        useMetric = settings.useMetric,
                        selectedForMerge = selected,
                        onToggleSelect = {
                            selectedForMerge = if (selected) {
                                selectedForMerge - drive.id
                            } else {
                                selectedForMerge + drive.id
                            }
                        },
                        onBusiness = { org ->
                            TrackingNotificationHelper.dismissDriveComplete(appContext, drive.id)
                            scope.launch { container.repository.updateCategory(drive.id, DriveCategory.BUSINESS, org) }
                        },
                        onPersonal = { org ->
                            TrackingNotificationHelper.dismissDriveComplete(appContext, drive.id)
                            scope.launch { container.repository.updateCategory(drive.id, DriveCategory.PERSONAL, org) }
                        },
                        onVolunteer = { org ->
                            TrackingNotificationHelper.dismissDriveComplete(appContext, drive.id)
                            scope.launch { container.repository.updateCategory(drive.id, DriveCategory.VOLUNTEER, org) }
                        },
                        onDelete = {
                            TrackingNotificationHelper.dismissDriveComplete(appContext, drive.id)
                            scope.launch {
                                container.safetyCopies?.takeNow()
                                val deleted = container.repository.deleteDriveUndoable(drive.id) ?: return@launch
                                val result = snackbarHostState.showSnackbar(
                                    message = "Trip deleted",
                                    actionLabel = "Undo",
                                    withDismissAction = true,
                                    duration = androidx.compose.material3.SnackbarDuration.Long,
                                )
                                if (result == androidx.compose.material3.SnackbarResult.ActionPerformed) {
                                    container.repository.undoDelete(deleted)
                                }
                            }
                        },
                        onOpen = { onEditDrive(drive.id) },
                        onPassenger = {
                            TrackingNotificationHelper.dismissDriveComplete(appContext, drive.id)
                            scope.launch {
                                container.safetyCopies?.takeNow()
                                val deleted = container.repository.deleteDriveUndoable(drive.id) ?: return@launch
                                val result = snackbarHostState.showSnackbar(
                                    message = "Passenger trip removed",
                                    actionLabel = "Undo",
                                    withDismissAction = true,
                                    duration = androidx.compose.material3.SnackbarDuration.Long,
                                )
                                if (result == androidx.compose.material3.SnackbarResult.ActionPerformed) {
                                    container.repository.undoDelete(deleted)
                                }
                            }
                        },
                    )
                }
            }
        }
    }
}

/** In the header while trips wait for a category: "Review 8" shows only those, "Show all" goes back. */
@Composable
private fun ReviewButton(reviewing: Boolean, count: Int, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    androidx.compose.material3.Button(
        onClick = onClick,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 0.dp),
        colors = androidx.compose.material3.ButtonDefaults.buttonColors(
            containerColor = if (reviewing) androidx.compose.ui.graphics.Color.Transparent else scheme.primary,
            contentColor = if (reviewing) scheme.primary else scheme.onPrimary,
        ),
        border = androidx.compose.foundation.BorderStroke(1.dp, scheme.primary),
        modifier = Modifier.height(34.dp).testTag("review_button"),
    ) {
        Text(if (reviewing) "Show all" else "Review $count", maxLines = 1, softWrap = false)
    }
}

@Composable
private fun RoadTripSuggestionCard(
    group: List<DriveEntity>,
    useMetric: Boolean,
    onMerge: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val miles = group.sumOf { it.distanceMiles }
    val distance = if (useMetric) "%.0f km".format(miles * 1.60934) else "%.0f mi".format(miles)
    val stops = group.size - 1
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                "Looks like one road trip",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
            )
            Text(
                "${group.size} trips, $distance, $stops ${if (stops == 1) "stop" else "stops"} · " +
                    AndroidMileTrackTimeFormat.formatTripTimestamp(context, group.first().startTimeMillis),
                style = MaterialTheme.typography.bodySmall,
            )
            Text(group.first().startAddress, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
            Text("→ ${group.last().endAddress}", style = MaterialTheme.typography.bodyMedium)
            Row(
                modifier = Modifier.padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                TextButton(onClick = onMerge) { Text("Merge into one trip") }
                TextButton(onClick = onDismiss) { Text("Keep separate") }
            }
        }
    }
}

@Composable
private fun ActiveDriveBanner(
    snapshot: com.miletrack.app.tracking.ActiveDriveSnapshot,
    useMetric: Boolean,
    passenger: Boolean,
    /** Category chosen for this drive so far; null leaves it to rules, places or a later review. */
    picked: DriveCategory?,
    onPick: (DriveCategory?) -> Unit,
    onPassenger: () -> Unit,
    onTrackAnyway: () -> Unit,
) {
    val unit = if (useMetric) "km" else "mi"
    val distance = if (useMetric) snapshot.distanceMiles * 1.60934 else snapshot.distanceMiles
    val minutes = TimeUnit.MILLISECONDS.toMinutes(snapshot.elapsedMillis()).coerceAtLeast(0)
    com.miletrack.app.ui.components.GlassCard(
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Column {
            Row(verticalAlignment = Alignment.Top) {
                Column(Modifier.weight(1f)) {
                    Text(
                        if (passenger) "Riding as a passenger" else "Drive in progress",
                        style = MaterialTheme.typography.titleMedium,
                    )
                    Text(
                        "%.1f %s".format(distance, unit),
                        style = MaterialTheme.typography.headlineMedium,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                    Text(
                        if (passenger) "$minutes min so far · this ride won't be saved" else "$minutes min so far",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                // Small passenger switch under the status pill, well away from "I need help".
                Column(horizontalAlignment = Alignment.End) {
                    if (passenger) {
                        com.miletrack.app.ui.components.StatusPill("Not saving", MaterialTheme.colorScheme.onSurfaceVariant)
                    } else {
                        com.miletrack.app.ui.components.StatusPill("● Live", androidx.compose.ui.graphics.Color(0xFF2FB36B))
                    }
                    androidx.compose.material3.OutlinedButton(
                        onClick = if (passenger) onTrackAnyway else onPassenger,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        modifier = Modifier.padding(top = 10.dp).height(34.dp),
                    ) {
                        Icon(
                            if (passenger) Icons.Default.DirectionsCar else Icons.Default.AirlineSeatReclineNormal,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        androidx.compose.foundation.layout.Spacer(Modifier.width(6.dp))
                        Text(
                            if (passenger) "Driver" else "Passenger",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
            // Sort the trip now instead of reviewing it later. Tapping the picked one again clears it.
            if (!passenger) {
                com.miletrack.app.ui.components.EvenButtonRow(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                    listOf(DriveCategory.PERSONAL, DriveCategory.BUSINESS, DriveCategory.VOLUNTEER).forEach { category ->
                        LiveCategoryButton(category, selected = category == picked) {
                            onPick(category.takeIf { it != picked })
                        }
                    }
                }
            }
            val context = LocalContext.current
            // Side by side; with very large text they stack rather than cut a label.
            com.miletrack.app.ui.components.EvenButtonRow(Modifier.fillMaxWidth().padding(top = 12.dp), spacing = 12.dp) {
                androidx.compose.material3.Button(
                    onClick = {
                        context.startActivity(com.miletrack.app.emergency.EmergencyAlertActivity.intent(context))
                    },
                    modifier = Modifier.height(64.dp).testTag("live_help"),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                    colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                        containerColor = androidx.compose.ui.graphics.Color(0xFFB3261E),
                        contentColor = androidx.compose.ui.graphics.Color.White,
                    ),
                ) {
                    Text(
                        "I need help",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
                // Ends and saves the trip now, without waiting out the stop time.
                androidx.compose.material3.OutlinedButton(
                    onClick = { com.miletrack.app.tracking.DriveTrackingService.requestEndActiveDrive(context) },
                    modifier = Modifier.height(64.dp).testTag("live_end"),
                    contentPadding = PaddingValues(horizontal = 12.dp),
                ) {
                    Text(
                        if (passenger) "End ride" else "End drive",
                        style = MaterialTheme.typography.titleMedium,
                        maxLines = 1,
                        softWrap = false,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DriveRow(
    drive: DriveEntity,
    startLabel: String,
    endLabel: String,
    mergeSelectMode: Boolean,
    organizations: List<String>,
    /** What a marked place says this trip probably is, until the user confirms. */
    suggestion: com.miletrack.app.domain.places.CategorySuggestion?,
    useMetric: Boolean,
    selectedForMerge: Boolean,
    onToggleSelect: () -> Unit,
    onBusiness: (String) -> Unit,
    onPersonal: (String) -> Unit,
    onVolunteer: (String) -> Unit,
    onDelete: () -> Unit,
    onPassenger: () -> Unit,
    onOpen: () -> Unit,
) {
    val context = LocalContext.current
    val shownCategory = suggestion?.category ?: drive.category
    val cardModifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 16.dp, vertical = 6.dp)
        .testTag("trip_card")

    val cardContent = @Composable {
        com.miletrack.app.ui.components.GlassCard(
            modifier = cardModifier,
            highlighted = selectedForMerge,
            onClick = { if (mergeSelectMode) onToggleSelect() else onOpen() },
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                MilesBadge(drive.distanceMiles, useMetric)
                Spacer(Modifier.weight(1f))
                if (mergeSelectMode) {
                    Text(
                        if (selectedForMerge) "Selected" else "Tap to select",
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(end = 8.dp),
                    )
                }
                com.miletrack.app.ui.components.StatusPill(
                    when {
                        suggestion != null -> "${suggestion.category.label}?"
                        drive.category == DriveCategory.UNCLASSIFIED -> "To review"
                        else -> drive.category.label
                    },
                    shownCategory.color(),
                )
            }
            TripRoute(
                startLabel = startLabel,
                endLabel = endLabel,
                startTime = AndroidMileTrackTimeFormat.formatTripTimestamp(context, drive.startTimeMillis),
                endTime = android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(drive.endTimeMillis)),
                accent = shownCategory.color(),
            )
            val reviewing = !mergeSelectMode && drive.category == DriveCategory.UNCLASSIFIED
            var org by androidx.compose.runtime.saveable.rememberSaveable(drive.id, drive.organization) {
                mutableStateOf(drive.organization)
            }
            if (drive.organization.isNotBlank() && !reviewing) {
                Text(
                    drive.organization,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            // Quick-pick buttons only for trips still waiting on a category; once a trip has one
            // they were easy to bump by accident. Change it from the trip detail instead.
            if (reviewing) {
                OrganizationField(org, { org = it }, organizations, Modifier.padding(top = 12.dp))
                val picks = listOf(
                    DriveCategory.PERSONAL to onPersonal,
                    DriveCategory.BUSINESS to onBusiness,
                    DriveCategory.VOLUNTEER to onVolunteer,
                )
                if (suggestion != null) {
                    Text(
                        suggestion.reason,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 10.dp),
                    )
                    ConfirmCategoryButton(
                        suggestion.category,
                        onClick = { picks.first { it.first == suggestion.category }.second(org) },
                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                    )
                }
                com.miletrack.app.ui.components.EvenButtonRow(Modifier.fillMaxWidth().padding(top = 10.dp)) {
                    picks.filter { it.first != suggestion?.category }.forEach { (category, onPick) ->
                        QuickCategoryButton(category, { onPick(org) })
                    }
                }
                TextButton(
                    onClick = onPassenger,
                    modifier = Modifier.align(Alignment.CenterHorizontally),
                ) {
                    Icon(
                        Icons.Default.AirlineSeatReclineNormal,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    androidx.compose.foundation.layout.Spacer(Modifier.width(6.dp))
                    Text("I was a passenger, remove it", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }

    if (mergeSelectMode) {
        cardContent()
    } else {
        // The card's width and how far it has actually been dragged. A quick sideways flick while
        // scrolling counts as a "fling" and would dismiss the card from a few pixels of movement,
        // so a delete only happens once the card has really been dragged most of the way across.
        var cardWidth by remember { mutableStateOf(0) }
        var askDelete by remember { mutableStateOf(false) }
        if (askDelete) {
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { askDelete = false },
                title = { Text("Delete this trip?") },
                text = { Text("${if (useMetric) "%.1f km".format(drive.distanceMiles * 1.60934) else "%.1f mi".format(drive.distanceMiles)} on ${java.text.SimpleDateFormat("MMM d, h:mm a", java.util.Locale.getDefault()).format(java.util.Date(drive.startTimeMillis))}") },
                confirmButton = {
                    androidx.compose.material3.TextButton(onClick = { askDelete = false; onDelete() }) {
                        Text("Delete", color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = {
                    androidx.compose.material3.TextButton(onClick = { askDelete = false }) { Text("Cancel") }
                },
            )
        }
        val stateHolder = remember { arrayOfNulls<androidx.compose.material3.SwipeToDismissBoxState>(1) }
        val state = rememberSwipeToDismissBoxState(
            positionalThreshold = { total -> total * 0.6f },
            confirmValueChange = { value ->
                val dragged = stateHolder[0]?.let { runCatching { kotlin.math.abs(it.requireOffset()) }.getOrNull() } ?: 0f
                if (value == SwipeToDismissBoxValue.EndToStart && cardWidth > 0 && dragged >= cardWidth * 0.5f) {
                    askDelete = true
                }
                // The card always springs back; the trip is only deleted after "Delete" is tapped.
                false
            },
        )
        stateHolder[0] = state
        SwipeToDismissBox(
            modifier = Modifier.onSizeChanged { cardWidth = it.width },
            state = state,
            enableDismissFromStartToEnd = false,
            backgroundContent = { SwipeDeleteBackground(state, cardWidth) },
        ) {
            cardContent()
        }
    }
}

/** Optional organization/client box on a trip waiting for a category, with one-tap suggestions. */
@Composable
private fun OrganizationField(
    value: String,
    onValue: (String) -> Unit,
    suggestions: List<String>,
    modifier: Modifier = Modifier,
) {
    Column(modifier) {
        androidx.compose.material3.OutlinedTextField(
            value = value,
            onValueChange = onValue,
            singleLine = true,
            label = { Text("Organization or client (optional)") },
            modifier = Modifier.fillMaxWidth(),
        )
        val matches = suggestions
            .filter { it != value && (value.isBlank() || it.contains(value.trim(), ignoreCase = true)) }
            .take(6)
        if (matches.isNotEmpty()) {
            androidx.compose.foundation.lazy.LazyRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.padding(top = 6.dp),
            ) {
                items(matches.size) { i ->
                    androidx.compose.material3.SuggestionChip(
                        onClick = { onValue(matches[i]) },
                        label = { Text(matches[i], maxLines = 1) },
                    )
                }
            }
        }
    }
}

@Composable
private fun QuickCategoryButton(category: DriveCategory, onClick: () -> Unit, modifier: Modifier = Modifier) {
    androidx.compose.material3.OutlinedButton(
        onClick = onClick,
        modifier = modifier,
        contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, category.color().copy(alpha = 0.6f)),
        colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(contentColor = category.color()),
    ) { Text(category.label, maxLines = 1, softWrap = false) }
}

/** Like [QuickCategoryButton], but filled in while it is the drive's category. */
@Composable
private fun LiveCategoryButton(category: DriveCategory, selected: Boolean, onClick: () -> Unit) {
    val color = category.color()
    androidx.compose.material3.OutlinedButton(
        onClick = onClick,
        modifier = Modifier
            .testTag("live_${category.name.lowercase()}")
            .semantics { this.selected = selected },
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, color.copy(alpha = 0.6f)),
        colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(
            containerColor = if (selected) color else androidx.compose.ui.graphics.Color.Transparent,
            contentColor = if (selected) textOn(color) else color,
        ),
    ) { Text(category.label, maxLines = 1, softWrap = false) }
}

/** The user picks the category colors, so use whichever text reads better on [color]. */
private fun textOn(color: androidx.compose.ui.graphics.Color) =
    if (color.luminance() > 0.18f) androidx.compose.ui.graphics.Color.Black else androidx.compose.ui.graphics.Color.White

/** The marked place's answer, one tap away; the other categories stay below it. */
@Composable
private fun ConfirmCategoryButton(category: DriveCategory, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val color = category.color()
    androidx.compose.material3.Button(
        onClick = onClick,
        modifier = modifier,
        colors = androidx.compose.material3.ButtonDefaults.buttonColors(
            containerColor = color,
            contentColor = textOn(color),
        ),
    ) {
        Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text("Confirm ${category.label}", maxLines = 1, softWrap = false)
    }
}

/** Start and end of a trip on either side of a route line, like a boarding pass. */
@Composable
private fun TripRoute(
    startLabel: String,
    endLabel: String,
    startTime: String,
    endTime: String,
    accent: androidx.compose.ui.graphics.Color,
) {
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.padding(top = 12.dp)) {
        Row(Modifier.fillMaxWidth()) {
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                com.miletrack.app.ui.components.SectionLabel("From")
                Text(startLabel, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                Text(startTime, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
            Column(Modifier.weight(1f).padding(start = 8.dp), horizontalAlignment = Alignment.End) {
                com.miletrack.app.ui.components.SectionLabel("To")
                Text(
                    endLabel,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    textAlign = androidx.compose.ui.text.style.TextAlign.End,
                )
                Text(endTime, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
            }
        }
        val track = scheme.outlineVariant
        androidx.compose.foundation.Canvas(
            Modifier
                .fillMaxWidth()
                .padding(top = 10.dp)
                .height(14.dp),
        ) {
            val y = size.height / 2
            val r = size.height / 2.6f
            drawLine(track, androidx.compose.ui.geometry.Offset(r, y), androidx.compose.ui.geometry.Offset(size.width - r, y), strokeWidth = 4f)
            drawLine(
                brush = androidx.compose.ui.graphics.Brush.horizontalGradient(
                    listOf(accent.copy(alpha = 0.35f), accent),
                ),
                start = androidx.compose.ui.geometry.Offset(r, y),
                end = androidx.compose.ui.geometry.Offset(size.width - r, y),
                strokeWidth = 6f,
                cap = androidx.compose.ui.graphics.StrokeCap.Round,
            )
            drawCircle(accent.copy(alpha = 0.35f), radius = r, center = androidx.compose.ui.geometry.Offset(r, y))
            drawCircle(accent, radius = r * 0.55f, center = androidx.compose.ui.geometry.Offset(r, y))
            drawCircle(accent, radius = r, center = androidx.compose.ui.geometry.Offset(size.width - r, y))
            drawCircle(androidx.compose.ui.graphics.Color.White, radius = r * 0.4f, center = androidx.compose.ui.geometry.Offset(size.width - r, y))
        }
    }
}

/**
 * Shown behind a trip card while it is pulled left: a red "Delete" area that turns solid, with
 * "Release to delete" and a small vibration, once the card is far enough across to delete.
 */
@Composable
private fun SwipeDeleteBackground(state: androidx.compose.material3.SwipeToDismissBoxState, cardWidth: Int) {
    val dragged = runCatching { kotlin.math.abs(state.requireOffset()) }.getOrDefault(0f)
    if (dragged < 1f || cardWidth <= 0) return
    val fraction = (dragged / cardWidth).coerceIn(0f, 1f)
    val armed = fraction >= 0.5f
    val haptics = androidx.compose.ui.platform.LocalHapticFeedback.current
    LaunchedEffect(armed) {
        if (armed) haptics.performHapticFeedback(androidx.compose.ui.hapticfeedback.HapticFeedbackType.LongPress)
    }
    val error = MaterialTheme.colorScheme.error
    val bg = if (armed) error else error.copy(alpha = 0.18f + 0.5f * (fraction / 0.5f).coerceAtMost(1f) * 0.6f)
    val fg = if (armed) MaterialTheme.colorScheme.onError else error
    androidx.compose.foundation.layout.Box(
        contentAlignment = androidx.compose.ui.Alignment.CenterEnd,
        modifier = Modifier
            .fillMaxSize()
            .clip(androidx.compose.foundation.shape.RoundedCornerShape(22.dp))
            .background(bg)
            .padding(horizontal = 24.dp),
    ) {
        androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            androidx.compose.material3.Icon(
                androidx.compose.material.icons.Icons.Default.Delete,
                contentDescription = null,
                tint = fg,
            )
            androidx.compose.foundation.layout.Spacer(Modifier.width(8.dp))
            Text(
                if (armed) "Let go to delete" else "Delete",
                color = fg,
                style = MaterialTheme.typography.titleSmall,
            )
        }
    }
}
