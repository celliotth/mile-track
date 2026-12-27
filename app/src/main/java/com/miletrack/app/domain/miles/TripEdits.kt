package com.miletrack.app.domain.miles

import com.miletrack.app.data.local.DriveEntity

/** Decides which changes make a trip an edited one, which reports mark with a *. */
object TripEdits {
    /** Shown under a report's trips when any of them has the mark. */
    const val REPORT_NOTE = "* Edited after it was saved: the address, times or miles were changed by hand."

    /**
     * [after] with the edited mark and the first recorded miles kept. Sorting a trip (category,
     * notes, organization) isn't an edit: only what the phone recorded about the drive counts.
     */
    fun mark(before: DriveEntity, after: DriveEntity): DriveEntity {
        val changed = before.startAddress != after.startAddress ||
            before.endAddress != after.endAddress ||
            before.startLatitude != after.startLatitude ||
            before.startLongitude != after.startLongitude ||
            before.endLatitude != after.endLatitude ||
            before.endLongitude != after.endLongitude ||
            before.startTimeMillis != after.startTimeMillis ||
            before.endTimeMillis != after.endTimeMillis ||
            before.distanceMiles != after.distanceMiles
        return after.copy(
            edited = before.edited || changed,
            recordedMiles = before.milesRecorded.takeIf { it != after.distanceMiles },
        )
    }
}
