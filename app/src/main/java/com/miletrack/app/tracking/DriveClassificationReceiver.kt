package com.miletrack.app.tracking

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.miletrack.app.MileTrackApplication
import com.miletrack.app.domain.model.DriveCategory
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Handles the Personal / Business buttons on the "Drive recorded" notification.
 *
 * Action buttons never auto-dismiss a notification (setAutoCancel only applies to tapping
 * the body), so the notification must be cancelled here explicitly after saving.
 */
class DriveClassificationReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val driveId = intent.getLongExtra(EXTRA_DRIVE_ID, -1L)
        val categoryName = intent.getStringExtra(EXTRA_CATEGORY) ?: return
        if (driveId < 0) return
        val category = runCatching { DriveCategory.valueOf(categoryName) }.getOrNull() ?: return
        val appContext = context.applicationContext

        // Dismiss immediately so the tap feels responsive, even before the DB write finishes.
        appContext.getSystemService(NotificationManager::class.java)
            ?.cancel(TrackingNotificationHelper.driveCompleteNotificationId(driveId))

        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val app = appContext as MileTrackApplication
                app.repository.updateCategory(driveId, category)
                val label = category.name.lowercase().replaceFirstChar { it.uppercase() }
                Handler(Looper.getMainLooper()).post {
                    Toast.makeText(appContext, "Drive marked $label", Toast.LENGTH_SHORT).show()
                }
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val EXTRA_DRIVE_ID = "drive_id"
        const val EXTRA_CATEGORY = "category"
    }
}
