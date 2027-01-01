package com.miletrack.app.ui.settings

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.miletrack.app.BuildConfig
import com.miletrack.app.data.settings.BackupSettings
import com.miletrack.app.data.settings.UserSettings
import com.miletrack.app.domain.model.DriveCategory
import com.miletrack.app.domain.support.SupportDiagnostics
import com.miletrack.app.domain.support.SupportEmail
import com.miletrack.app.domain.support.SupportTopic
import com.miletrack.app.ui.LocalAppContainer
import com.miletrack.app.ui.PRIVACY_POLICY_URL
import com.miletrack.app.ui.components.ExpandingSettingRow
import com.miletrack.app.ui.openWebPage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.util.Locale
import java.util.TimeZone

/** Settings → Help & support: opens the user's email app with app and phone details filled in. */
@Composable
fun SupportSection() {
    val container = LocalAppContainer.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val health by container.permissionHealthMonitor.report.collectAsState()

    fun send(topic: SupportTopic) {
        scope.launch {
            val settings = container.settingsRepository.settings.first()
            val backup = container.backupSettingsRepository.settings.first()
            val drives = container.repository.drives.first()
            val diagnostics = SupportDiagnostics(
                appVersion = BuildConfig.VERSION_NAME,
                buildNumber = BuildConfig.VERSION_CODE,
                device = "${Build.MANUFACTURER.replaceFirstChar { it.uppercase() }} ${Build.MODEL}",
                androidVersion = Build.VERSION.RELEASE,
                sdkInt = Build.VERSION.SDK_INT,
                locale = Locale.getDefault().toString(),
                timeZone = TimeZone.getDefault().id,
                settingsLines = settingsLines(settings, backup, drives.size, drives.count { it.category == DriveCategory.UNCLASSIFIED }),
                checks = health.rows.map { it.title to it.ok },
            )
            openEmail(
                context,
                SupportEmail.subject(topic, diagnostics),
                SupportEmail.body(topic, diagnostics),
            )
        }
    }

    ExpandingSettingRow(
        "Contact support",
        summary = "Report a problem, ask a question, or send an idea",
        subtitle = "Opens your email app with your app version and phone details filled in, so we can help faster. " +
            "Your trips and locations are not included.",
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 4.dp)) {
            SupportTopic.entries.forEach { topic ->
                OutlinedButton(
                    onClick = { send(topic) },
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(topic.label) }
            }
            Text(
                "You'll see the email before it's sent and can change or remove anything.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** Settings → Help and about: the privacy policy, one tap away. */
@Composable
fun PrivacyPolicyRow() {
    val context = LocalContext.current
    ExpandingSettingRow(
        "Privacy policy",
        summary = "What LocalMiles stores and what leaves your phone",
    ) {
        TextButton(onClick = { openWebPage(context, PRIVACY_POLICY_URL) }) { Text("Read the privacy policy") }
    }
}

private fun settingsLines(s: UserSettings, b: BackupSettings, trips: Int, unclassified: Int) = listOf(
    "Background tracking: ${if (s.trackingEnabled) "On" else "Off"}",
    "Trip ends after stop of: ${com.miletrack.app.domain.model.StopTimeout.label(s.stopTimeoutMinutes)} · Join stops under: ${s.joinStopsMinutes} min",
    "Car Bluetooth devices picked: ${s.carBluetoothAddresses.size}",
    "Units: ${if (s.useMetric) "km" else "miles"} · Rates set: ${s.mileageRates.categories.joinToString { it.label }.ifEmpty { "none" }}",
    "Work hours rule: ${if (s.workHoursEnabled) "On" else "Off"} · Weekly reminder: ${if (s.weeklyReminderEnabled) "On" else "Off"}",
    "Theme: ${s.themeMode.name.lowercase()}",
    "Backup folder: ${if (b.backupFolderUri != null) "set" else "not set"} · Nightly backup: ${if (b.nightlyBackupEnabled) "On" else "Off"}",
    "Trips stored: $trips ($unclassified unclassified)",
)

private fun openEmail(context: Context, subject: String, body: String) {
    val address = SupportEmail.ADDRESS
    val intent = Intent(Intent.ACTION_SENDTO, Uri.parse(SupportEmail.mailtoUri(address, subject, body))).apply {
        if (address.isNotBlank()) putExtra(Intent.EXTRA_EMAIL, arrayOf(address))
        putExtra(Intent.EXTRA_SUBJECT, subject)
        putExtra(Intent.EXTRA_TEXT, body)
    }
    try {
        context.startActivity(Intent.createChooser(intent, "Send with"))
    } catch (_: ActivityNotFoundException) {
        Toast.makeText(context, "No email app found on this phone.", Toast.LENGTH_LONG).show()
    }
}
