package com.miletrack.app.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Rule
import androidx.compose.material3.Button
import androidx.compose.material3.Card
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.miletrack.app.data.local.DriveEntity
import com.miletrack.app.domain.model.DriveCategory
import com.miletrack.app.ui.LocalAppContainer
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DriveListScreen(
    onAddManual: () -> Unit,
    onEditDrive: (Long) -> Unit,
    onOpenRules: () -> Unit,
) {
    val container = LocalAppContainer.current
    val drives by container.repository.drives.collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    val dateFmt = DateTimeFormatter.ofPattern("MMM d · HH:mm")

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Trips") },
                actions = {
                    IconButton(onClick = onOpenRules) {
                        Icon(Icons.Default.Rule, contentDescription = "Rules")
                    }
                },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = onAddManual) {
                Icon(Icons.Default.Add, contentDescription = "Add drive")
            }
        },
    ) { padding ->
        if (drives.isEmpty()) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(24.dp),
                verticalArrangement = Arrangement.Center,
            ) {
                Text("No drives yet", style = MaterialTheme.typography.titleLarge)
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
                items(drives, key = { it.id }) { drive ->
                    DriveRow(
                        drive = drive,
                        dateFmt = dateFmt,
                        onBusiness = {
                            scope.launch { container.repository.updateCategory(drive.id, DriveCategory.BUSINESS) }
                        },
                        onPersonal = {
                            scope.launch { container.repository.updateCategory(drive.id, DriveCategory.PERSONAL) }
                        },
                        onDelete = { scope.launch { container.repository.deleteDrive(drive.id) } },
                        onOpen = { onEditDrive(drive.id) },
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
    dateFmt: DateTimeFormatter,
    onBusiness: () -> Unit,
    onPersonal: () -> Unit,
    onDelete: () -> Unit,
    onOpen: () -> Unit,
) {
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
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp),
            onClick = onOpen,
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                val start = Instant.ofEpochMilli(drive.startTimeMillis).atZone(ZoneId.systemDefault())
                Text("%.2f mi · %s".format(drive.distanceMiles, drive.category.name), style = MaterialTheme.typography.titleMedium)
                Text(dateFmt.format(start), style = MaterialTheme.typography.bodySmall)
                Text(drive.startAddress, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 4.dp))
                Text("→ ${drive.endAddress}", style = MaterialTheme.typography.bodyMedium)
                Row(
                    modifier = Modifier.padding(top = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TextButton(onClick = onPersonal) { Text("Personal") }
                    TextButton(onClick = onBusiness) { Text("Business") }
                }
            }
        }
    }
}