package com.miletrack.app.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AirlineSeatReclineNormal
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.miletrack.app.domain.passenger.PassengerChoice
import com.miletrack.app.domain.passenger.PassengerState
import java.time.ZoneId
import java.time.ZonedDateTime

/** Asks how long to stay in passenger mode. [driving] words "this ride" for a trip in progress. */
@Composable
fun PassengerModeDialog(driving: Boolean, onPick: (PassengerChoice) -> Unit, onDismiss: () -> Unit) {
    val choices = PassengerState.choicesAt(ZonedDateTime.now())
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.AirlineSeatReclineNormal, contentDescription = null) },
        title = { Text("Riding as a passenger?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Trips while passenger mode is on aren't saved. Pick how long:",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                choices.forEach { choice ->
                    val label = if (choice == PassengerChoice.THIS_RIDE && !driving) "Just my next ride" else choice.label
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(role = Role.Button) { onPick(choice) },
                    ) {
                        Text(label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(14.dp))
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** "Passenger mode is on until 12:00 PM" with a button to turn it off; nothing when off. */
@Composable
fun PassengerModeCard(state: PassengerState, onTurnOff: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val now = System.currentTimeMillis()
    val span = state.describe(now, ZoneId.systemDefault(), android.text.format.DateFormat.is24HourFormat(context)) ?: return
    GlassCard(modifier = modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.AirlineSeatReclineNormal, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("Passenger mode is on", style = MaterialTheme.typography.titleSmall)
                Text(
                    if (span.startsWith("until")) "Trips aren't saved $span." else "Trips aren't saved for $span.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            TextButton(onClick = onTurnOff) { Text("Turn off") }
        }
    }
}
