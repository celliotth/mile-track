package com.miletrack.app.tracking

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.miletrack.app.MileTrackApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class BootCompletedReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action != Intent.ACTION_BOOT_COMPLETED) return
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val app = context.applicationContext as MileTrackApplication
                val settings = app.settingsRepository.settings.first()
                if (settings.trackingEnabled) {
                    DriveTrackingService.start(context)
                }
            } finally {
                pending.finish()
            }
        }
    }
}