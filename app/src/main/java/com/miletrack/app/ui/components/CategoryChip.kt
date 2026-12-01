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

/**
 * Category tag on trip cards. A plain badge rather than a disabled chip, with separate
 * dark-mode colors: the original dark purple/green were unreadable on the dark background.
 */
@Composable
fun CategoryChip(category: DriveCategory, modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val textColor = if (dark) category.lightTextColor() else category.color().copy(
        red = category.color().red * 0.6f,
        green = category.color().green * 0.6f,
        blue = category.color().blue * 0.6f,
    )
    val background = category.color().copy(alpha = if (dark) 0.35f else 0.18f)
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(8.dp),
        color = background,
    ) {
        Text(
            category.label,
            color = textColor,
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

@Composable
fun MilesBadge(miles: Double, useMetric: Boolean) {
    val display = if (useMetric) "%.1f km".format(miles * 1.60934) else "%.2f mi".format(miles)
    AssistChip(
        onClick = {},
        enabled = false,
        label = {
            Text(
                display,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
        },
        colors = AssistChipDefaults.assistChipColors(
            disabledContainerColor = MaterialTheme.colorScheme.primaryContainer,
            disabledLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
        ),
        border = null,
    )
}