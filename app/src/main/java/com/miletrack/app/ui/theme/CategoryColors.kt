package com.miletrack.app.ui.theme

import androidx.compose.ui.graphics.Color
import com.miletrack.app.domain.model.DriveCategory

/** One color per category, used by trip tags, charts and legends so they always match. */
fun DriveCategory.color(): Color = when (this) {
    DriveCategory.BUSINESS -> Color(0xFF2FB36B) // green
    DriveCategory.PERSONAL -> Color(0xFF9B5CF6) // violet
    DriveCategory.VOLUNTEER -> Color(0xFF1EA7E0) // sky blue
    DriveCategory.UNCLASSIFIED -> Color(0xFF9AA0A6) // gray
}

/** Readable text color for a category label on a dark background. */
fun DriveCategory.lightTextColor(): Color = when (this) {
    DriveCategory.BUSINESS -> Color(0xFF8EE6B4)
    DriveCategory.PERSONAL -> Color(0xFFD3BCFF)
    DriveCategory.VOLUNTEER -> Color(0xFF9ADCF7)
    DriveCategory.UNCLASSIFIED -> Color(0xFFE0E3E7)
}

/** Stacking and legend order everywhere. */
val CategoryDisplayOrder = listOf(
    DriveCategory.BUSINESS,
    DriveCategory.PERSONAL,
    DriveCategory.VOLUNTEER,
    DriveCategory.UNCLASSIFIED,
)
