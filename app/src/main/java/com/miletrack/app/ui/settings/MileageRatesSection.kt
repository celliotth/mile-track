package com.miletrack.app.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.miletrack.app.data.settings.UserSettings
import com.miletrack.app.domain.model.DriveCategory
import com.miletrack.app.domain.model.MileageRate
import com.miletrack.app.domain.model.MileageRates
import com.miletrack.app.ui.components.ExpandingSettingRow
import com.miletrack.app.ui.components.FIELD_SHAPE
import com.miletrack.app.ui.components.LabeledField
import com.miletrack.app.ui.components.rateChars
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

private val DATE = DateTimeFormatter.ofPattern("MMM d, yyyy")

/** Shows and reads rates per mile or per kilometer, whichever the user picked; they are stored per mile. */
private class RateUnit(metric: Boolean) {
    val name = if (metric) "kilometer" else "mile"
    private val perMile = if (metric) MileageRates.KM_PER_MILE else 1.0
    fun toPerMile(typed: Double) = typed * perMile
    fun label(rate: Double) = "${MileageRates.format(rate / perMile)} a $name"
}

/** For the closed "Mileage and work" group. */
fun ratesSummary(rates: MileageRates): String = when (rates.categories.size) {
    0 -> "Add your rates"
    1 -> "${rates.categories.first().label} rate set"
    else -> "${rates.categories.size} rates set"
}

/** The user's own rate for each category. The app never fills one in or says what it should be. */
@Composable
fun MileageRatesSection(settings: UserSettings, persist: ((UserSettings) -> UserSettings) -> Unit) {
    val rates = settings.mileageRates
    val unit = RateUnit(settings.useMetric)
    var adding by remember { mutableStateOf<DriveCategory?>(null) }

    Column(Modifier.padding(vertical = 6.dp)) {
        Text("Your mileage rates", style = MaterialTheme.typography.bodyLarge)
        Text(
            MileageRates.ADVICE,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 2.dp),
        )
    }
    MileageRates.CATEGORIES.forEach { category ->
        val list = rates.ratesFor(category)
        val now = rates.perMileOn(category, LocalDate.now())
        ExpandingSettingRow(
            "${category.label} rate",
            summary = when {
                now != null -> unit.label(now)
                list.isNotEmpty() -> "Starts ${list.first().from?.format(DATE)}"
                else -> "Not set"
            },
            subtitle = if (list.isEmpty()) "Not set, so ${category.label.lowercase()} trips show no dollar amount" else null,
        ) {
            list.forEachIndexed { i, rate ->
                RateLine(rate, next = list.getOrNull(i + 1), unit = unit) {
                    persist { it.copy(mileageRates = it.mileageRates.without(category, rate)) }
                }
            }
            OutlinedButton(onClick = { adding = category }, modifier = Modifier.fillMaxWidth().padding(top = 4.dp)) {
                Text(if (list.isEmpty()) "Add ${category.label.lowercase()} rate" else "Change ${category.label.lowercase()} rate")
            }
        }
    }

    adding?.let { category ->
        RateDialog(
            category = category,
            unit = unit,
            hasRates = rates.ratesFor(category).isNotEmpty(),
            onSave = { perMile, from ->
                persist { it.copy(mileageRates = it.mileageRates.with(category, perMile, from)) }
                adding = null
            },
            onDismiss = { adding = null },
        )
    }
}

@Composable
private fun RateLine(rate: MileageRate, next: MileageRate?, unit: RateUnit, onDelete: () -> Unit) {
    val until = next?.from?.minusDays(1)?.format(DATE)
    val dates = when {
        rate.from != null && until != null -> "${rate.from.format(DATE)} to $until"
        rate.from != null -> "Trips from ${rate.from.format(DATE)} on"
        until != null -> "Trips through $until"
        else -> "All trips"
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(unit.label(rate.perMile), style = MaterialTheme.typography.bodyMedium)
            Text(dates, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Default.Delete, contentDescription = "Delete ${unit.label(rate.perMile)}")
        }
    }
}

@Composable
private fun RateDialog(
    category: DriveCategory,
    unit: RateUnit,
    hasRates: Boolean,
    onSave: (Double, LocalDate?) -> Unit,
    onDismiss: () -> Unit,
) {
    var typed by remember { mutableStateOf("") }
    // Once there is a rate, a new one usually starts now; older trips should keep their amounts.
    var allTrips by remember { mutableStateOf(!hasRates) }
    var from by remember { mutableStateOf(LocalDate.now()) }
    var pickingDate by remember { mutableStateOf(false) }
    val perMile = typed.toDoubleOrNull()?.let(unit::toPerMile)?.takeIf(MileageRates::isValid)

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("${category.label} rate") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                LabeledField("Dollars per ${unit.name}") { field ->
                    OutlinedTextField(
                        value = typed,
                        onValueChange = { typed = rateChars(it) },
                        prefix = { Text("$") },
                        singleLine = true,
                        shape = FIELD_SHAPE,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = field.fillMaxWidth(),
                    )
                }
                Text(MileageRates.ADVICE, style = MaterialTheme.typography.bodySmall)
                Column {
                    Choice("Use for all trips", if (hasRates) "Replaces the rates you have now" else null, allTrips) { allTrips = true }
                    Choice("Use from a date on", if (hasRates) "Older trips keep their rate" else "Older trips show no amount", !allTrips) { allTrips = false }
                }
                if (!allTrips) {
                    OutlinedButton(onClick = { pickingDate = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("Starts ${from.format(DATE)}")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = perMile != null, onClick = { perMile?.let { onSave(it, if (allTrips) null else from) } }) {
                Text("Save rate")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
    if (pickingDate) StartDateDialog(from, onPicked = { from = it }, onClose = { pickingDate = false })
}

@Composable
private fun Choice(title: String, note: String?, selected: Boolean, onSelect: () -> Unit) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect)
            .heightIn(min = 48.dp),
    ) {
        RadioButton(selected = selected, onClick = null)
        Column(Modifier.padding(start = 10.dp)) {
            Text(title, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurface)
            if (note != null) Text(note, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StartDateDialog(date: LocalDate, onPicked: (LocalDate) -> Unit, onClose: () -> Unit) {
    // The picker works in UTC midnights, whatever the phone's time zone is.
    val state = rememberDatePickerState(initialSelectedDateMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli())
    DatePickerDialog(
        onDismissRequest = onClose,
        confirmButton = {
            TextButton(onClick = {
                state.selectedDateMillis?.let { onPicked(Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()) }
                onClose()
            }) { Text("OK") }
        },
        dismissButton = { TextButton(onClick = onClose) { Text("Cancel") } },
    ) { DatePicker(state = state) }
}
