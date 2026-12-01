package com.miletrack.app.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * One GPS breadcrumb of an automatically recorded drive, used to draw the driven route.
 *
 * Deliberately has no foreign key: drives are sometimes re-inserted with REPLACE (backup restore),
 * which would cascade-delete the route. Points are cleaned up explicitly in [DriveRepository].
 */
@Entity(
    tableName = "drive_points",
    indices = [Index(value = ["driveId", "timestampMillis"])],
)
data class DrivePointEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val driveId: Long,
    val timestampMillis: Long,
    val latitude: Double,
    val longitude: Double,
)
