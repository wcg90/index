package com.index.app

import com.index.app.data.sync.CloudSyncMergeEngine
import com.index.app.data.sync.CloudSyncSnapshot
import com.index.app.data.sync.SyncBook
import com.index.app.data.sync.SyncFollowedAuthor
import com.index.app.data.sync.SyncPreferences
import com.index.app.data.sync.SyncWatchItem
import com.index.app.data.sync.TimestampedValue
import com.index.app.domain.model.BookShelf
import com.index.app.domain.model.MediaType
import com.index.app.domain.model.WatchShelf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CloudSyncMergeEngineTest {

    private val now = 1_800_000_000_000L

    private fun book(
        syncId: String,
        title: String,
        author: String = "Author",
        updatedAt: Long = 1000L,
        deletedAt: Long? = null,
        shelf: String = BookShelf.UP_NEXT.name,
        rating: Double? = null,
        isbn13: String? = null,
        hardcoverId: String? = null,
        synopsis: String? = null,
        metadataUpdatedAt: Long? = null,
        libbyStatus: String? = null,
        libbyCheckedAt: Long? = null,
        tagsJson: String? = null,
        notes: String? = null,
    ) = SyncBook(
        syncId = syncId,
        updatedAtEpochMs = updatedAt,
        deletedAtEpochMs = deletedAt,
        title = title,
        author = author,
        shelf = shelf,
        personalRating = rating,
        isbn13 = isbn13,
        hardcoverId = hardcoverId,
        synopsis = synopsis,
        metadataUpdatedAtEpochMs = metadataUpdatedAt,
        libbyPinesStatus = libbyStatus,
        libbyCheckedAtEpochMs = libbyCheckedAt,
        tagsJson = tagsJson,
        notes = notes,
    )

    private fun watch(
        syncId: String,
        title: String,
        type: MediaType = MediaType.MOVIE,
        year: Int? = 2024,
        tmdbId: Int? = null,
        imdbId: String? = null,
        updatedAt: Long = 1000L,
        deletedAt: Long? = null,
        shelf: String = WatchShelf.WATCHLIST.name,
        rating: Double? = null,
        overview: String? = null,
        metadataUpdatedAt: Long? = null,
        watchedAt: Long? = null,
        completedDatesJson: String? = null,
    ) = SyncWatchItem(
        syncId = syncId,
        updatedAtEpochMs = updatedAt,
        deletedAtEpochMs = deletedAt,
        mediaType = type.name,
        tmdbId = tmdbId,
        imdbId = imdbId,
        title = title,
        releaseYear = year,
        shelf = shelf,
        personalRating = rating,
        overview = overview,
        metadataUpdatedAtEpochMs = metadataUpdatedAt,
        watchedAtEpochMs = watchedAt,
        completedDatesJson = completedDatesJson,
    )

    @Test
    fun newerUserEditWinsWhilePreservingFresherMetadataFromOtherDevice() {
        val local = CloudSyncSnapshot(
            deviceId = "phone",
            books = listOf(
                book(
                    syncId = "b1",
                    title = "Dune",
                    updatedAt = 5000L,
                    shelf = BookShelf.READING.name,
                    rating = 4.5,
                    synopsis = "Old synopsis",
                    metadataUpdatedAt = 2000L,
                    libbyStatus = "Waitlist",
                    libbyCheckedAt = 2000L,
                ),
            ),
        )
        val remote = CloudSyncSnapshot(
            deviceId = "googlebook",
            books = listOf(
                book(
                    syncId = "b1",
                    title = "Dune",
                    updatedAt = 3000L,
                    shelf = BookShelf.UP_NEXT.name,
                    rating = null,
                    synopsis = "Fresh synopsis",
                    metadataUpdatedAt = 8000L,
                    libbyStatus = "Available",
                    libbyCheckedAt = 9000L,
                ),
            ),
        )

        val result = CloudSyncMergeEngine.merge(local, remote, syncApiKeys = false, nowEpochMs = now)
        val merged = result.mergedLocalSnapshot.books.single()

        // Local user edit (5000) beats remote user edit (3000)
        assertEquals(BookShelf.READING.name, merged.shelf)
        assertEquals(4.5, merged.personalRating ?: 0.0, 0.001)
        // Remote fresher metadata (8000 / 9000) merges independently without clobbering user edits
        assertEquals("Fresh synopsis", merged.synopsis)
        assertEquals(8000L, merged.metadataUpdatedAtEpochMs)
        assertEquals("Available", merged.libbyPinesStatus)
        assertEquals(9000L, merged.libbyCheckedAtEpochMs)
        assertTrue(result.localChanged)
        assertTrue(result.remoteChanged)
    }

    @Test
    fun deleteVsEditUsesLastWriteWinsAndRespectsResurrection() {
        val t1 = now - 60_000L
        val t2 = now - 40_000L
        val t3 = now - 20_000L

        // Newer delete wins over older edit
        val deleteWins = CloudSyncMergeEngine.merge(
            local = CloudSyncSnapshot(
                books = listOf(book("b1", "Book", updatedAt = t1, rating = 4.0)),
            ),
            remote = CloudSyncSnapshot(
                books = listOf(book("b1", "Book", updatedAt = t2, deletedAt = t2)),
            ),
            syncApiKeys = false,
            nowEpochMs = now,
        )
        assertEquals(t2, deleteWins.mergedLocalSnapshot.books.single().deletedAtEpochMs)
        assertTrue(deleteWins.localChanged)
        assertFalse(deleteWins.remoteChanged)

        // Newer edit resurrects older tombstone
        val editResurrects = CloudSyncMergeEngine.merge(
            local = CloudSyncSnapshot(
                books = listOf(book("b1", "Book", updatedAt = t3, shelf = BookShelf.FINISHED.name)),
            ),
            remote = CloudSyncSnapshot(
                books = listOf(book("b1", "Book", updatedAt = t2, deletedAt = t2)),
            ),
            syncApiKeys = false,
            nowEpochMs = now,
        )
        val resurrected = editResurrects.mergedLocalSnapshot.books.single()
        assertNull(resurrected.deletedAtEpochMs)
        assertEquals(BookShelf.FINISHED.name, resurrected.shelf)
        assertFalse(editResurrects.localChanged)
        assertTrue(editResurrects.remoteChanged)
    }

    @Test
    fun purgesExpiredTombstonesAfter90DaysAndRetainsRecentOnes() {
        val expiredTs = now - CloudSyncMergeEngine.TOMBSTONE_RETENTION_MS - 1000L
        val recentTs = now - CloudSyncMergeEngine.TOMBSTONE_RETENTION_MS + 60_000L

        val result = CloudSyncMergeEngine.merge(
            local = CloudSyncSnapshot(
                books = listOf(
                    book("expired", "Old Book", updatedAt = expiredTs, deletedAt = expiredTs),
                    book("recent", "Recent Book", updatedAt = recentTs, deletedAt = recentTs),
                ),
            ),
            remote = CloudSyncSnapshot(
                books = listOf(
                    book("recent", "Recent Book", updatedAt = recentTs, deletedAt = recentTs),
                ),
            ),
            syncApiKeys = false,
            nowEpochMs = now,
        )

        val ids = result.mergedLocalSnapshot.books.map { it.syncId }
        assertEquals(listOf("recent"), ids)
        assertTrue(result.localChanged)
        assertFalse(result.remoteChanged)
    }

    @Test
    fun deduplicatesFirstSyncItemsAcrossTwoDevicesAndUnifiesSyncIds() {
        val local = CloudSyncSnapshot(
            books = listOf(
                book(
                    syncId = "phone-isbn",
                    title = "Project Hail Mary",
                    author = "Andy Weir",
                    isbn13 = "978-0-593-13520-4",
                    updatedAt = 5000L,
                    rating = 5.0,
                    notes = "Loved Rocky",
                    tagsJson = """["sci-fi"]""",
                ),
                book(
                    syncId = "phone-title",
                    title = "Piranesi (Hardcover Edition)",
                    author = "Susanna Clarke",
                    updatedAt = 1000L,
                ),
            ),
            watchItems = listOf(
                watch(
                    syncId = "phone-movie",
                    title = "Dune: Part Two",
                    type = MediaType.MOVIE,
                    year = 2024,
                    tmdbId = 693134,
                    updatedAt = 4000L,
                    rating = 4.5,
                ),
                watch(
                    syncId = "phone-same-name-tv",
                    title = "Fargo",
                    type = MediaType.TV,
                    year = 2014,
                    updatedAt = 1000L,
                ),
            ),
            followedAuthors = listOf(
                SyncFollowedAuthor(syncId = "phone-author", updatedAtEpochMs = 2000L, name = "Ted  Chiang"),
            ),
        )
        val remote = CloudSyncSnapshot(
            books = listOf(
                book(
                    syncId = "gb-isbn",
                    title = "Project Hail Mary",
                    author = "Andy Weir",
                    isbn13 = "9780593135204",
                    hardcoverId = "hc-123",
                    updatedAt = 3000L,
                    notes = "Re-read soon",
                    tagsJson = """["favorites"]""",
                ),
                book(
                    syncId = "gb-title",
                    title = "Piranesi",
                    author = "Susanna Clarke",
                    updatedAt = 4000L,
                    shelf = BookShelf.READING.name,
                ),
            ),
            watchItems = listOf(
                watch(
                    syncId = "gb-movie",
                    title = "Dune: Part Two",
                    type = MediaType.MOVIE,
                    year = 2024,
                    tmdbId = 693134,
                    updatedAt = 2000L,
                    overview = "Epic sequel",
                    metadataUpdatedAt = 9000L,
                ),
                watch(
                    syncId = "gb-same-name-movie",
                    title = "Fargo",
                    type = MediaType.MOVIE,
                    year = 1996,
                    updatedAt = 1000L,
                ),
            ),
            followedAuthors = listOf(
                SyncFollowedAuthor(
                    syncId = "gb-author",
                    updatedAtEpochMs = 3000L,
                    name = "ted chiang",
                    openLibraryKey = "OL1394244A",
                ),
            ),
        )

        val result = CloudSyncMergeEngine.merge(local, remote, syncApiKeys = false, nowEpochMs = now)

        // Books unified to remote syncIds
        assertEquals(2, result.mergedLocalSnapshot.books.size)
        assertEquals("gb-isbn", result.replacedBookSyncIds["phone-isbn"])
        assertEquals("gb-title", result.replacedBookSyncIds["phone-title"])
        val phm = result.mergedLocalSnapshot.books.first { it.syncId == "gb-isbn" }
        assertEquals(5.0, phm.personalRating ?: 0.0, 0.001)
        assertEquals("hc-123", phm.hardcoverId)
        assertTrue(phm.notes!!.contains("Loved Rocky"))
        assertTrue(phm.notes!!.contains("Re-read soon"))
        assertTrue(phm.tagsJson!!.contains("sci-fi"))
        assertTrue(phm.tagsJson!!.contains("favorites"))

        // Watch items: Movie matched, while TV "Fargo" and Movie "Fargo" stay separate
        assertEquals(3, result.mergedLocalSnapshot.watchItems.size)
        assertEquals("gb-movie", result.replacedWatchSyncIds["phone-movie"])
        val dune2 = result.mergedLocalSnapshot.watchItems.first { it.syncId == "gb-movie" }
        assertEquals(4.5, dune2.personalRating ?: 0.0, 0.001)
        assertEquals("Epic sequel", dune2.overview)

        // Authors unified
        assertEquals(1, result.mergedLocalSnapshot.followedAuthors.size)
        assertEquals("gb-author", result.replacedAuthorSyncIds["phone-author"])
        assertEquals("OL1394244A", result.mergedLocalSnapshot.followedAuthors.single().openLibraryKey)
    }

    @Test
    fun respectsApiKeyOptInToggleWithoutWipingRemoteSecrets() {
        val localPrefs = SyncPreferences(
            yearlyBookGoal = TimestampedValue(24, 5000L),
            selectedStreamingProviderIds = TimestampedValue(listOf(8, 350), 2000L),
            tmdbApiKey = TimestampedValue("local-tmdb", 1000L),
            hardcoverToken = TimestampedValue("local-hc", 9000L),
        )
        val remotePrefs = SyncPreferences(
            yearlyBookGoal = TimestampedValue(12, 3000L),
            selectedStreamingProviderIds = TimestampedValue(listOf(9), 6000L),
            tmdbApiKey = TimestampedValue("remote-tmdb", 8000L),
            hardcoverToken = TimestampedValue("remote-hc", 2000L),
        )

        // Toggle OFF: non-secrets merge by timestamp; local & remote secrets stay untouched!
        val offResult = CloudSyncMergeEngine.merge(
            local = CloudSyncSnapshot(preferences = localPrefs),
            remote = CloudSyncSnapshot(preferences = remotePrefs),
            syncApiKeys = false,
            nowEpochMs = now,
        )
        assertEquals(24, offResult.mergedLocalSnapshot.preferences.yearlyBookGoal?.value)
        assertEquals(listOf(9), offResult.mergedLocalSnapshot.preferences.selectedStreamingProviderIds?.value)
        assertEquals("local-tmdb", offResult.mergedLocalSnapshot.preferences.tmdbApiKey?.value)
        assertEquals("remote-tmdb", offResult.mergedRemoteSnapshot.preferences.tmdbApiKey?.value)
        assertEquals("local-hc", offResult.mergedLocalSnapshot.preferences.hardcoverToken?.value)
        assertEquals("remote-hc", offResult.mergedRemoteSnapshot.preferences.hardcoverToken?.value)

        // Toggle ON: secrets merge by per-field timestamp!
        val onResult = CloudSyncMergeEngine.merge(
            local = CloudSyncSnapshot(preferences = localPrefs),
            remote = CloudSyncSnapshot(preferences = remotePrefs),
            syncApiKeys = true,
            nowEpochMs = now,
        )
        assertEquals("remote-tmdb", onResult.mergedLocalSnapshot.preferences.tmdbApiKey?.value)
        assertEquals("remote-tmdb", onResult.mergedRemoteSnapshot.preferences.tmdbApiKey?.value)
        assertEquals("local-hc", onResult.mergedLocalSnapshot.preferences.hardcoverToken?.value)
        assertEquals("local-hc", onResult.mergedRemoteSnapshot.preferences.hardcoverToken?.value)
        assertNotNull(onResult.mergedRemoteSnapshot.preferences.yearlyBookGoal)
    }

    @Test
    fun reportsNoChangesWhenSnapshotsAlreadyConverged() {
        val snapshot = CloudSyncSnapshot(
            deviceId = "a",
            updatedAtEpochMs = 100L,
            books = listOf(book("b1", "Dune", updatedAt = 500L)),
            preferences = SyncPreferences(yearlyBookGoal = TimestampedValue(20, 500L)),
        )
        val result = CloudSyncMergeEngine.merge(
            local = snapshot,
            remote = snapshot.copy(deviceId = "b", updatedAtEpochMs = 200L),
            syncApiKeys = false,
            nowEpochMs = now,
        )
        assertFalse(result.localChanged)
        assertFalse(result.remoteChanged)
    }

    @Test
    fun canonicalDedupeMergesCompletionDatesAcrossDevices() {
        val d1 = java.time.LocalDate.of(2024, 3, 1).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()
        val d2 = java.time.LocalDate.of(2025, 8, 10).atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()

        val result = CloudSyncMergeEngine.merge(
            local = CloudSyncSnapshot(
                watchItems = listOf(
                    watch(
                        syncId = "phone-arrival",
                        title = "Arrival",
                        year = 2016,
                        tmdbId = 329865,
                        updatedAt = 5000L,
                        shelf = WatchShelf.WATCHED.name,
                        watchedAt = d1,
                        completedDatesJson = "[$d1]",
                    ),
                ),
            ),
            remote = CloudSyncSnapshot(
                watchItems = listOf(
                    watch(
                        syncId = "gb-arrival",
                        title = "Arrival",
                        year = 2016,
                        tmdbId = 329865,
                        updatedAt = 3000L,
                        shelf = WatchShelf.WATCHED.name,
                        watchedAt = d2,
                        completedDatesJson = "[$d2]",
                    ),
                ),
            ),
            syncApiKeys = false,
            nowEpochMs = now,
        )

        val merged = result.mergedLocalSnapshot.watchItems.single()
        assertEquals("gb-arrival", merged.syncId)
        assertEquals(d2, merged.watchedAtEpochMs)
        assertEquals("[$d1,$d2]", merged.completedDatesJson)
    }
}
