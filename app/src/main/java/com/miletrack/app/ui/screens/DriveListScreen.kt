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
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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
import androidx.compose.material.icons.automirrored.filled.CallMerge
import androidx.compose.material.icons.automirrored.filled.Rule
import com.miletrack.app.ui.components.MenuAction
import androidx.compose.runtime.LaunchedEffect
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, androidx.compose.foundation.ExperimentalFoundationApi::class)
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

    val drivesByDay = remember(visibleDrives) { visibleDrives.groupBy { dayOf(it.startTimeMillis) } }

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
                        com.miletrack.app.ui.components.OverflowMenu(
                            "More trip actions",
                            listOfNotNull(
                                MenuAction("Merge trips", Icons.AutoMirrored.Filled.CallMerge, enabled = drives.size >= 2) {
                                    mergeSelectMode = true
                                    selectedForMerge = emptySet()
                                },
                                MenuAction("Rules", Icons.AutoMirrored.Filled.Rule, onClick = onOpenRules),
                                MenuAction("I'm a passenger", Icons.Default.AirlineSeatReclineNormal) { askPassenger = true }
                                    .takeIf { !passengerOn },
                            ),
                        )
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
                Text("No trips yet", style = MaterialTheme.typography.titleLarge, modifier = Modifier.padding(top = 8.dp))
                Text(
                    "Take a drive and it shows up here by itself. You can also add one you already took.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 8.dp),
                )
                androidx.compose.material3.Button(
                    onClick = onAddManual,
                    modifier = Modifier.fillMaxWidth().padding(top = 24.dp).height(56.dp),
                ) { Text("Add a trip", style = MaterialTheme.typography.titleMedium) }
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
                drivesByDay.forEach { (day, dayDrives) ->
                stickyHeader(key = "day-$day") {
                    DayHeader(day, dayDrives.sumOf { it.distanceMiles }, settings.useMetric)
                }
                items(dayDrives, key = { it.id }) { drive ->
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
}

private fun dayOf(millis: Long): java.time.LocalDate =
    java.time.Instant.ofEpochMilli(millis).atZone(java.time.ZoneId.systemDefault()).toLocalDate()

/** Names the day above its trips, with the day's distance, and stays at the top while they scroll. */
@Composable
private fun DayHeader(day: java.time.LocalDate, miles: Double, useMetric: Boolean) {
    val today = java.time.LocalDate.now()
    val name = when (day) {
        today -> "Today"
        today.minusDays(1) -> "Yesterday"
        else -> day.format(
            java.time.format.DateTimeFormatter.ofPattern(if (day.year == today.year) "EEE, MMM d" else "EEE, MMM d, yyyy"),
        )
    }
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.background)
            .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 4.dp),
    ) {
        Text(name, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f).alignByBaseline())
        Text(
            if (useMetric) "%.1f km".format(miles * 1.60934) else "%.1f mi".format(miles),
            style = MaterialTheme.typography.bodyMedium,
            color = muted,
            modifier = Modifier.alignByBaseline(),
        )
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

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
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
            val muted = MaterialTheme.colorScheme.onSurfaceVariant
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (passenger) "Riding as a passenger" else "Drive in progress",
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                if (passenger) {
                    com.miletrack.app.ui.components.StatusPill("Not saving", muted)
                } else {
                    com.miletrack.app.ui.components.StatusPill("● Live", androidx.compose.ui.graphics.Color(0xFF2FB36B))
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                // Distance and time read as one line, sitting on the same baseline.
                // With large text the time drops below the distance.
                androidx.compose.foundation.layout.FlowRow(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "%.1f %s".format(distance, unit),
                        style = MaterialTheme.typography.headlineLarge,
                        modifier = Modifier.alignByBaseline(),
                    )
                    Text(
                        "$minutes min",
                        style = MaterialTheme.typography.bodyLarge,
                        color = muted,
                        modifier = Modifier.alignByBaseline(),
                    )
                }
                // Small passenger switch, well away from "I need help".
                run {
                    TextButton(
                        onClick = if (passenger) onTrackAnyway else onPassenger,
                        colors = androidx.compose.material3.ButtonDefaults.textButtonColors(contentColor = muted),
                    ) {
                        Icon(
                            if (passenger) Icons.Default.DirectionsCar else Icons.Default.AirlineSeatReclineNormal,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        androidx.compose.foundation.layout.Spacer(Modifier.width(6.dp))
                        Text(
                            if (passenger) "Driver" else "Passenger",
                            style = MaterialTheme.typography.labelLarge,
                        )
                    }
                }
            }
            if (passenger) Text("This ride won't be saved.", style = MaterialTheme.typography.bodyMedium, color = muted)
            // Sort the trip now instead of reviewing it later. Tapping the picked one again clears it.
            if (!passenger) {
                com.miletrack.app.ui.components.EvenButtonRow(Modifier.fillMaxWidth().padding(top = 12.dp)) {
                    listOf(DriveCategory.PERSONAL, DriveCategory.BUSINESS, DriveCategory.VOLUNTEER).forEach { category ->
                        com.miletrack.app.ui.components.CategoryButton(
                            category,
                            onClick = { onPick(category.takeIf { it != picked }) },
                            modifier = Modifier.testTag("live_${category.name.lowercase()}"),
                            selected = category == picked,
                        )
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
                    colors = androidx.compose.material3.ButtonDefaults.outlinedButtonColors(
                        contentColor = MaterialTheme.colorScheme.onSurface,
                    ),
                ) {
                    Text(
                        if (passenger) "End ride" else "End drive",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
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
                val reviewingHere = drive.category == DriveCategory.UNCLASSIFIED && !mergeSelectMode
                Text(
                    drive.organization.takeIf { !reviewingHere && !mergeSelectMode }.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                    textAlign = androidx.compose.ui.text.style.TextAlign.End,
                    modifier = Modifier.weight(1f).padding(horizontal = 10.dp),
                )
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
                startTime = android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(drive.startTimeMillis)),
                endTime = android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(drive.endTimeMillis)),
                accent = shownCategory.color(),
            )
            val reviewing = !mergeSelectMode && drive.category == DriveCategory.UNCLASSIFIED
            var org by androidx.compose.runtime.saveable.rememberSaveable(drive.id, drive.organization) {
                mutableStateOf(drive.organization)
            }
            // Quick-pick buttons only for trips still waiting on a category; once a trip has one
            // they were easy to bump by accident. Change it from the trip detail instead.
            if (reviewing) {
                OrganizationField(org, { org = it }, organizations, Modifier.padding(top = 16.dp))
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
                        com.miletrack.app.ui.components.CategoryButton(category, { onPick(org) })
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
        com.miletrack.app.ui.components.LabeledField("Organization or client") {
            androidx.compose.material3.OutlinedTextField(
                value = value,
                onValueChange = onValue,
                singleLine = true,
                placeholder = { Text("Optional") },
                shape = RoundedCornerShape(14.dp),
                modifier = it.fillMaxWidth(),
            )
        }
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

/** The marked place's answer, one tap away; the other categories stay below it. */
@Composable
private fun ConfirmCategoryButton(category: DriveCategory, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val color = category.color()
    androidx.compose.material3.Button(
        onClick = onClick,
        modifier = modifier,
        colors = androidx.compose.material3.ButtonDefaults.buttonColors(
            containerColor = color,
            contentColor = com.miletrack.app.ui.components.textOn(color),
        ),
    ) {
        Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text("Confirm ${category.label}", maxLines = 1, softWrap = false)
    }
}

/** Start and end of a trip, one under the other and joined by a route line, with the times on the right. */
@Composable
private fun TripRoute(
    startLabel: String,
    endLabel: String,
    startTime: String,
    endTime: String,
    accent: androidx.compose.ui.graphics.Color,
) {
    Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(STOP_GAP)) {
        TripStop("From", startLabel, startTime, accent, end = false)
        TripStop("To", endLabel, endTime, accent, end = true)
    }
}

private val STOP_GAP = 12.dp

@Composable
private fun TripStop(role: String, label: String, time: String, accent: androidx.compose.ui.graphics.Color, end: Boolean) {
    val surface = MaterialTheme.colorScheme.surface
    val style = MaterialTheme.typography.bodyLarge
    Row(
        Modifier
            .height(androidx.compose.foundation.layout.IntrinsicSize.Min)
            .semantics(mergeDescendants = true) { contentDescription = "$role $label, $time" },
    ) {
        // The dot sits on the first line of text; the start also draws the line down to the end's dot.
        androidx.compose.foundation.Canvas(Modifier.width(10.dp).fillMaxHeight()) {
            val y = style.lineHeight.toPx() / 2
            val r = 5.dp.toPx()
            val dot = androidx.compose.ui.geometry.Offset(r, y)
            if (!end) {
                val next = androidx.compose.ui.geometry.Offset(r, size.height + STOP_GAP.toPx() + y)
                drawLine(accent.copy(alpha = 0.45f), dot, next, strokeWidth = 2.dp.toPx())
            }
            drawCircle(accent, r, dot)
            if (!end) drawCircle(surface, r / 2, dot)
        }
        Text(
            label,
            style = style,
            maxLines = 2,
            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f).padding(start = 12.dp, end = 12.dp),
        )
        Text(time, style = MaterialTheme.typography.bodyMedium.copy(lineHeight = style.lineHeight), color = MaterialTheme.colorScheme.onSurfaceVariant)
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
