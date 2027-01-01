package com.miletrack.app.tracking

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.text.format.DateFormat
import androidx.core.app.NotificationCompat
import com.miletrack.app.R
import com.miletrack.app.domain.model.DriveCategory
import com.miletrack.app.emergency.EmergencyAlertActivity
import com.miletrack.app.ui.MainActivity
import java.util.concurrent.TimeUnit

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
                NotificationManager.IMPORTANCE_DEFAULT,
            ).apply {
                setShowBadge(true)
                enableVibration(false)
                setSound(null, null)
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

    fun buildMonitoringNotification(context: Context): Notification =
        baseBuilder(context)
            .setContentTitle(context.getString(R.string.tracking_notification_title))
            .setContentText(context.getString(R.string.tracking_notification_text))
            .setSmallIcon(R.drawable.ic_notification_app)
            .build()

    fun buildDriveInProgressNotification(
        context: Context,
        distanceMiles: Double,
        useMetric: Boolean,
        startTimeMillis: Long,
        elapsedMillis: Long,
        passenger: Boolean = false,
    ): Notification {
        val unit = if (useMetric) "km" else "mi"
        val distance = if (useMetric) distanceMiles * 1.60934 else distanceMiles
        val minutes = TimeUnit.MILLISECONDS.toMinutes(elapsedMillis).coerceAtLeast(0)
        val started = DateFormat.getTimeFormat(context).format(startTimeMillis)
        val text = context.getString(
            R.string.drive_in_progress_text,
            distance,
            unit,
            minutes,
            started,
        )
        val end = actionPendingIntent(context, DriveTrackingActionReceiver.ACTION_END_DRIVE, 10)
        // "Passenger" covers riding along and false starts: the trip isn't saved when it ends.
        val passengerAction = if (passenger) {
            actionPendingIntent(context, DriveTrackingActionReceiver.ACTION_PASSENGER_OFF, 13)
        } else {
            actionPendingIntent(context, DriveTrackingActionReceiver.ACTION_PASSENGER, 11)
        }
        val help = PendingIntent.getActivity(
            context,
            12,
            EmergencyAlertActivity.intent(context),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return baseBuilder(context)
            .setContentTitle(
                if (passenger) "Riding as a passenger" else context.getString(R.string.drive_in_progress_title),
            )
            .setContentText(if (passenger) "This ride won't be saved · $text" else text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(if (passenger) "This ride won't be saved · $text" else text))
            .setSmallIcon(R.drawable.ic_notification_car)
            .setOnlyAlertOnce(true)
            // First, so it's the left-most button when the notification is pulled down.
            .addAction(0, context.getString(R.string.action_need_help), help)
            .addAction(0, context.getString(R.string.action_end_drive), end)
            .addAction(0, context.getString(if (passenger) R.string.action_driver else R.string.action_passenger), passengerAction)
            .build()
    }

    fun showDriveComplete(
        context: Context,
        driveId: Long,
        miles: Double,
        useMetric: Boolean,
        category: DriveCategory = DriveCategory.UNCLASSIFIED,
        /** From a marked place: named in the text and offered as the first button. */
        suggested: DriveCategory? = null,
        /** The user picked [category] during the drive, rather than a rule. */
        pickedByUser: Boolean = false,
    ) {
        ensureChannels(context)
        val unit = if (useMetric) "km" else "mi"
        val distance = if (useMetric) miles * 1.60934 else miles
        val mgr = context.getSystemService(NotificationManager::class.java)
        if (category != DriveCategory.UNCLASSIFIED) {
            // A rule, or the user during the drive, already sorted this trip, so don't ask. Just say what it was saved as.
            val open = PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
            val sorted = NotificationCompat.Builder(context, CHANNEL_DRIVE_COMPLETE)
                .setSmallIcon(R.drawable.ic_notification_car)
                .setContentTitle(context.getString(R.string.drive_complete_title))
                .setContentText(
                    context.getString(
                        if (pickedByUser) R.string.drive_picked_text else R.string.drive_sorted_text,
                        distance,
                        unit,
                        category.label,
                    ),
                )
                .setContentIntent(open)
                .setSilent(true)
                .setAutoCancel(true)
                .build()
            mgr.notify(driveCompleteNotificationId(driveId), sorted)
            return
        }
        val text = if (suggested != null) {
            context.getString(R.string.drive_suggested_text, distance, unit, suggested.label)
        } else {
            context.getString(R.string.drive_complete_text, distance, unit)
        }
        val buttons = listOf(
            DriveCategory.PERSONAL to R.string.action_personal,
            DriveCategory.BUSINESS to R.string.action_business,
            DriveCategory.VOLUNTEER to R.string.action_volunteer,
        ).sortedByDescending { it.first == suggested }
        val notification = NotificationCompat.Builder(context, CHANNEL_DRIVE_COMPLETE)
            .setSmallIcon(R.drawable.ic_notification_car)
            .setContentTitle(context.getString(R.string.drive_complete_title))
            .setContentText(text)
            .apply {
                buttons.forEach { (category, label) ->
                    addAction(0, context.getString(label), actionIntent(context, driveId, category))
                }
            }
            .setAutoCancel(true)
            .build()
        mgr.notify(driveCompleteNotificationId(driveId), notification)
    }

    /** Stable per-drive notification id; must match what [DriveClassificationReceiver] cancels. */
    fun driveCompleteNotificationId(driveId: Long): Int = (driveId % Int.MAX_VALUE).toInt()

    /** Clears a drive's "classify this trip" prompt once it has been handled elsewhere (e.g. in-app). */
    fun dismissDriveComplete(context: Context, driveId: Long) {
        context.getSystemService(NotificationManager::class.java)
            ?.cancel(driveCompleteNotificationId(driveId))
    }

    private fun baseBuilder(context: Context): NotificationCompat.Builder {
        val openApp = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(context, CHANNEL_TRACKING)
            .setOngoing(true)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setContentIntent(openApp)
    }

    private fun actionPendingIntent(context: Context, action: String, requestCode: Int): PendingIntent {
        val intent = Intent(context, DriveTrackingActionReceiver::class.java).setAction(action)
        return PendingIntent.getBroadcast(
            context,
            requestCode,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    private fun actionIntent(
        context: Context,
        driveId: Long,
        category: DriveCategory,
    ): PendingIntent {
        val intent = Intent(context, DriveClassificationReceiver::class.java).apply {
            // A unique data URI per drive+category keeps each button's PendingIntent distinct;
            // Android ignores extras when matching PendingIntents, so without it a newer drive's
            // notification could overwrite an older one's buttons.
            data = Uri.parse("miletrack://classify/$driveId/${category.name}")
            putExtra(DriveClassificationReceiver.EXTRA_DRIVE_ID, driveId)
            putExtra(DriveClassificationReceiver.EXTRA_CATEGORY, category.name)
        }
        return PendingIntent.getBroadcast(
            context,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }
}