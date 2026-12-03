package com.miletrack.app.ui.screens

import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.filled.DirectionsCar
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Flag
import androidx.compose.material.icons.filled.Route
import com.miletrack.app.ui.components.GlassCard
import com.miletrack.app.ui.components.IconBadge
import com.miletrack.app.ui.components.MileHeader
import com.miletrack.app.ui.components.SectionLabel
import com.miletrack.app.ui.components.StatusPill
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.miletrack.app.domain.model.DriveCategory
import com.miletrack.app.domain.reporting.DashboardData
import com.miletrack.app.domain.reporting.PeriodRangeCalculator
import com.miletrack.app.domain.reporting.ReportingPeriod
import com.miletrack.app.domain.reporting.SubPeriodBar
import com.miletrack.app.domain.reporting.SummaryPeriodKind
import com.miletrack.app.ui.LocalAppContainer
import com.miletrack.app.ui.navigation.DriveListFilterState
import com.miletrack.app.ui.theme.CategoryDisplayOrder
import com.miletrack.app.ui.theme.color
import java.io.File
import java.time.LocalDate
import java.time.Year
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale
import kotlin.math.min
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SummaryDashboardScreen(
    onOpenUnclassifiedDrives: () -> Unit = {},
) {
    val container = LocalAppContainer.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val locale = LocalConfiguration.current.locales[0]
    val zone = remember { ZoneId.systemDefault() }
    var kind by remember { mutableStateOf(SummaryPeriodKind.MONTH) }
    var anchor by remember { mutableStateOf(LocalDate.now()) }
    var dashboard by remember { mutableStateOf<DashboardData?>(null) }
    val settings by container.settingsRepository.settings.collectAsState(
        initial = com.miletrack.app.data.settings.UserSettings(),
    )
    val period = remember(kind, anchor, zone) {
        PeriodRangeCalculator.period(kind, anchor, zone, locale)
    }

    LaunchedEffect(period, locale) {
        dashboard = container.repository.dashboardForPeriod(period, locale)
    }

    fun shift(delta: Int) {
        anchor = PeriodRangeCalculator.shiftAnchor(kind, anchor, delta)
    }

    val units = Units(settings.useMetric)

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = { MileHeader(title = "Summary", subtitle = "Your mileage at a glance") },
    ) { padding ->
        val data = dashboard
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 4.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            item { PeriodTabs(kind) { kind = it } }
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    RoundIconButton(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Previous") { shift(-1) }
                    Text(
                        period.label,
                        style = MaterialTheme.typography.titleLarge,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.weight(1f),
                    )
                    RoundIconButton(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Next") { shift(1) }
                }
            }
            if (data == null) {
                item { Text("Loading…", color = MaterialTheme.colorScheme.onSurfaceVariant) }
            } else if (data.totals.driveCount == 0) {
                item {
                    GlassCard {
                        Text("No drives in ${period.label}", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "Trips you take will show up here with charts and totals.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            } else {
                item { HeroCard(data, units) }
                item { TrendCard(data, units) }
                item { BreakdownCard(data, units) }
                item {
                    StatTiles(data, units, onUnclassified = {
                        DriveListFilterState.pendingCategory = DriveCategory.UNCLASSIFIED
                        onOpenUnclassifiedDrives()
                    })
                }
                if (data.insights.topDestinations.isNotEmpty()) {
                    item { DestinationsCard(data, units) }
                }
            }
            item {
                Button(
                    onClick = {
                        scope.launch {
                            val csv = container.repository.exportCsv(period.fromMillis, period.toMillis)
                            when (kind) {
                                SummaryPeriodKind.MONTH -> {
                                    val ym = YearMonth.from(period.anchor)
                                    container.backupManager.saveMonthlySummaryCsv(ym)
                                    val file = File(context.cacheDir, "miletrack-${ym}.csv")
                                    file.writeText(csv)
                                    shareFile(context, file, "Export CSV")
                                }
                                SummaryPeriodKind.YEAR -> {
                                    val y = Year.from(period.anchor)
                                    container.backupManager.saveYearlySummaryCsv(y)
                                    val file = File(context.cacheDir, "miletrack-${y}.csv")
                                    file.writeText(csv)
                                    shareFile(context, file, "Export CSV")
                                }
                                else -> {
                                    val file = File(context.cacheDir, "miletrack-export.csv")
                                    file.writeText(csv)
                                    shareFile(context, file, "Export CSV")
                                }
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(18.dp),
                ) {
                    Text("Export CSV")
                }
            }
        }
    }
}

private class Units(val metric: Boolean) {
    val unit = if (metric) "km" else "mi"
    private val factor = if (metric) 1.60934 else 1.0
    fun value(miles: Double) = miles * factor
    fun fmt(miles: Double, decimals: Int = 1) = "%.${decimals}f %s".format(miles * factor, unit)
}

@Composable
private fun RoundIconButton(icon: androidx.compose.ui.graphics.vector.ImageVector, label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surface)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = label, tint = MaterialTheme.colorScheme.onSurface)
    }
}

/** Segmented control for Day / Week / Month / Quarter / Year. */
@Composable
private fun PeriodTabs(selected: SummaryPeriodKind, onSelect: (SummaryPeriodKind) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(18.dp))
            .background(scheme.surface)
            .padding(4.dp),
    ) {
        SummaryPeriodKind.entries.forEach { option ->
            val on = option == selected
            Box(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(14.dp))
                    .background(if (on) scheme.primary else Color.Transparent)
                    .clickable { onSelect(option) }
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    option.name.lowercase().replaceFirstChar { it.titlecase() },
                    style = MaterialTheme.typography.labelLarge,
                    color = if (on) scheme.onPrimary else scheme.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
    }
}

/** Big total with a trend pill, like a balance card. */
@Composable
private fun HeroCard(data: DashboardData, units: Units) {
    val t = data.totals
    val delta = data.comparison?.totalMilesDeltaPercent
    GlassCard {
        SectionLabel("Total distance")
        Row(verticalAlignment = Alignment.Bottom, modifier = Modifier.padding(top = 4.dp)) {
            Text(
                "%.1f".format(units.value(t.totalMiles)),
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
            )
            Text(
                " ${units.unit}",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(bottom = 6.dp),
            )
            Spacer(Modifier.weight(1f))
            if (delta != null) {
                val up = delta >= 0
                StatusPill(
                    (if (up) "▲ " else "▼ ") + "%.0f%% vs last".format(kotlin.math.abs(delta)),
                    if (up) Color(0xFF2FB36B) else Color(0xFFE5484D),
                    modifier = Modifier.padding(bottom = 10.dp),
                )
            }
        }
        Text(
            "${t.driveCount} trips  ·  $%.2f business deduction".format(t.deductionEstimate) +
                if (t.volunteerDeductionEstimate > 0) "  ·  $%.2f charitable".format(t.volunteerDeductionEstimate) else "",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Smooth line of distance per sub-period with a soft gradient fill. */
@Composable
private fun TrendCard(data: DashboardData, units: Units) {
    val bars = data.bars.takeLast(12)
    GlassCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Distance over time", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            val best = bars.maxByOrNull { it.totalMiles }
            if (best != null && best.totalMiles > 0) {
                Text(
                    "Peak " + units.fmt(best.totalMiles),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (bars.size < 2 || bars.all { it.totalMiles <= 0.0 }) {
            Text(
                "Not enough data for a trend yet.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 16.dp),
            )
            return@GlassCard
        }
        val values = bars.map { units.value(it.totalMiles).toFloat() }
        val maxV = (values.maxOrNull() ?: 1f).coerceAtLeast(1f)
        val accent = MaterialTheme.colorScheme.primary
        val grid = MaterialTheme.colorScheme.outlineVariant
        val dotFill = MaterialTheme.colorScheme.surface
        val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
        Row(Modifier.padding(top = 12.dp)) {
            Column(
                verticalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.height(160.dp).padding(end = 6.dp),
            ) {
                Text("%.0f".format(maxV), style = MaterialTheme.typography.labelSmall, color = labelColor)
                Text("%.0f".format(maxV / 2), style = MaterialTheme.typography.labelSmall, color = labelColor)
                Text("0", style = MaterialTheme.typography.labelSmall, color = labelColor)
            }
            Canvas(
                Modifier
                    .weight(1f)
                    .height(160.dp),
            ) {
                val h = size.height
                val w = size.width
                val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 8f))
                listOf(0f, 0.5f, 1f).forEach { f ->
                    drawLine(grid, Offset(0f, h * f), Offset(w, h * f), strokeWidth = 2f, pathEffect = if (f < 1f) dash else null)
                }
                val step = w / (values.size - 1)
                val pts = values.mapIndexed { i, v -> Offset(i * step, h - (v / maxV) * (h * 0.92f)) }
                val line = Path().apply {
                    moveTo(pts.first().x, pts.first().y)
                    for (i in 1 until pts.size) {
                        val p0 = pts[i - 1]
                        val p1 = pts[i]
                        val cx = (p0.x + p1.x) / 2
                        cubicTo(cx, p0.y, cx, p1.y, p1.x, p1.y)
                    }
                }
                val fill = Path().apply {
                    addPath(line)
                    lineTo(pts.last().x, h)
                    lineTo(pts.first().x, h)
                    close()
                }
                drawPath(fill, Brush.verticalGradient(listOf(accent.copy(alpha = 0.35f), accent.copy(alpha = 0.02f))))
                drawPath(line, accent, style = Stroke(width = 6f, cap = StrokeCap.Round))
                pts.forEachIndexed { i, p ->
                    if (values[i] > 0f) {
                        drawCircle(accent, radius = 7f, center = p)
                        drawCircle(dotFill, radius = 3.5f, center = p)
                    }
                }
            }
        }
        // Labels sit under their points: first at the left edge, last at the right edge.
        val labelStep = if (bars.size > 7) 2 else 1
        Row(
            Modifier.fillMaxWidth().padding(start = 22.dp, top = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            bars.forEachIndexed { i, bar ->
                Text(
                    if (i % labelStep == 0 || i == bars.lastIndex) bar.label else "",
                    style = MaterialTheme.typography.labelSmall,
                    color = labelColor,
                    maxLines = 1,
                )
            }
        }
    }
}

private fun DashboardData.milesByCategory(): Map<DriveCategory, Double> = mapOf(
    DriveCategory.BUSINESS to totals.businessMiles,
    DriveCategory.PERSONAL to totals.personalMiles,
    DriveCategory.VOLUNTEER to totals.volunteerMiles,
    DriveCategory.UNCLASSIFIED to totals.unclassifiedMiles,
)

/** One stacked bar for the split, then a colored progress bar per category. */
@Composable
private fun BreakdownCard(data: DashboardData, units: Units) {
    val byCat = data.milesByCategory()
    val total = byCat.values.sum().coerceAtLeast(0.0001)
    val track = MaterialTheme.colorScheme.surfaceVariant
    GlassCard {
        Text("Where the miles went", style = MaterialTheme.typography.titleMedium)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 12.dp)
                .height(14.dp)
                .clip(RoundedCornerShape(7.dp))
                .background(track),
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            CategoryDisplayOrder.forEach { c ->
                val share = (byCat[c] ?: 0.0) / total
                if (share > 0) {
                    Box(
                        Modifier
                            .weight(share.toFloat())
                            .fillMaxHeight()
                            .background(c.color()),
                    )
                }
            }
        }
        Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            CategoryDisplayOrder.forEach { c ->
                val miles = byCat[c] ?: 0.0
                val share = (miles / total).toFloat()
                val note = when (c) {
                    DriveCategory.BUSINESS -> "$%.2f deduction".format(data.totals.deductionEstimate)
                    DriveCategory.VOLUNTEER -> "$%.2f charitable".format(data.totals.volunteerDeductionEstimate)
                    DriveCategory.PERSONAL -> "Not deductible"
                    DriveCategory.UNCLASSIFIED -> "Needs a category"
                }
                Column {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        ColorDot(c.color())
                        Spacer(Modifier.width(8.dp))
                        Text(c.label, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                        Text(
                            "%.0f%%".format(share * 100),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(end = 10.dp),
                        )
                        Text(units.fmt(miles), style = MaterialTheme.typography.titleSmall)
                    }
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 6.dp)
                            .height(8.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(track),
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth(share.coerceIn(0f, 1f))
                                .fillMaxHeight()
                                .clip(RoundedCornerShape(4.dp))
                                .background(Brush.horizontalGradient(listOf(c.color().copy(alpha = 0.7f), c.color()))),
                        )
                    }
                    Text(
                        note,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun ColorDot(color: Color, size: androidx.compose.ui.unit.Dp = 10.dp) {
    Box(
        Modifier
            .size(size)
            .clip(CircleShape)
            .background(color),
    )
}

/** Four small tiles: trips, average, longest, and trips waiting for a category. */
@Composable
private fun StatTiles(data: DashboardData, units: Units, onUnclassified: () -> Unit) {
    val i = data.insights
    val unclassified = data.totals.unclassifiedMiles
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.height(IntrinsicSize.Min)) {
            StatTile(Icons.Default.DirectionsCar, "Trips", "${data.totals.driveCount}", i.busiestDayLabel?.let { "Busiest: $it" } ?: "this period", MaterialTheme.colorScheme.primary, Modifier.weight(1f).fillMaxHeight())
            StatTile(Icons.Default.Route, "Average trip", i.averageDriveMiles?.let { units.fmt(it) } ?: "—", "per trip", Color(0xFF1EA7E0), Modifier.weight(1f).fillMaxHeight())
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.height(IntrinsicSize.Min)) {
            StatTile(Icons.Default.EmojiEvents, "Longest", i.longestDriveMiles?.let { units.fmt(it) } ?: "—", "single trip", Color(0xFFFFB020), Modifier.weight(1f).fillMaxHeight())
            StatTile(
                Icons.Default.Flag,
                "To review",
                units.fmt(unclassified),
                if (unclassified > 0) "Tap to classify" else "All caught up",
                if (unclassified > 0) Color(0xFFE5484D) else Color(0xFF2FB36B),
                Modifier.weight(1f).fillMaxHeight(),
                onClick = if (unclassified > 0) onUnclassified else null,
            )
        }
    }
}

@Composable
private fun StatTile(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    value: String,
    caption: String,
    tint: Color,
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
) {
    GlassCard(modifier = modifier, onClick = onClick, contentPadding = 14.dp) {
        IconBadge(icon, tint, size = 34.dp)
        Text(
            title,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 10.dp),
        )
        Text(value, style = MaterialTheme.typography.titleLarge, maxLines = 1)
        Text(caption, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1)
    }
}

@Composable
private fun DestinationsCard(data: DashboardData, units: Units) {
    val top = data.insights.topDestinations
    val maxMiles = top.maxOf { it.second }.coerceAtLeast(0.0001)
    val track = MaterialTheme.colorScheme.surfaceVariant
    val accent = MaterialTheme.colorScheme.primary
    GlassCard {
        Text("Top destinations", style = MaterialTheme.typography.titleMedium)
        Column(Modifier.padding(top = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            top.forEachIndexed { index, (name, miles) ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(accent.copy(alpha = 0.15f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("${index + 1}", style = MaterialTheme.typography.labelLarge, color = accent)
                    }
                    Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                        Text(name, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp)
                                .height(6.dp)
                                .clip(RoundedCornerShape(3.dp))
                                .background(track),
                        ) {
                            Box(
                                Modifier
                                    .fillMaxWidth((miles / maxMiles).toFloat())
                                    .fillMaxHeight()
                                    .clip(RoundedCornerShape(3.dp))
                                    .background(accent),
                            )
                        }
                    }
                    Text(units.fmt(miles), style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

private fun shareFile(context: android.content.Context, file: File, title: String) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val share = Intent(Intent.ACTION_SEND).apply {
        type = "text/csv"
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(share, title))
}

