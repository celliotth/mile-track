package com.miletrack.app.ui.screens

import android.content.Intent
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.miletrack.app.domain.model.DriveCategory
import com.miletrack.app.domain.reporting.DashboardData
import com.miletrack.app.domain.reporting.PeriodRangeCalculator
import com.miletrack.app.domain.reporting.ReportingPeriod
import com.miletrack.app.domain.reporting.SummaryPeriodKind
import com.miletrack.app.ui.LocalAppContainer
import com.miletrack.app.ui.navigation.DriveListFilterState
import kotlinx.coroutines.launch
import java.io.File
import java.time.LocalDate
import java.time.Year
import java.time.YearMonth
import java.time.ZoneId
import java.util.Locale
import kotlin.math.min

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
                item { MilesBarChart(data) }
                item { CategoryDonut(data) }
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
        delta == null -> ""
        delta >= 0 -> "▲ %.0f%% vs prior".format(delta)
        else -> "▼ %.0f%% vs prior".format(-delta)
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KpiCard("Total", fmt(data.totals.totalMiles), deltaText, Modifier.weight(1f))
            KpiCard("Business", fmt(data.totals.businessMiles), null, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KpiCard("Deduction", "$%.2f".format(data.totals.deductionEstimate), "business", Modifier.weight(1f))
            KpiCard("Drives", "${data.totals.driveCount}", null, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KpiCard(
                "Volunteer",
                fmt(data.totals.volunteerMiles),
                "$%.2f charitable".format(data.totals.volunteerDeductionEstimate),
                Modifier.weight(1f),
            )
            KpiCard("Personal", fmt(data.totals.personalMiles), null, Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KpiCard(
                "Unclassified",
                fmt(data.totals.unclassifiedMiles),
                "Tap to review",
                Modifier
                    .weight(1f)
                    .clickable(onClick = onUnclassified),
            )
            Spacer(Modifier.weight(1f))
        }
    }
}

@Composable
private fun KpiCard(title: String, value: String, subtitle: String?, modifier: Modifier = Modifier) {
    Card(modifier = modifier, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
        Column(Modifier.padding(12.dp)) {
            Text(title, style = MaterialTheme.typography.labelMedium)
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            subtitle?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun MilesBarChart(data: DashboardData) {
    Card {
        Column(Modifier.padding(12.dp)) {
            Text("Miles by period", style = MaterialTheme.typography.titleMedium)
            val bars = data.bars.take(12)
            if (bars.isNotEmpty()) {
            val maxMiles = bars.maxOf { it.totalMiles }.coerceAtLeast(0.1)
            Canvas(Modifier.fillMaxWidth().height(160.dp).padding(top = 8.dp)) {
                val barWidth = size.width / bars.size.coerceAtLeast(1)
                bars.forEachIndexed { i, bar ->
                    val total = bar.totalMiles
                    if (total <= 0.0) return@forEachIndexed
                    val height = (total / maxMiles * size.height).toFloat()
                    val left = i * barWidth + barWidth * 0.15f
                    val w = barWidth * 0.7f
                    val businessH = height * (bar.businessMiles / total).toFloat()
                    val personalH = height * (bar.personalMiles / total).toFloat()
                    val volunteerH = height * (bar.volunteerMiles / total).toFloat()
                    val unclassifiedH = height - businessH - personalH - volunteerH
                    var top = size.height - height
                    drawRect(Color(0xFF1565C0), Offset(left, top), Size(w, businessH))
                    top += businessH
                    drawRect(Color(0xFF43A047), Offset(left, top), Size(w, personalH))
                    top += personalH
                    drawRect(VOLUNTEER_CHART_COLOR, Offset(left, top), Size(w, volunteerH))
                    top += volunteerH
                    drawRect(Color(0xFFFF8F00), Offset(left, top), Size(w, unclassifiedH))
                }
            }
            }
        }
    }
}

@Composable
private fun CategoryDonut(data: DashboardData) {
    Card {
        Column(Modifier.padding(12.dp)) {
            Text("Business / personal / volunteer / unclassified", style = MaterialTheme.typography.titleMedium)
            val slices = data.categorySlices
            if (slices.isNotEmpty()) {
            val total = slices.sumOf { it.miles }.coerceAtLeast(0.01)
            Canvas(Modifier.size(140.dp).padding(8.dp)) {
                var start = -90f
                val colors = mapOf(
                    DriveCategory.BUSINESS to Color(0xFF1565C0),
                    DriveCategory.PERSONAL to Color(0xFF43A047),
                    DriveCategory.VOLUNTEER to VOLUNTEER_CHART_COLOR,
                    DriveCategory.UNCLASSIFIED to Color(0xFFFF8F00),
                )
                slices.forEach { slice ->
                    val sweep = (slice.miles / total * 360f).toFloat()
                    drawArc(
                        colors[slice.category] ?: Color.Gray,
                        start,
                        sweep,
                        useCenter = true,
                        size = Size(min(size.width, size.height), min(size.width, size.height)),
                    )
                    start += sweep
                }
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

private val VOLUNTEER_CHART_COLOR = Color(0xFF00838F)
