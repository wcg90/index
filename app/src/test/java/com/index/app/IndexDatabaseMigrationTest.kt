package com.index.app

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.index.app.data.local.AiCacheEntity
import com.index.app.data.local.BookEntity
import com.index.app.data.local.FollowedAuthorEntity
import com.index.app.data.local.IndexDatabase
import com.index.app.data.local.WatchItemEntity
import com.index.app.data.repository.IndexRepository
import com.index.app.domain.model.BookFormat
import com.index.app.domain.model.BookShelf
import com.index.app.domain.model.MediaType
import com.index.app.domain.model.WatchShelf
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class IndexDatabaseMigrationTest {

    private var dbFile: File? = null
    private var openRoomDb: IndexDatabase? = null

    @After
    fun tearDown() {
        openRoomDb?.close()
        dbFile?.delete()
    }

    @Test
    fun migratesV2DatabaseToV3WithBackfilledSyncColumnsAndSoftDeleteFiltering() = runBlocking {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val name = "index_migration_test_${System.nanoTime()}.db"
        val file = context.getDatabasePath(name)
        file.parentFile?.mkdirs()
        file.delete()
        dbFile = file

        // Create exact v2 schema matching app/schemas/.../2.json
        val rawDb = SQLiteDatabase.openOrCreateDatabase(file, null)
        rawDb.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `books` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `title` TEXT NOT NULL,
                `author` TEXT NOT NULL,
                `seriesName` TEXT,
                `seriesPosition` REAL,
                `isbn13` TEXT,
                `coverUrl` TEXT,
                `pageCount` INTEGER,
                `releaseDate` TEXT,
                `shelf` TEXT NOT NULL,
                `preferredFormat` TEXT NOT NULL,
                `personalRating` REAL,
                `communityRating` REAL,
                `communityRatingSource` TEXT,
                `hardcoverId` TEXT,
                `hardcoverSlug` TEXT,
                `hardcoverUserBookId` TEXT,
                `libbyPinesStatus` TEXT,
                `libbyFultonStatus` TEXT,
                `libbyPinesAvailabilityJson` TEXT,
                `libbyFultonAvailabilityJson` TEXT,
                `libbyCheckedAtEpochMs` INTEGER,
                `notes` TEXT,
                `addedAtEpochMs` INTEGER NOT NULL,
                `finishedAtEpochMs` INTEGER,
                `currentPage` INTEGER,
                `startedAtEpochMs` INTEGER,
                `synopsis` TEXT,
                `genresJson` TEXT,
                `tagsJson` TEXT,
                `libbyAvailabilityMapJson` TEXT,
                `metadataUpdatedAtEpochMs` INTEGER
            )
            """.trimIndent(),
        )
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_books_isbn13` ON `books` (`isbn13`)")
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_books_shelf` ON `books` (`shelf`)")
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_books_seriesName` ON `books` (`seriesName`)")
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_books_hardcoverId` ON `books` (`hardcoverId`)")

        rawDb.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `watch_items` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `mediaType` TEXT NOT NULL,
                `tmdbId` INTEGER,
                `imdbId` TEXT,
                `title` TEXT NOT NULL,
                `releaseYear` INTEGER,
                `posterUrl` TEXT,
                `runtimeMinutes` INTEGER,
                `seasonCount` INTEGER,
                `currentSeason` INTEGER,
                `currentEpisode` INTEGER,
                `showStatus` TEXT,
                `shelf` TEXT NOT NULL,
                `personalRating` REAL,
                `rtScore` INTEGER,
                `imdbScore` REAL,
                `metacriticScore` INTEGER,
                `streamingProvidersJson` TEXT,
                `inTheaters` INTEGER NOT NULL,
                `onGoogleTv` INTEGER NOT NULL,
                `letterboxdGuid` TEXT,
                `nextReleaseDate` TEXT,
                `notes` TEXT,
                `addedAtEpochMs` INTEGER NOT NULL,
                `watchedAtEpochMs` INTEGER,
                `metadataUpdatedAtEpochMs` INTEGER,
                `overview` TEXT,
                `genresJson` TEXT,
                `directorOrCreator` TEXT,
                `trailerUrl` TEXT,
                `seasonEpisodeCountsJson` TEXT,
                `tagsJson` TEXT
            )
            """.trimIndent(),
        )
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_watch_items_mediaType_shelf` ON `watch_items` (`mediaType`, `shelf`)")
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_watch_items_tmdbId_mediaType` ON `watch_items` (`tmdbId`, `mediaType`)")
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_watch_items_imdbId` ON `watch_items` (`imdbId`)")
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS `index_watch_items_letterboxdGuid` ON `watch_items` (`letterboxdGuid`)")

        rawDb.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `followed_authors` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `name` TEXT NOT NULL,
                `hardcoverAuthorId` TEXT,
                `openLibraryKey` TEXT,
                `latestKnownBookTitle` TEXT,
                `latestKnownReleaseDate` TEXT,
                `lastCheckedAtEpochMs` INTEGER
            )
            """.trimIndent(),
        )
        rawDb.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_followed_authors_name` ON `followed_authors` (`name`)")

        rawDb.execSQL(
            """
            CREATE TABLE IF NOT EXISTS `radar_alerts` (
                `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                `alertKey` TEXT NOT NULL,
                `type` TEXT NOT NULL,
                `title` TEXT NOT NULL,
                `message` TEXT NOT NULL,
                `actionUrl` TEXT,
                `isNotified` INTEGER NOT NULL,
                `isDismissed` INTEGER NOT NULL,
                `createdAtEpochMs` INTEGER NOT NULL,
                `targetKind` TEXT,
                `targetItemId` INTEGER
            )
            """.trimIndent(),
        )
        rawDb.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_radar_alerts_alertKey` ON `radar_alerts` (`alertKey`)")

        rawDb.execSQL("CREATE TABLE IF NOT EXISTS room_master_table (id INTEGER PRIMARY KEY, identity_hash TEXT)")
        rawDb.execSQL("INSERT OR REPLACE INTO room_master_table (id, identity_hash) VALUES(42, '0e498c85d0e875545e57b6d99b3770ae')")

        rawDb.execSQL(
            """
            INSERT INTO books (title, author, isbn13, shelf, preferredFormat, addedAtEpochMs, finishedAtEpochMs)
            VALUES ('Dune', 'Frank Herbert', '9780441172719', 'FINISHED', 'KINDLE', 1000, 5000),
                   ('Piranesi', 'Susanna Clarke', '9781635575637', 'UP_NEXT', 'LIBBY_EBOOK', 2000, NULL)
            """.trimIndent(),
        )
        rawDb.execSQL(
            """
            INSERT INTO watch_items (mediaType, tmdbId, title, releaseYear, shelf, inTheaters, onGoogleTv, addedAtEpochMs, watchedAtEpochMs)
            VALUES ('MOVIE', 693134, 'Dune: Part Two', 2024, 'WATCHED', 0, 1, 3000, 7000)
            """.trimIndent(),
        )
        rawDb.execSQL(
            """
            INSERT INTO followed_authors (name, lastCheckedAtEpochMs)
            VALUES ('Ted Chiang', 9000), ('Andy Weir', NULL)
            """.trimIndent(),
        )
        rawDb.version = 2
        rawDb.close()

        // Open with Room applying MIGRATION_2_3 + MIGRATION_3_4 + MIGRATION_4_5 (Room validates all schemas!)
        val roomDb = Room.databaseBuilder(context, IndexDatabase::class.java, name)
            .addMigrations(
                IndexDatabase.MIGRATION_1_2,
                IndexDatabase.MIGRATION_2_3,
                IndexDatabase.MIGRATION_3_4,
                IndexDatabase.MIGRATION_4_5,
            )
            .openHelperFactory(FrameworkSQLiteOpenHelperFactory())
            .allowMainThreadQueries()
            .build()
        openRoomDb = roomDb

        val books = roomDb.bookDao().getAllSnapshot()
        assertEquals(2, books.size)
        val syncIds = books.map { it.syncId }.toSet()
        assertEquals(2, syncIds.size)
        assertTrue(syncIds.all { it.isNotBlank() })

        val dune = books.first { it.title == "Dune" }
        assertEquals(5000L, dune.updatedAtEpochMs)
        assertEquals("[5000]", dune.completedDatesJson)
        assertNull(dune.deletedAtEpochMs)

        val piranesi = books.first { it.title == "Piranesi" }
        assertEquals(2000L, piranesi.updatedAtEpochMs)
        assertNull(piranesi.completedDatesJson)
        assertNull(piranesi.deletedAtEpochMs)

        val watchItems = roomDb.watchItemDao().getAllSnapshot()
        assertEquals(1, watchItems.size)
        assertEquals(7000L, watchItems.first().updatedAtEpochMs)
        assertEquals("[7000]", watchItems.first().completedDatesJson)
        assertTrue(watchItems.first().syncId.isNotBlank())

        val authors = roomDb.followedAuthorDao().getAllSnapshot()
        assertEquals(2, authors.size)
        assertEquals(2, authors.map { it.syncId }.toSet().size)
        assertEquals(9000L, authors.first { it.name == "Ted Chiang" }.updatedAtEpochMs)
        assertTrue(authors.first { it.name == "Andy Weir" }.updatedAtEpochMs > 0L)

        // Verify soft delete hides row from normal UI queries while keeping tombstone for sync
        val repo = IndexRepository(roomDb)
        repo.deleteBook(dune)
        assertEquals(1, roomDb.bookDao().getAllSnapshot().size)
        val allIncludingDeleted = roomDb.bookDao().getAllIncludingDeleted()
        assertEquals(2, allIncludingDeleted.size)
        val deletedDune = allIncludingDeleted.first { it.syncId == dune.syncId }
        assertNotNull(deletedDune.deletedAtEpochMs)

        // Verify re-adding the deleted book resurrects the exact same syncId
        repo.saveBook(
            BookEntity(
                title = "Dune",
                author = "Frank Herbert",
                isbn13 = "9780441172719",
                shelf = BookShelf.READING,
                preferredFormat = BookFormat.KINDLE,
            ),
        )
        val afterResurrect = roomDb.bookDao().getAllIncludingDeleted()
        assertEquals(2, afterResurrect.size)
        val resurrected = afterResurrect.first { it.title == "Dune" }
        assertEquals(dune.syncId, resurrected.syncId)
        assertNull(resurrected.deletedAtEpochMs)
        assertEquals(BookShelf.READING, resurrected.shelf)

        // Verify author delete + re-add resurrects without UNIQUE(name) violation
        val ted = roomDb.followedAuthorDao().getAllSnapshot().first { it.name == "Ted Chiang" }
        repo.deleteFollowedAuthor(ted)
        assertEquals(1, roomDb.followedAuthorDao().getAllSnapshot().size)
        repo.addFollowedAuthor("Ted Chiang")
        val authorsAfter = roomDb.followedAuthorDao().getAllIncludingDeleted()
        assertEquals(2, authorsAfter.size)
        val resurrectedTed = authorsAfter.first { it.name == "Ted Chiang" }
        assertEquals(ted.syncId, resurrectedTed.syncId)
        assertNull(resurrectedTed.deletedAtEpochMs)

        // Verify applyMergedSyncState replaces unified syncId in-place cleanly
        val newUnifiedId = "remote-unified-dune-id"
        repo.applyMergedSyncState(
            books = listOf(
                resurrected.copy(syncId = newUnifiedId, personalRating = 5.0),
                piranesi,
            ),
            watchItems = listOf(
                watchItems.first(),
                WatchItemEntity(
                    mediaType = MediaType.TV,
                    tmdbId = 95396,
                    title = "Severance",
                    shelf = WatchShelf.WATCHING,
                    syncId = "tv-severance",
                    updatedAtEpochMs = 10_000L,
                ),
            ),
            authors = authorsAfter,
            replacedBookSyncIds = mapOf(dune.syncId to newUnifiedId),
            tombstoneCutoffEpochMs = 0L,
        )
        val syncedBooks = roomDb.bookDao().getAllSnapshot()
        assertEquals(2, syncedBooks.size)
        assertEquals(5.0, syncedBooks.first { it.syncId == newUnifiedId }.personalRating ?: 0.0, 0.001)
        assertEquals(resurrected.id, syncedBooks.first { it.syncId == newUnifiedId }.id)
        assertEquals(2, roomDb.watchItemDao().getAllSnapshot().size)

        // Verify v5 ai_cache table works cleanly after migration
        val aiDao = roomDb.aiCacheDao()
        aiDao.upsert(
            AiCacheEntity(
                cacheKey = "catchup:book:1:book_premise",
                kind = "CATCH_UP",
                itemKey = "book:1",
                boundarySignature = "book_premise",
                payloadJson = """{"recap_summary":"Older"}""",
                model = "gemini-3.5-flash-lite",
                generatedAtEpochMs = 100L,
            ),
        )
        aiDao.upsert(
            AiCacheEntity(
                cacheKey = "catchup:book:1:book_page:50/200",
                kind = "CATCH_UP",
                itemKey = "book:1",
                boundarySignature = "book_page:50/200",
                payloadJson = """{"recap_summary":"Newer"}""",
                model = "gemini-helium",
                generatedAtEpochMs = 200L,
            ),
        )
        val latest = aiDao.getLatestForItem("CATCH_UP", "book:1")
        assertNotNull(latest)
        assertEquals("book_page:50/200", latest!!.boundarySignature)
        assertEquals("gemini-helium", latest.model)
    }
}
