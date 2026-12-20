package com.index.app.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface FollowedAuthorDao {
    @Query("SELECT * FROM followed_authors ORDER BY name COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<FollowedAuthorEntity>>

    @Query("SELECT * FROM followed_authors ORDER BY name COLLATE NOCASE ASC")
    suspend fun getAllSnapshot(): List<FollowedAuthorEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(author: FollowedAuthorEntity): Long

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertAll(authors: List<FollowedAuthorEntity>): List<Long>

    @Delete
    suspend fun delete(author: FollowedAuthorEntity)

    @Query("DELETE FROM followed_authors WHERE id = :id")
    suspend fun deleteById(id: Long)
}
