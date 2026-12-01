package com.miletrack.app.ui.components

import android.app.Activity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat

@Composable
fun MapStatusBarScrim(modifier: Modifier = Modifier) {
    val view = LocalView.current
    val darkTheme = MaterialTheme.colorScheme.background.luminance() < 0.45f
    val surface = MaterialTheme.colorScheme.surface
    val scrimTop = surface.copy(alpha = if (darkTheme) 0.75f else 0.9f)

    DisposableEffect(darkTheme, surface) {
        val window = (view.context as? Activity)?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        window?.statusBarColor = Color.Transparent.toArgb()
        controller?.isAppearanceLightStatusBars = true
        onDispose {
            window?.statusBarColor = surface.toArgb()
            controller?.isAppearanceLightStatusBars = !darkTheme
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(112.dp)
            .background(
                Brush.verticalGradient(
                    colors = listOf(scrimTop, Color.Transparent),
                ),
            ),
    )
}