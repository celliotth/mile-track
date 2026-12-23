package com.miletrack.app.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.miletrack.app.ui.MainActivity
import com.miletrack.app.MileTrackApplication
import com.miletrack.app.R
import com.miletrack.app.domain.passenger.PassengerChoice
import com.miletrack.app.domain.passenger.PassengerState
import com.miletrack.app.tracking.ActiveDriveMonitor
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Home screen widget: today's and this month's miles, the live drive status, and a Passenger
 * button that marks the current (or next) ride as not to be saved. Tapping elsewhere opens the app.
 */
class MilesWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                MilesWidget.refresh(context)
            } finally {
                pending.finish()
            }
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_TOGGLE_PASSENGER) {
            super.onReceive(context, intent)
            return
        }
        val pending = goAsync()
        val app = context.applicationContext as MileTrackApplication
        CoroutineScope(Dispatchers.IO).launch {
            try {
                app.settingsRepository.update {
                    val on = it.passenger.isOn(System.currentTimeMillis())
                    it.copy(
                        passenger = if (on) PassengerState.OFF
                        else PassengerState.start(PassengerChoice.THIS_RIDE, ZonedDateTime.now()),
                    )
                }
                MilesWidget.refresh(context)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        const val ACTION_TOGGLE_PASSENGER = "com.miletrack.app.widget.TOGGLE_PASSENGER"
    }
}

object MilesWidget {
    /** Keeps placed widgets current as trips, the live drive and passenger mode change. */
    @OptIn(FlowPreview::class)
    fun watch(app: MileTrackApplication, scope: CoroutineScope) {
        scope.launch(Dispatchers.IO) {
            combine(
                app.database.driveDao().observeAll().map { it.size to it.sumOf { d -> d.distanceMiles } },
                ActiveDriveMonitor.active.map { it?.let { a -> (a.distanceMiles * 10).toInt() } },
                app.settingsRepository.settings.map { it.passenger to it.useMetric },
            ) { a, b, c -> Triple(a, b, c) }
                .distinctUntilChanged()
                .debounce(1_500)
                .collect { runCatching { refresh(app) } }
        }
    }

    suspend fun refresh(context: Context) {
        val manager = AppWidgetManager.getInstance(context)
        val ids = manager.getAppWidgetIds(ComponentName(context, MilesWidgetProvider::class.java))
        if (ids.isEmpty()) return
        val app = context.applicationContext as MileTrackApplication
        val settings = app.settingsRepository.settings.first()
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        val dayStart = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val monthStart = today.withDayOfMonth(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val end = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val monthDrives = app.database.driveDao().getBetween(monthStart, end)
        val live = ActiveDriveMonitor.active.value
        val passengerOn = settings.passenger.isOn(System.currentTimeMillis())
        // A live drive counts toward today's total unless it won't be saved.
        val liveMiles = if (live != null && !passengerOn) live.distanceMiles else 0.0
        val todayMiles = monthDrives.filter { it.startTimeMillis >= dayStart }.sumOf { it.distanceMiles } + liveMiles
        val monthMiles = monthDrives.sumOf { it.distanceMiles } + liveMiles

        val factor = if (settings.useMetric) 1.60934 else 1.0
        val unit = if (settings.useMetric) "km" else "mi"
        val status = when {
            live != null && passengerOn -> "Passenger · not saving"
            live != null -> "● Live · %.1f %s".format(live.distanceMiles * factor, unit)
            passengerOn -> "Passenger mode on"
            else -> context.getString(R.string.widget_idle)
        }

        val views = RemoteViews(context.packageName, R.layout.widget_miles).apply {
            setTextViewText(R.id.widget_status, status)
            setTextColor(R.id.widget_status, if (live != null && !passengerOn) 0xFF2FB36B.toInt() else 0xFFB9BEC7.toInt())
            setTextViewText(R.id.widget_today, "%.1f %s".format(todayMiles * factor, unit))
            setTextViewText(R.id.widget_month, "%.0f %s".format(monthMiles * factor, unit))
            setTextViewText(
                R.id.widget_month_label,
                today.month.getDisplayName(TextStyle.FULL, Locale.getDefault()),
            )
            setTextViewText(
                R.id.widget_passenger,
                context.getString(if (passengerOn) R.string.widget_driver else R.string.widget_passenger),
            )
            setOnClickPendingIntent(
                R.id.widget_passenger,
                PendingIntent.getBroadcast(
                    context,
                    0,
                    Intent(context, MilesWidgetProvider::class.java).setAction(MilesWidgetProvider.ACTION_TOGGLE_PASSENGER),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
            setOnClickPendingIntent(
                R.id.widget_root,
                PendingIntent.getActivity(
                    context,
                    0,
                    Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
        }
        manager.updateAppWidget(ids, views)
    }
}
