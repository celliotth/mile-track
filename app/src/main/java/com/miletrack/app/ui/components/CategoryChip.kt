package com.miletrack.app.ui.components

import androidx.compose.material3.AssistChip
import androidx.compose.material3.AssistChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.miletrack.app.domain.model.DriveCategory
import com.miletrack.app.ui.theme.MileBusiness
import com.miletrack.app.ui.theme.MilePersonal
import com.miletrack.app.ui.theme.MileUnclassified
import com.miletrack.app.ui.theme.MileVolunteer

@Composable
fun CategoryChip(category: DriveCategory, modifier: androidx.compose.ui.Modifier = androidx.compose.ui.Modifier) {
    val (label, container) = when (category) {
        DriveCategory.BUSINESS -> "Business" to MileBusiness.copy(alpha = 0.15f)
        DriveCategory.PERSONAL -> "Personal" to MilePersonal.copy(alpha = 0.15f)
        DriveCategory.VOLUNTEER -> "Volunteer" to MileVolunteer.copy(alpha = 0.15f)
        DriveCategory.UNCLASSIFIED -> "Unclassified" to MileUnclassified.copy(alpha = 0.12f)
    }
    val labelColor = when (category) {
        DriveCategory.BUSINESS -> MileBusiness
        DriveCategory.PERSONAL -> MilePersonal
        DriveCategory.VOLUNTEER -> MileVolunteer
        DriveCategory.UNCLASSIFIED -> MileUnclassified
    }
    AssistChip(
        onClick = {},
        enabled = false,
        modifier = modifier,
        label = { Text(label, color = labelColor) },
        colors = AssistChipDefaults.assistChipColors(
            disabledContainerColor = container,
            disabledLabelColor = labelColor,
        ),
        border = null,
    )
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