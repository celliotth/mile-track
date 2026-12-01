package com.miletrack.app.ui.time

import android.content.Context
import android.text.format.DateFormat
import com.miletrack.app.domain.time.SystemTimeZone
import java.time.Instant
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.util.Calendar
import java.util.Date

object AndroidMileTrackTimeFormat {
    fun is24Hour(context: Context): Boolean = DateFormat.is24HourFormat(context)

    fun formatLocalTime(context: Context, time: LocalTime, zoneId: ZoneId = SystemTimeZone.currentZoneId()): String {
        val cal = calendarAt(time, zoneId)
        return DateFormat.getTimeFormat(context).format(cal.time)
    }

    fun formatTripTimestamp(context: Context, epochMillis: Long): String {
        val cal = Calendar.getInstance()
        cal.timeInMillis = epochMillis
        val monthDay = DateFormat.format("MMM d", cal).toString()
        val time = DateFormat.getTimeFormat(context).format(cal.time)
        return "$monthDay · $time"
    }

    fun formatDateTime(context: Context, dateTime: LocalDateTime, zoneId: ZoneId = SystemTimeZone.currentZoneId()): String {
        val epoch = dateTime.atZone(zoneId).toInstant().toEpochMilli()
        val date = DateFormat.getDateFormat(context).format(Date(epoch))
        val cal = Calendar.getInstance()
        cal.timeInMillis = epoch
        val time = DateFormat.getTimeFormat(context).format(cal.time)
        return "$date $time"
    }

    fun formatBackupTimestamp(context: Context, epochMillis: Long, zoneId: ZoneId = SystemTimeZone.currentZoneId()): String {
        val cal = Calendar.getInstance()
        cal.timeInMillis = epochMillis
        val date = DateFormat.format("MMM d, yyyy", cal).toString()
        val time = DateFormat.getTimeFormat(context).format(cal.time)
        return "$date $time"
    }

    private fun calendarAt(time: LocalTime, zoneId: ZoneId): Calendar {
        val today = Instant.now().atZone(zoneId).toLocalDate()
        val zdt = today.atTime(time).atZone(zoneId)
        return Calendar.getInstance().apply {
            timeInMillis = zdt.toInstant().toEpochMilli()
        }
    }
}