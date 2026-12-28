package com.index.app.domain.model

import com.index.app.data.local.BookEntity
import com.index.app.data.local.WatchItemEntity
import com.index.app.data.repository.IndexRepository
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.math.roundToInt

enum class ActivityKind(val displayName: String) {
    BOOK("Book"),
    MOVIE("Movie"),
    TV("TV"),
}

data class ActivityEntry(
    val key: String,
    val kind: ActivityKind,
    val itemId: Long,
    val title: String,
    val subtitle: String,
    val artUrl: String?,
    val completedAtEpochMs: Long,
    val occurrenceIndex: Int,
    val totalCount: Int,
    val personalRating: Double?,
) {
    val isRepeat: Boolean get() = occurrenceIndex > 0
    val repeatLabel: String get() = if (kind == ActivityKind.BOOK) "Reread" else "Rewatch"
}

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
    val bookRereadsThisYear: Int = 0,
    val movieRewatchesThisYear: Int = 0,
    val tvRewatchesThisYear: Int = 0,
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

        var booksFinishedThisYear = 0
        var bookRereadsThisYear = 0
        for (book in books) {
            if (book.shelf != BookShelf.FINISHED && book.completedDatesJson.isNullOrBlank()) continue
            val dates = CompletionHistoryHelper.effectiveDates(book.completedDatesJson, book.finishedAtEpochMs)
            dates.forEachIndexed { idx, ts ->
                if (epochInYear(ts, year, zoneId)) {
                    booksFinishedThisYear++
                    if (idx > 0) bookRereadsThisYear++
                }
            }
        }

        var moviesWatchedThisYear = 0
        var movieRewatchesThisYear = 0
        for (movie in movies) {
            if (movie.shelf != WatchShelf.WATCHED && movie.completedDatesJson.isNullOrBlank()) continue
            val dates = CompletionHistoryHelper.effectiveDates(movie.completedDatesJson, movie.watchedAtEpochMs)
            dates.forEachIndexed { idx, ts ->
                if (epochInYear(ts, year, zoneId)) {
                    moviesWatchedThisYear++
                    if (idx > 0) movieRewatchesThisYear++
                }
            }
        }

        var tvWatchedThisYear = 0
        var tvRewatchesThisYear = 0
        for (show in tvShows) {
            if (show.shelf != WatchShelf.WATCHED && show.completedDatesJson.isNullOrBlank()) continue
            val dates = CompletionHistoryHelper.effectiveDates(show.completedDatesJson, show.watchedAtEpochMs)
            dates.forEachIndexed { idx, ts ->
                if (epochInYear(ts, year, zoneId)) {
                    tvWatchedThisYear++
                    if (idx > 0) tvRewatchesThisYear++
                }
            }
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
            bookRereadsThisYear = bookRereadsThisYear,
            movieRewatchesThisYear = movieRewatchesThisYear,
            tvRewatchesThisYear = tvRewatchesThisYear,
        )
    }

    fun buildActivityTimeline(
        books: List<BookEntity>,
        watchItems: List<WatchItemEntity>,
    ): List<ActivityEntry> {
        val entries = mutableListOf<ActivityEntry>()

        for (book in books) {
            if (book.shelf != BookShelf.FINISHED && book.completedDatesJson.isNullOrBlank()) continue
            val dates = CompletionHistoryHelper.effectiveDates(book.completedDatesJson, book.finishedAtEpochMs)
            val subtitle = book.author.ifBlank { "Book" }
            dates.forEachIndexed { idx, ts ->
                entries.add(
                    ActivityEntry(
                        key = "book_${book.id}_${book.syncId}_${idx}_$ts",
                        kind = ActivityKind.BOOK,
                        itemId = book.id,
                        title = book.title,
                        subtitle = subtitle,
                        artUrl = book.coverUrl,
                        completedAtEpochMs = ts,
                        occurrenceIndex = idx,
                        totalCount = dates.size,
                        personalRating = book.personalRating,
                    ),
                )
            }
        }

        for (item in watchItems) {
            if (item.shelf != WatchShelf.WATCHED && item.completedDatesJson.isNullOrBlank()) continue
            val dates = CompletionHistoryHelper.effectiveDates(item.completedDatesJson, item.watchedAtEpochMs)
            val kind = if (item.mediaType == MediaType.MOVIE) ActivityKind.MOVIE else ActivityKind.TV
            val subtitle = listOfNotNull(item.releaseYear?.toString(), item.mediaType.displayName)
                .joinToString(" · ")
            dates.forEachIndexed { idx, ts ->
                entries.add(
                    ActivityEntry(
                        key = "watch_${item.id}_${item.syncId}_${idx}_$ts",
                        kind = kind,
                        itemId = item.id,
                        title = item.title,
                        subtitle = subtitle,
                        artUrl = item.posterUrl,
                        completedAtEpochMs = ts,
                        occurrenceIndex = idx,
                        totalCount = dates.size,
                        personalRating = item.personalRating,
                    ),
                )
            }
        }

        return entries.sortedWith(
            compareByDescending<ActivityEntry> { it.completedAtEpochMs }
                .thenByDescending { it.occurrenceIndex }
                .thenBy { it.title.lowercase(Locale.ROOT) },
        )
    }

    private fun epochInYear(epochMs: Long?, year: Int, zoneId: ZoneId): Boolean {
        if (epochMs == null || epochMs <= 0L) return false
        return runCatching {
            Instant.ofEpochMilli(epochMs).atZone(zoneId).year == year
        }.getOrDefault(false)
    }
}
