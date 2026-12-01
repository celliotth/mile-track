package com.miletrack.app.tracking

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

class DriveTrackingActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_END_DRIVE -> DriveTrackingService.requestEndActiveDrive(context)
            ACTION_NOT_A_DRIVE -> DriveTrackingService.requestDiscardActiveDrive(context)
        }
    }

    companion object {
        const val ACTION_END_DRIVE = "com.miletrack.app.action.END_DRIVE"
        const val ACTION_NOT_A_DRIVE = "com.miletrack.app.action.NOT_A_DRIVE"
    }
}