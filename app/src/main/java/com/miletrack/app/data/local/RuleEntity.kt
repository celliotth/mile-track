package com.miletrack.app.data.local

import androidx.room.Entity
import androidx.room.PrimaryKey
import com.miletrack.app.domain.model.DriveCategory
import com.miletrack.app.domain.model.RuleAnchor

@Entity(tableName = "rules")
data class RuleEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val placeId: Long,
    val anchor: RuleAnchor,
    val category: DriveCategory,
    val radiusMeters: Double,
    val enabled: Boolean = true,
    val suggested: Boolean = false,
)