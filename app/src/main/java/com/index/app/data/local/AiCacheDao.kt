package com.index.app.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface AiCacheDao {
    @Query("SELECT * FROM ai_cache WHERE cacheKey = :cacheKey LIMIT 1")
    fun observeByKey(cacheKey: String): Flow<AiCacheEntity?>

    @Query("SELECT * FROM ai_cache WHERE cacheKey = :cacheKey LIMIT 1")
    suspend fun getByKey(cacheKey: String): AiCacheEntity?

    @Query(
        "SELECT * FROM ai_cache WHERE kind = :kind AND itemKey = :itemKey " +
            "ORDER BY generatedAtEpochMs DESC LIMIT 1",
    )
    fun observeLatestForItem(kind: String, itemKey: String): Flow<AiCacheEntity?>

    @Query(
        "SELECT * FROM ai_cache WHERE kind = :kind AND itemKey = :itemKey " +
            "ORDER BY generatedAtEpochMs DESC LIMIT 1",
    )
    suspend fun getLatestForItem(kind: String, itemKey: String): AiCacheEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entity: AiCacheEntity)

    @Query("DELETE FROM ai_cache WHERE cacheKey = :cacheKey")
    suspend fun deleteByKey(cacheKey: String)

    @Query("DELETE FROM ai_cache WHERE kind = :kind")
    suspend fun deleteByKind(kind: String)

    @Query("DELETE FROM ai_cache")
    suspend fun clearAll()
}
