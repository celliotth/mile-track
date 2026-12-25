package com.miletrack.app.ui.settings

import android.widget.Toast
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
    LaunchedEffect(refresh) { copies = safety.list() }

    ExpandingSettingRow(
        "Safety copies on this phone",
        summary = copies.firstOrNull()?.let {
            "Last copy ${AndroidMileTrackTimeFormat.formatTripTimestamp(context, it.takenAtMillis)} · ${it.tripCount} trips"
        } ?: "No copies yet",
        subtitle = "LocalMiles keeps automatic copies of your trips on this phone. If trips go missing, " +
            "restore them here. Only missing trips are added back; nothing you have now changes.",
    ) {
        if (copies.isEmpty()) {
            Text("No copies yet. One is made when the app starts and before a trip is deleted.", style = MaterialTheme.typography.bodySmall)
        }
        copies.forEach { copy ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 2.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(AndroidMileTrackTimeFormat.formatTripTimestamp(context, copy.takenAtMillis), style = MaterialTheme.typography.bodyMedium)
                    Text("${copy.tripCount} trips", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                TextButton(onClick = { confirm = copy }) { Text("Restore") }
            }
        }
        TextButton(onClick = { scope.launch { safety.takeNow(); refresh++ } }) { Text("Make a copy now") }
    }

    confirm?.let { copy ->
        AlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text("Bring back missing trips?") },
            text = {
                Text(
                    "Adds back any trips from this copy (${copy.tripCount} trips) that aren't on your phone now. " +
                        "Trips you have now stay as they are.",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    confirm = null
                    scope.launch {
                        val added = runCatching { safety.restoreMissing(copy) }.getOrElse { -1 }
                        Toast.makeText(
                            context,
                            when {
                                added < 0 -> "Couldn't read that copy"
                                added == 0 -> "No missing trips in that copy"
                                else -> "Brought back $added trip${if (added == 1) "" else "s"}"
                            },
                            Toast.LENGTH_LONG,
                        ).show()
                        refresh++
                    }
                }) { Text("Restore") }
            },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text("Cancel") } },
        )
    }
}
