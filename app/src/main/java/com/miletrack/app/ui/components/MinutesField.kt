package com.miletrack.app.ui.components

import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType

private const val MAX_MINUTES_DIGITS = 2

/** Keeps only 0-9, two digits at most, so letters, line breaks and long numbers can't get in. */
fun minutesDigits(input: String): String = input.filter { it in '0'..'9' }.take(MAX_MINUTES_DIGITS)

/** One-line box for a number of minutes (0-99), with the number keyboard. */
@Composable
fun MinutesField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    help: String,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { onValueChange(minutesDigits(it)) },
        label = { Text(label) },
        supportingText = { Text(help) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = modifier,
    )
}
