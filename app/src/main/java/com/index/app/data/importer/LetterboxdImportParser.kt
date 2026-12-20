package com.index.app.data.importer

import com.index.app.data.local.WatchItemEntity
import com.index.app.domain.model.MediaType
import com.index.app.domain.model.WatchShelf
import java.io.InputStream
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.zip.ZipInputStream

data class ParsedLetterboxdFilm(
    val title: String,
    val year: Int? = null,
    val shelf: WatchShelf = WatchShelf.WATCHED,
    val rating: Double? = null,
    val watchedDateEpochMs: Long? = null,
    val review: String? = null,
    val letterboxdUri: String? = null,
)

enum class LetterboxdCsvKind {
    WATCHLIST,
    WATCHED,
    RATINGS,
    DIARY,
    REVIEWS,
}

object LetterboxdLinks {
    fun movieUrl(tmdbId: Int?, title: String, releaseYear: Int? = null): String {
        if (tmdbId != null && tmdbId > 0) {
            return "https://letterboxd.com/tmdb/$tmdbId/"
        }
        val query = if (releaseYear != null) "$title $releaseYear" else title
        val encoded = URLEncoder.encode(query.trim(), Charsets.UTF_8.name())
        return "https://letterboxd.com/search/$encoded/"
    }
}

/**
 * Parser & CSV exporter for Letterboxd movie data exports (`letterboxd.com/data/export`).
 * Strictly scoped to [MediaType.MOVIE] items.
 */
object LetterboxdImportParser {

    private val dateFormatter = DateTimeFormatter.ISO_LOCAL_DATE

    fun parseZip(inputStream: InputStream): List<ParsedLetterboxdFilm> {
        val merged = LinkedHashMap<String, ParsedLetterboxdFilm>()
        ZipInputStream(inputStream).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    val baseName = entry.name.substringAfterLast('/').lowercase(Locale.ROOT)
                    val kind = kindFromFileName(baseName)
                    if (kind != null) {
                        val content = zip.bufferedReader(Charsets.UTF_8).readText()
                        val rows = parseCsvWithKind(content, kind)
                        rows.forEach { mergeFilm(merged, it) }
                    }
                }
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }
        return merged.values.toList()
    }

    fun parseCsv(csvContent: String, fileName: String? = null): List<ParsedLetterboxdFilm> {
        val kind = detectKind(csvContent, fileName)
        val merged = LinkedHashMap<String, ParsedLetterboxdFilm>()
        parseCsvWithKind(csvContent, kind).forEach { mergeFilm(merged, it) }
        return merged.values.toList()
    }

    fun isZipBytes(header: ByteArray): Boolean =
        header.size >= 2 && header[0] == 0x50.toByte() && header[1] == 0x4B.toByte()

    fun exportMoviesToLetterboxdCsv(items: List<WatchItemEntity>): String {
        val watchedMovies = items
            .filter { it.mediaType == MediaType.MOVIE && it.shelf == WatchShelf.WATCHED }
            .sortedByDescending { it.watchedAtEpochMs ?: it.addedAtEpochMs }

        return buildString {
            appendLine("Title,Year,Rating,WatchedDate,Review")
            for (movie in watchedMovies) {
                val title = CsvParser.escapeCell(movie.title)
                val year = movie.releaseYear?.toString().orEmpty()
                val rating = formatLetterboxdRating(movie.personalRating)
                val watchedDate = movie.watchedAtEpochMs?.let { ms ->
                    Instant.ofEpochMilli(ms).atZone(ZoneOffset.UTC).toLocalDate().format(dateFormatter)
                }.orEmpty()
                val review = CsvParser.escapeCell(movie.notes.orEmpty())
                appendLine("$title,$year,$rating,$watchedDate,$review")
            }
        }
    }

    internal fun formatLetterboxdRating(rating: Double?): String {
        if (rating == null || rating <= 0.0) return ""
        val clamped = (rating.coerceIn(0.5, 5.0) * 2).toInt() / 2.0
        return if (clamped % 1.0 == 0.0) {
            clamped.toInt().toString()
        } else {
            String.format(Locale.US, "%.1f", clamped)
        }
    }

    private fun parseCsvWithKind(csvContent: String, kind: LetterboxdCsvKind): List<ParsedLetterboxdFilm> {
        val records = CsvParser.parse(csvContent)
        val shelf = if (kind == LetterboxdCsvKind.WATCHLIST) WatchShelf.WATCHLIST else WatchShelf.WATCHED
        return records.mapNotNull { row ->
            val name = row["Name"]?.takeIf { it.isNotBlank() }
                ?: row["Title"]?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val year = row["Year"]?.toIntOrNull()?.takeIf { it in 1888..2035 }
            val rating = row["Rating"]?.toDoubleOrNull()?.takeIf { it in 0.5..5.0 }
            val watchedDateStr = row["Watched Date"]?.takeIf { it.isNotBlank() }
                ?: if (kind != LetterboxdCsvKind.WATCHLIST) row["Date"]?.takeIf { it.isNotBlank() } else null
            val watchedDateMs = watchedDateStr?.let { parseIsoDateMs(it) }
            val review = row["Review"]?.takeIf { it.isNotBlank() }
            val uri = row["Letterboxd URI"]?.takeIf { it.isNotBlank() }

            ParsedLetterboxdFilm(
                title = name,
                year = year,
                shelf = shelf,
                rating = rating,
                watchedDateEpochMs = watchedDateMs,
                review = review,
                letterboxdUri = uri,
            )
        }
    }

    private fun mergeFilm(target: MutableMap<String, ParsedLetterboxdFilm>, incoming: ParsedLetterboxdFilm) {
        val key = "${incoming.title.lowercase(Locale.ROOT).trim()}|${incoming.year ?: ""}"
        val existing = target[key]
        if (existing == null) {
            target[key] = incoming
            return
        }

        // WATCHED always takes precedence over WATCHLIST.
        val resolvedShelf = if (existing.shelf == WatchShelf.WATCHED || incoming.shelf == WatchShelf.WATCHED) {
            WatchShelf.WATCHED
        } else {
            WatchShelf.WATCHLIST
        }

        val resolvedDate = when {
            existing.watchedDateEpochMs == null -> incoming.watchedDateEpochMs
            incoming.watchedDateEpochMs == null -> existing.watchedDateEpochMs
            else -> maxOf(existing.watchedDateEpochMs, incoming.watchedDateEpochMs)
        }

        val resolvedReview = listOfNotNull(existing.review, incoming.review)
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()
            .joinToString("\n\n")
            .takeIf { it.isNotEmpty() }

        target[key] = existing.copy(
            year = existing.year ?: incoming.year,
            shelf = resolvedShelf,
            rating = incoming.rating ?: existing.rating,
            watchedDateEpochMs = resolvedDate,
            review = resolvedReview,
            letterboxdUri = existing.letterboxdUri ?: incoming.letterboxdUri,
        )
    }

    private fun kindFromFileName(baseName: String): LetterboxdCsvKind? = when (baseName.lowercase(Locale.ROOT)) {
        "watchlist.csv" -> LetterboxdCsvKind.WATCHLIST
        "watched.csv" -> LetterboxdCsvKind.WATCHED
        "ratings.csv" -> LetterboxdCsvKind.RATINGS
        "diary.csv" -> LetterboxdCsvKind.DIARY
        "reviews.csv" -> LetterboxdCsvKind.REVIEWS
        else -> null
    }

    private fun detectKind(csvContent: String, fileName: String?): LetterboxdCsvKind {
        val byName = fileName?.substringAfterLast('/')?.let { kindFromFileName(it) }
        if (byName != null) return byName

        val header = csvContent.removePrefix("\uFEFF")
            .lineSequence()
            .firstOrNull()
            ?.lowercase(Locale.ROOT)
            .orEmpty()

        return when {
            header.contains("review") -> LetterboxdCsvKind.REVIEWS
            header.contains("watched date") -> LetterboxdCsvKind.DIARY
            header.contains("rating") -> LetterboxdCsvKind.RATINGS
            else -> LetterboxdCsvKind.WATCHLIST
        }
    }

    private fun parseIsoDateMs(raw: String): Long? =
        runCatching { LocalDate.parse(raw.trim().take(10), dateFormatter) }
            .getOrNull()
            ?.atStartOfDay(ZoneOffset.UTC)
            ?.toInstant()
            ?.toEpochMilli()
}
