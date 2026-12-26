package com.miletrack.app.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp

private const val MAX_MINUTES_DIGITS = 2
private const val MAX_RATE_CHARS = 6

/** Keeps only 0-9, two digits at most, so letters, line breaks and long numbers can't get in. */
fun minutesDigits(input: String): String = input.filter { it in '0'..'9' }.take(MAX_MINUTES_DIGITS)

/** Keeps digits and the first decimal point, e.g. "0.725". */
fun rateChars(input: String): String {
    val clean = input.replace(',', '.').filter { it in '0'..'9' || it == '.' }
    val dot = clean.indexOf('.')
    val oneDot = if (dot < 0) clean else clean.take(dot + 1) + clean.drop(dot + 1).replace(".", "")
    return oneDot.take(MAX_RATE_CHARS)
}

/** A row with a small box for minutes (0-99). Saves as you type; an empty box keeps the last number. */
@Composable
fun MinutesRow(title: String, help: String, minutes: Int, onPicked: (Int) -> Unit) {
    // Typed text is held here so saving a keystroke never moves the cursor or refills an empty box.
    var draft by remember { mutableStateOf<String?>(null) }
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth().heightIn(min = 60.dp).padding(vertical = 6.dp),
    ) {
        Column(Modifier.weight(1f).padding(end = 14.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                help,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 2.dp),
            )
        }
        OutlinedTextField(
            value = draft ?: minutes.toString(),
            onValueChange = { typed ->
                val digits = minutesDigits(typed)
                draft = digits
                digits.toIntOrNull()?.let(onPicked)
            },
            singleLine = true,
            textStyle = MaterialTheme.typography.titleMedium.copy(textAlign = TextAlign.Center),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier
                .width(76.dp)
                .onFocusChanged { if (!it.isFocused) draft = null }
                .semantics { contentDescription = "$title, minutes" },
        )
        Text(
            "min",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 8.dp),
        )
    }
}

/** Box for a dollars-per-mile rate. Saves as you type; zero or an empty box keeps the last rate. */
@Composable
fun RateField(label: String, rate: Double, onPicked: (Double) -> Unit, enabled: Boolean, modifier: Modifier = Modifier) {
    var draft by remember { mutableStateOf<String?>(null) }
    OutlinedTextField(
        value = draft ?: rate.toString(),
        onValueChange = { typed ->
            val text = rateChars(typed)
            draft = text
            text.toDoubleOrNull()?.takeIf { it > 0 }?.let(onPicked)
        },
        label = { Text(label) },
        enabled = enabled,
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier.onFocusChanged { if (!it.isFocused) draft = null },
    )
}
