package com.index.app

import com.index.app.data.backup.BackupJsonCodec
import com.index.app.data.backup.BackupPreferences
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
import com.index.app.domain.model.ConfiguredLibbyLibrary
import com.index.app.domain.model.MediaType
import com.index.app.domain.model.RadarFrequency
import com.index.app.domain.model.WatchShelf
import kotlinx.serialization.encodeToString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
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

    @Test
    fun roundTripsV2FieldsAndPreferencesIncludingApiKeysAndAccounts() {
        val book = BookEntity(
            title = "Project Hail Mary",
            author = "Andy Weir",
            shelf = BookShelf.READING,
            preferredFormat = BookFormat.AUDIBLE,
            hardcoverId = "12345",
            hardcoverSlug = "project-hail-mary",
            hardcoverUserBookId = "ub-99",
            libbyPinesAvailabilityJson = """{"libraryKey":"gadd","checkedAtEpochMs":100}""",
            libbyFultonAvailabilityJson = """{"libraryKey":"afpls","checkedAtEpochMs":100}""",
            libbyAvailabilityMapJson = """{"gadd":{"libraryKey":"gadd","checkedAtEpochMs":100}}""",
            currentPage = 142,
            startedAtEpochMs = 1_710_000_000_000L,
            synopsis = "A lone astronaut wakes up with amnesia.",
            genresJson = """["Sci-Fi","Adventure"]""",
            tagsJson = """["favorite","buddy-read"]""",
            metadataUpdatedAtEpochMs = 1_710_100_000_000L,
        )
        val show = WatchItemEntity(
            mediaType = MediaType.TV,
            tmdbId = 95396,
            title = "Severance",
            releaseYear = 2022,
            shelf = WatchShelf.WATCHING,
            currentSeason = 2,
            currentEpisode = 3,
            letterboxdGuid = "lb-guid-123",
            nextReleaseDate = "2026-12-30",
            overview = "Memories surgically divided between work and personal lives.",
            genresJson = """["Drama","Sci-Fi"]""",
            directorOrCreator = "Dan Erickson",
            trailerUrl = "https://www.youtube.com/watch?v=abc123",
            seasonEpisodeCountsJson = """{"1":9,"2":10}""",
            tagsJson = """["mind-bending"]""",
        )
        val author = FollowedAuthorEntity(
            name = "Susanna Clarke",
            latestKnownBookTitle = "Piranesi",
            latestKnownReleaseDate = "2020-09-15",
            lastCheckedAtEpochMs = 1_710_200_000_000L,
        )
        val prefs = BackupPreferences(
            selectedStreamingProviderIds = listOf(8, 350),
            libbyLibraries = listOf(
                ConfiguredLibbyLibrary("gadd", "PINES (GADD)"),
                ConfiguredLibbyLibrary("dekalb", "DeKalb County"),
            ),
            radarFrequency = RadarFrequency.WEEKLY.name,
            yearlyBookGoal = 24,
            yearlyMovieGoal = 50,
            yearlyTvGoal = 10,
            useDynamicColor = false,
            useGridView = true,
            tmdbApiKey = "tmdb-sample-key",
            omdbApiKey = "omdb-sample-key",
            hardcoverToken = "hc-sample-token",
            hardcoverAutoSync = true,
            letterboxdUsername = "sampleuser",
            radarAlertsEnabled = true,
        )

        val payload = IndexBackupPayload(
            schemaVersion = 2,
            app = "Index",
            exportedAtUtc = "2026-12-25T12:00:00Z",
            books = listOf(book.toBackupBook()),
            watchItems = listOf(show.toBackupWatchItem()),
            followedAuthors = listOf(author.toBackupAuthor()),
            preferences = prefs,
        )

        val encoded = BackupJsonCodec.prettyJson.encodeToString(payload)
        assertTrue(encoded.contains("\"tmdb_api_key\": \"tmdb-sample-key\""))
        assertTrue(encoded.contains("\"omdb_api_key\": \"omdb-sample-key\""))
        assertTrue(encoded.contains("\"hardcover_token\": \"hc-sample-token\""))
        assertTrue(encoded.contains("\"letterboxd_username\": \"sampleuser\""))
        assertTrue(encoded.contains("\"use_grid_view\": true"))
        assertTrue(encoded.contains("\"hardcover_auto_sync\": true"))
        assertTrue(encoded.contains("\"radar_alerts_enabled\": true"))

        val decoded = BackupJsonCodec.lenientJson.decodeFromString<IndexBackupPayload>(encoded)
        assertEquals(2, decoded.schemaVersion)
        assertEquals(prefs, decoded.preferences)

        val restoredBook = decoded.books.first().toEntityOrNull()!!
        assertEquals("project-hail-mary", restoredBook.hardcoverSlug)
        assertEquals("ub-99", restoredBook.hardcoverUserBookId)
        assertEquals(book.libbyPinesAvailabilityJson, restoredBook.libbyPinesAvailabilityJson)
        assertEquals(book.libbyFultonAvailabilityJson, restoredBook.libbyFultonAvailabilityJson)
        assertEquals(book.libbyAvailabilityMapJson, restoredBook.libbyAvailabilityMapJson)
        assertEquals(142, restoredBook.currentPage)
        assertEquals(1_710_000_000_000L, restoredBook.startedAtEpochMs)
        assertEquals("A lone astronaut wakes up with amnesia.", restoredBook.synopsis)
        assertEquals(book.genresJson, restoredBook.genresJson)
        assertEquals(book.tagsJson, restoredBook.tagsJson)
        assertEquals(1_710_100_000_000L, restoredBook.metadataUpdatedAtEpochMs)

        val restoredShow = decoded.watchItems.first().toEntityOrNull()!!
        assertEquals("lb-guid-123", restoredShow.letterboxdGuid)
        assertEquals("2026-12-30", restoredShow.nextReleaseDate)
        assertEquals(show.overview, restoredShow.overview)
        assertEquals(show.genresJson, restoredShow.genresJson)
        assertEquals("Dan Erickson", restoredShow.directorOrCreator)
        assertEquals("https://www.youtube.com/watch?v=abc123", restoredShow.trailerUrl)
        assertEquals(show.seasonEpisodeCountsJson, restoredShow.seasonEpisodeCountsJson)
        assertEquals(show.tagsJson, restoredShow.tagsJson)

        val restoredAuthor = decoded.followedAuthors.first().toEntityOrNull()!!
        assertEquals("Piranesi", restoredAuthor.latestKnownBookTitle)
        assertEquals("2020-09-15", restoredAuthor.latestKnownReleaseDate)
    }

    @Test
    fun restoresLegacyV1BackupWithPreviouslyDroppedFields() {
        val rawV1 = """
            {
              "schema_version": 1,
              "app": "Index",
              "exported_at_utc": "2026-12-20T15:00:00Z",
              "books": [
                {
                  "title": "Dune",
                  "author": "Frank Herbert",
                  "hardcover_slug": "dune",
                  "hardcover_user_book_id": "hc-ub-1",
                  "libby_pines_availability_json": "{\"libraryKey\":\"gadd\"}",
                  "libby_fulton_availability_json": "{\"libraryKey\":\"afpls\"}"
                }
              ],
              "watch_items": [
                {
                  "media_type": "MOVIE",
                  "title": "Arrival",
                  "letterboxd_guid": "letterboxd-arrival-1",
                  "next_release_date": "2027-01-05"
                }
              ],
              "followed_authors": [
                {
                  "name": "Ted Chiang",
                  "latest_known_book_title": "Exhalation",
                  "latest_known_release_date": "2019-05-07"
                }
              ]
            }
        """.trimIndent()

        val decoded = BackupJsonCodec.lenientJson.decodeFromString<IndexBackupPayload>(rawV1)
        assertNull(decoded.preferences)

        val book = decoded.books.first().toEntityOrNull()!!
        assertEquals("dune", book.hardcoverSlug)
        assertEquals("hc-ub-1", book.hardcoverUserBookId)
        assertEquals("""{"libraryKey":"gadd"}""", book.libbyPinesAvailabilityJson)
        assertEquals("""{"libraryKey":"afpls"}""", book.libbyFultonAvailabilityJson)
        assertNull(book.currentPage)

        val movie = decoded.watchItems.first().toEntityOrNull()!!
        assertEquals("letterboxd-arrival-1", movie.letterboxdGuid)
        assertEquals("2027-01-05", movie.nextReleaseDate)
        assertNull(movie.overview)

        val author = decoded.followedAuthors.first().toEntityOrNull()!!
        assertEquals("Exhalation", author.latestKnownBookTitle)
        assertEquals("2019-05-07", author.latestKnownReleaseDate)
    }

    @Test
    fun decodesLegacyV2PreferencesWithoutApiKeysAsNull() {
        val rawV2 = """
            {
              "schema_version": 2,
              "app": "Index",
              "exported_at_utc": "2026-12-25T12:00:00Z",
              "preferences": {
                "selected_streaming_provider_ids": [8],
                "yearly_book_goal": 12,
                "use_dynamic_color": true
              }
            }
        """.trimIndent()

        val decoded = BackupJsonCodec.lenientJson.decodeFromString<IndexBackupPayload>(rawV2)
        val prefs = decoded.preferences!!
        assertEquals(listOf(8), prefs.selectedStreamingProviderIds)
        assertEquals(12, prefs.yearlyBookGoal)
        assertNull(prefs.useGridView)
        assertNull(prefs.tmdbApiKey)
        assertNull(prefs.omdbApiKey)
        assertNull(prefs.hardcoverToken)
        assertNull(prefs.hardcoverAutoSync)
        assertNull(prefs.letterboxdUsername)
        assertNull(prefs.radarAlertsEnabled)
    }

    @Test
    fun roundTripsOptionalSyncIdAndUpdatedAtEpochMsWhileKeepingLegacyCompatibility() {
        val book = BookEntity(
            title = "Exhalation",
            author = "Ted Chiang",
            syncId = "sync-book-123",
            updatedAtEpochMs = 1_720_000_000_000L,
            completedDatesJson = "[1700000000000,1720000000000]",
        )
        val movie = WatchItemEntity(
            mediaType = MediaType.MOVIE,
            title = "Arrival",
            syncId = "sync-movie-456",
            updatedAtEpochMs = 1_720_000_100_000L,
            completedDatesJson = "[1700000100000,1720000100000]",
        )
        val author = FollowedAuthorEntity(
            name = "Ted Chiang",
            syncId = "sync-author-789",
            updatedAtEpochMs = 1_720_000_200_000L,
        )

        val payload = IndexBackupPayload(
            schemaVersion = 2,
            app = "Index",
            exportedAtUtc = "2026-12-26T12:00:00Z",
            books = listOf(book.toBackupBook()),
            watchItems = listOf(movie.toBackupWatchItem()),
            followedAuthors = listOf(author.toBackupAuthor()),
        )
        val encoded = BackupJsonCodec.prettyJson.encodeToString(payload)
        val decoded = BackupJsonCodec.lenientJson.decodeFromString<IndexBackupPayload>(encoded)

        val restoredBook = decoded.books.single().toEntityOrNull()!!
        val restoredMovie = decoded.watchItems.single().toEntityOrNull()!!
        val restoredAuthor = decoded.followedAuthors.single().toEntityOrNull()!!

        assertEquals("sync-book-123", restoredBook.syncId)
        assertEquals(1_720_000_000_000L, restoredBook.updatedAtEpochMs)
        assertEquals("[1700000000000,1720000000000]", restoredBook.completedDatesJson)
        assertEquals("sync-movie-456", restoredMovie.syncId)
        assertEquals(1_720_000_100_000L, restoredMovie.updatedAtEpochMs)
        assertEquals("[1700000100000,1720000100000]", restoredMovie.completedDatesJson)
        assertEquals("sync-author-789", restoredAuthor.syncId)
        assertEquals(1_720_000_200_000L, restoredAuthor.updatedAtEpochMs)
    }
}
