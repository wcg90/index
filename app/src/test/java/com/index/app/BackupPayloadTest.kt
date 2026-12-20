package com.index.app

import com.index.app.data.backup.BackupJsonCodec
import com.index.app.data.backup.IndexBackupPayload
import com.index.app.data.backup.toBackupAuthor
import com.index.app.data.backup.toBackupBook
import com.index.app.data.backup.toBackupWatchItem
import com.index.app.data.backup.toEntityOrNull
import com.index.app.data.local.BookEntity
import com.index.app.data.local.FollowedAuthorEntity
import com.index.app.data.local.WatchItemEntity
import com.index.app.domain.model.BookFormat
import com.index.app.domain.model.BookShelf
import com.index.app.domain.model.MediaType
import com.index.app.domain.model.WatchShelf
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class BackupPayloadTest {

    @Test
    fun roundTripsFullBackupPayload() {
        val book = BookEntity(
            title = "The Left Hand of Darkness",
            author = "Ursula K. Le Guin",
            seriesName = "Hainish Cycle",
            seriesPosition = 4.0,
            isbn13 = "9780441478125",
            pageCount = 304,
            shelf = BookShelf.FINISHED,
            preferredFormat = BookFormat.LIBBY_EBOOK,
            personalRating = 5.0,
            communityRating = 4.09,
            communityRatingSource = "Goodreads",
            addedAtEpochMs = 1_700_000_000_000L,
            finishedAtEpochMs = 1_700_500_000_000L,
        )
        val movie = WatchItemEntity(
            mediaType = MediaType.MOVIE,
            tmdbId = 693134,
            imdbId = "tt15239678",
            title = "Dune: Part Two",
            releaseYear = 2024,
            runtimeMinutes = 166,
            shelf = WatchShelf.WATCHED,
            personalRating = 4.5,
            rtScore = 92,
            imdbScore = 8.5,
            metacriticScore = 79,
            inTheaters = false,
            onGoogleTv = true,
            notes = "Stunning in IMAX",
            addedAtEpochMs = 1_701_000_000_000L,
        )
        val author = FollowedAuthorEntity(
            name = "Ted Chiang",
            openLibraryKey = "OL1394244A",
        )

        val payload = IndexBackupPayload(
            schemaVersion = 1,
            app = "Index",
            exportedAtUtc = "2026-12-20T15:00:00Z",
            books = listOf(book.toBackupBook()),
            watchItems = listOf(movie.toBackupWatchItem()),
            followedAuthors = listOf(author.toBackupAuthor()),
        )

        val encoded = BackupJsonCodec.prettyJson.encodeToString(payload)
        val decoded = BackupJsonCodec.lenientJson.decodeFromString<IndexBackupPayload>(encoded)

        assertEquals(1, decoded.schemaVersion)
        assertEquals("Index", decoded.app)
        assertEquals(1, decoded.books.size)
        assertEquals(1, decoded.watchItems.size)
        assertEquals(1, decoded.followedAuthors.size)

        val restoredBook = decoded.books.first().toEntityOrNull()
        assertNotNull(restoredBook)
        assertEquals("The Left Hand of Darkness", restoredBook?.title)
        assertEquals(BookShelf.FINISHED, restoredBook?.shelf)
        assertEquals(BookFormat.LIBBY_EBOOK, restoredBook?.preferredFormat)
        assertEquals(5.0, restoredBook?.personalRating ?: 0.0, 0.001)

        val restoredMovie = decoded.watchItems.first().toEntityOrNull()
        assertNotNull(restoredMovie)
        assertEquals(MediaType.MOVIE, restoredMovie?.mediaType)
        assertEquals(693134, restoredMovie?.tmdbId)
        assertEquals(92, restoredMovie?.rtScore)
        assertEquals(true, restoredMovie?.onGoogleTv)

        val restoredAuthor = decoded.followedAuthors.first().toEntityOrNull()
        assertEquals("Ted Chiang", restoredAuthor?.name)
    }

    @Test
    fun rejectsUnknownMediaTypeAndBlankTitleGracefully() {
        val rawJson = """
            {
              "schema_version": 1,
              "app": "Index",
              "exported_at_utc": "2026-12-20T15:00:00Z",
              "books": [{"title": "   ", "shelf": "UNKNOWN_SHELF"}],
              "watch_items": [{"media_type": "VIDEO_GAME", "title": "Not Allowed"}],
              "unknown_future_field": true
            }
        """.trimIndent()

        val decoded = BackupJsonCodec.lenientJson.decodeFromString<IndexBackupPayload>(rawJson)
        assertNull(decoded.books.first().toEntityOrNull())
        assertNull(decoded.watchItems.first().toEntityOrNull())
    }
}
