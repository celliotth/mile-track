package com.miletrack.app.tracking

import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.miletrack.app.R
import com.miletrack.app.domain.health.HealthCheckId
import com.miletrack.app.ui.MainActivity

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

    fun showPermissionRegression(context: Context, regressed: List<HealthCheckId>, titles: List<String>) {
        ensureChannel(context)
        val body = titles.joinToString("\n") { "• $it" }
        val openSettings = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val builder = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle("LocalMiles tracking may be interrupted")
            .setContentText("Tap to review permissions in Settings")
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(openSettings)
            .setAutoCancel(true)
        if (HealthCheckId.BACKUP_FOLDER in regressed) {
            val fixFolder = PendingIntent.getActivity(
                context,
                1,
                Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(MainActivity.EXTRA_OPEN_BACKUP_PICKER, true)
                },
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            builder.addAction(0, "Re-select Drive folder", fixFolder)
        }
        context.getSystemService(NotificationManager::class.java)
            .notify(NOTIFICATION_ID, builder.build())
    }
}