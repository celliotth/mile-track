package com.miletrack.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.draw.drawBehind
import androidx.compose.runtime.getValue
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.miletrack.app.ui.theme.LocalIsDarkTheme

/** The warm glow behind every screen's title, fading into the page background. */
@Composable
fun headerGlow(): Brush {
    val dark = LocalIsDarkTheme.current
    val accent = com.miletrack.app.ui.theme.LocalAccent.current
    val bg = MaterialTheme.colorScheme.background
    return if (dark) {
        Brush.verticalGradient(
            0f to accent.light.copy(alpha = 0.26f),
            0.55f to accent.dark.copy(alpha = 0.06f),
            1f to bg,
        )
    } else {
        Brush.verticalGradient(
            0f to accent.glowLight.copy(alpha = 0.16f),
            0.6f to accent.dark.copy(alpha = 0.04f),
            1f to bg,
        )
    }
}

/**
 * Screen header: big bold title over a warm gradient, with an optional back/leading slot and
 * action buttons on the right. Handles the status bar inset itself.
 */
@Composable
fun MileHeader(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(headerGlow()),
    ) {
        Column(
            modifier = Modifier
                .windowInsetsPadding(WindowInsets.statusBars)
                .padding(start = 20.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
        ) {
            if (leading != null) {
                Box(Modifier.padding(bottom = 4.dp)) { leading() }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    style = MaterialTheme.typography.headlineMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                    modifier = Modifier.weight(1f),
                )
                Row(verticalAlignment = Alignment.CenterVertically, content = actions)
            }
            // Full width under the title and buttons, so small phones don't squeeze it.
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(end = 8.dp),
                )
            }
        }
    }
}

/** Rounded "glass" panel used for every card in the app. */
@Composable
fun GlassCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    highlighted: Boolean = false,
    contentPadding: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit,
) {
    val dark = LocalIsDarkTheme.current
    val scheme = MaterialTheme.colorScheme
    val border = when {
        highlighted -> BorderStroke(2.dp, scheme.primary)
        dark -> BorderStroke(1.dp, Color.White.copy(alpha = 0.07f))
        else -> BorderStroke(1.dp, scheme.outlineVariant)
    }
    val shape = RoundedCornerShape(22.dp)
    val sheen = if (dark) {
        Brush.verticalGradient(listOf(Color.White.copy(alpha = 0.045f), Color.Transparent))
    } else {
        Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent))
    }
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = shape,
        color = if (highlighted) scheme.primaryContainer else scheme.surface,
        border = border,
        shadowElevation = if (dark) 0.dp else 1.dp,
    ) {
        val clickMod = if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier
        Column(
            modifier = clickMod
                .background(sheen)
                .padding(contentPadding),
            content = content,
        )
    }
}

/** Small rounded status tag, e.g. a category or "Unclassified". */
@Composable
fun StatusPill(text: String, color: Color, modifier: Modifier = Modifier, filled: Boolean = false) {
    val dark = LocalIsDarkTheme.current
    val bg = if (filled) color else color.copy(alpha = if (dark) 0.22f else 0.14f)
    val fg = when {
        filled -> Color.White
        dark -> lerpToWhite(color, 0.45f)
        else -> darken(color, 0.35f)
    }
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .padding(horizontal = 10.dp, vertical = 4.dp),
    ) {
        Text(text, color = fg, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

private fun lerpToWhite(c: Color, t: Float) = Color(
    red = c.red + (1f - c.red) * t,
    green = c.green + (1f - c.green) * t,
    blue = c.blue + (1f - c.blue) * t,
    alpha = 1f,
)

private fun darken(c: Color, t: Float) = Color(red = c.red * (1 - t), green = c.green * (1 - t), blue = c.blue * (1 - t), alpha = 1f)

/** Small uppercase label above a group of content. */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text.uppercase(),
        style = MaterialTheme.typography.labelMedium,
        letterSpacing = 1.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = modifier,
    )
}

/** Round tinted badge holding an icon, used on section headers and list rows. */
@Composable
fun IconBadge(icon: ImageVector, tint: Color = MaterialTheme.colorScheme.primary, size: Dp = 36.dp) {
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
            .background(tint.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(size * 0.55f))
    }
}

data class FloatingNavItem(
    val label: String,
    val icon: ImageVector,
    val selected: Boolean,
    val testTag: String,
    val onClick: () -> Unit,
)

/**
 * Rounded bottom bar that floats above the page. The selected tab gets a "headlight": a small lamp
 * along the bar's top edge with a beam of light fading down over its icon.
 * Light mode: white bar, grey icons, accent-coloured lamp and icon.
 * Dark mode: accent-coloured bar, white icons, white lamp and beam.
 */
@Composable
fun FloatingNavBar(items: List<FloatingNavItem>, modifier: Modifier = Modifier) {
    val dark = LocalIsDarkTheme.current
    val scheme = MaterialTheme.colorScheme
    val barColor = if (dark) scheme.primary else Color.White
    // On the colored bar the lamp is white, like a real headlight, whatever the accent color.
    val idle = if (dark) Color.White.copy(alpha = 0.72f) else Color(0xFFB4B4B8)
    val light = if (dark) Color.White else scheme.primary
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(scheme.background)
            .navigationBarsPadding()
            .padding(horizontal = 20.dp, vertical = 10.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = barColor,
            border = if (dark) null else BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.6f)),
            shadowElevation = 8.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .height(64.dp)
                    .padding(horizontal = 8.dp),
            ) {
                items.forEach { item ->
                    val glow by androidx.compose.animation.core.animateFloatAsState(
                        targetValue = if (item.selected) 1f else 0f,
                        animationSpec = androidx.compose.animation.core.tween(220),
                        label = "headlight",
                    )
                    val tint = androidx.compose.ui.graphics.lerp(idle, light, glow)
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .drawBehind { drawHeadlight(light, glow) }
                            .clickable(role = Role.Tab, onClick = item.onClick)
                            .semantics { selected = item.selected }
                            .testTag(item.testTag),
                    ) {
                        Icon(item.icon, contentDescription = item.label, tint = tint, modifier = Modifier.size(26.dp))
                    }
                }
            }
        }
    }
}

/** The selected tab's lamp (a short bar on the top edge) and its beam, a trapezoid fading downward. */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawHeadlight(color: Color, strength: Float) {
    if (strength <= 0f) return
    val lampWidth = 34.dp.toPx()
    val lampHeight = 3.dp.toPx()
    val beamBottom = size.width * 0.82f
    val cx = size.width / 2f
    val beam = androidx.compose.ui.graphics.Path().apply {
        moveTo(cx - lampWidth / 2f, 0f)
        lineTo(cx + lampWidth / 2f, 0f)
        lineTo(cx + beamBottom / 2f, size.height)
        lineTo(cx - beamBottom / 2f, size.height)
        close()
    }
    drawPath(
        beam,
        Brush.verticalGradient(
            0f to color.copy(alpha = 0.32f * strength),
            1f to color.copy(alpha = 0f),
        ),
    )
    drawRoundRect(
        color = color.copy(alpha = strength),
        topLeft = androidx.compose.ui.geometry.Offset(cx - lampWidth / 2f, 0f),
        size = androidx.compose.ui.geometry.Size(lampWidth, lampHeight),
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(lampHeight, lampHeight),
    )
}
