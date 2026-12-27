package com.index.app.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

@Entity(
    tableName = "followed_authors",
    indices = [
        Index(value = ["name"], unique = true),
        Index(value = ["syncId"], unique = true),
        Index(value = ["deletedAtEpochMs"]),
    ],
)
data class FollowedAuthorEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val name: String,
    val hardcoverAuthorId: String? = null,
    val openLibraryKey: String? = null,
    val latestKnownBookTitle: String? = null,
    val latestKnownReleaseDate: String? = null,
    val lastCheckedAtEpochMs: Long? = null,
    val syncId: String = UUID.randomUUID().toString(),
    val updatedAtEpochMs: Long = System.currentTimeMillis(),
    val deletedAtEpochMs: Long? = null,
)
