package com.miletrack.app.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Rule
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.miletrack.app.ui.time.AndroidMileTrackTimeFormat
import com.miletrack.app.data.local.DriveEntity
import com.miletrack.app.domain.model.DriveCategory
import com.miletrack.app.ui.LocalAppContainer
import com.miletrack.app.ui.components.CategoryChip
import com.miletrack.app.ui.components.MilesBadge
import com.miletrack.app.ui.LocalHealthActions
import com.miletrack.app.ui.components.PermissionHealthBanner
import com.miletrack.app.tracking.ActiveDriveMonitor
import com.miletrack.app.tracking.TrackingNotificationHelper
import com.miletrack.app.ui.health.RefreshPermissionHealthOnResume
import com.miletrack.app.ui.navigation.DriveListFilterState
import androidx.compose.runtime.LaunchedEffect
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
    val placeLabels = remember(savedPlaces) {
        savedPlaces.map {
            com.miletrack.app.domain.places.PlaceLabelCandidate(it.name, it.latitude, it.longitude, it.radiusMeters)
        }
    }
    val activeDrive by ActiveDriveMonitor.active.collectAsState()
    val scope = rememberCoroutineScope()
    val appContext = LocalContext.current.applicationContext
    var mergeSelectMode by remember { mutableStateOf(false) }
    var selectedForMerge by remember { mutableStateOf(setOf<Long>()) }
    var categoryFilter by remember { mutableStateOf<DriveCategory?>(null) }

    LaunchedEffect(DriveListFilterState.pendingCategory) {
        DriveListFilterState.pendingCategory?.let {
            categoryFilter = it
            DriveListFilterState.pendingCategory = null
        }
    }

    val visibleDrives = remember(drives, categoryFilter) {
        if (categoryFilter == null) drives else drives.filter { it.category == categoryFilter }
    }

    fun exitMergeMode() {
        mergeSelectMode = false
        selectedForMerge = emptySet()
    }

    RefreshPermissionHealthOnResume(container.permissionHealthMonitor)

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        when {
                            mergeSelectMode -> "Select 2 trips to merge"
                            categoryFilter != null -> "Trips · ${categoryFilter!!.name.lowercase()}"
                            else -> "Trips"
                        },
                    )
                },
                actions = {
                    if (mergeSelectMode) {
                        TextButton(onClick = { exitMergeMode() }) { Text("Cancel") }
                        TextButton(
                            enabled = selectedForMerge.size == 2,
                            onClick = {
                                val ids = selectedForMerge.toList()
                                scope.launch {
                                    container.repository.mergeDrives(ids[0], ids[1])
                                    exitMergeMode()
                                }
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
                        IconButton(onClick = onOpenRules) {
                            Icon(Icons.Default.Rule, contentDescription = "Rules")
                        }
                    }
                },
            )
        },
        floatingActionButton = {
            if (!mergeSelectMode) {
                FloatingActionButton(onClick = onAddManual) {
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
                    "MileTrack records trips automatically when you drive. " +
                        "Grant background location and disable battery optimization in Settings.",
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
            ) {
                item {
                    PermissionHealthBanner(
                        report = health,
                        onFix = healthActions.onFixKind,
                        onOpenSettings = onOpenSettings,
                    )
                }
                activeDrive?.let { live ->
                    item {
                        ActiveDriveBanner(live, settings.useMetric)
                    }
                }
                if (categoryFilter != null) {
                    item {
                        TextButton(onClick = { categoryFilter = null }) {
                            Text("Clear filter")
                        }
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
                        useMetric = settings.useMetric,
                        selectedForMerge = selected,
                        onToggleSelect = {
                            selectedForMerge = if (selected) {
                                selectedForMerge - drive.id
                            } else if (selectedForMerge.size < 2) {
                                selectedForMerge + drive.id
                            } else {
                                selectedForMerge
                            }
                        },
                        onBusiness = {
                            TrackingNotificationHelper.dismissDriveComplete(appContext, drive.id)
                            scope.launch { container.repository.updateCategory(drive.id, DriveCategory.BUSINESS) }
                        },
                        onPersonal = {
                            TrackingNotificationHelper.dismissDriveComplete(appContext, drive.id)
                            scope.launch { container.repository.updateCategory(drive.id, DriveCategory.PERSONAL) }
                        },
                        onVolunteer = {
                            TrackingNotificationHelper.dismissDriveComplete(appContext, drive.id)
                            scope.launch { container.repository.updateCategory(drive.id, DriveCategory.VOLUNTEER) }
                        },
                        onDelete = {
                            TrackingNotificationHelper.dismissDriveComplete(appContext, drive.id)
                            scope.launch { container.repository.deleteDrive(drive.id) }
                        },
                        onOpen = { onEditDrive(drive.id) },
                    )
                }
            }
        }
    }
}

@Composable
private fun ActiveDriveBanner(
    snapshot: com.miletrack.app.tracking.ActiveDriveSnapshot,
    useMetric: Boolean,
) {
    val unit = if (useMetric) "km" else "mi"
    val distance = if (useMetric) snapshot.distanceMiles * 1.60934 else snapshot.distanceMiles
    val minutes = TimeUnit.MILLISECONDS.toMinutes(snapshot.elapsedMillis()).coerceAtLeast(0)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("Drive in progress", style = MaterialTheme.typography.titleMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold)
            Text("%.1f %s · %d min".format(distance, unit, minutes))
            val context = LocalContext.current
            androidx.compose.material3.Button(
                onClick = {
                    context.startActivity(com.miletrack.app.emergency.EmergencyAlertActivity.intent(context))
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 12.dp)
                    .height(64.dp),
                colors = androidx.compose.material3.ButtonDefaults.buttonColors(
                    containerColor = androidx.compose.ui.graphics.Color(0xFFB3261E),
                    contentColor = androidx.compose.ui.graphics.Color.White,
                ),
            ) {
                Text(
                    "I need help",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.Bold,
                )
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
    useMetric: Boolean,
    selectedForMerge: Boolean,
    onToggleSelect: () -> Unit,
    onBusiness: () -> Unit,
    onPersonal: () -> Unit,
    onVolunteer: () -> Unit,
    onDelete: () -> Unit,
    onOpen: () -> Unit,
) {
    val context = LocalContext.current
    val cardModifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 16.dp, vertical = 6.dp)
        .then(
            if (selectedForMerge) {
                Modifier.border(
                    width = 2.dp,
                    color = MaterialTheme.colorScheme.primary,
                    shape = RoundedCornerShape(12.dp),
                )
            } else {
                Modifier
            },
        )

  val cardContent = @Composable {
        Card(
            modifier = cardModifier,
            onClick = {
                if (mergeSelectMode) onToggleSelect() else onOpen()
            },
            colors = if (selectedForMerge) {
                CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)
            } else {
                CardDefaults.cardColors()
            },
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    MilesBadge(drive.distanceMiles, useMetric)
                    CategoryChip(drive.category)
                    if (mergeSelectMode) {
                        Text(
                            if (selectedForMerge) "Selected" else "Tap to select",
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }
                Text(
                    AndroidMileTrackTimeFormat.formatTripTimestamp(context, drive.startTimeMillis),
                    style = MaterialTheme.typography.bodySmall,
                )
                Text(startLabel, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
                Text("→ $endLabel", style = MaterialTheme.typography.bodyMedium)
                if (drive.organization.isNotBlank()) {
                    Text(
                        drive.organization,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                // Quick-pick buttons only for trips still waiting on a category; once a trip has one
                // they were easy to bump by accident. Change it from the trip detail instead.
                if (!mergeSelectMode && drive.category == DriveCategory.UNCLASSIFIED) {
                    Row(
                        modifier = Modifier.padding(top = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        TextButton(onClick = onPersonal) { Text("Personal") }
                        TextButton(onClick = onBusiness) { Text("Business") }
                        TextButton(onClick = onVolunteer) { Text("Volunteer") }
                    }
                }
            }
        }
    }

    if (mergeSelectMode) {
        cardContent()
    } else {
        val state = rememberSwipeToDismissBoxState(
            confirmValueChange = {
                if (it == SwipeToDismissBoxValue.EndToStart) {
                    onDelete()
                    true
                } else {
                    false
                }
            },
        )
        SwipeToDismissBox(
            state = state,
            enableDismissFromStartToEnd = false,
            backgroundContent = {
                Text(
                    "Delete",
                    color = MaterialTheme.colorScheme.error,
                    modifier = Modifier.padding(16.dp),
                )
            },
        ) {
            cardContent()
        }
    }
}