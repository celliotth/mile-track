package com.miletrack.app.ui.places

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.miletrack.app.data.backup.BackupPlaces
import com.miletrack.app.data.local.PlaceEntity
import com.miletrack.app.domain.places.PlaceImportMatcher
import com.miletrack.app.ui.components.countOf
import com.miletrack.app.ui.time.AndroidMileTrackTimeFormat

/** Import, step 1: which backup to take places from, or a file picked by hand. */
@Composable
fun ChooseBackupDialog(
    backups: List<BackupPlaces>,
    searching: Boolean,
    folderUnreadable: Boolean,
    onPick: (BackupPlaces) -> Unit,
    onChooseFile: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Import places from") },
        text = {
            LazyColumn {
                itemsIndexed(backups) { _, backup ->
                    Column(
                        Modifier.fillMaxWidth().clickable(role = Role.Button) { onPick(backup) }.heightIn(min = 56.dp).padding(vertical = 8.dp),
                    ) {
                        Text(
                            AndroidMileTrackTimeFormat.formatTripTimestamp(context, backup.takenAtMillis),
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                        Text(
                            "${countOf(backup.places.size, "place")} · " +
                                if (backup.inBackupFolder) "your backup folder" else "safety copy on this phone",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                }
                item {
                    val note = when {
                        searching -> "Looking through your backups…"
                        folderUnreadable -> "Couldn't read your backup folder. You can still choose a file from it."
                        backups.isEmpty() -> "No backups with saved places found. You can choose a backup or a places list yourself."
                        else -> "Backups with the same places are listed once."
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                        if (searching) CircularProgressIndicator(Modifier.padding(end = 12.dp).size(18.dp), strokeWidth = 2.dp)
                        Text(note, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onChooseFile) { Text("Choose a file") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Import, step 2: tick the places to add. Ones already saved start unticked. */
@Composable
fun PickPlacesDialog(
    places: List<PlaceEntity>,
    saved: List<PlaceEntity>,
    onAdd: (List<PlaceEntity>) -> Unit,
    onDismiss: () -> Unit,
) {
    val alreadySaved = remember(places, saved) { places.map { PlaceImportMatcher.isSaved(saved, it) } }
    var ticked by remember(places) { mutableStateOf(places.indices.filterNot { alreadySaved[it] }.toSet()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Which places?") },
        text = {
            Column {
                val all = ticked.size == places.size
                TextButton(onClick = { ticked = if (all) emptySet() else places.indices.toSet() }) {
                    Text(if (all) "Clear all" else "Select all")
                }
                LazyColumn(Modifier.weight(1f, fill = false)) {
                    itemsIndexed(places) { i, place ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                                .toggleable(value = i in ticked, role = Role.Checkbox) { on -> ticked = if (on) ticked + i else ticked - i }
                                .heightIn(min = 56.dp),
                        ) {
                            Checkbox(checked = i in ticked, onCheckedChange = null, modifier = Modifier.padding(end = 12.dp))
                            Column(Modifier.weight(1f)) {
                                Text(place.name, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                                val detail = listOfNotNull(
                                    "Already saved".takeIf { alreadySaved[i] },
                                    place.formattedAddress.takeIf { it.isNotBlank() },
                                ).joinToString(" · ")
                                if (detail.isNotEmpty()) Text(detail, style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = ticked.isNotEmpty(), onClick = { onAdd(places.filterIndexed { i, _ -> i in ticked }) }) {
                Text("Add ${countOf(ticked.size, "place")}")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}
