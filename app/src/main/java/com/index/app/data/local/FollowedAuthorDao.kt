package com.index.app.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface FollowedAuthorDao {
    @Query("SELECT * FROM followed_authors WHERE deletedAtEpochMs IS NULL ORDER BY name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<FollowedAuthorEntity>>

    @Query("SELECT * FROM followed_authors WHERE deletedAtEpochMs IS NULL ORDER BY name COLLATE NOCASE ASC")
    suspend fun getAllSnapshot(): List<FollowedAuthorEntity>

    @Query("SELECT * FROM followed_authors ORDER BY name COLLATE NOCASE ASC")
    suspend fun getAllIncludingDeleted(): List<FollowedAuthorEntity>

    @Query("SELECT * FROM followed_authors WHERE syncId = :syncId LIMIT 1")
    suspend fun findBySyncId(syncId: String): FollowedAuthorEntity?

    @Query("SELECT * FROM followed_authors WHERE LOWER(TRIM(name)) = LOWER(TRIM(:name)) LIMIT 1")
    suspend fun findByNameIncludingDeleted(name: String): FollowedAuthorEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(author: FollowedAuthorEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(authors: List<FollowedAuthorEntity>): List<Long>

    @Update
    suspend fun update(author: FollowedAuthorEntity)

    @Delete
    suspend fun delete(author: FollowedAuthorEntity)

    @Query("DELETE FROM followed_authors WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("UPDATE followed_authors SET deletedAtEpochMs = :deletedAt, updatedAtEpochMs = :updatedAt WHERE id = :id")
    suspend fun softDeleteById(id: Long, deletedAt: Long, updatedAt: Long)

    @Query("DELETE FROM followed_authors WHERE deletedAtEpochMs IS NOT NULL AND deletedAtEpochMs < :cutoffEpochMs")
    suspend fun purgeExpiredTombstones(cutoffEpochMs: Long): Int
}
