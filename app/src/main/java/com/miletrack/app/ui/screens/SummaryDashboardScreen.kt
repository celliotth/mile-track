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

    Scaffold(
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        topBar = { TopAppBar(title = { Text("Dashboard") }) },
    ) { padding ->
        val data = dashboard
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SummaryPeriodKind.entries.forEach { option ->
                        FilterChip(
                            selected = kind == option,
                            onClick = { kind = option },
                            label = { Text(option.name.lowercase().replaceFirstChar { it.titlecase() }) },
                        )
                    }
                }
            }
            item {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    IconButton(onClick = { shift(-1) }) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, contentDescription = "Previous")
                    }
                    Text(
                        period.label,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = { shift(1) }) {
                        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = "Next")
                    }
                }
            }
            if (data == null) {
                item { Text("Loading…") }
            } else if (data.totals.driveCount == 0) {
                item {
                    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                        Text(
                            "No drives yet in ${period.label}.",
                            modifier = Modifier.padding(16.dp),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
            } else {
                item { KpiGrid(data, settings.useMetric, onUnclassified = {
                    DriveListFilterState.pendingCategory = DriveCategory.UNCLASSIFIED
                    onOpenUnclassifiedDrives()
                }) }
                item { MilesBarChart(data, settings.useMetric) }
                item { CategoryDonut(data, settings.useMetric) }
                item { InsightsCard(data, settings.useMetric) }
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
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Export CSV")
                }
            }
        }
    }
}

@Composable
private fun KpiGrid(
    data: DashboardData,
    useMetric: Boolean,
    onUnclassified: () -> Unit,
) {
    val unit = if (useMetric) "km" else "mi"
    val factor = if (useMetric) 1.60934 else 1.0
    fun fmt(miles: Double) = "%.1f %s".format(miles * factor, unit)
    val delta = data.comparison?.totalMilesDeltaPercent
    val deltaText = when {
        delta == null -> "No prior period"
        delta >= 0 -> "▲ %.0f%% vs prior".format(delta)
        else -> "▼ %.0f%% vs prior".format(-delta)
    }
    val t = data.totals
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        KpiRow(
            { KpiCard("Total", fmt(t.totalMiles), deltaText, it) },
            { KpiCard("Drives", "${t.driveCount}", "trips this period", it) },
        )
        KpiRow(
            { KpiCard("Business", fmt(t.businessMiles), "$%.2f deduction".format(t.deductionEstimate), it, DriveCategory.BUSINESS) },
            { KpiCard("Personal", fmt(t.personalMiles), "not deductible", it, DriveCategory.PERSONAL) },
        )
        KpiRow(
            {
                KpiCard(
                    "Volunteer",
                    fmt(t.volunteerMiles),
                    "$%.2f charitable".format(t.volunteerDeductionEstimate),
                    it,
                    DriveCategory.VOLUNTEER,
                )
            },
            {
                KpiCard(
                    "Unclassified",
                    fmt(t.unclassifiedMiles),
                    "Tap to review",
                    it.clickable(onClick = onUnclassified),
                    DriveCategory.UNCLASSIFIED,
                )
            },
        )
    }
}

/** Two cards side by side, always the same height. */
@Composable
private fun KpiRow(left: @Composable (Modifier) -> Unit, right: @Composable (Modifier) -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
    ) {
        left(Modifier.weight(1f).fillMaxHeight())
        right(Modifier.weight(1f).fillMaxHeight())
    }
}

@Composable
private fun KpiCard(
    title: String,
    value: String,
    subtitle: String,
    modifier: Modifier = Modifier,
    category: DriveCategory? = null,
) {
    Card(
        modifier = modifier.heightIn(min = 96.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (category != null) {
                    ColorDot(category.color())
                    Spacer(Modifier.width(6.dp))
                }
                Text(title, style = MaterialTheme.typography.labelMedium)
            }
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun ColorDot(color: Color, size: androidx.compose.ui.unit.Dp = 10.dp) {
    Box(
        Modifier
            .size(size)
            .clip(androidx.compose.foundation.shape.CircleShape)
            .background(color),
    )
}

/** Color key: one row per category with miles and share of the total. */
@Composable
private fun CategoryLegend(milesByCategory: Map<DriveCategory, Double>, useMetric: Boolean) {
    val unit = if (useMetric) "km" else "mi"
    val factor = if (useMetric) 1.60934 else 1.0
    val total = milesByCategory.values.sum()
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        CategoryDisplayOrder.forEach { category ->
            val miles = milesByCategory[category] ?: 0.0
            Row(verticalAlignment = Alignment.CenterVertically) {
                ColorDot(category.color(), 12.dp)
                Spacer(Modifier.width(8.dp))
                Text(category.label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                Text(
                    "%.1f %s".format(miles * factor, unit) +
                        if (total > 0) "  ·  %.0f%%".format(miles / total * 100) else "",
                    style = MaterialTheme.typography.bodyMedium,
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

private fun SubPeriodBar.miles(category: DriveCategory): Double = when (category) {
    DriveCategory.BUSINESS -> businessMiles
    DriveCategory.PERSONAL -> personalMiles
    DriveCategory.VOLUNTEER -> volunteerMiles
    DriveCategory.UNCLASSIFIED -> unclassifiedMiles
}

@Composable
private fun MilesBarChart(data: DashboardData, useMetric: Boolean) {
    val factor = if (useMetric) 1.60934 else 1.0
    Card {
        Column(Modifier.padding(12.dp)) {
            Text("Miles by period", style = MaterialTheme.typography.titleMedium)
            Text(
                "Each bar is split by category; the number on top is that bar's total.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val bars = data.bars.takeLast(12)
            if (bars.isEmpty() || bars.all { it.totalMiles <= 0.0 }) {
                Text("No drives in this period.", modifier = Modifier.padding(vertical = 16.dp))
                return@Column
            }
            val maxMiles = bars.maxOf { it.totalMiles }.coerceAtLeast(0.1)
            val gridColor = MaterialTheme.colorScheme.outlineVariant
            // Totals above each bar
            Row(Modifier.fillMaxWidth().padding(top = 8.dp)) {
                bars.forEach { bar ->
                    Text(
                        if (bar.totalMiles > 0) "%.1f".format(bar.totalMiles * factor) else "",
                        style = MaterialTheme.typography.labelSmall,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Canvas(Modifier.fillMaxWidth().height(150.dp)) {
                val barWidth = size.width / bars.size
                drawLine(gridColor, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 2f)
                bars.forEachIndexed { i, bar ->
                    val total = bar.totalMiles
                    if (total <= 0.0) return@forEachIndexed
                    val left = i * barWidth + barWidth * 0.2f
                    val w = barWidth * 0.6f
                    var bottom = size.height
                    CategoryDisplayOrder.forEach { category ->
                        val h = (bar.miles(category) / maxMiles * size.height).toFloat()
                        if (h > 0f) {
                            drawRect(category.color(), Offset(left, bottom - h), Size(w, h))
                            bottom -= h
                        }
                    }
                }
            }
            // Period labels under each bar (every other one when crowded)
            val step = if (bars.size > 7) 2 else 1
            Row(Modifier.fillMaxWidth().padding(top = 4.dp, bottom = 12.dp)) {
                bars.forEachIndexed { i, bar ->
                    Text(
                        if (i % step == 0) bar.label else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            CategoryLegend(data.milesByCategory(), useMetric)
        }
    }
}

@Composable
private fun CategoryDonut(data: DashboardData, useMetric: Boolean) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(12.dp)) {
            Text("Miles by category", style = MaterialTheme.typography.titleMedium)
            val slices = data.categorySlices
            if (slices.isEmpty()) {
                Text("No drives in this period.", modifier = Modifier.padding(vertical = 16.dp))
                return@Column
            }
            val total = slices.sumOf { it.miles }.coerceAtLeast(0.01)
            val ring = MaterialTheme.colorScheme.surfaceVariant
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                Canvas(Modifier.size(120.dp)) {
                    var start = -90f
                    val d = min(size.width, size.height)
                    CategoryDisplayOrder.forEach { category ->
                        val miles = slices.firstOrNull { it.category == category }?.miles ?: 0.0
                        if (miles <= 0.0) return@forEach
                        val sweep = (miles / total * 360f).toFloat()
                        drawArc(category.color(), start, sweep, useCenter = true, size = Size(d, d))
                        start += sweep
                    }
                    // Donut hole for readability
                    drawCircle(ring, radius = d * 0.28f, center = Offset(d / 2, d / 2))
                }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    CategoryLegend(data.milesByCategory(), useMetric)
                }
            }
        }
    }
}

@Composable
private fun InsightsCard(data: DashboardData, useMetric: Boolean) {
    val unit = if (useMetric) "km" else "mi"
    val factor = if (useMetric) 1.60934 else 1.0
    Card {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Insights", style = MaterialTheme.typography.titleMedium)
            data.insights.longestDriveMiles?.let {
                Text("Longest drive: %.1f %s".format(it * factor, unit))
            }
            data.insights.averageDriveMiles?.let {
                Text("Average length: %.1f %s".format(it * factor, unit))
            }
            data.insights.busiestDayLabel?.let {
                Text("Busiest day: $it")
            }
            if (data.insights.topDestinations.isNotEmpty()) {
                Text("Top destinations", fontWeight = FontWeight.SemiBold)
                data.insights.topDestinations.forEach { (name, miles) ->
                    Text("• $name — %.1f %s".format(miles * factor, unit))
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

