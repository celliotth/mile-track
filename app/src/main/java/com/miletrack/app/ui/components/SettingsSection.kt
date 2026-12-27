package com.miletrack.app.ui.components

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/*
 * The Settings page is one card of drop-down groups ([SettingsGroup]). Inside an open group,
 * settings that need more room than a switch fold into an [ExpandingSettingRow].
 */

/** How much of a group, from its title down, to bring on screen when it opens. */
private val OPEN_PEEK = 420.dp

/** One drop-down on the Settings page. The page keeps at most one open, so it holds the state. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SettingsGroup(
    key: String,
    icon: ImageVector,
    title: String,
    summary: String,
    openKey: String?,
    onOpenChange: (String?) -> Unit,
    first: Boolean = false,
    content: @Composable ColumnScope.() -> Unit,
) {
    val open = openKey == key
    val header = remember { BringIntoViewRequester() }
    val openPeek = with(LocalDensity.current) { OPEN_PEEK.toPx() }
    // Opening a group closes the one above it, which can move this title off the screen. Also
    // scroll far enough that a group near the bottom shows its settings, not just its title.
    LaunchedEffect(open) {
        if (open) {
            withFrameNanos { }
            header.bringIntoView(Rect(0f, 0f, 1f, openPeek))
        }
    }
    if (!first) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .bringIntoViewRequester(header)
            .testTag("settings_group_$key")
            .clickable(onClickLabel = if (open) "Close" else "Open") { onOpenChange(if (open) null else key) }
            .semantics { stateDescription = if (open) "Open" else "Closed" }
            .heightIn(min = 68.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
        Column(Modifier.weight(1f).padding(horizontal = 14.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            SummaryLine(summary)
        }
        Chevron(open)
    }
    if (open) {
        // Line the settings up under the title; small phones need the width more than the indent.
        val indent = if (LocalConfiguration.current.screenWidthDp >= 360) 52.dp else 16.dp
        Column(
            modifier = Modifier.padding(start = indent, end = 16.dp, bottom = 12.dp),
            content = content,
        )
    }
}

/** A setting inside a group that shows what's set and opens in place for the details. */
@Composable
fun ExpandingSettingRow(
    title: String,
    summary: String?,
    subtitle: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    var expanded by rememberSaveable(title) { mutableStateOf(false) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClickLabel = if (expanded) "Collapse" else "Expand") { expanded = !expanded }
            .semantics { stateDescription = if (expanded) "Expanded" else "Collapsed" }
            .heightIn(min = 52.dp)
            .padding(vertical = 6.dp),
    ) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            val line = if (expanded) subtitle else summary
            if (!line.isNullOrBlank()) SummaryLine(line, maxLines = if (expanded) Int.MAX_VALUE else 2)
        }
        Chevron(expanded)
    }
    if (expanded) Column(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 16.dp), content = content)
}

/** A setting that only shows something, such as the app version. */
@Composable
fun SettingInfoRow(title: String, value: String) {
    Column(Modifier.fillMaxWidth().heightIn(min = 52.dp).padding(vertical = 6.dp)) {
        Text(title, style = MaterialTheme.typography.bodyLarge)
        SummaryLine(value, maxLines = Int.MAX_VALUE)
    }
}

@Composable
private fun SummaryLine(text: String, maxLines: Int = 2) {
    Text(
        text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        modifier = Modifier.padding(top = 2.dp),
    )
}

@Composable
private fun Chevron(open: Boolean) {
    Icon(
        Icons.Default.ExpandMore,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.rotate(if (open) 180f else 0f),
    )
}
