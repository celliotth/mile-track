package com.miletrack.app.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.miletrack.app.domain.model.DriveCategory

@Entity(tableName = "drives")
data class DriveEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val startTimeMillis: Long,
    val endTimeMillis: Long,
    val startLatitude: Double,
    val startLongitude: Double,
    val endLatitude: Double,
    val endLongitude: Double,
    val startAddress: String,
    val endAddress: String,
    val distanceMiles: Double,
    val category: DriveCategory,
    val purposeNotes: String = "",
    val isManual: Boolean = false,
    val appliedRuleId: Long? = null,
    /** Charity, troop, or client this trip was for (some records need the organization named). */
    val organization: String = "",
    /** The address, times or miles were changed by hand after the trip was saved. */
    val edited: Boolean = false,
    /** What the phone measured, kept when the user changes the miles; null while they match. */
    val recordedMiles: Double? = null,
) {
    val milesRecorded: Double get() = recordedMiles ?: distanceMiles
}