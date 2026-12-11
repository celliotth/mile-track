package com.miletrack.app.ui.components

import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.miletrack.app.domain.model.DriveCategory
import com.miletrack.app.ui.theme.color
import com.miletrack.app.ui.theme.lightTextColor

/** Category tag: the same colored pill everywhere (trips, rules, detail). */
@Composable
fun CategoryChip(category: DriveCategory, modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier) {
    StatusPill(category.label, category.color(), modifier)
}

/** A trip's distance, large, with a small unit. */
@Composable
fun MilesBadge(miles: Double, useMetric: Boolean) {
    val value = if (useMetric) "%.1f".format(miles * 1.60934) else "%.1f".format(miles)
    androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.Bottom) {
        Text(value, style = MaterialTheme.typography.headlineSmall, color = MaterialTheme.colorScheme.onSurface)
        Text(
            if (useMetric) " km" else " mi",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = androidx.compose.ui.Modifier.padding(bottom = 3.dp),
        )
    }
}
