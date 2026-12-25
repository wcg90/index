package com.index.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface RadarAlertDao {
    @Query("SELECT * FROM radar_alerts WHERE isDismissed = 0 ORDER BY createdAtEpochMs DESC")
    fun observeActive(): Flow<List<RadarAlertEntity>>

    @Query("SELECT COUNT(*) FROM radar_alerts WHERE isDismissed = 0")
    fun observeActiveCount(): Flow<Int>

    @Query("SELECT * FROM radar_alerts ORDER BY createdAtEpochMs DESC")
    fun observeAllIncludingDismissed(): Flow<List<RadarAlertEntity>>

    @Query("SELECT * FROM radar_alerts WHERE isDismissed = 0 AND isNotified = 0 ORDER BY createdAtEpochMs DESC")
    suspend fun getUnnotifiedActive(): List<RadarAlertEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIgnore(alert: RadarAlertEntity): Long

    @Query("UPDATE radar_alerts SET isNotified = 1 WHERE id IN (:ids)")
    suspend fun markNotified(ids: List<Long>)

    @Query("UPDATE radar_alerts SET isDismissed = 1 WHERE id = :id")
    suspend fun dismiss(id: Long)

    @Query("DELETE FROM radar_alerts")
    suspend fun clearAll()
}
