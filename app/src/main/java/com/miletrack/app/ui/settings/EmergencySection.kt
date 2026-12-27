package com.miletrack.app.ui.settings

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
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
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.miletrack.app.data.settings.EmergencySettingsRepository
import com.miletrack.app.domain.emergency.EmergencyAction
import com.miletrack.app.domain.emergency.EmergencyAlert
import com.miletrack.app.domain.emergency.EmergencySettings
import com.miletrack.app.emergency.EmergencyDispatcher
import com.miletrack.app.ui.components.ExpandingSettingRow
import kotlinx.coroutines.launch

/** Closed-group line for "I need help": who it reaches. */
@Composable
fun emergencySummary(): String {
    val context = LocalContext.current
    val repo = remember { EmergencySettingsRepository(context) }
    val contacts = repo.settings.collectAsState(initial = EmergencySettings()).value.contacts
    return when (contacts.size) {
        0 -> "Not set up"
        1 -> "On, reaches ${contacts.first().displayName}"
        else -> "On, reaches ${contacts.size} contacts"
    }
}

/** Settings → I need help: emergency contacts, what happens at zero, countdown length, test text. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun EmergencySection() {
    val context = LocalContext.current
    val repo = remember { EmergencySettingsRepository(context) }
    val settings by repo.settings.collectAsState(initial = EmergencySettings())
    val scope = rememberCoroutineScope()
    var permissionTick by remember { mutableIntStateOf(0) }
    var showAddDialog by remember { mutableStateOf(false) }
    var note by remember { mutableStateOf<String?>(null) }
    // Typed locally so the cursor doesn't jump while each keystroke is saved.
    var nameDraft by remember { mutableStateOf<String?>(null) }

    fun save(block: (EmergencySettings) -> EmergencySettings) {
        scope.launch { repo.update(block) }
    }

    fun addContact(name: String, phone: String): Boolean {
        val next = EmergencyAlert.addContact(settings.contacts, name, phone) ?: return false
        save { it.copy(contacts = next) }
        return true
    }

    // Android can refuse a permission without showing any prompt: after it was denied before, or
    // (Android 13+) for texting/calling in an app installed from a downloaded APK, which stays
    // blocked until "Allow restricted settings" is turned on. Explain the fix when that happens.
    var showBlockedHelp by remember { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { result ->
        permissionTick++
        if (EmergencyDispatcher.sendsTextsDirectly && result.values.any { granted -> !granted }) showBlockedHelp = true
    }

    val pickContact = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        val uri = result.data?.data
        if (result.resultCode == Activity.RESULT_OK && uri != null) {
            val picked = readPickedPhone(context, uri)
            note = when {
                picked == null -> "Couldn't read that contact's phone number."
                settings.contacts.size >= EmergencyAlert.MAX_CONTACTS ->
                    "You can have up to ${EmergencyAlert.MAX_CONTACTS} emergency contacts."
                addContact(picked.first, picked.second) -> null
                else -> "That contact's number doesn't look like a phone number."
            }
        }
    }

    // Read again when coming back from Android's app settings page.
    val lifecycleOwner = androidx.lifecycle.compose.LocalLifecycleOwner.current
    androidx.compose.runtime.DisposableEffect(lifecycleOwner) {
        val observer = androidx.lifecycle.LifecycleEventObserver { _, event ->
            if (event == androidx.lifecycle.Lifecycle.Event.ON_RESUME) permissionTick++
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    // Read again after a permission prompt closes.
    val canText = remember(permissionTick, settings) { EmergencyDispatcher.canSendSms(context) }
    val canCall = remember(permissionTick, settings) { EmergencyDispatcher.canCall(context) }
    val hasTelephony = remember { EmergencyDispatcher.hasTelephony(context) }
    val missing = buildList {
        if (settings.action.texts && !canText && EmergencyDispatcher.sendsTextsDirectly) {
            add(Manifest.permission.SEND_SMS)
        }
        if (settings.action.calls && !canCall) add(Manifest.permission.CALL_PHONE)
    }

    // Shown inside the "I need help" group on the Settings page.
    Column {
        Text(
            "During a drive, the red \"I need help\" button (in the app and the drive notification) starts a " +
                "countdown with a huge False alarm button. If nobody taps it, LocalMiles " +
                (if (EmergencyDispatcher.sendsTextsDirectly) "texts your location" else "opens a text with your location ready to send") +
                " and/or calls your emergency contact. It's a backup, not a replacement for calling 911.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(bottom = 8.dp),
        )
        if (!hasTelephony) {
            Text(
                "This device can't send texts or make calls, so \"I need help\" can't reach anyone from it.",
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(bottom = 8.dp),
            )
        }

        ExpandingSettingRow(
            "Emergency contacts",
            summary = when (settings.contacts.size) {
                0 -> "Add at least one person"
                else -> settings.contacts.joinToString(", ") { it.displayName }
            },
        ) {
            if (settings.contacts.isEmpty()) {
                Text(
                    "None yet. Add the person who should hear from you if something happens.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            settings.contacts.forEachIndexed { index, contact ->
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                    Column(Modifier.weight(1f)) {
                        Text(contact.displayName, style = MaterialTheme.typography.bodyLarge)
                        val role = if (index == 0 && settings.action.calls) " · gets the call" else ""
                        Text(
                            contact.phone + role,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    IconButton(onClick = {
                        save { s -> s.copy(contacts = s.contacts.filterIndexed { i, _ -> i != index }) }
                    }) {
                        Icon(Icons.Default.Delete, contentDescription = "Remove ${contact.displayName}")
                    }
                }
            }
            if (settings.contacts.size < EmergencyAlert.MAX_CONTACTS) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(top = 8.dp),
                ) {
                    Button(onClick = {
                        note = null
                        runCatching {
                            pickContact.launch(
                                Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI),
                            )
                        }.onFailure { note = "No contacts app found. Add the number by hand." }
                    }) { Text("Pick from contacts") }
                    OutlinedButton(onClick = { note = null; showAddDialog = true }) { Text("Type a number") }
                }
            }
        }
        ExpandingSettingRow("Your name", summary = settings.userName.ifBlank { "Shown in the text they get" }) {
            OutlinedTextField(
                value = nameDraft ?: settings.userName,
                onValueChange = { value ->
                    val trimmed = value.take(60)
                    nameDraft = trimmed
                    save { it.copy(userName = trimmed) }
                },
                label = { Text("Your name (shown in the text)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        ExpandingSettingRow("What it does", summary = settings.action.label, subtitle = "When the countdown ends") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                EmergencyAction.entries.forEach { action ->
                    FilterChip(
                        selected = settings.action == action,
                        onClick = { save { it.copy(action = action) } },
                        label = { Text(action.label) },
                    )
                }
            }
        }
        ExpandingSettingRow("Countdown", summary = "${settings.countdownSeconds} seconds to tap False alarm") {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                EmergencyAlert.COUNTDOWN_OPTIONS.forEach { seconds ->
                    FilterChip(
                        selected = settings.countdownSeconds == seconds,
                        onClick = { save { it.copy(countdownSeconds = seconds) } },
                        label = { Text("${seconds}s") },
                    )
                }
            }
        }

        if (hasTelephony && missing.isNotEmpty()) {
            val what = when {
                missing.size == 2 -> "texting and calling"
                missing.first() == Manifest.permission.SEND_SMS -> "texting"
                else -> "calling"
            }
            Text(
                "LocalMiles isn't allowed to do $what yet, so \"I need help\" can't do it on its own.",
                color = MaterialTheme.colorScheme.error,
                modifier = Modifier.padding(top = 16.dp),
            )
            Button(
                onClick = { permissionLauncher.launch(missing.toTypedArray()) },
                modifier = Modifier.padding(top = 4.dp),
            ) { Text("Allow $what") }
            if (EmergencyDispatcher.sendsTextsDirectly) {
                Text(
                    "If Android says \"App was denied access\", that's because LocalMiles was installed from a " +
                        "download. It's a one-time fix:",
                    style = MaterialTheme.typography.bodyMedium,
                    modifier = Modifier.padding(top = 12.dp),
                )
                BLOCKED_STEPS.forEachIndexed { i, step ->
                    Text(
                        "${i + 1}. $step",
                        style = MaterialTheme.typography.bodyMedium,
                        modifier = Modifier.padding(top = 4.dp),
                    )
                }
            }
            OutlinedButton(
                onClick = { openAppInfo(context) },
                modifier = Modifier.padding(top = 8.dp),
            ) { Text("Open App info") }
        }

        OutlinedButton(
            enabled = settings.isConfigured && hasTelephony,
            onClick = {
                if (EmergencyDispatcher.sendsTextsDirectly && !EmergencyDispatcher.canSendSms(context)) {
                    permissionLauncher.launch(arrayOf(Manifest.permission.SEND_SMS))
                    note = "Allow texting, then tap Send test text again."
                } else {
                    val steps = EmergencyDispatcher.sendTest(context, settings)
                    note = steps.joinToString("\n") { (if (it.ok) "✓ " else "! ") + it.message }
                }
            },
            modifier = Modifier.padding(top = 16.dp),
        ) { Text("Send test text to my contacts") }

        note?.let {
            Text(it, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(top = 8.dp))
        }
    }

    if (showBlockedHelp) {
        AlertDialog(
            onDismissRequest = { showBlockedHelp = false },
            title = { Text("Android blocked this") },
            text = {
                Text(
                    "Android didn't let LocalMiles ask, because it was installed from a download. " +
                        "It's a one-time fix:\n\n" +
                        BLOCKED_STEPS.mapIndexed { i, step -> "${i + 1}. $step" }.joinToString("\n"),
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    showBlockedHelp = false
                    openAppInfo(context)
                }) { Text("Open App info") }
            },
            dismissButton = { TextButton(onClick = { showBlockedHelp = false }) { Text("Not now") } },
        )
    }

    if (showAddDialog) {
        AddContactDialog(
            onDismiss = { showAddDialog = false },
            onAdd = { name, phone ->
                if (addContact(name, phone)) {
                    showAddDialog = false
                    true
                } else {
                    false
                }
            },
        )
    }
}

/** Steps to clear Android's restricted-settings block, in the order the screens appear. */
private val BLOCKED_STEPS = listOf(
    "Tap Open App info.",
    "Tap the ⋮ menu at the top right, then \"Allow restricted settings\". Confirm with your PIN or " +
        "fingerprint. (The menu item only appears after Android has said \"denied\" once.)",
    "Tap Permissions, then SMS, then Allow. For calling, also tap Phone, then Allow.",
    "Come back here. The red warning goes away when it worked.",
)

private fun openAppInfo(context: Context) {
    runCatching {
        context.startActivity(
            Intent(
                android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", context.packageName, null),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }
}

@Composable
private fun AddContactDialog(onDismiss: () -> Unit, onAdd: (String, String) -> Boolean) {
    var name by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add emergency contact") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Name") },
                    singleLine = true,
                )
                OutlinedTextField(
                    value = phone,
                    onValueChange = { phone = it; error = false },
                    label = { Text("Phone number") },
                    singleLine = true,
                    isError = error,
                    supportingText = if (error) {
                        { Text("Enter a valid phone number.") }
                    } else {
                        null
                    },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { error = !onAdd(name, phone) }) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Name and number of the phone row the contact picker returned (it grants read access to that row). */
private fun readPickedPhone(context: Context, uri: Uri): Pair<String, String>? = runCatching {
    context.contentResolver.query(
        uri,
        arrayOf(
            ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
            ContactsContract.CommonDataKinds.Phone.NUMBER,
        ),
        null,
        null,
        null,
    )?.use { cursor ->
        if (!cursor.moveToFirst()) return@use null
        val name = cursor.getString(0).orEmpty()
        val number = cursor.getString(1) ?: return@use null
        name to number
    }
}.getOrNull()
