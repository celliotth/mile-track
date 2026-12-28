package com.miletrack.app.ui.settings

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import com.miletrack.app.data.settings.UserSettings
import com.miletrack.app.domain.backup.BackupCodec
import com.miletrack.app.domain.model.IrsMileageRates
import com.miletrack.app.domain.model.IrsSource
import com.miletrack.app.ui.LocalAppContainer
import com.miletrack.app.ui.components.SettingSwitchRow
import com.miletrack.app.ui.components.ExpandingSettingRow
import com.miletrack.app.ui.openWebPage
import com.miletrack.app.ui.time.AndroidMileTrackTimeFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.time.LocalDate
import java.time.Year
import java.time.format.DateTimeFormatter

/** "Use the IRS rate" switch plus the current IRS rate. The custom rate field stays in SettingsScreen. */
@Composable
fun IrsRateRow(settings: UserSettings, persist: ((UserSettings) -> UserSettings) -> Unit) {
    val today = LocalDate.now()
    val rate = IrsMileageRates.businessRateOn(today)
    val since = IrsMileageRates.effectiveFrom(today).format(DateTimeFormatter.ofPattern("MMM d, yyyy"))
    SettingSwitchRow(
        title = "Use the IRS rate",
        subtitle = "Each business trip uses the IRS rate in effect that day. Now: $%.3f/mi since %s".format(rate, since),
        checked = settings.useIrsRates,
        onCheckedChange = { on -> persist { it.copy(useIrsRates = on) } },
    )
    IrsSourceRow()
}

/** Where the rates come from, with a link to the IRS page, and that this isn't a government app. */
@Composable
fun IrsSourceRow() {
    val context = LocalContext.current
    ExpandingSettingRow(
        "Where the rates come from",
        summary = "IRS.gov. LocalMiles is not a government app",
        subtitle = "${IrsSource.DISCLAIMER} ${IrsSource.NOT_ADVICE}",
    ) {
        TextButton(onClick = { openWebPage(context, IrsSource.RATES_URL) }) { Text("See the rates on IRS.gov") }
    }
}

private data class PairedDevice(val name: String, val address: String)

@SuppressLint("MissingPermission") // checked via hasBluetoothPermission() before use
private fun pairedDevices(context: Context): List<PairedDevice> {
    if (!hasBluetoothPermission(context)) return emptyList()
    val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter ?: return emptyList()
    return runCatching {
        adapter.bondedDevices.orEmpty()
            .map { PairedDevice(it.name ?: it.address, it.address) }
            .sortedBy { it.name.lowercase() }
    }.getOrDefault(emptyList())
}

private fun hasBluetoothPermission(context: Context): Boolean =
    Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) ==
        PackageManager.PERMISSION_GRANTED

@Composable
fun CarBluetoothSection(settings: UserSettings, persist: ((UserSettings) -> UserSettings) -> Unit) {
    val context = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        refresh++
    }
    val hasPermission = remember(refresh) { hasBluetoothPermission(context) }
    val devices = remember(refresh, hasPermission) { pairedDevices(context) }

    ExpandingSettingRow(
        "Car Bluetooth",
        summary = when (settings.carBluetoothAddresses.size) {
            0 -> "No car picked"
            1 -> "1 car picked"
            else -> "${settings.carBluetoothAddresses.size} cars picked"
        },
    ) {
        Text(
            "Pick your car. Trips start when your phone connects to it and end when it disconnects — " +
                "the most reliable way to catch the whole drive.",
            style = MaterialTheme.typography.bodySmall,
        )
        if (!hasPermission) {
            Button(
                onClick = {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        permissionLauncher.launch(Manifest.permission.BLUETOOTH_CONNECT)
                    }
                },
                modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
            ) { Text("Allow Bluetooth access") }
        } else if (devices.isEmpty()) {
            Text(
                "No paired Bluetooth devices found. Pair your phone with your car first.",
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.padding(top = 8.dp),
            )
        } else {
            devices.forEach { device ->
                val checked = device.address in settings.carBluetoothAddresses
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(
                        checked = checked,
                        onCheckedChange = { on ->
                            persist { s ->
                                s.copy(
                                    carBluetoothAddresses = if (on) {
                                        s.carBluetoothAddresses + device.address
                                    } else {
                                        s.carBluetoothAddresses - device.address
                                    },
                                )
                            }
                        },
                    )
                    Text(device.name, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
    }
}

@Composable
fun OdometerSection() {
    val container = LocalAppContainer.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val readings by container.repository.odometerReadings.collectAsState(initial = emptyList())
    var showAdd by remember { mutableStateOf(false) }

    ExpandingSettingRow(
        "Odometer",
        summary = readings.firstOrNull()?.let { "Last reading %,.0f".format(it.reading) } ?: "No readings logged",
    ) {
        Text(
            "Log your odometer at the start and end of each year — tax preparers often ask. " +
                "The yearly report includes them.",
            style = MaterialTheme.typography.bodySmall,
        )
        readings.take(6).forEach { r ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("%,.0f mi".format(r.reading), style = MaterialTheme.typography.bodyMedium)
                    Text(
                        AndroidMileTrackTimeFormat.formatTripTimestamp(context, r.timestampMillis) +
                            if (r.note.isNotBlank()) " · ${r.note}" else "",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
                IconButton(onClick = { scope.launch { container.repository.deleteOdometerReading(r.id) } }) {
                    Icon(Icons.Default.Delete, contentDescription = "Delete reading")
                }
            }
        }
        OutlinedButton(onClick = { showAdd = true }, modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
            Text("Add odometer reading")
        }
    }

    if (showAdd) {
        var value by remember { mutableStateOf("") }
        var note by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { showAdd = false },
            title = { Text("Odometer reading") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = value,
                        onValueChange = { value = it },
                        label = { Text("Miles on the odometer") },
                        singleLine = true,
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                            keyboardType = androidx.compose.ui.text.input.KeyboardType.Decimal,
                        ),
                    )
                    OutlinedTextField(
                        value = note,
                        onValueChange = { note = it },
                        label = { Text("Note (optional), e.g. Jan 1") },
                        singleLine = true,
                    )
                    Text("Saved with today's date and time.", style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val reading = value.replace(",", "").toDoubleOrNull()
                        if (reading != null) {
                            scope.launch {
                                container.repository.addOdometerReading(System.currentTimeMillis(), reading, note)
                            }
                            showAdd = false
                        }
                    },
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { showAdd = false }) { Text("Cancel") } },
        )
    }
}

@Composable
fun CombinedReportSection() {
    val container = LocalAppContainer.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var year by remember { mutableIntStateOf(Year.now().value) }
    var status by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            runCatching {
                val json = withContext(Dispatchers.IO) {
                    context.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() }
                } ?: error("Couldn't read that file")
                val other = BackupCodec.decode(json)
                val csv = container.repository.combinedYearCsv(other, year, AndroidMileTrackTimeFormat.is24Hour(context))
                val file = File(context.cacheDir, "localmiles-combined-$year.csv")
                withContext(Dispatchers.IO) { file.writeText(csv) }
                val shareUri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                val share = Intent(Intent.ACTION_SEND).apply {
                    type = "text/csv"
                    putExtra(Intent.EXTRA_STREAM, shareUri)
                    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(share, "Combined $year report"))
                status = null
            }.onFailure { status = "Couldn't build report: ${it.message}" }
        }
    }

    ExpandingSettingRow("Combine two phones", summary = "One yearly report from both") {
        Text(
            "Make one report from this phone's trips plus a backup file from your other phone. " +
                "Nothing is imported; trips on both are listed once.",
            style = MaterialTheme.typography.bodySmall,
        )
        com.miletrack.app.ui.components.ChipRow(modifier = Modifier.padding(top = 8.dp)) {
            listOf(Year.now().value - 1, Year.now().value).forEach { y ->
                FilterChip(selected = year == y, onClick = { year = y }, label = { Text("$y") })
            }
        }
        Button(
            onClick = { picker.launch(arrayOf("application/json", "text/plain", "application/octet-stream", "*/*")) },
            modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
        ) { Text("Pick other phone's backup…") }
        status?.let { Text(it, style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(top = 8.dp)) }
    }
}
