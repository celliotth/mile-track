package com.miletrack.app.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.miletrack.app.domain.model.DriveCategory

@Entity(tableName = "places")
data class PlaceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val formattedAddress: String = "",
    val latitude: Double,
    val longitude: Double,
    val radiusMeters: Double = 200.0,
    /** Default organization/client for trips to or from this place. */
    val organization: String = "",
    /** What trips to or from here usually are; UNCLASSIFIED means not marked. Trips still need confirming. */
    val category: DriveCategory = DriveCategory.UNCLASSIFIED,
) {
    fun displayAddress(): String = formattedAddress.ifBlank { name }
}