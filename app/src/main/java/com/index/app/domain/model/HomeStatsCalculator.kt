package com.index.app.domain.model

import com.index.app.data.local.BookEntity
import com.index.app.data.local.WatchItemEntity
import com.index.app.data.repository.IndexRepository
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.math.roundToInt

data class HomeStats(
    val year: Int,
    val totalBooks: Int,
    val totalMovies: Int,
    val totalTv: Int,
    val booksFinishedThisYear: Int,
    val moviesWatchedThisYear: Int,
    val tvWatchedThisYear: Int,
    val averagePersonalRating: Double?,
    val ratedCount: Int,
    val ratingBuckets: Map<Int, Int>,
    val topGenres: List<Pair<String, Int>>,
)

object HomeStatsCalculator {

    fun calculate(
        books: List<BookEntity>,
        watchItems: List<WatchItemEntity>,
        year: Int = LocalDate.now().year,
        zoneId: ZoneId = ZoneId.systemDefault(),
    ): HomeStats {
        val movies = watchItems.filter { it.mediaType == MediaType.MOVIE }
        val tvShows = watchItems.filter { it.mediaType == MediaType.TV }

        val booksFinishedThisYear = books.count { book ->
            book.shelf == BookShelf.FINISHED &&
                epochInYear(book.finishedAtEpochMs, year, zoneId)
        }
        val moviesWatchedThisYear = movies.count { movie ->
            movie.shelf == WatchShelf.WATCHED &&
                epochInYear(movie.watchedAtEpochMs, year, zoneId)
        }
        val tvWatchedThisYear = tvShows.count { show ->
            show.shelf == WatchShelf.WATCHED &&
                epochInYear(show.watchedAtEpochMs, year, zoneId)
        }

        val allRatings = buildList {
            books.forEach { it.personalRating?.takeIf { r -> r > 0.0 }?.let(::add) }
            watchItems.forEach { it.personalRating?.takeIf { r -> r > 0.0 }?.let(::add) }
        }
        val avgRating = if (allRatings.isNotEmpty()) allRatings.average() else null

        val buckets = linkedMapOf(1 to 0, 2 to 0, 3 to 0, 4 to 0, 5 to 0)
        allRatings.forEach { rating ->
            val key = rating.roundToInt().coerceIn(1, 5)
            buckets[key] = (buckets[key] ?: 0) + 1
        }

        val genreCounts = mutableMapOf<String, Int>()
        val genreDisplayNames = mutableMapOf<String, String>()
        val allGenres = buildList {
            books.forEach { addAll(IndexRepository.decodeStringList(it.genresJson)) }
            watchItems.forEach { addAll(IndexRepository.decodeStringList(it.genresJson)) }
        }
        allGenres.forEach { raw ->
            val clean = raw.trim()
            if (clean.isNotEmpty()) {
                val norm = clean.lowercase(Locale.ROOT)
                genreDisplayNames.putIfAbsent(norm, clean)
                genreCounts[norm] = (genreCounts[norm] ?: 0) + 1
            }
        }
        val topGenres = genreCounts.entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .take(5)
            .map { (key, count) -> (genreDisplayNames[key] ?: key) to count }

        return HomeStats(
            year = year,
            totalBooks = books.size,
            totalMovies = movies.size,
            totalTv = tvShows.size,
            booksFinishedThisYear = booksFinishedThisYear,
            moviesWatchedThisYear = moviesWatchedThisYear,
            tvWatchedThisYear = tvWatchedThisYear,
            averagePersonalRating = avgRating,
            ratedCount = allRatings.size,
            ratingBuckets = buckets,
            topGenres = topGenres,
        )
    }

    private fun epochInYear(epochMs: Long?, year: Int, zoneId: ZoneId): Boolean {
        if (epochMs == null || epochMs <= 0L) return false
        return runCatching {
            Instant.ofEpochMilli(epochMs).atZone(zoneId).year == year
        }.getOrDefault(false)
    }
}
