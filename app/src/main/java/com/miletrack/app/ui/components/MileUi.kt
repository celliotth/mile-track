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
import androidx.compose.ui.draw.shadow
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
    middle: (@Composable () -> Unit)? = null,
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
            HeaderRow(
                title = {
                    Text(
                        title,
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                },
                middle = { middle?.invoke() },
                actions = { Row(verticalAlignment = Alignment.CenterVertically, content = actions) },
            )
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

/**
 * Title on the left, actions on the right and [middle] centered in the space between them. When
 * [middle] doesn't fit there (small phone, large text) it goes on its own line under the title.
 */
@Composable
private fun HeaderRow(
    title: @Composable () -> Unit,
    middle: @Composable () -> Unit,
    actions: @Composable () -> Unit,
) {
    androidx.compose.ui.layout.Layout(
        contents = listOf(title, middle, actions),
        modifier = Modifier.fillMaxWidth(),
    ) { (titles, middles, actionRows), constraints ->
        val width = constraints.maxWidth
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val gap = 8.dp.roundToPx()
        val right = actionRows.first().measure(loose)
        val left = titles.first().measure(loose.copy(maxWidth = (width - right.width).coerceAtLeast(0)))
        val mid = middles.firstOrNull()?.measure(loose)
        val rowHeight = maxOf(left.height, right.height)
        val space = width - left.width - right.width
        val fits = mid == null || mid.width + 2 * gap <= space
        val height = when {
            mid == null -> rowHeight
            fits -> maxOf(rowHeight, mid.height)
            else -> rowHeight + mid.height
        }
        val lineHeight = if (fits) height else rowHeight
        layout(width, height) {
            left.placeRelative(0, (lineHeight - left.height) / 2)
            right.placeRelative(width - right.width, (lineHeight - right.height) / 2)
            if (mid != null) {
                if (fits) {
                    mid.placeRelative(left.width + (space - mid.width) / 2, (lineHeight - mid.height) / 2)
                } else {
                    mid.placeRelative(0, rowHeight)
                }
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
    // Two soft shadows, one tight and one wide, instead of a single heavy one.
    val lift = if (dark) {
        Modifier
    } else {
        val tint = Color(0xFF1B2A4A)
        Modifier
            .shadow(8.dp, shape, ambientColor = tint.copy(alpha = 0.10f), spotColor = tint.copy(alpha = 0.10f))
            .shadow(1.dp, shape, ambientColor = tint.copy(alpha = 0.18f), spotColor = tint.copy(alpha = 0.18f))
    }
    Surface(
        modifier = modifier.fillMaxWidth().then(lift),
        shape = shape,
        color = if (highlighted) scheme.primaryContainer else scheme.surface,
        border = border,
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
            .padding(horizontal = 12.dp, vertical = 4.dp),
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

/** Small label above a group of content. */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text,
        style = MaterialTheme.typography.labelMedium,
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
 * Pill-shaped bottom bar that floats above the page. The selected tab gets the front of a car
 * along the bar's top edge, its two headlights throwing beams down over the tab's icon and label.
 * Light mode: white bar. Dark mode: near-black bar. Grey tabs, accent-coloured selected tab and car.
 */
@Composable
fun FloatingNavBar(items: List<FloatingNavItem>, modifier: Modifier = Modifier) {
    val dark = LocalIsDarkTheme.current
    val scheme = MaterialTheme.colorScheme
    val barColor = if (dark) Color(0xFF1A1F27) else Color.White
    val idle = if (dark) Color(0xFF8B9099) else Color(0xFF9A9CA3)
    val accent = scheme.primary
    val beam = if (dark) Color(0xFFD9D9D9) else Color(0xFFFFB37A)
    Box(
        modifier = modifier
            .fillMaxWidth()
            .background(scheme.background)
            .navigationBarsPadding()
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(percent = 50),
            color = barColor,
            border = if (dark) null else BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.6f)),
            shadowElevation = 8.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .height(76.dp)
                    .padding(horizontal = 18.dp),
            ) {
                items.forEach { item ->
                    val glow by androidx.compose.animation.core.animateFloatAsState(
                        targetValue = if (item.selected) 1f else 0f,
                        animationSpec = androidx.compose.animation.core.tween(240),
                        label = "headlight",
                    )
                    val tint = androidx.compose.ui.graphics.lerp(idle, accent, glow)
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Bottom,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .drawBehind { drawCarFront(accent, beam, glow) }
                            .clickable(role = Role.Tab, onClick = item.onClick)
                            .semantics { selected = item.selected }
                            .testTag(item.testTag)
                            .padding(bottom = 9.dp),
                    ) {
                        Icon(item.icon, contentDescription = null, tint = tint, modifier = Modifier.size(24.dp))
                        Text(
                            item.label,
                            color = tint,
                            fontSize = 12.sp,
                            fontWeight = if (item.selected) FontWeight.Bold else FontWeight.Medium,
                            maxLines = 1,
                        )
                    }
                }
            }
        }
    }
}

/** Road icon for the trips tab: a road narrowing into the distance with a dashed centre line. */
val RoadIcon: ImageVector by lazy {
    ImageVector.Builder("Road", 24.dp, 24.dp, 24f, 24f).apply {
        addPath(
            pathData = androidx.compose.ui.graphics.vector.PathParser().parsePathString(
                "M7.2,3h9.6l5.2,18h-20zM8.7,5l-4,14h14.6l-4,-14zM11.1,7.2h1.8v3.4h-1.8zM11.1,12.6h1.8v3.8h-1.8z",
            ).toNodes(),
            pathFillType = androidx.compose.ui.graphics.PathFillType.EvenOdd,
            fill = androidx.compose.ui.graphics.SolidColor(Color.Black),
        )
    }.build()
}

/**
 * The selected tab's car: roof and windshield at the bar's top edge, body with two glowing
 * headlights and a grille, bumper, tyres, and a beam below each headlight. Drawn on a 208 x 80
 * grid (u) scaled to the tab; it slides down from the bar's edge as the tab is selected.
 */
private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawCarFront(body: Color, beam: Color, strength: Float) {
    if (strength <= 0f) return
    val carWidth = minOf(size.width * 0.62f, 60.dp.toPx())
    val u = carWidth / 208f
    val left = (size.width - carWidth) / 2f
    val top = -(1f - strength) * 30f * u
    fun x(v: Float) = left + v * u
    fun y(v: Float) = top + v * u
    fun poly(vararg pts: Float) = androidx.compose.ui.graphics.Path().apply {
        moveTo(x(pts[0]), y(pts[1]))
        var i = 2
        while (i < pts.size) { lineTo(x(pts[i]), y(pts[i + 1])); i += 2 }
        close()
    }
    val a = strength
    // Beams, under everything else.
    val beamBrush = Brush.verticalGradient(
        0f to beam.copy(alpha = 0.55f * a),
        1f to beam.copy(alpha = 0f),
        startY = y(60f),
        endY = size.height,
    )
    val bottom = (size.height - top) / u
    drawPath(poly(22f, 60f, 60f, 60f, 84f, bottom, -6f, bottom), beamBrush)
    drawPath(poly(148f, 60f, 186f, 60f, 214f, bottom, 124f, bottom), beamBrush)
    // Tyres peeking out under the bumper.
    val tyre = Color(0xFF26282C).copy(alpha = a)
    val tyreRadius = androidx.compose.ui.geometry.CornerRadius(5f * u, 5f * u)
    drawRoundRect(tyre, androidx.compose.ui.geometry.Offset(x(8f), y(56f)), androidx.compose.ui.geometry.Size(28f * u, 24f * u), tyreRadius)
    drawRoundRect(tyre, androidx.compose.ui.geometry.Offset(x(172f), y(56f)), androidx.compose.ui.geometry.Size(28f * u, 24f * u), tyreRadius)
    // Roof and windshield.
    drawPath(poly(14f, 0f, 194f, 0f, 200f, 26f, 8f, 26f), body.copy(alpha = a))
    drawPath(poly(32f, 0f, 176f, 0f, 164f, 11f, 44f, 11f), Color.White.copy(alpha = 0.35f * a))
    // Body.
    drawRoundRect(
        body.copy(alpha = a),
        androidx.compose.ui.geometry.Offset(x(0f), y(22f)),
        androidx.compose.ui.geometry.Size(208f * u, 46f * u),
        androidx.compose.ui.geometry.CornerRadius(14f * u, 14f * u),
    )
    // Bumper.
    drawRoundRect(
        Color.White.copy(alpha = 0.35f * a),
        androidx.compose.ui.geometry.Offset(x(4f), y(56f)),
        androidx.compose.ui.geometry.Size(200f * u, 10f * u),
        androidx.compose.ui.geometry.CornerRadius(5f * u, 5f * u),
    )
    // Grille.
    drawPath(poly(72f, 30f, 136f, 30f, 130f, 50f, 78f, 50f), Color(0xFF2B2B2E).copy(alpha = a))
    drawLine(body.copy(alpha = a), androidx.compose.ui.geometry.Offset(x(82f), y(37f)), androidx.compose.ui.geometry.Offset(x(126f), y(37f)), 2.5f * u)
    drawLine(body.copy(alpha = a), androidx.compose.ui.geometry.Offset(x(84f), y(43f)), androidx.compose.ui.geometry.Offset(x(124f), y(43f)), 2.5f * u)
    // Headlights: a warm glow with a bright core.
    listOf(40f, 168f).forEach { cx ->
        val c = androidx.compose.ui.geometry.Offset(x(cx), y(40f))
        drawCircle(
            Brush.radialGradient(
                0f to Color(0xFFFFF3B0).copy(alpha = a),
                0.55f to Color(0xFFFFC857).copy(alpha = 0.8f * a),
                1f to Color(0xFFFFC857).copy(alpha = 0f),
                center = c,
                radius = 22f * u,
            ),
            radius = 22f * u,
            center = c,
        )
        drawOval(
            Color.White.copy(alpha = a),
            androidx.compose.ui.geometry.Offset(c.x - 13f * u, c.y - 4f * u),
            androidx.compose.ui.geometry.Size(26f * u, 8f * u),
        )
    }
}
