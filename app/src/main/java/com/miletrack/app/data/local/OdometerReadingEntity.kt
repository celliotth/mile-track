package com.miletrack.app.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

/** A dated odometer reading; tax preparers often ask for year-start and year-end values. */
@Entity(tableName = "odometer_readings")
data class OdometerReadingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val timestampMillis: Long,
    val reading: Double,
    val note: String = "",
)

@Dao
interface OdometerDao {
    @Query("SELECT * FROM odometer_readings ORDER BY timestampMillis DESC")
    fun observeAll(): Flow<List<OdometerReadingEntity>>

    @Query("SELECT * FROM odometer_readings ORDER BY timestampMillis ASC")
    suspend fun getAll(): List<OdometerReadingEntity>

    @Insert
    suspend fun insert(reading: OdometerReadingEntity): Long

    @Query("DELETE FROM odometer_readings WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM odometer_readings")
    suspend fun deleteAll()
}
