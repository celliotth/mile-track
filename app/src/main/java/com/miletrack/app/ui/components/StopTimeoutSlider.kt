package com.miletrack.app.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import com.miletrack.app.domain.model.StopTimeout

/** Picks how long a stop ends a trip. Saves when the finger lifts, so no Save button is needed. */
@Composable
fun StopTimeoutSlider(minutes: Double, onPicked: (Double) -> Unit, modifier: Modifier = Modifier) {
    var position by remember(minutes) { mutableFloatStateOf(minutes.toFloat()) }
    val label = StopTimeout.label(position.toDouble())
    Column(modifier) {
        Row(Modifier.fillMaxWidth()) {
            Text("Stop timeout", style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            Text(label, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
        }
        Text(
            "A trip ends after the car is stopped this long",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Slider(
            value = position,
            onValueChange = { position = it },
            onValueChangeFinished = { onPicked(StopTimeout.clean(position.toDouble())) },
            valueRange = StopTimeout.MIN_MINUTES.toFloat()..StopTimeout.MAX_MINUTES.toFloat(),
            steps = StopTimeout.SLIDER_STEPS,
            // Plain track: 23 dots would be noise, the number above says what's picked.
            colors = SliderDefaults.colors(
                inactiveTrackColor = MaterialTheme.colorScheme.outline,
                activeTickColor = Color.Transparent,
                inactiveTickColor = Color.Transparent,
            ),
            modifier = Modifier.semantics {
                contentDescription = "Stop timeout"
                stateDescription = label
            },
        )
        Row(Modifier.fillMaxWidth()) {
            Text(
                StopTimeout.label(StopTimeout.MIN_MINUTES),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            Text(
                StopTimeout.label(StopTimeout.MAX_MINUTES),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
