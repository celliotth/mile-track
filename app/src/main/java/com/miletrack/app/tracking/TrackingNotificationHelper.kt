package com.miletrack.app.tracking

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import com.miletrack.app.R
import com.miletrack.app.domain.model.DriveCategory
import com.miletrack.app.ui.MainActivity

object TrackingNotificationHelper {
    const val CHANNEL_TRACKING = "tracking"
    const val CHANNEL_DRIVE_COMPLETE = "drive_complete"
    const val NOTIFICATION_TRACKING = 1001

    fun ensureChannels(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val mgr = context.getSystemService(NotificationManager::class.java)
        mgr.createNotificationChannel(
            NotificationChannel(
                CHANNEL_TRACKING,
                context.getString(R.string.channel_tracking),
                NotificationManager.IMPORTANCE_LOW,
            ).apply {
                setShowBadge(false)
            },
        )
        mgr.createNotificationChannel(
            NotificationChannel(
                CHANNEL_DRIVE_COMPLETE,
                context.getString(R.string.channel_drive_complete),
                NotificationManager.IMPORTANCE_HIGH,
            ),
        )
    }

    fun buildTrackingNotification(context: Context): Notification {
        val openApp = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(context, CHANNEL_TRACKING)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(context.getString(R.string.tracking_notification_title))
            .setContentText(context.getString(R.string.tracking_notification_text))
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(openApp)
            .build()
    }

    fun showDriveComplete(context: Context, driveId: Long, miles: Double, useMetric: Boolean) {
        ensureChannels(context)
        val unit = if (useMetric) "km" else "mi"
        val distance = if (useMetric) miles * 1.60934 else miles
        val mgr = context.getSystemService(NotificationManager::class.java)
        val personal = actionIntent(context, driveId, DriveCategory.PERSONAL, 1)
        val business = actionIntent(context, driveId, DriveCategory.BUSINESS, 2)
        val notification = NotificationCompat.Builder(context, CHANNEL_DRIVE_COMPLETE)
            .setSmallIcon(R.drawable.ic_launcher_foreground)
            .setContentTitle(context.getString(R.string.drive_complete_title))
            .setContentText(context.getString(R.string.drive_complete_text, distance, unit))
            .addAction(0, context.getString(R.string.action_personal), personal)
            .addAction(0, context.getString(R.string.action_business), business)
            .setAutoCancel(true)
            .build()
        mgr.notify((driveId % Int.MAX_VALUE).toInt(), notification)
    }

    private fun actionIntent(
        context: Context,
        driveId: Long,
        category: DriveCategory,
        requestCode: Int,
    ): PendingIntent {
        val intent = Intent(context, DriveClassificationReceiver::class.java).apply {
            putExtra(DriveClassificationReceiver.EXTRA_DRIVE_ID, driveId)
            putExtra(DriveClassificationReceiver.EXTRA_CATEGORY, category.name)
        }
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}