package com.miletrack.app.tracking

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.miletrack.app.MileTrackApplication
import com.miletrack.app.domain.passenger.PassengerChoice
import com.miletrack.app.domain.passenger.PassengerState
import java.time.ZonedDateTime
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class DriveTrackingActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            ACTION_END_DRIVE -> DriveTrackingService.requestEndActiveDrive(context)
            ACTION_NOT_A_DRIVE -> DriveTrackingService.requestDiscardActiveDrive(context)
            ACTION_PASSENGER_OFF -> {
                val pending = goAsync()
                val app = context.applicationContext as MileTrackApplication
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        app.settingsRepository.update { it.copy(passenger = PassengerState.OFF) }
                    } finally {
                        pending.finish()
                    }
                }
            }
            ACTION_PASSENGER -> {
                // This ride won't be saved when it ends.
                val pending = goAsync()
                val app = context.applicationContext as MileTrackApplication
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        app.settingsRepository.update {
                            it.copy(passenger = PassengerState.start(PassengerChoice.THIS_RIDE, ZonedDateTime.now()))
                        }
                    } finally {
                        pending.finish()
                    }
                }
            }
        }
    }

    companion object {
        const val ACTION_END_DRIVE = "com.miletrack.app.action.END_DRIVE"
        const val ACTION_NOT_A_DRIVE = "com.miletrack.app.action.NOT_A_DRIVE"
        const val ACTION_PASSENGER = "com.miletrack.app.action.PASSENGER"
        const val ACTION_PASSENGER_OFF = "com.miletrack.app.action.PASSENGER_OFF"
    }
}
