package com.miletrack.app.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.miletrack.app.data.settings.UserSettings
import com.miletrack.app.tracking.DriveTrackingService
import com.miletrack.app.ui.LocalAppContainer
import com.miletrack.app.ui.MainActivity
import kotlinx.coroutines.launch
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen() {
    val container = LocalAppContainer.current
    val settings by container.settingsRepository.settings.collectAsState(initial = UserSettings())
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val activity = context as? MainActivity
    var stopMin by remember(settings.stopTimeoutMinutes) { mutableStateOf(settings.stopTimeoutMinutes.toString()) }
    var rate by remember(settings.mileageRate) { mutableStateOf(settings.mileageRate.toString()) }
    val timeFmt = DateTimeFormatter.ofPattern("HH:mm")
    var workStart by remember(settings.workHoursStart) { mutableStateOf(settings.workHoursStart.format(timeFmt)) }
    var workEnd by remember(settings.workHoursEnd) { mutableStateOf(settings.workHoursEnd.format(timeFmt)) }

    fun persist(transform: (UserSettings) -> UserSettings) {
        scope.launch { container.settingsRepository.update(transform) }
    }

    Scaffold(topBar = { TopAppBar(title = { Text("Settings") }) }) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
        ) {
            Text("Permissions & reliability", style = MaterialTheme.typography.titleMedium)
            Text(
                "For automatic tracking on Android 10–15:\n" +
                    "• Location → Allow all the time\n" +
                    "• Allow notifications\n" +
                    "• Disable battery optimization for MileTrack\n" +
                    "• Keep the persistent tracking notification visible while enabled",
                modifier = Modifier.padding(vertical = 8.dp),
            )
            Button(onClick = { activity?.openAppSettings() }, modifier = Modifier.fillMaxWidth()) {
                Text("Open app settings")
            }
            Button(
                onClick = { activity?.requestIgnoreBatteryOptimizations() },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            ) { Text("Request ignore battery optimizations") }

            Text("Tracking", style = MaterialTheme.typography.titleMedium, modifier = Modifier.padding(top = 16.dp))
            RowToggle("Enable background tracking", settings.trackingEnabled) {
                val enabling = !settings.trackingEnabled
                persist { s -> s.copy(trackingEnabled = enabling) }
                if (enabling) DriveTrackingService.start(context)
            }
            RowToggle("Use metric units", settings.useMetric) {
                persist { s -> s.copy(useMetric = !s.useMetric) }
            }

            OutlinedTextField(
                value = stopMin,
                onValueChange = { stopMin = it },
                label = { Text("Stop timeout (minutes after parking)") },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            )
            OutlinedTextField(
                value = rate,
                onValueChange = { rate = it },
                label = { Text("IRS mileage rate ($/mi)") },
                modifier = Modifier.fillMaxWidth(),
            )
            RowToggle("Work-hours business rule (premium)", settings.workHoursEnabled) {
                persist { s -> s.copy(workHoursEnabled = !s.workHoursEnabled) }
            }
            OutlinedTextField(workStart, { workStart = it }, label = { Text("Work start (HH:mm)") }, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(workEnd, { workEnd = it }, label = { Text("Work end (HH:mm)") }, modifier = Modifier.fillMaxWidth())

            Button(
                onClick = {
                    scope.launch {
                        val to = System.currentTimeMillis()
                        val from = to - 30L * 24 * 60 * 60 * 1000
                        val csv = container.repository.exportCsv(from, to)
                        val file = java.io.File(context.cacheDir, "miletrack-last-30-days.csv")
                        file.writeText(csv)
                        val uri = androidx.core.content.FileProvider.getUriForFile(
                            context,
                            "${context.packageName}.fileprovider",
                            file,
                        )
                        val share = android.content.Intent(android.content.Intent.ACTION_SEND).apply {
                            type = "text/csv"
                            putExtra(android.content.Intent.EXTRA_STREAM, uri)
                            addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(android.content.Intent.createChooser(share, "Export CSV"))
                    }
                },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            ) { Text("Export last 30 days (CSV)") }

            Button(
                onClick = {
                    persist { current ->
                        current.copy(
                            stopTimeoutMinutes = stopMin.toIntOrNull() ?: current.stopTimeoutMinutes,
                            mileageRate = rate.toDoubleOrNull() ?: current.mileageRate,
                            workHoursStart = runCatching { java.time.LocalTime.parse(workStart, timeFmt) }
                                .getOrDefault(current.workHoursStart),
                            workHoursEnd = runCatching { java.time.LocalTime.parse(workEnd, timeFmt) }
                                .getOrDefault(current.workHoursEnd),
                        )
                    }
                },
                modifier = Modifier.padding(top = 16.dp),
            ) { Text("Save settings") }

            Text(
                "Freemium (not billed yet): free = tracking + basic CSV; premium = rules, work-hours, advanced reports. " +
                    "Premium is ON in this sideload build.",
                modifier = Modifier.padding(top = 24.dp),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun RowToggle(label: String, checked: Boolean, onToggle: () -> Unit) {
    androidx.compose.foundation.layout.Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
    ) {
        Text(label, modifier = Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = { onToggle() })
    }
}