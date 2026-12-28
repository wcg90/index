package com.index.app.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.index.app.domain.model.MediaType
import com.index.app.domain.model.WatchShelf
import java.util.UUID

@Entity(
    tableName = "watch_items",
    indices = [
        Index(value = ["mediaType", "shelf"]),
        Index(value = ["tmdbId", "mediaType"]),
        Index(value = ["imdbId"]),
        Index(value = ["letterboxdGuid"]),
        Index(value = ["syncId"], unique = true),
        Index(value = ["deletedAtEpochMs"]),
    ],
)
data class WatchItemEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val mediaType: MediaType,
    val tmdbId: Int? = null,
    val imdbId: String? = null,
    val title: String,
    val releaseYear: Int? = null,
    val posterUrl: String? = null,
    val runtimeMinutes: Int? = null,
    val seasonCount: Int? = null,
    val currentSeason: Int? = null,
    val currentEpisode: Int? = null,
    val showStatus: String? = null,
    val shelf: WatchShelf = WatchShelf.WATCHLIST,
    val personalRating: Double? = null,
    val rtScore: Int? = null,
    val imdbScore: Double? = null,
    val metacriticScore: Int? = null,
    val streamingProvidersJson: String? = null,
    val inTheaters: Boolean = false,
    val onGoogleTv: Boolean = false,
    val letterboxdGuid: String? = null,
    val nextReleaseDate: String? = null,
    val notes: String? = null,
    val addedAtEpochMs: Long = System.currentTimeMillis(),
    val watchedAtEpochMs: Long? = null,
    val metadataUpdatedAtEpochMs: Long? = null,
    val overview: String? = null,
    val genresJson: String? = null,
    val directorOrCreator: String? = null,
    val trailerUrl: String? = null,
    val seasonEpisodeCountsJson: String? = null,
    val tagsJson: String? = null,
    val syncId: String = UUID.randomUUID().toString(),
    val updatedAtEpochMs: Long = addedAtEpochMs,
    val deletedAtEpochMs: Long? = null,
    val completedDatesJson: String? = null,
)
