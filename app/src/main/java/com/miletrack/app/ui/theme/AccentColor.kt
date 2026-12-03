package com.miletrack.app.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * The app's main color: the header glow, buttons, the selected tab, switches, map pins and route
 * lines. Each choice has a light-mode and a dark-mode version picked to stay readable.
 */
enum class AccentColor(
    val label: String,
    val light: Color,
    val lightContainer: Color,
    val onLightContainer: Color,
    val dark: Color,
    val onDark: Color,
    val darkContainer: Color,
    val onDarkContainer: Color,
    /** The softer second color of the header glow in light mode. */
    val glowLight: Color,
) {
    ORANGE(
        "Orange", Color(0xFFE85D04), Color(0xFFFFE3CF), Color(0xFF5A2300),
        Color(0xFFFF7A1A), Color(0xFF2B1000), Color(0xFF4A2410), Color(0xFFFFD9BF), Color(0xFFFFB020),
    ),
    BLUE(
        "Blue", Color(0xFF1E63D6), Color(0xFFDCE7FF), Color(0xFF0A2A66),
        Color(0xFF6EA4FF), Color(0xFF00214F), Color(0xFF16305C), Color(0xFFD6E3FF), Color(0xFF5AA0FF),
    ),
    GREEN(
        "Green", Color(0xFF1E8A4C), Color(0xFFD5F2E0), Color(0xFF07361C),
        Color(0xFF5FD49A), Color(0xFF00391C), Color(0xFF173D28), Color(0xFFC9F2D9), Color(0xFF7EDB9F),
    ),
    TEAL(
        "Teal", Color(0xFF00838F), Color(0xFFCFF1F4), Color(0xFF00363B),
        Color(0xFF4DD0DC), Color(0xFF00363B), Color(0xFF143B40), Color(0xFFC6F2F6), Color(0xFF5ED6E0),
    ),
    PURPLE(
        "Purple", Color(0xFF6D3FD1), Color(0xFFE7DEFF), Color(0xFF26105E),
        Color(0xFFB59CFF), Color(0xFF2A1366), Color(0xFF30245A), Color(0xFFE7DEFF), Color(0xFFB39BFF),
    ),
    PINK(
        "Pink", Color(0xFFC2185B), Color(0xFFFFD9E4), Color(0xFF4F0021),
        Color(0xFFFF7FAA), Color(0xFF4F0021), Color(0xFF4A1A2C), Color(0xFFFFD9E4), Color(0xFFFF8FB4),
    ),
    RED(
        "Red", Color(0xFFC62828), Color(0xFFFFDAD6), Color(0xFF5C0A0A),
        Color(0xFFFF7A70), Color(0xFF5C0A0A), Color(0xFF4A1A18), Color(0xFFFFDAD6), Color(0xFFFF8A80),
    ),
    GRAPHITE(
        "Graphite", Color(0xFF455066), Color(0xFFE1E5EE), Color(0xFF1A2130),
        Color(0xFFAEB8CC), Color(0xFF1A2130), Color(0xFF2B3240), Color(0xFFE1E5EE), Color(0xFF9AA6BD),
    ),
    ;

    companion object {
        fun parse(raw: String?): AccentColor = entries.firstOrNull { it.name == raw } ?: ORANGE
    }
}
