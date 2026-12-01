package com.miletrack.app.system

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.miletrack.app.MileTrackApplication
import com.miletrack.app.backup.AutoBackupWorker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class SystemTimeChangeReceiver : BroadcastReceiver() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    override fun onReceive(context: Context, intent: Intent?) {
        when (intent?.action) {
            Intent.ACTION_TIMEZONE_CHANGED, Intent.ACTION_TIME_CHANGED -> {
                val app = context.applicationContext as? MileTrackApplication ?: return
                val pending = goAsync()
                scope.launch {
                    try {
                        AutoBackupWorker.reschedule(app)
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
    }
}