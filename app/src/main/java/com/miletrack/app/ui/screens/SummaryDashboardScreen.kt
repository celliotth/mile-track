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
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.drawText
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.saveable.rememberSaveable
import com.miletrack.app.data.export.ReportExporter
import com.miletrack.app.domain.export.ReportDetail
import com.miletrack.app.domain.export.ReportFormat
import com.miletrack.app.ui.components.ExportReportDialog
import com.miletrack.app.ui.time.AndroidMileTrackTimeFormat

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

    val exporter = remember(container) { ReportExporter(container.repository) }
    val pdfAccent = com.miletrack.app.ui.theme.LocalAccent.current.light.toArgb()
    var showExport by remember { mutableStateOf(false) }
    val isPro = com.miletrack.app.ui.settings.rememberIsPro()
    var exportFormat by rememberSaveable { mutableStateOf(ReportFormat.PDF) }
    var exportDetail by rememberSaveable { mutableStateOf(ReportDetail.FULL) }
    var exportBusy by remember { mutableStateOf(false) }
    var exportCategories by remember { mutableStateOf(DriveCategory.entries.toSet()) }
    var exportOrg by remember { mutableStateOf<String?>(null) }
    var organizations by remember { mutableStateOf(emptyList<String>()) }
    LaunchedEffect(showExport) { if (showExport) organizations = exporter.organizations() }
    var pendingSave by remember { mutableStateOf<ByteArray?>(null) }
    var pendingName by remember { mutableStateOf("") }
    // The report just saved, shown in the app so it can be read without leaving.
    var viewing by remember { mutableStateOf<Triple<String, ReportFormat, ByteArray>?>(null) }

    suspend fun buildReport() = exporter.build(
        periodLabel = period.label,
        fromMillis = period.fromMillis,
        toMillisExclusive = period.toMillis,
        use24HourTime = AndroidMileTrackTimeFormat.is24Hour(context),
        zone = zone,
        filter = com.miletrack.app.domain.export.ReportFilter(exportCategories, exportOrg),
    )

    fun onSaveResult(uri: android.net.Uri?) {
        val bytes = pendingSave
        val format = exportFormat
        val name = pendingName
        pendingSave = null
        if (uri == null || bytes == null) return
        scope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { it.write(bytes) } != null
                }.getOrDefault(false)
            }
            Toast.makeText(context, if (ok) "Report saved" else "Couldn't save the report", Toast.LENGTH_SHORT).show()
            if (ok) {
                showExport = false
                viewing = Triple(name, format, bytes)
            }
        }
    }
    val savePdf = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { onSaveResult(it) }
    val saveCsv = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { onSaveResult(it) }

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
                item { TrendCard(data, units, period) }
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
            if (!isPro) {
                item {
                    com.miletrack.app.ui.settings.ProUpsellCard(
                        "Full reports turn any month or year into a PDF or spreadsheet you can send or print.",
                    )
                }
            }
            if (isPro) item {
                Button(
                    onClick = { showExport = true },
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                    shape = RoundedCornerShape(18.dp),
                ) {
                    Text("Export report")
                }
            }
        }
    }

    if (showExport) {
        ExportReportDialog(
            periodLabel = period.label,
            format = exportFormat,
            detail = exportDetail,
            busy = exportBusy,
            categories = exportCategories,
            onCategories = { exportCategories = it },
            organizations = organizations,
            organization = exportOrg,
            onOrganization = { exportOrg = it },
            onFormat = { exportFormat = it },
            onDetail = { exportDetail = it },
            onSave = {
                scope.launch {
                    exportBusy = true
                    runCatching {
                        val report = buildReport()
                        pendingSave = exporter.bytes(report, exportFormat, exportDetail, { com.miletrack.app.ui.theme.CategoryPalette.argbFor(it) }, pdfAccent)
                        val name = report.fileName(exportFormat, exportDetail)
                        pendingName = name
                        when (exportFormat) {
                            ReportFormat.PDF -> savePdf.launch(name)
                            ReportFormat.CSV -> saveCsv.launch(name)
                        }
                    }.onFailure {
                        Toast.makeText(context, "Couldn't make the report: ${it.message}", Toast.LENGTH_LONG).show()
                    }
                    exportBusy = false
                }
            },
            onShare = {
                scope.launch {
                    exportBusy = true
                    runCatching {
                        val report = buildReport()
                        val bytes = exporter.bytes(report, exportFormat, exportDetail, { com.miletrack.app.ui.theme.CategoryPalette.argbFor(it) }, pdfAccent)
                        val dir = File(context.cacheDir, "reports").apply { mkdirs() }
                        val file = File(dir, report.fileName(exportFormat, exportDetail))
                        withContext(Dispatchers.IO) { file.writeBytes(bytes) }
                        shareFile(context, file, exportFormat.mimeType, "Share report")
                        showExport = false
                    }.onFailure {
                        Toast.makeText(context, "Couldn't make the report: ${it.message}", Toast.LENGTH_LONG).show()
                    }
                    exportBusy = false
                }
            },
            onDismiss = { showExport = false },
        )
    }
    viewing?.let { (name, format, bytes) ->
        com.miletrack.app.ui.components.ReportViewerDialog(
            title = name,
            format = format,
            bytes = bytes,
            onShare = {
                scope.launch {
                    runCatching {
                        val dir = File(context.cacheDir, "reports").apply { mkdirs() }
                        val file = File(dir, name)
                        withContext(Dispatchers.IO) { file.writeBytes(bytes) }
                        shareFile(context, file, format.mimeType, "Share report")
                    }
                }
            },
            onClose = { viewing = null },
        )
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
                com.miletrack.app.ui.components.FitText(
                    option.name.lowercase().replaceFirstChar { it.titlecase() },
                    style = MaterialTheme.typography.labelLarge,
                    color = if (on) scheme.onPrimary else scheme.onSurfaceVariant,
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

/** What one bar means for each period, so the chart explains itself. */
private fun chartWording(period: ReportingPeriod): Triple<String, String, String> {
    val monthName = period.anchor.month.getDisplayName(java.time.format.TextStyle.FULL, Locale.getDefault())
    return when (period.kind) {
        SummaryPeriodKind.DAY -> Triple("Miles by hour", "Each bar is one hour of the day.", "Time of day")
        SummaryPeriodKind.WEEK -> Triple("Miles per day", "Each bar is one day of this week.", "Day of the week")
        SummaryPeriodKind.MONTH -> Triple("Miles per day", "Each bar is one day in $monthName.", "Day of $monthName")
        SummaryPeriodKind.QUARTER -> Triple("Miles per month", "Each bar is one month of this quarter.", "Month")
        SummaryPeriodKind.YEAR -> Triple("Miles per month", "Each bar is one month of ${period.anchor.year}.", "Month")
    }
}

/** Which bars get an x-axis label, so labels never crowd each other. */
private fun labelIndices(kind: SummaryPeriodKind, count: Int): Set<Int> = when {
    count <= 12 -> (0 until count).toSet()
    kind == SummaryPeriodKind.DAY -> setOf(0, 6, 12, 18, 23).filter { it < count }.toSet()
    else -> ((0 until count step 7).toSet() + (count - 1)).let { set ->
        // Drop a label that would sit right next to the last one.
        if ((count - 1) - ((count - 2) / 7 * 7) < 4) set - ((count - 2) / 7 * 7) else set
    }
}

/** Stacked bars of distance per day or month, colored by category, with labeled axes. */
@Composable
private fun TrendCard(data: DashboardData, units: Units, period: ReportingPeriod) {
    val bars = data.bars
    val (title, caption, xTitle) = chartWording(period)
    GlassCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            val best = bars.maxByOrNull { it.totalMiles }
            if (best != null && best.totalMiles > 0) {
                Text(
                    "Busiest " + units.fmt(best.totalMiles),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Text(
            "$caption Colors show the category.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp),
        )
        if (bars.isEmpty() || bars.all { it.totalMiles <= 0.0 }) {
            Text(
                "No miles yet.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(vertical = 16.dp),
            )
            return@GlassCard
        }
        val maxRaw = bars.maxOf { units.value(it.totalMiles) }
        val top = niceCeiling(maxRaw)
        val grid = MaterialTheme.colorScheme.outlineVariant
        val track = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
        val labelStyle = MaterialTheme.typography.labelSmall.copy(color = labelColor)
        val measurer = rememberTextMeasurer()
        val shown = labelIndices(period.kind, bars.size)
        Row(Modifier.padding(top = 14.dp)) {
            // Y axis: miles (or km) with the unit spelled out on the top tick.
            Column(
                verticalArrangement = Arrangement.SpaceBetween,
                horizontalAlignment = Alignment.End,
                modifier = Modifier.height(170.dp).padding(end = 6.dp),
            ) {
                Text("%.0f %s".format(top, units.unit), style = MaterialTheme.typography.labelSmall, color = labelColor)
                Text(if (top >= 4) "%.0f".format(top / 2) else "%.1f".format(top / 2), style = MaterialTheme.typography.labelSmall, color = labelColor)
                Text("0", style = MaterialTheme.typography.labelSmall, color = labelColor)
            }
            Canvas(
                Modifier
                    .weight(1f)
                    .height(192.dp),
            ) {
                val chartH = 170.dp.toPx()
                val w = size.width
                val dash = PathEffect.dashPathEffect(floatArrayOf(8f, 8f))
                // Gridlines line up with the tick labels (labels are centered on their row).
                val tickPad = 7.dp.toPx()
                val yTop = tickPad
                val yBottom = chartH - tickPad
                val plotH = yBottom - yTop
                listOf(yTop, yTop + plotH / 2).forEach { y ->
                    drawLine(grid, Offset(0f, y), Offset(w, y), strokeWidth = 2f, pathEffect = dash)
                }
                val slot = w / bars.size
                val barW = (slot * 0.62f).coerceAtMost(28.dp.toPx())
                val radius = (barW / 2).coerceAtMost(6.dp.toPx())
                bars.forEachIndexed { i, bar ->
                    val cx = slot * i + slot / 2
                    val left = cx - barW / 2
                    // Faint full-height track so empty days still read as days.
                    drawRoundRect(
                        track,
                        topLeft = Offset(left, yTop),
                        size = Size(barW, plotH),
                        cornerRadius = androidx.compose.ui.geometry.CornerRadius(radius, radius),
                    )
                    var y = yBottom
                    val parts = CategoryDisplayOrder.map { c -> c to units.value(bar.milesFor(c)) }.filter { it.second > 0 }
                    parts.forEachIndexed { pi, (c, v) ->
                        val h = (v / top * plotH).toFloat()
                        val isTop = pi == parts.lastIndex
                        val path = Path().apply {
                            val r = if (isTop) radius.coerceAtMost(h) else 0f
                            addRoundRect(
                                androidx.compose.ui.geometry.RoundRect(
                                    left = left, top = y - h, right = left + barW, bottom = y,
                                    topLeftCornerRadius = androidx.compose.ui.geometry.CornerRadius(r, r),
                                    topRightCornerRadius = androidx.compose.ui.geometry.CornerRadius(r, r),
                                ),
                            )
                        }
                        drawPath(path, Brush.verticalGradient(listOf(c.color(), c.color().copy(alpha = 0.75f)), startY = y - h, endY = y))
                        y -= h
                    }
                }
                drawLine(grid, Offset(0f, yBottom), Offset(w, yBottom), strokeWidth = 2f)
                // X labels centered under their bars.
                bars.forEachIndexed { i, bar ->
                    if (i !in shown) return@forEachIndexed
                    val layout = measurer.measure(bar.label, labelStyle)
                    val cx = slot * i + slot / 2
                    val x = (cx - layout.size.width / 2f).coerceIn(0f, w - layout.size.width)
                    drawText(layout, topLeft = Offset(x, chartH + 2.dp.toPx()))
                }
            }
        }
        Text(
            xTitle,
            style = MaterialTheme.typography.labelMedium,
            color = labelColor,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(top = 2.dp),
        )
        val present = CategoryDisplayOrder.filter { c -> bars.any { it.milesFor(c) > 0 } }
        com.miletrack.app.ui.components.ChipRow(
            horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally),
            modifier = Modifier.fillMaxWidth().padding(top = 10.dp),
        ) {
            present.forEach { c ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ColorDot(c.color(), 8.dp)
                    Spacer(Modifier.width(5.dp))
                    Text(c.label, style = MaterialTheme.typography.labelMedium, color = labelColor)
                }
            }
        }
    }
}

private fun SubPeriodBar.milesFor(c: DriveCategory): Double = when (c) {
    DriveCategory.BUSINESS -> businessMiles
    DriveCategory.PERSONAL -> personalMiles
    DriveCategory.VOLUNTEER -> volunteerMiles
    DriveCategory.UNCLASSIFIED -> unclassifiedMiles
}

/** Rounds the top of the y-axis up to a tidy number whose half is also tidy (10, 20, 30, 40…). */
private fun niceCeiling(v: Double): Double {
    if (v <= 0) return 1.0
    val mag = Math.pow(10.0, kotlin.math.floor(kotlin.math.log10(v)))
    for (m in listOf(1.0, 2.0, 3.0, 4.0, 5.0, 6.0, 8.0, 10.0)) {
        if (v <= m * mag) return m * mag
    }
    return 10 * mag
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
    // Biggest share first: top of the list, left of the bar.
    val used = CategoryDisplayOrder.filter { (byCat[it] ?: 0.0) > 0.0 }.sortedByDescending { byCat[it] ?: 0.0 }
    val unused = CategoryDisplayOrder - used.toSet()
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
            used.forEach { c ->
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
        // A one-color bar can look broken, so say what it means.
        Text(
            if (used.size == 1) {
                "All ${units.fmt(byCat[used.first()] ?: 0.0)} were ${used.first().label}"
            } else {
                used.joinToString("  ·  ") { c -> "${c.label} %.0f%%".format((byCat[c] ?: 0.0) / total * 100) }
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp),
        )
        Column(Modifier.padding(top = 16.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            used.forEach { c ->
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
        if (unused.isNotEmpty()) {
            Text(
                "No " + unused.joinToString(", ") { it.label.lowercase() } + " miles this period.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 12.dp),
            )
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

private fun shareFile(context: android.content.Context, file: File, mimeType: String, title: String) {
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    val share = Intent(Intent.ACTION_SEND).apply {
        type = mimeType
        putExtra(Intent.EXTRA_SUBJECT, file.nameWithoutExtension.replace('-', ' '))
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
    context.startActivity(Intent.createChooser(share, title))
}

