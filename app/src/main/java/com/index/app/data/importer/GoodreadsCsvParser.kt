package com.index.app.data.importer

import com.index.app.data.local.BookEntity
import com.index.app.domain.model.BookShelf
import com.index.app.domain.model.CompletionHistoryHelper
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter

object GoodreadsCsvParser {

    private val seriesRegex = Regex("""^(.*?)\s*\(([^()]+?)(?:,\s*|\s+)#([0-9]+(?:\.[0-9]+)?)\)\s*$""")
    private val dateFormats = listOf(
        DateTimeFormatter.ofPattern("yyyy/MM/dd"),
        DateTimeFormatter.ISO_LOCAL_DATE,
    )

    fun parse(csvContent: String, nowEpochMs: Long = System.currentTimeMillis()): List<BookEntity> {
        val records = CsvParser.parse(csvContent)
        return records.mapNotNull { row ->
            val rawTitle = row["Title"]?.trim().orEmpty()
            if (rawTitle.isEmpty()) return@mapNotNull null

            val (cleanTitle, seriesName, seriesPosition) = extractSeries(rawTitle)
            val author = BookDeduplicator.normalizeAuthor(row["Author"].orEmpty())
            val isbn13 = cleanExcelWrappedIsbn(row["ISBN13"])
            val myRatingRaw = row["My Rating"]?.toDoubleOrNull()
            val personalRating = myRatingRaw?.takeIf { it > 0.0 }?.coerceIn(0.5, 5.0)
            val avgRating = row["Average Rating"]?.toDoubleOrNull()?.takeIf { it > 0.0 }
            val shelf = mapShelf(row["Exclusive Shelf"])
            val pages = row["Number of Pages"]?.toIntOrNull()?.takeIf { it > 0 }
            val releaseDate = row["Original Publication Year"]?.takeIf { it.isNotBlank() }
                ?: row["Year Published"]?.takeIf { it.isNotBlank() }
            val finishedAtMs = parseDateToEpochMs(row["Date Read"])
            val addedAtMs = parseDateToEpochMs(row["Date Added"]) ?: nowEpochMs
            val notes = row["My Review"]?.takeIf { it.isNotBlank() }

            BookEntity(
                title = cleanTitle,
                author = author,
                seriesName = seriesName,
                seriesPosition = seriesPosition,
                isbn13 = isbn13,
                pageCount = pages,
                releaseDate = releaseDate,
                shelf = shelf,
                personalRating = personalRating,
                communityRating = avgRating,
                communityRatingSource = if (avgRating != null) "Goodreads" else null,
                notes = notes,
                addedAtEpochMs = addedAtMs,
                finishedAtEpochMs = finishedAtMs,
                completedDatesJson = finishedAtMs?.let { CompletionHistoryHelper.encodeDates(listOf(it)) },
            )
        }
    }

    internal fun cleanExcelWrappedIsbn(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val stripped = raw.trim()
            .removePrefix("=")
            .trim()
            .removeSurrounding("\"")
            .filter { it.isDigit() || it == 'X' || it == 'x' }
        return stripped.takeIf { it.isNotEmpty() }
    }

    internal fun extractSeries(rawTitle: String): Triple<String, String?, Double?> {
        val match = seriesRegex.matchEntire(rawTitle.trim()) ?: return Triple(rawTitle.trim(), null, null)
        val title = match.groupValues[1].trim()
        val series = match.groupValues[2].trim().takeIf { it.isNotEmpty() }
        val position = match.groupValues[3].toDoubleOrNull()
        return Triple(if (title.isNotEmpty()) title else rawTitle.trim(), series, position)
    }

    internal fun mapShelf(rawShelf: String?): BookShelf = when (rawShelf?.trim()?.lowercase()) {
        "read" -> BookShelf.FINISHED
        "currently-reading", "reading" -> BookShelf.READING
        "up-next", "up next" -> BookShelf.UP_NEXT
        "dnf", "did-not-finish", "abandoned" -> BookShelf.DNF
        "to-read", "want-to-read", "backlog" -> BookShelf.BACKLOG
        else -> BookShelf.BACKLOG
    }

    private fun parseDateToEpochMs(raw: String?): Long? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        for (formatter in dateFormats) {
            val parsed = runCatching { LocalDate.parse(trimmed, formatter) }.getOrNull()
            if (parsed != null) {
                return parsed.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            }
        }
        return null
    }
}
