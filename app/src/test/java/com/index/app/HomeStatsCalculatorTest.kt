package com.index.app

import com.index.app.data.local.BookEntity
import com.index.app.data.local.WatchItemEntity
import com.index.app.domain.model.ActivityKind
import com.index.app.domain.model.BookShelf
import com.index.app.domain.model.CompletionHistoryHelper
import com.index.app.domain.model.HomeStatsCalculator
import com.index.app.domain.model.MediaType
import com.index.app.domain.model.WatchShelf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class HomeStatsCalculatorTest {

    private fun epochFor(date: String): Long =
        LocalDate.parse(date).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    @Test
    fun calculatesYearlyCountsIgnoringNullAndPriorYearDates() {
        val books = listOf(
            BookEntity(title = "B1", shelf = BookShelf.FINISHED, finishedAtEpochMs = epochFor("2026-03-10"), personalRating = 5.0, genresJson = """["Sci-Fi","Drama"]"""),
            BookEntity(title = "B2", shelf = BookShelf.FINISHED, finishedAtEpochMs = epochFor("2025-11-01"), personalRating = 4.0, genresJson = """["sci-fi"]"""),
            BookEntity(title = "B3", shelf = BookShelf.FINISHED, finishedAtEpochMs = null, personalRating = 3.0),
            BookEntity(title = "B4", shelf = BookShelf.READING),
        )
        val watch = listOf(
            WatchItemEntity(mediaType = MediaType.MOVIE, title = "M1", shelf = WatchShelf.WATCHED, watchedAtEpochMs = epochFor("2026-05-01"), personalRating = 4.0, genresJson = """["Sci-Fi","Thriller"]"""),
            WatchItemEntity(mediaType = MediaType.MOVIE, title = "M2", shelf = WatchShelf.WATCHLIST),
            WatchItemEntity(mediaType = MediaType.TV, title = "T1", shelf = WatchShelf.WATCHED, watchedAtEpochMs = epochFor("2026-08-15"), personalRating = 5.0, genresJson = """["Drama"]"""),
        )

        val stats = HomeStatsCalculator.calculate(books, watch, year = 2026, zoneId = ZoneOffset.UTC)
        assertEquals(4, stats.totalBooks)
        assertEquals(2, stats.totalMovies)
        assertEquals(1, stats.totalTv)
        assertEquals(1, stats.booksFinishedThisYear)
        assertEquals(1, stats.moviesWatchedThisYear)
        assertEquals(1, stats.tvWatchedThisYear)
        assertEquals(5, stats.ratedCount)
        assertNotNull(stats.averagePersonalRating)
        assertEquals(4.2, stats.averagePersonalRating ?: 0.0, 0.001)
        assertEquals(2, stats.ratingBuckets[5])
        assertEquals(2, stats.ratingBuckets[4])
        assertEquals(1, stats.ratingBuckets[3])
        assertEquals(0, stats.ratingBuckets[1])
        assertEquals("Sci-Fi", stats.topGenres.first().first)
        assertEquals(3, stats.topGenres.first().second)
    }

    @Test
    fun handlesEmptyLibraryGracefully() {
        val stats = HomeStatsCalculator.calculate(emptyList(), emptyList(), year = 2026, zoneId = ZoneOffset.UTC)
        assertEquals(0, stats.totalBooks)
        assertEquals(0, stats.ratedCount)
        assertNull(stats.averagePersonalRating)
        assertEquals(emptyList<Pair<String, Int>>(), stats.topGenres)
    }

    @Test
    fun countsRewatchesAndRereadsTowardGoalsAndBuildsActivityTimeline() {
        val b2024 = epochFor("2024-02-01")
        val b2026 = epochFor("2026-04-10")
        val m2025 = epochFor("2025-07-01")
        val m2026a = epochFor("2026-01-15")
        val m2026b = epochFor("2026-11-20")
        val tv2024 = epochFor("2024-09-01")
        val tv2026 = epochFor("2026-06-05")

        val books = listOf(
            BookEntity(
                id = 1,
                title = "Dune",
                author = "Frank Herbert",
                shelf = BookShelf.READING, // actively rereading again while keeping prior dates
                finishedAtEpochMs = b2026,
                completedDatesJson = CompletionHistoryHelper.encodeDates(listOf(b2024, b2026)),
            ),
        )
        val watch = listOf(
            WatchItemEntity(
                id = 2,
                mediaType = MediaType.MOVIE,
                title = "Arrival",
                releaseYear = 2016,
                shelf = WatchShelf.WATCHED,
                watchedAtEpochMs = m2026b,
                completedDatesJson = CompletionHistoryHelper.encodeDates(listOf(m2025, m2026a, m2026b)),
            ),
            WatchItemEntity(
                id = 3,
                mediaType = MediaType.TV,
                title = "Severance",
                releaseYear = 2022,
                shelf = WatchShelf.WATCHED,
                watchedAtEpochMs = tv2026,
                completedDatesJson = CompletionHistoryHelper.encodeDates(listOf(tv2024, tv2026)),
            ),
        )

        val stats = HomeStatsCalculator.calculate(books, watch, year = 2026, zoneId = ZoneOffset.UTC)
        assertEquals(1, stats.booksFinishedThisYear)
        assertEquals(1, stats.bookRereadsThisYear)
        assertEquals(2, stats.moviesWatchedThisYear)
        assertEquals(2, stats.movieRewatchesThisYear)
        assertEquals(1, stats.tvWatchedThisYear)
        assertEquals(1, stats.tvRewatchesThisYear)

        val timeline = HomeStatsCalculator.buildActivityTimeline(books, watch)
        assertEquals(7, timeline.size)
        assertEquals("Arrival", timeline[0].title)
        assertEquals(ActivityKind.MOVIE, timeline[0].kind)
        assertEquals(2, timeline[0].occurrenceIndex)
        assertEquals(3, timeline[0].totalCount)
        assertEquals(true, timeline[0].isRepeat)
        assertEquals("Severance", timeline[1].title)
        assertEquals(true, timeline[1].isRepeat)
        assertEquals("Dune", timeline[2].title)
        assertEquals(true, timeline[2].isRepeat)
        assertEquals("Reread", timeline[2].repeatLabel)
        // Oldest entry is first watch of Dune (not a repeat)
        assertEquals("Dune", timeline.last().title)
        assertEquals(false, timeline.last().isRepeat)
    }
}
