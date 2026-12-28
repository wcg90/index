package com.index.app.data.local

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey
import com.index.app.domain.model.BookFormat
import com.index.app.domain.model.BookShelf
import java.util.UUID

@Entity(
    tableName = "books",
    indices = [
        Index(value = ["isbn13"]),
        Index(value = ["shelf"]),
        Index(value = ["seriesName"]),
        Index(value = ["hardcoverId"]),
        Index(value = ["syncId"], unique = true),
        Index(value = ["deletedAtEpochMs"]),
    ],
)
data class BookEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0,
    val title: String,
    val author: String = "",
    val seriesName: String? = null,
    val seriesPosition: Double? = null,
    val isbn13: String? = null,
    val coverUrl: String? = null,
    val pageCount: Int? = null,
    val releaseDate: String? = null,
    val shelf: BookShelf = BookShelf.BACKLOG,
    val preferredFormat: BookFormat = BookFormat.KINDLE,
    val personalRating: Double? = null,
    val communityRating: Double? = null,
    val communityRatingSource: String? = null,
    val hardcoverId: String? = null,
    val hardcoverSlug: String? = null,
    val hardcoverUserBookId: String? = null,
    val libbyPinesStatus: String? = null,
    val libbyFultonStatus: String? = null,
    val libbyPinesAvailabilityJson: String? = null,
    val libbyFultonAvailabilityJson: String? = null,
    val libbyCheckedAtEpochMs: Long? = null,
    val notes: String? = null,
    val addedAtEpochMs: Long = System.currentTimeMillis(),
    val finishedAtEpochMs: Long? = null,
    val currentPage: Int? = null,
    val startedAtEpochMs: Long? = null,
    val synopsis: String? = null,
    val genresJson: String? = null,
    val tagsJson: String? = null,
    val libbyAvailabilityMapJson: String? = null,
    val metadataUpdatedAtEpochMs: Long? = null,
    val syncId: String = UUID.randomUUID().toString(),
    val updatedAtEpochMs: Long = addedAtEpochMs,
    val deletedAtEpochMs: Long? = null,
    val completedDatesJson: String? = null,
)
