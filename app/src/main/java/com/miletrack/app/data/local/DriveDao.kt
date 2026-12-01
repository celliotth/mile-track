package com.miletrack.app.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface DriveDao {
    @Query("SELECT * FROM drives ORDER BY startTimeMillis DESC")
    fun observeAll(): Flow<List<DriveEntity>>

    @Query("SELECT * FROM drives WHERE id = :id")
    suspend fun getById(id: Long): DriveEntity?

    @Query(
        "SELECT * FROM drives WHERE startTimeMillis >= :fromMillis AND startTimeMillis < :toMillis " +
            "ORDER BY startTimeMillis ASC",
    )
    suspend fun getBetween(fromMillis: Long, toMillis: Long): List<DriveEntity>

    /** Most recent drive that ended at or before [atOrBeforeMillis]. */
    @Query("SELECT * FROM drives WHERE endTimeMillis <= :atOrBeforeMillis ORDER BY endTimeMillis DESC LIMIT 1")
    suspend fun getLatestEndingBefore(atOrBeforeMillis: Long): DriveEntity?

    @Query("SELECT COUNT(*) FROM drives WHERE category = :category")
    suspend fun countByCategory(category: String): Int

    @Query("SELECT DISTINCT organization FROM drives WHERE organization != '' ORDER BY organization")
    suspend fun distinctOrganizations(): List<String>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(drive: DriveEntity): Long

    @Update
    suspend fun update(drive: DriveEntity)

    @Delete
    suspend fun delete(drive: DriveEntity)

    @Query("DELETE FROM drives WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM drives")
    suspend fun deleteAll()
}