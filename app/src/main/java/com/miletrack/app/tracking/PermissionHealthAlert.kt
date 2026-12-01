package com.miletrack.app.tracking

import android.app.NotificationManager
import android.content.Context
import android.os.Build
import androidx.core.app.NotificationCompat
import com.miletrack.app.R

object PermissionHealthAlert {
    const val CHANNEL = "permission_health"
    private const val NOTIFICATION_ID = 3003

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val mgr = context.getSystemService(NotificationManager::class.java)
        mgr.createNotificationChannel(
            android.app.NotificationChannel(
                CHANNEL,
                "Tracking permission alerts",
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                description = "Notifies when a permission needed for drive tracking was revoked"
            },
        )
    }

    fun showPermissionRegression(context: Context, items: List<String>) {
        ensureChannel(context)
        val body = items.joinToString("\n") { "• $it" }
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("MileTrack tracking may be interrupted")
            .setContentText("Tap to review permissions in Settings")
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setAutoCancel(true)
            .build()
        context.getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, notification)
    }
}