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
import com.miletrack.app.ui.theme.MileBusiness
import com.miletrack.app.ui.theme.MilePersonal
import com.miletrack.app.ui.theme.MileUnclassified
import com.miletrack.app.ui.theme.MileVolunteer

/**
 * Category tag on trip cards. A plain badge rather than a disabled chip, with separate
 * dark-mode colors: the original dark purple/green were unreadable on the dark background.
 */
@Composable
fun CategoryChip(category: DriveCategory, modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier) {
    val dark = MaterialTheme.colorScheme.background.luminance() < 0.5f
    val textColor = when (category) {
        DriveCategory.BUSINESS -> if (dark) Color(0xFFA5D6A7) else MileBusiness
        DriveCategory.PERSONAL -> if (dark) Color(0xFFE1BEE7) else MilePersonal
        DriveCategory.VOLUNTEER -> if (dark) Color(0xFF80DEEA) else MileVolunteer
        DriveCategory.UNCLASSIFIED -> if (dark) Color(0xFFE0E0E0) else MileUnclassified
    }
    val background = when (category) {
        DriveCategory.BUSINESS -> MileBusiness
        DriveCategory.PERSONAL -> MilePersonal
        DriveCategory.VOLUNTEER -> MileVolunteer
        DriveCategory.UNCLASSIFIED -> MileUnclassified
    }.copy(alpha = if (dark) 0.35f else 0.15f)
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