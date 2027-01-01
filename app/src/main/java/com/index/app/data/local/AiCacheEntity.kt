package com.index.app.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Local-only cache for Gemini AI responses (Discover recommendations, Taste Profile,
 * Decide Tonight picks, and spoiler-free Catch-Up Briefs). Strictly excluded from
 * SAF backups and Google Drive Cloud Sync.
 */
@Entity(
    tableName = "ai_cache",
    indices = [
        Index(value = ["kind"]),
        Index(value = ["itemKey"]),
    ],
)
data class AiCacheEntity(
    @PrimaryKey
    val cacheKey: String,
    val kind: String,
    val itemKey: String? = null,
    val boundarySignature: String? = null,
    val payloadJson: String,
    val model: String,
    val generatedAtEpochMs: Long,
)
