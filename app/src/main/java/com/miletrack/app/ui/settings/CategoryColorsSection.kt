package com.miletrack.app.ui.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.miletrack.app.data.settings.UserSettings
import com.miletrack.app.domain.model.DriveCategory
import com.miletrack.app.ui.components.CategoryChip
import com.miletrack.app.ui.components.CollapsibleSettingsSection
import com.miletrack.app.ui.theme.CategoryDisplayOrder
import com.miletrack.app.ui.theme.CategoryPalette
import com.miletrack.app.ui.theme.color

/** Settings → Category colors: pick the color used for each category across the app. */
@Composable
fun CategoryColorsSection(settings: UserSettings, persist: ((UserSettings) -> UserSettings) -> Unit) {
    CollapsibleSettingsSection(
        "Category colors",
        summary = if (settings.categoryColors.isEmpty()) "Default colors" else "Custom colors",
        subtitle = "Used for trip tags, charts, rules and reports.",
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            CategoryDisplayOrder.forEach { category ->
                val current = category.color()
                Column {
                    CategoryChip(category)
                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.padding(top = 8.dp),
                    ) {
                        items(CategoryPalette.choices) { choice ->
                            Swatch(
                                color = choice,
                                selected = choice.toArgb() == current.toArgb(),
                                label = "${category.label} color",
                                onClick = {
                                    persist { s ->
                                        s.copy(categoryColors = s.categoryColors + (category to (choice.toArgb().toLong() and 0xFFFFFFFFL)))
                                    }
                                },
                            )
                        }
                    }
                }
            }
            if (settings.categoryColors.isNotEmpty()) {
                OutlinedButton(onClick = { persist { it.copy(categoryColors = emptyMap()) } }) {
                    Text("Reset to default colors")
                }
            }
        }
    }
}

@Composable
private fun Swatch(color: Color, selected: Boolean, label: String, onClick: () -> Unit) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(color)
            .then(
                if (selected) Modifier.border(BorderStroke(3.dp, MaterialTheme.colorScheme.onSurface), CircleShape) else Modifier,
            )
            .clickable(onClick = onClick)
            .semantics {
                contentDescription = label
                this.selected = selected
            },
    ) {
        if (selected) Icon(Icons.Default.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
    }
}
