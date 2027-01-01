package com.miletrack.app.ui.settings

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.miletrack.app.BuildConfig
import com.miletrack.app.billing.ProStatus
import com.miletrack.app.billing.ProStore
import com.miletrack.app.ui.LocalAppContainer
import com.miletrack.app.ui.components.ExpandingSettingRow
import kotlinx.coroutines.flow.MutableStateFlow

/** Settings › MileTrack Pro: buy once through Google Play, or restore on a new phone. */
@Composable
fun ProSection() {
    val store = LocalAppContainer.current.proStore
    val status by (store?.status ?: MutableStateFlow(ProStatus())).collectAsState()
    val context = LocalContext.current
    LaunchedEffect(store) { store?.connect() }
    var showCodeDialog by remember { mutableStateOf(false) }

    val summary = when {
        status.owned -> "Unlocked. Thank you!"
        ProStore.allUnlockedForTesting -> "Test build: Pro features are on"
        status.pending -> "Payment pending"
        else -> "One-time unlock"
    }
    ExpandingSettingRow("LocalMiles Pro", summary = summary) {
        if (status.owned) {
            Text(
                "LocalMiles Pro is unlocked on this phone. On a new phone, sign in to the same Google account " +
                    "and tap Restore purchase.",
                style = MaterialTheme.typography.bodyMedium,
            )
        } else {
            Text(
                "Pro is a one-time purchase, not a subscription. Automatic tracking stays free.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                "Pro adds automatic sorting rules, places that pre-mark your trips, the work-hours rule, rule suggestions and full reports.",
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.padding(top = 6.dp),
            )
            if (ProStore.allUnlockedForTesting) {
                Text(
                    "This is a test build, so Pro features are already on.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 6.dp),
                )
            }
            when {
                status.storeAvailable -> {
                    Button(
                        onClick = { context.findActivity()?.let { store?.buy(it) } },
                        enabled = !status.pending,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 12.dp),
                    ) {
                        Text(status.price?.let { "Buy Pro · $it" } ?: "Buy Pro")
                    }
                }
                status.checked -> {
                    Text(
                        noStoreMessage(),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 12.dp),
                    )
                }
                else -> Unit
            }
        }
        status.message?.let {
            Text(
                it,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(top = 8.dp),
            )
        }
        if (status.storeAvailable) {
            TextButton(
                onClick = {
                    store?.clearMessage()
                    store?.refresh()
                },
                modifier = Modifier.padding(top = 4.dp),
            ) { Text("Restore purchase") }
        }
        if (!status.owned && store != null) {
            TextButton(
                onClick = {
                    store.clearMessage()
                    showCodeDialog = true
                },
            ) { Text("Have an access code?") }
        }
    }
    if (showCodeDialog && store != null) {
        AccessCodeDialog(
            onDismiss = { showCodeDialog = false },
            onSubmit = { code -> if (store.redeemAccessCode(code)) showCodeDialog = false },
        )
    }
}

/**
 * Shown when Google Play can't sell Pro right now. The Play build never points to another way to
 * pay: Google's Payments policy doesn't allow it.
 */
private fun noStoreMessage(): String = when {
    !BuildConfig.SIDELOAD -> "Google Play purchases aren't available right now. Check your connection and that " +
        "you're signed in to Google Play, then try again."
    ProStore.webCodesEnabled -> "Google Play isn't on this phone. You can buy Pro at crcdigital.me/localmiles " +
        "and enter your code in Settings under LocalMiles Pro."
    else -> "Google Play isn't on this phone. Buying Pro without Google Play is coming soon " +
        "at crcdigital.me/localmiles."
}

@Composable
private fun AccessCodeDialog(onDismiss: () -> Unit, onSubmit: (String) -> Unit) {
    var code by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Enter access code") },
        text = {
            androidx.compose.material3.OutlinedTextField(
                value = code,
                onValueChange = {
                    code = it
                    wrong = false
                },
                singleLine = true,
                label = { Text("Access code") },
                isError = wrong,
                supportingText = if (wrong) {
                    { Text("That code didn't work.") }
                } else {
                    null
                },
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    wrong = !ProStore.accessCodeMatches(code)
                    onSubmit(code)
                },
                enabled = code.isNotBlank(),
            ) { Text("Unlock") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/** True when Pro features should be on (bought, or a test build). Updates right after a purchase. */
@Composable
fun rememberIsPro(): Boolean {
    val store = LocalAppContainer.current.proStore
    val status by (store?.status ?: MutableStateFlow(ProStatus())).collectAsState()
    return ProStore.allUnlockedForTesting || status.owned
}

/** Shown where a Pro feature is locked: what it does, and a Buy button when Google Play is there. */
@Composable
fun ProUpsellCard(message: String, modifier: Modifier = Modifier) {
    val store = LocalAppContainer.current.proStore
    val status by (store?.status ?: MutableStateFlow(ProStatus())).collectAsState()
    val context = LocalContext.current
    LaunchedEffect(store) { store?.connect() }
    androidx.compose.material3.Surface(
        modifier = modifier.fillMaxWidth(),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.primaryContainer,
    ) {
        androidx.compose.foundation.layout.Column(Modifier.padding(16.dp)) {
            Text("LocalMiles Pro", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
            Text(
                message,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(top = 4.dp),
            )
            if (status.storeAvailable) {
                Button(
                    onClick = { context.findActivity()?.let { store?.buy(it) } },
                    enabled = !status.pending,
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                ) { Text(status.price?.let { "Unlock Pro · $it" } ?: "Unlock Pro") }
            } else if (status.checked) {
                Text(
                    noStoreMessage(),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            status.message?.let {
                Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
            }
        }
    }
}
