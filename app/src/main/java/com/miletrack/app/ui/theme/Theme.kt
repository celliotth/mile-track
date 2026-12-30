package com.miletrack.app.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

private val LightColors = lightColorScheme(
    primary = MileOrangeDeep,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFE3CF),
    onPrimaryContainer = Color(0xFF5A2300),
    secondary = Color(0xFF3D5AFE),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE0E6FF),
    onSecondaryContainer = Color(0xFF0B1B66),
    tertiary = Color(0xFF2FB36B),
    background = Color(0xFFF3F4F8),
    onBackground = Color(0xFF16181D),
    surface = Color.White,
    onSurface = Color(0xFF16181D),
    surfaceVariant = Color(0xFFF0F1F5),
    onSurfaceVariant = Color(0xFF5E6470),
    surfaceContainer = Color.White,
    surfaceContainerHigh = Color(0xFFF7F7FA),
    surfaceContainerHighest = Color(0xFFEDEEF2),
    surfaceContainerLow = Color.White,
    outline = Color(0xFFD5D8E0),
    outlineVariant = Color(0xFFE6E8EE),
    error = Color(0xFFD93025),
    errorContainer = Color(0xFFFDE7E5),
    onErrorContainer = Color(0xFF7A0E07),
)

private val DarkColors = darkColorScheme(
    primary = MileOrange,
    onPrimary = Color(0xFF2B1000),
    primaryContainer = Color(0xFF4A2410),
    onPrimaryContainer = Color(0xFFFFD9BF),
    secondary = Color(0xFF8FA2FF),
    onSecondary = Color(0xFF0B1B66),
    secondaryContainer = Color(0xFF26304F),
    onSecondaryContainer = Color(0xFFDDE2FF),
    tertiary = Color(0xFF5FD49A),
    background = Color(0xFF0C0F14),
    onBackground = Color(0xFFF1F1F4),
    surface = Color(0xFF151920),
    onSurface = Color(0xFFF1F1F4),
    surfaceVariant = Color(0xFF20252E),
    onSurfaceVariant = Color(0xFFA3ACBB),
    surfaceContainer = Color(0xFF191E26),
    surfaceContainerHigh = Color(0xFF212731),
    surfaceContainerHighest = Color(0xFF29303B),
    surfaceContainerLow = Color(0xFF151920),
    outline = Color(0xFF39414E),
    outlineVariant = Color(0xFF28303B),
    error = Color(0xFFFF6B5E),
    errorContainer = Color(0xFF4A1612),
    onErrorContainer = Color(0xFFFFDAD6),
)

/** Whether the app is drawing its dark theme (some custom drawing needs to know). */
val LocalIsDarkTheme = staticCompositionLocalOf { false }

/** The accent color the user picked in Settings. */
val LocalAccent = staticCompositionLocalOf { AccentColor.ORANGE }

private val MileShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

// Headlines sit tight (about 1.1 line height); body text keeps its looser lines and normal weight.
private val MileTypography = Typography().let { t ->
    t.copy(
        displaySmall = t.displaySmall.copy(lineHeight = 40.sp, letterSpacing = (-0.5).sp),
        headlineLarge = t.headlineLarge.copy(fontWeight = FontWeight.Bold, lineHeight = 35.sp, letterSpacing = (-0.5).sp),
        headlineMedium = t.headlineMedium.copy(fontWeight = FontWeight.Bold, lineHeight = 31.sp, letterSpacing = (-0.5).sp),
        headlineSmall = t.headlineSmall.copy(fontWeight = FontWeight.Bold, lineHeight = 27.sp),
        titleLarge = t.titleLarge.copy(fontWeight = FontWeight.Bold, lineHeight = 25.sp),
        titleMedium = t.titleMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
        titleSmall = t.titleSmall.copy(fontWeight = FontWeight.Medium, letterSpacing = 0.sp),
        bodyLarge = t.bodyLarge.copy(letterSpacing = 0.1.sp),
        bodyMedium = t.bodyMedium.copy(letterSpacing = 0.1.sp),
        bodySmall = t.bodySmall.copy(letterSpacing = 0.1.sp),
        labelLarge = t.labelLarge.copy(fontWeight = FontWeight.SemiBold),
        labelMedium = t.labelMedium.copy(letterSpacing = 0.2.sp),
    )
}

@Composable
fun MileTrackTheme(
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    accent: AccentColor = AccentColor.ORANGE,
    content: @Composable () -> Unit,
) {
    val systemDark = isSystemInDarkTheme()
    val darkTheme = when (themeMode) {
        ThemeMode.SYSTEM -> systemDark
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val colorScheme = if (darkTheme) {
        DarkColors.copy(
            primary = accent.dark,
            onPrimary = accent.onDark,
            primaryContainer = accent.darkContainer,
            onPrimaryContainer = accent.onDarkContainer,
            // Selected chips follow the app color too.
            secondaryContainer = accent.darkContainer,
            onSecondaryContainer = accent.onDarkContainer,
        )
    } else {
        LightColors.copy(
            primary = accent.light,
            primaryContainer = accent.lightContainer,
            onPrimaryContainer = accent.onLightContainer,
            secondaryContainer = accent.lightContainer,
            onSecondaryContainer = accent.onLightContainer,
        )
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            window.statusBarColor = Color.Transparent.toArgb()
            window.navigationBarColor = colorScheme.background.toArgb()
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !darkTheme
            WindowCompat.getInsetsController(window, view).isAppearanceLightNavigationBars = !darkTheme
        }
    }

    CompositionLocalProvider(LocalIsDarkTheme provides darkTheme, LocalAccent provides accent) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = MileTypography,
            shapes = MileShapes,
            content = content,
        )
    }
}
