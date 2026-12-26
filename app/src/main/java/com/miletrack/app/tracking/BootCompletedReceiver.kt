package com.miletrack.app.tracking

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.miletrack.app.MileTrackApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Restarts tracking after a reboot, and after an app update, which also stops the service. */
class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action !in listOf(Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED)) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val app = context.applicationContext as MileTrackApplication
                val settings = app.settingsRepository.settings.first()
                if (settings.trackingEnabled) {
                    val reason = if (intent?.action == Intent.ACTION_BOOT_COMPLETED) "phone restart" else "app update"
                    val log = DetectionLogRepository(context)
                    runCatching { DriveTrackingService.start(context) }
                        .onSuccess { log.append("Starting tracking after $reason") }
                        .onFailure {
                            // Without this, drives would go missing until the app is opened.
                            log.append("Tracking didn't start after $reason: ${it.javaClass.simpleName}")
                            PermissionHealthAlert.showPermissionRegression(
                                context, emptyList(), listOf("Open LocalMiles so it can record drives again"),
                            )
                        }
                }
            } finally {
                pending.finish()
            }
        }
    }
}