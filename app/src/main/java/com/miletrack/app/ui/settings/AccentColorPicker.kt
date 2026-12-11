package com.miletrack.app.ui.settings

import androidx.compose.foundation.border
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.miletrack.app.ui.theme.AccentColor
import com.miletrack.app.ui.theme.LocalIsDarkTheme

/** Settings › Appearance: the app's main color (buttons, selected tab, header glow, map pins). */
@Composable
fun AccentColorPicker(selected: AccentColor, onSelect: (AccentColor) -> Unit) {
    val dark = LocalIsDarkTheme.current
    Column(Modifier.padding(top = 16.dp)) {
        Text("App color", style = MaterialTheme.typography.bodyMedium)
        Text(
            "Buttons, the selected tab, the glow behind titles, and map pins. Category colors are set separately.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
        ) {
            AccentColor.entries.forEach { accent ->
                val color = if (dark) accent.dark else accent.light
                val isOn = accent == selected
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .size(34.dp)
                        .clip(CircleShape)
                        .background(color)
                        .then(
                            if (isOn) Modifier.border(3.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier,
                        )
                        .clickable(role = Role.RadioButton) { onSelect(accent) }
                        .semantics {
                            this.selected = isOn
                            contentDescription = accent.label + if (accent == AccentColor.ORANGE) " (default)" else ""
                        },
                ) {
                    if (isOn) {
                        Icon(
                            Icons.Default.Check,
                            contentDescription = null,
                            tint = if (dark) accent.onDark else Color.White,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}
