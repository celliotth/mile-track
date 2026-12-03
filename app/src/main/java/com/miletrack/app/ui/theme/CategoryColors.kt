package com.miletrack.app.ui.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toArgb
import com.miletrack.app.domain.model.DriveCategory

/** Default color per category. */
fun DriveCategory.defaultColor(): Color = when (this) {
    DriveCategory.BUSINESS -> Color(0xFF2FB36B) // green
    DriveCategory.PERSONAL -> Color(0xFF9B5CF6) // violet
    DriveCategory.VOLUNTEER -> Color(0xFF1EA7E0) // sky blue
    DriveCategory.UNCLASSIFIED -> Color(0xFF9AA0A6) // gray
}

/**
 * The colors in use right now. The app sets this from the user's settings; because it's
 * Compose state, every pill, chart and legend redraws when the user picks a new color.
 */
object CategoryPalette {
    var overrides: Map<DriveCategory, Long> by mutableStateOf(emptyMap())

    /** Colors offered in Settings; each reads well on light and dark backgrounds. */
    val choices: List<Color> = listOf(
        Color(0xFF2FB36B), Color(0xFF14B8A6), Color(0xFF1EA7E0), Color(0xFF3B82F6),
        Color(0xFF6366F1), Color(0xFF9B5CF6), Color(0xFFD946EF), Color(0xFFEC4899),
        Color(0xFFE5484D), Color(0xFFF97316), Color(0xFFF5A524), Color(0xFF9AA0A6),
    )

    fun argbFor(category: DriveCategory): Int = category.color().toArgb()
}

/** One color per category, used by trip tags, charts and legends so they always match. */
fun DriveCategory.color(): Color = CategoryPalette.overrides[this]?.let { Color(it) } ?: defaultColor()

/** Readable text color for a category label on a dark background. */
fun DriveCategory.lightTextColor(): Color = lerp(color(), Color.White, 0.55f)

/** Stacking and legend order everywhere. */
val CategoryDisplayOrder = listOf(
    DriveCategory.BUSINESS,
    DriveCategory.PERSONAL,
    DriveCategory.VOLUNTEER,
    DriveCategory.UNCLASSIFIED,
)
