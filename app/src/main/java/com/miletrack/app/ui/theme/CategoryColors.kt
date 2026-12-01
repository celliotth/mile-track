package com.miletrack.app.ui.theme

import androidx.compose.ui.graphics.Color
import com.miletrack.app.domain.model.DriveCategory

/** One color per category, used by trip tags, charts and legends so they always match. */
fun DriveCategory.color(): Color = when (this) {
    DriveCategory.BUSINESS -> Color(0xFF43A047) // green
    DriveCategory.PERSONAL -> Color(0xFF8E24AA) // purple
    DriveCategory.VOLUNTEER -> Color(0xFF00ACC1) // teal
    DriveCategory.UNCLASSIFIED -> Color(0xFF9E9E9E) // gray
}

/** Readable text color for a category label on a dark background. */
fun DriveCategory.lightTextColor(): Color = when (this) {
    DriveCategory.BUSINESS -> Color(0xFFA5D6A7)
    DriveCategory.PERSONAL -> Color(0xFFE1BEE7)
    DriveCategory.VOLUNTEER -> Color(0xFF80DEEA)
    DriveCategory.UNCLASSIFIED -> Color(0xFFE0E0E0)
}

/** Stacking and legend order everywhere. */
val CategoryDisplayOrder = listOf(
    DriveCategory.BUSINESS,
    DriveCategory.PERSONAL,
    DriveCategory.VOLUNTEER,
    DriveCategory.UNCLASSIFIED,
)
