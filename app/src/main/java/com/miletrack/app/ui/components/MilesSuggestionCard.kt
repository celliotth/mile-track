package com.miletrack.app.ui.components

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.miletrack.app.domain.miles.TripPoint
import com.miletrack.app.domain.navigation.MapDirectionsUriBuilder

/** Shown after an address was corrected: the suggested miles next to what the trip says now. */
@Composable
fun MilesSuggestionCard(
    suggestedMiles: String,
    currentMiles: String,
    explanation: String,
    start: TripPoint,
    end: TripPoint,
    onUse: () -> Unit,
    onKeep: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    Surface(
        modifier = modifier.fillMaxWidth().testTag("miles_suggestion"),
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant,
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("About $suggestedMiles miles with the new address", style = MaterialTheme.typography.titleMedium)
            Text(
                "This trip says $currentMiles. $explanation",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 4.dp, bottom = 8.dp),
            )
            EvenButtonRow(modifier = Modifier.fillMaxWidth()) {
                Button(onClick = onUse) { Text("Use $suggestedMiles") }
                OutlinedButton(onClick = onKeep) { Text("Keep $currentMiles") }
            }
            TextButton(
                onClick = {
                    val uri = MapDirectionsUriBuilder.drivingRouteUri(
                        start.latitude, start.longitude, end.latitude, end.longitude,
                    )
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri)))
                    } catch (_: ActivityNotFoundException) {
                        // No maps app or browser on this phone.
                    }
                },
            ) { Text("Check the miles in Google Maps") }
        }
    }
}
