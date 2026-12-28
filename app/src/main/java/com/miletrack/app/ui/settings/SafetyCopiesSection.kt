package com.miletrack.app.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.miletrack.app.data.backup.SafetyCopies
import com.miletrack.app.ui.LocalAppContainer
import com.miletrack.app.ui.components.ExpandingSettingRow
import com.miletrack.app.ui.components.countOf
import com.miletrack.app.ui.time.AndroidMileTrackTimeFormat
import kotlinx.coroutines.launch

/** Settings → Safety copies: automatic copies kept on the phone; bring back missing trips. */
@Composable
fun SafetyCopiesSection() {
    val container = LocalAppContainer.current
    val safety = container.safetyCopies ?: return
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    var copies by remember { mutableStateOf(emptyList<SafetyCopies.Copy>()) }
    var confirm by remember { mutableStateOf<SafetyCopies.Copy?>(null) }
    LaunchedEffect(refresh) {
        copies = safety.list()
        // Older copies don't have their place count in the name, so those files are read one by one.
        copies.forEach { copy ->
            if (copy.placeCount == null) {
                val counted = safety.withPlaceCount(copy)
                copies = copies.map { if (it.file == counted.file) counted else it }
            }
        }
    }

    ExpandingSettingRow(
        "Safety copies on this phone",
        summary = copies.firstOrNull()?.let {
            "Last copy ${AndroidMileTrackTimeFormat.formatTripTimestamp(context, it.takenAtMillis)} · ${holds(it)}"
        } ?: "No copies yet",
        subtitle = "LocalMiles keeps automatic copies of your trips, saved places and rules on this phone. " +
            "If any go missing, restore them here. Only what is missing is added back; nothing you have now changes.",
    ) {
        if (copies.isEmpty()) {
            Text("No copies yet. One is made when the app starts and before a trip is deleted.", style = MaterialTheme.typography.bodySmall)
        }
        copies.forEach { copy ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(AndroidMileTrackTimeFormat.formatTripTimestamp(context, copy.takenAtMillis), style = MaterialTheme.typography.bodyMedium)
                    Text(holds(copy), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = { confirm = copy }) { Text("Restore") }
            }
        }
        TextButton(onClick = { scope.launch { safety.takeNow(); refresh++ } }) { Text("Make a copy now") }
    }

    confirm?.let { copy ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Bring back what's missing?") },
            text = {
                Text(
                    "Adds back any trips, saved places and rules from this copy (${holds(copy)}) that aren't on your phone now. " +
                        "What you have now stays as it is.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirm = null
                    container.restoreRunner?.start { onProgress -> safety.restoreMissing(copy, onProgress) }
                }) { Text("Restore") }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } },
        )
    }
}

private fun holds(copy: SafetyCopies.Copy) =
    listOfNotNull(countOf(copy.tripCount, "trip"), copy.placeCount?.let { countOf(it, "place") }).joinToString(" · ")
