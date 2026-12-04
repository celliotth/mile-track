package com.miletrack.app.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.ui.graphics.Color

/*
 * Layout rules for every phone size and text size:
 *  - A row of chips or buttons wraps onto a new line instead of squeezing its items.
 *  - A word is never split across lines inside a button or chip.
 * AppScreenshotsTest.narrowPhoneLargeText checks this on a small phone with large text.
 */

/** A row of chips that wraps to the next line when it runs out of room. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChipRow(
    modifier: Modifier = Modifier,
    spacing: Dp = 8.dp,
    horizontalArrangement: Arrangement.Horizontal = Arrangement.spacedBy(spacing),
    content: @Composable FlowRowScope.() -> Unit,
) {
    FlowRow(
        modifier = modifier,
        horizontalArrangement = horizontalArrangement,
        verticalArrangement = Arrangement.spacedBy(spacing),
        content = content,
    )
}

/**
 * Buttons of equal width side by side. When they don't all fit at their natural width (small
 * phone, large text) they wrap onto more rows, each row's buttons sharing its width evenly.
 */
@Composable
fun EvenButtonRow(modifier: Modifier = Modifier, spacing: Dp = 8.dp, content: @Composable () -> Unit) {
    Layout(content = content, modifier = modifier) { measurables, constraints ->
        val gap = spacing.roundToPx()
        val n = measurables.size
        if (n == 0) return@Layout layout(constraints.minWidth, 0) {}
        val natural = measurables.map { it.maxIntrinsicWidth(Constraints.Infinity) }
        val maxW = if (constraints.hasBoundedWidth) constraints.maxWidth else natural.sum() + gap * (n - 1)
        val widest = natural.max()
        var perRow = n
        while (perRow > 1 && perRow * widest + (perRow - 1) * gap > maxW) perRow--
        val rows = measurables.chunked(perRow)
        val placed = rows.map { row ->
            val w = ((maxW - gap * (row.size - 1)) / row.size).coerceAtLeast(0)
            row.map { it.measure(Constraints.fixedWidth(w)) }
        }
        val rowHeights = placed.map { r -> r.maxOf { it.height } }
        val height = rowHeights.sum() + gap * (rows.size - 1)
        layout(maxW, height) {
            var y = 0
            placed.forEachIndexed { i, r ->
                var x = 0
                r.forEach { p ->
                    p.placeRelative(x, y + (rowHeights[i] - p.height) / 2)
                    x += p.width + gap
                }
                y += rowHeights[i] + gap
            }
        }
    }
}

/**
 * One line of text that shrinks a little (down to [minScale] of its size) instead of wrapping or
 * splitting a word, for fixed-width spots like segmented tabs.
 */
@Composable
fun FitText(
    text: String,
    modifier: Modifier = Modifier,
    style: TextStyle = LocalTextStyle.current,
    color: Color = Color.Unspecified,
    minScale: Float = 0.7f,
) {
    var scale by remember(text, style) { mutableStateOf(1f) }
    val size: TextUnit = style.fontSize
    Text(
        text,
        modifier = modifier,
        style = if (size != TextUnit.Unspecified) style.copy(fontSize = size * scale) else style,
        color = color,
        maxLines = 1,
        softWrap = false,
        overflow = TextOverflow.Clip,
        onTextLayout = { r ->
            if (r.didOverflowWidth && scale > minScale) scale = (scale - 0.08f).coerceAtLeast(minScale)
        },
    )
}
