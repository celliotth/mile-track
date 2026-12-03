package com.miletrack.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query

@Dao
interface DrivePointDao {
    @Query("SELECT * FROM drive_points WHERE driveId = :driveId ORDER BY timestampMillis ASC, id ASC")
    suspend fun getForDrive(driveId: Long): List<DrivePointEntity>

    @Query("SELECT * FROM drive_points ORDER BY driveId ASC, timestampMillis ASC, id ASC")
    suspend fun getAll(): List<DrivePointEntity>

    @Insert
    suspend fun insertAll(points: List<DrivePointEntity>)

    @Query("UPDATE drive_points SET driveId = :toDriveId WHERE driveId = :fromDriveId")
    suspend fun reassign(fromDriveId: Long, toDriveId: Long)

    @Query(
        "UPDATE drive_points SET driveId = :toDriveId WHERE driveId = :fromDriveId AND timestampMillis > :afterMillis",
    )
    suspend fun reassignAfter(fromDriveId: Long, toDriveId: Long, afterMillis: Long)

    @Query("DELETE FROM drive_points WHERE driveId = :driveId")
    suspend fun deleteForDrive(driveId: Long)

    @Query("DELETE FROM drive_points")
    suspend fun deleteAll()
}
