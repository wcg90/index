package com.index.app.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.index.app.domain.model.MediaType
import kotlinx.coroutines.flow.Flow

@Dao
interface WatchItemDao {
    @Query("SELECT * FROM watch_items WHERE deletedAtEpochMs IS NULL ORDER BY addedAtEpochMs DESC")
    fun observeAll(): Flow<List<WatchItemEntity>>

    @Query("SELECT * FROM watch_items WHERE mediaType = :mediaType AND deletedAtEpochMs IS NULL ORDER BY addedAtEpochMs DESC")
    fun observeByType(mediaType: MediaType): Flow<List<WatchItemEntity>>

    @Query("SELECT * FROM watch_items WHERE deletedAtEpochMs IS NULL ORDER BY addedAtEpochMs DESC")
    suspend fun getAllSnapshot(): List<WatchItemEntity>

    @Query("SELECT * FROM watch_items ORDER BY addedAtEpochMs DESC")
    suspend fun getAllIncludingDeleted(): List<WatchItemEntity>

    @Query("SELECT * FROM watch_items WHERE mediaType = :mediaType AND deletedAtEpochMs IS NULL ORDER BY addedAtEpochMs DESC")
    suspend fun getSnapshotByType(mediaType: MediaType): List<WatchItemEntity>

    @Query("SELECT * FROM watch_items WHERE id = :id AND deletedAtEpochMs IS NULL LIMIT 1")
    suspend fun getById(id: Long): WatchItemEntity?

    @Query("SELECT * FROM watch_items WHERE syncId = :syncId LIMIT 1")
    suspend fun findBySyncId(syncId: String): WatchItemEntity?

    @Query("SELECT * FROM watch_items WHERE tmdbId = :tmdbId AND mediaType = :mediaType AND deletedAtEpochMs IS NULL LIMIT 1")
    suspend fun findByTmdbId(tmdbId: Int, mediaType: MediaType): WatchItemEntity?

    @Query("SELECT * FROM watch_items WHERE tmdbId = :tmdbId AND mediaType = :mediaType LIMIT 1")
    suspend fun findByTmdbIdIncludingDeleted(tmdbId: Int, mediaType: MediaType): WatchItemEntity?

    @Query("SELECT * FROM watch_items WHERE letterboxdGuid = :guid AND deletedAtEpochMs IS NULL LIMIT 1")
    suspend fun findByLetterboxdGuid(guid: String): WatchItemEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(item: WatchItemEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(items: List<WatchItemEntity>): List<Long>

    @Update
    suspend fun update(item: WatchItemEntity)

    @Delete
    suspend fun delete(item: WatchItemEntity)

    @Query("DELETE FROM watch_items WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("UPDATE watch_items SET deletedAtEpochMs = :deletedAt, updatedAtEpochMs = :updatedAt WHERE id = :id")
    suspend fun softDeleteById(id: Long, deletedAt: Long, updatedAt: Long)

    @Query("DELETE FROM watch_items WHERE deletedAtEpochMs IS NOT NULL AND deletedAtEpochMs < :cutoffEpochMs")
    suspend fun purgeExpiredTombstones(cutoffEpochMs: Long): Int
}
