package com.miletrack.app.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable

/** Which permission prompt the disclosure comes before. */
enum class LocationDisclosure { FOREGROUND, BACKGROUND, ACTIVITY }

/**
 * Prominent disclosure shown before Android's location prompts, as Google Play's User Data policy
 * requires for location used in the background: it says what is collected, why, and that it
 * happens when the app is closed, and needs a tap on Continue before the system prompt appears.
 */
@Composable
fun LocationDisclosureDialog(
    kind: LocationDisclosure,
    onContinue: () -> Unit,
    onNotNow: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onNotNow,
        title = {
            Text(
                when (kind) {
                    LocationDisclosure.FOREGROUND -> "LocalMiles uses your location"
                    LocationDisclosure.BACKGROUND -> "Allow location all the time"
                    LocationDisclosure.ACTIVITY -> "LocalMiles uses physical activity"
                },
            )
        },
        text = {
            Text(
                when (kind) {
                    LocationDisclosure.FOREGROUND ->
                        "LocalMiles collects location data to detect your drives and record their route and " +
                            "distance automatically, even when the app is closed or not in use.\n\n" +
                            "Your trips are stored only on this phone. Trip start and end points are sent to " +
                            "your phone's address lookup service to show street addresses.\n\n" +
                            "LocalMiles also asks for physical activity, only to notice when you start and stop " +
                            "riding in a vehicle. It doesn't count steps or track workouts, and activity data " +
                            "never leaves this phone. It asks for notifications too, to ask how to sort " +
                            "each trip."
                    LocationDisclosure.BACKGROUND ->
                        "To log drives without opening the app, LocalMiles needs location access even when " +
                            "the app is closed or not in use. A notification shows whenever it is watching " +
                            "for or recording a drive.\n\n" +
                            "On the next screen, choose \"Allow all the time\"."
                    LocationDisclosure.ACTIVITY ->
                        "LocalMiles uses physical activity only to notice when you start and stop riding in " +
                            "a vehicle, so drives are logged without you opening the app, even when it is " +
                            "closed or not in use.\n\n" +
                            "It doesn't count steps or track workouts, and activity data never leaves " +
                            "this phone."
                },
            )
        },
        confirmButton = { TextButton(onClick = onContinue) { Text("Continue") } },
        dismissButton = { TextButton(onClick = onNotNow) { Text("Not now") } },
    )
}
