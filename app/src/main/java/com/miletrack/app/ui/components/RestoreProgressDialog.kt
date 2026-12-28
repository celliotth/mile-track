package com.miletrack.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.miletrack.app.data.backup.RestoreState

/**
 * Covers the app while a backup is being restored, then says how it went. It can't be closed until
 * the restore is over, so half-restored trips are never taken for the finished list.
 */
@Composable
fun RestoreProgressDialog(state: RestoreState, onClose: () -> Unit) {
    val running = state is RestoreState.Reading || state is RestoreState.Adding
    AlertDialog(
        onDismissRequest = { if (!running) onClose() },
        title = {
            Text(
                when (state) {
                    is RestoreState.Finished -> "Ready to go"
                    RestoreState.Failed -> "Restore didn't work"
                    else -> "Restoring your trips"
                },
            )
        },
        text = {
            when (state) {
                RestoreState.Reading -> Progress("Reading your backup…", fraction = null)
                is RestoreState.Adding ->
                    if (state.done < state.total) {
                        Progress(
                            "${state.done} of ${state.total} trips",
                            fraction = state.done.toFloat() / state.total,
                        )
                    } else {
                        Progress("Finishing up…", fraction = null)
                    }
                is RestoreState.Finished -> Text(finishedText(state.tripsAdded, state.placesAdded))
                RestoreState.Failed -> Text(
                    "LocalMiles couldn't restore from that backup. Nothing on your phone was changed.",
                )
            }
        },
        confirmButton = {
            if (!running) TextButton(onClick = onClose) { Text(if (state is RestoreState.Failed) "Close" else "Done") }
        },
    )
}

internal fun finishedText(trips: Int, places: Int): String {
    val parts = listOfNotNull(
        if (trips > 0) countOf(trips, "trip") else null,
        if (places > 0) countOf(places, "saved place") else null,
    )
    if (parts.isEmpty()) return "The restore is finished. There were no trips or places to add."
    return parts.joinToString(" and ") + (if (trips + places == 1) " is" else " are") + " back on your phone."
}

internal fun countOf(n: Int, noun: String) = if (n == 1) "1 $noun" else "$n ${noun}s"

/** A null [fraction] shows a moving bar, for steps that can't be counted. */
@Composable
private fun Progress(label: String, fraction: Float?) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(label)
        val bar = Modifier.fillMaxWidth().testTag("restore_progress")
        if (fraction == null) LinearProgressIndicator(bar) else LinearProgressIndicator(progress = { fraction }, modifier = bar)
        Text(
            "Keep LocalMiles open until this is done.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
