package com.index.app

import com.index.app.data.importer.LetterboxdImportParser
import com.index.app.data.importer.LetterboxdLinks
import com.index.app.data.local.WatchItemEntity
import com.index.app.domain.model.CompletionHistoryHelper
import com.index.app.domain.model.MediaType
import com.index.app.domain.model.WatchShelf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class LetterboxdImportParserTest {

    @Test
    fun parsesStandaloneWatchlistAndRatingsCsv() {
        val watchlistCsv = """
            Date,Name,Year,Letterboxd URI
            2025-01-12,Heat,1995,https://boxd.it/heat
        """.trimIndent()

        val watchlist = LetterboxdImportParser.parseCsv(watchlistCsv, "watchlist.csv")
        assertEquals(1, watchlist.size)
        assertEquals("Heat", watchlist[0].title)
        assertEquals(1995, watchlist[0].year)
        assertEquals(WatchShelf.WATCHLIST, watchlist[0].shelf)
        assertNull(watchlist[0].watchedDateEpochMs)

        val ratingsCsv = """
            Date,Name,Year,Letterboxd URI,Rating
            2025-02-01,Parasite,2019,https://boxd.it/parasite,4.5
        """.trimIndent()

        val ratings = LetterboxdImportParser.parseCsv(ratingsCsv, "ratings.csv")
        assertEquals(1, ratings.size)
        assertEquals("Parasite", ratings[0].title)
        assertEquals(WatchShelf.WATCHED, ratings[0].shelf)
        assertEquals(4.5, ratings[0].rating ?: 0.0, 0.001)
        assertNotNull(ratings[0].watchedDateEpochMs)
    }

    @Test
    fun mergesLetterboxdZipExportWithWatchedPrecedenceAndReviews() {
        val zipBytes = buildZip(
            mapOf(
                "letterboxd-user/watchlist.csv" to """
                    Date,Name,Year,Letterboxd URI
                    2024-01-01,Dune: Part Two,2024,https://boxd.it/dune2
                    2024-01-02,Anatomy of a Fall,2023,https://boxd.it/fall
                """.trimIndent(),
                "letterboxd-user/watched.csv" to """
                    Date,Name,Year,Letterboxd URI
                    2024-03-02,Dune: Part Two,2024,https://boxd.it/dune2
                """.trimIndent(),
                "letterboxd-user/diary.csv" to """
                    Date,Name,Year,Letterboxd URI,Rating,Rewatch,Tags,Watched Date
                    2024-03-03,Dune: Part Two,2024,https://boxd.it/dune2,4.5,No,,2024-03-01
                """.trimIndent(),
                "letterboxd-user/reviews.csv" to """
                    Date,Name,Year,Letterboxd URI,Rating,Rewatch,Review,Tags,Watched Date
                    2024-03-03,Dune: Part Two,2024,https://boxd.it/dune2,4.5,No,"Jaw-dropping sound design, pure cinema.",imax,2024-03-01
                """.trimIndent(),
            ),
        )

        val films = LetterboxdImportParser.parseZip(zipBytes.inputStream())
        assertEquals(2, films.size)

        val dune = films.first { it.title == "Dune: Part Two" }
        assertEquals(WatchShelf.WATCHED, dune.shelf)
        assertEquals(4.5, dune.rating ?: 0.0, 0.001)
        assertEquals("Jaw-dropping sound design, pure cinema.", dune.review)
        val expectedDateMs = LocalDate.of(2024, 3, 2)
            .atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        assertEquals(expectedDateMs, dune.watchedDateEpochMs)

        val anatomy = films.first { it.title == "Anatomy of a Fall" }
        assertEquals(WatchShelf.WATCHLIST, anatomy.shelf)
        assertNull(anatomy.rating)
    }

    @Test
    fun buildsLetterboxdDeepLinkWithTmdbAndFallbackSearch() {
        assertEquals(
            "https://letterboxd.com/tmdb/693134/",
            LetterboxdLinks.movieUrl(tmdbId = 693134, title = "Dune: Part Two", releaseYear = 2024),
        )
        assertEquals(
            "https://letterboxd.com/search/The+Holdovers+2023/",
            LetterboxdLinks.movieUrl(tmdbId = null, title = "The Holdovers", releaseYear = 2023),
        )
    }

    @Test
    fun exportsOnlyWatchedMoviesToLetterboxdCsvWithEscaping() {
        val watchedDateMs = LocalDate.of(2025, 11, 20)
            .atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

        val items = listOf(
            WatchItemEntity(
                mediaType = MediaType.MOVIE,
                title = "Everything, Everywhere",
                releaseYear = 2022,
                shelf = WatchShelf.WATCHED,
                personalRating = 4.5,
                watchedAtEpochMs = watchedDateMs,
                notes = "Wild, \"heartfelt\" ride.",
            ),
            WatchItemEntity(
                mediaType = MediaType.MOVIE,
                title = "Unwatched Movie",
                releaseYear = 2024,
                shelf = WatchShelf.WATCHLIST,
            ),
            WatchItemEntity(
                mediaType = MediaType.TV,
                title = "Severance",
                releaseYear = 2022,
                shelf = WatchShelf.WATCHED,
                personalRating = 5.0,
            ),
        )

        val csv = LetterboxdImportParser.exportMoviesToLetterboxdCsv(items)
        val lines = csv.trim().lines()
        assertEquals("Title,Year,Rating,WatchedDate,Review", lines[0])
        assertEquals(2, lines.size)
        assertEquals(
            "\"Everything, Everywhere\",2022,4.5,2025-11-20,\"Wild, \"\"heartfelt\"\" ride.\"",
            lines[1],
        )
        assertFalse(csv.contains("Severance"))
        assertFalse(csv.contains("Unwatched Movie"))
        assertTrue(LetterboxdImportParser.isZipBytes(byteArrayOf(0x50, 0x4B, 0x03, 0x04)))
    }

    @Test
    fun preservesMultipleDiaryRewatchDatesOnImportAndExportsMultipleRows() {
        val zipBytes = buildZip(
            mapOf(
                "letterboxd-user/watched.csv" to """
                    Date,Name,Year,Letterboxd URI
                    2024-03-02,Dune: Part Two,2024,https://boxd.it/dune2
                """.trimIndent(),
                "letterboxd-user/diary.csv" to """
                    Date,Name,Year,Letterboxd URI,Rating,Rewatch,Tags,Watched Date
                    2024-03-02,Dune: Part Two,2024,https://boxd.it/dune2,4.5,No,,2024-03-01
                    2025-07-13,Dune: Part Two,2024,https://boxd.it/dune2,5.0,Yes,,2025-07-12
                """.trimIndent(),
            ),
        )
        val films = LetterboxdImportParser.parseZip(zipBytes.inputStream())
        assertEquals(1, films.size)
        val dune = films.single()
        val d1 = LocalDate.of(2024, 3, 1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        val d2 = LocalDate.of(2025, 7, 12).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        assertEquals(listOf(d1, d2), dune.watchedDates)
        assertEquals(5.0, dune.rating ?: 0.0, 0.001)

        val entity = WatchItemEntity(
            mediaType = MediaType.MOVIE,
            title = "Dune: Part Two",
            releaseYear = 2024,
            shelf = WatchShelf.WATCHED,
            personalRating = 5.0,
            watchedAtEpochMs = d2,
            completedDatesJson = CompletionHistoryHelper.encodeDates(listOf(d1, d2)),
        )
        val exportedLines = LetterboxdImportParser.exportMoviesToLetterboxdCsv(listOf(entity)).trim().lines()
        assertEquals(3, exportedLines.size)
        assertEquals("Title,Year,Rating,WatchedDate,Review", exportedLines[0])
        assertEquals("Dune: Part Two,2024,5,2025-07-12,", exportedLines[1])
        assertEquals("Dune: Part Two,2024,5,2024-03-01,", exportedLines[2])
    }

    private fun buildZip(files: Map<String, String>): ByteArray {
        val bos = ByteArrayOutputStream()
        ZipOutputStream(bos).use { zip ->
            files.forEach { (name, content) ->
                zip.putNextEntry(ZipEntry(name))
                zip.write(content.toByteArray(Charsets.UTF_8))
                zip.closeEntry()
            }
        }
        return bos.toByteArray()
    }
}
