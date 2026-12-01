package com.miletrack.app.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "places")
data class PlaceEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val formattedAddress: String = "",
    val latitude: Double,
    val longitude: Double,
    val radiusMeters: Double = 200.0,
) {
    fun displayAddress(): String = formattedAddress.ifBlank { name }
}