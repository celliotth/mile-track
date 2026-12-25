package com.miletrack.app.tracking

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.Build
import com.google.android.gms.location.ActivityTransition
import com.google.android.gms.location.ActivityTransitionResult
import com.google.android.gms.location.DetectedActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class ActivityTransitionReceiver : BroadcastReceiver() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onReceive(context: Context, intent: Intent) {
        if (!ActivityTransitionResult.hasResult(intent)) return
        val result = ActivityTransitionResult.extractResult(intent) ?: return
        val log = DetectionLogRepository(context)
        for (event in result.transitionEvents) {
            val entered = event.transitionType == ActivityTransition.ACTIVITY_TRANSITION_ENTER
            val label = when {
                event.activityType == DetectedActivity.IN_VEHICLE && entered -> "IN_VEHICLE ENTER"
                event.activityType == DetectedActivity.IN_VEHICLE -> "IN_VEHICLE EXIT"
                event.activityType == DetectedActivity.WALKING && entered -> "WALKING ENTER"
                else -> continue
            }
            val inVehicle = event.activityType == DetectedActivity.IN_VEHICLE && entered
            scope.launch {
                log.append("AR $label (elapsed=${event.elapsedRealTimeNanos / 1_000_000}ms)")
            }
            DriveTrackingService.notifyVehicleTransition(context, inVehicle)
        }
    }

    companion object {
        /**
         * Must be mutable: Google Play services delivers the result by adding it to this intent, and
         * Android 12+ silently drops that from an immutable one, so no signal ever arrived.
         */
        fun pendingIntent(context: Context): PendingIntent {
            val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val intent = Intent(context, ActivityTransitionReceiver::class.java)
            return PendingIntent.getBroadcast(
                context,
                43,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or mutable,
            )
        }
    }
}