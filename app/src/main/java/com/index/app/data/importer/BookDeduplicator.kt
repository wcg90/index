package com.index.app.data.importer

import com.index.app.data.local.BookEntity
import com.index.app.data.remote.HttpClientFactory
import com.index.app.domain.model.BookShelf
import com.index.app.domain.model.CompletionHistoryHelper
import com.index.app.domain.model.LibraryAvailability
import kotlinx.serialization.encodeToString
import java.util.Locale

data class MergedBookPlan(
    val merged: BookEntity,
    val idsToDelete: List<Long>,
)

data class DuplicateBooksPreview(
    val groupCount: Int,
    val duplicateRowCount: Int,
)

data class DuplicateMergeSummary(
    val groupsMerged: Int,
    val rowsRemoved: Int,
    val authorsNormalized: Int = 0,
)

/**
 * Finds and merges duplicate [BookEntity] rows (e.g., Goodreads CSV + Hardcover sync collisions)
 * while preserving the richest metadata from every duplicate row.
 */
object BookDeduplicator {

    private val parentheticalRegex = Regex("""\([^)]*\)""")
    private val nonAlnumRegex = Regex("""[^a-z0-9\s]""")
    private val whitespaceRegex = Regex("""\s+""")

    fun normalizeBaseTitle(title: String): String =
        title.lowercase(Locale.ROOT)
            .replace(parentheticalRegex, " ")
            .substringBefore(':')
            .replace(nonAlnumRegex, " ")
            .replace(whitespaceRegex, " ")
            .trim()

    fun normalizeAuthor(author: String): String =
        author.replace(whitespaceRegex, " ").trim()

    fun findDuplicateGroups(books: List<BookEntity>): List<List<BookEntity>> {
        if (books.size < 2) return emptyList()

        val parent = IntArray(books.size) { it }
        fun find(x: Int): Int {
            var cur = x
            while (parent[cur] != cur) {
                parent[cur] = parent[parent[cur]]
                cur = parent[cur]
            }
            return cur
        }
        fun union(a: Int, b: Int) {
            val ra = find(a)
            val rb = find(b)
            if (ra != rb) parent[rb] = ra
        }

        val byHardcoverId = mutableMapOf<String, Int>()
        val byIsbn13 = mutableMapOf<String, Int>()
        val byBaseTitle = mutableMapOf<String, Int>()

        books.forEachIndexed { idx, book ->
            book.hardcoverId?.trim()?.takeIf { it.isNotEmpty() }?.let { hcId ->
                byHardcoverId.putIfAbsent(hcId, idx)?.let { union(it, idx) }
            }
            book.isbn13?.trim()?.takeIf { it.isNotEmpty() }?.let { isbn ->
                byIsbn13.putIfAbsent(isbn, idx)?.let { union(it, idx) }
            }
            val base = normalizeBaseTitle(book.title)
            if (base.isNotEmpty()) {
                byBaseTitle.putIfAbsent(base, idx)?.let { union(it, idx) }
            }
        }

        return books.indices
            .groupBy { find(it) }
            .values
            .filter { it.size > 1 }
            .map { indices -> indices.map { books[it] } }
    }

    fun mergeGroup(group: List<BookEntity>): MergedBookPlan {
        require(group.isNotEmpty()) { "Cannot merge empty book group" }
        if (group.size == 1) {
            val single = group.first()
            return MergedBookPlan(single.copy(author = normalizeAuthor(single.author)), emptyList())
        }

        // Keep the row with a Hardcover ID if present, otherwise the lowest ID.
        val sorted = group.sortedWith(
            compareByDescending<BookEntity> { !it.hardcoverId.isNullOrBlank() }
                .thenBy { it.id },
        )
        val primary = sorted.first()
        val idsToDelete = sorted.drop(1).map { it.id }

        val bestShelf = group.minByOrNull { shelfPriority(it.shelf) }?.shelf ?: primary.shelf
        val bestTitle = pickBestTitle(group)
        val bestAuthor = pickBestAuthor(group)

        val ratingPair = group.firstNotNullOfOrNull { book ->
            book.communityRating?.let { it to book.communityRatingSource }
        }
        val notes = group.mapNotNull { it.notes?.trim()?.takeIf { s -> s.isNotEmpty() } }
            .distinct()
            .joinToString("\n\n")
            .takeIf { it.isNotEmpty() }
        val (mergedDatesJson, mergedLatestFinished) = CompletionHistoryHelper.mergeDatesByDay(
            group.map { CompletionHistoryHelper.effectiveDates(it.completedDatesJson, it.finishedAtEpochMs) },
        )

        val merged = primary.copy(
            title = bestTitle,
            author = bestAuthor,
            seriesName = group.firstNotNullOfOrNull { it.seriesName?.takeIf { s -> s.isNotBlank() } },
            seriesPosition = group.firstNotNullOfOrNull { it.seriesPosition },
            isbn13 = group.firstNotNullOfOrNull { it.isbn13?.takeIf { s -> s.isNotBlank() } },
            coverUrl = group.firstNotNullOfOrNull { it.coverUrl?.takeIf { s -> s.isNotBlank() } },
            pageCount = group.firstNotNullOfOrNull { it.pageCount?.takeIf { p -> p > 0 } },
            releaseDate = group.firstNotNullOfOrNull { it.releaseDate?.takeIf { s -> s.isNotBlank() } },
            shelf = bestShelf,
            personalRating = group.firstNotNullOfOrNull { it.personalRating },
            communityRating = ratingPair?.first,
            communityRatingSource = ratingPair?.second,
            hardcoverId = group.firstNotNullOfOrNull { it.hardcoverId?.takeIf { s -> s.isNotBlank() } },
            hardcoverSlug = group.firstNotNullOfOrNull { it.hardcoverSlug?.takeIf { s -> s.isNotBlank() } },
            hardcoverUserBookId = group.firstNotNullOfOrNull { it.hardcoverUserBookId?.takeIf { s -> s.isNotBlank() } },
            libbyPinesStatus = group.firstNotNullOfOrNull { it.libbyPinesStatus?.takeIf { s -> s.isNotBlank() } },
            libbyFultonStatus = group.firstNotNullOfOrNull { it.libbyFultonStatus?.takeIf { s -> s.isNotBlank() } },
            libbyPinesAvailabilityJson = group.firstNotNullOfOrNull { it.libbyPinesAvailabilityJson?.takeIf { s -> s.isNotBlank() } },
            libbyFultonAvailabilityJson = group.firstNotNullOfOrNull { it.libbyFultonAvailabilityJson?.takeIf { s -> s.isNotBlank() } },
            libbyCheckedAtEpochMs = group.mapNotNull { it.libbyCheckedAtEpochMs }.maxOrNull(),
            notes = notes,
            addedAtEpochMs = group.minOf { it.addedAtEpochMs },
            finishedAtEpochMs = mergedLatestFinished,
            completedDatesJson = mergedDatesJson,
            currentPage = group.mapNotNull { it.currentPage }.maxOrNull(),
            startedAtEpochMs = group.mapNotNull { it.startedAtEpochMs }.minOrNull(),
            synopsis = group.firstNotNullOfOrNull { it.synopsis?.takeIf { s -> s.isNotBlank() } },
            genresJson = mergeStringListJson(group.map { it.genresJson }),
            tagsJson = mergeStringListJson(group.map { it.tagsJson }),
            libbyAvailabilityMapJson = mergeLibbyMapJson(group),
            metadataUpdatedAtEpochMs = group.mapNotNull { it.metadataUpdatedAtEpochMs }.maxOrNull(),
        )

        return MergedBookPlan(merged = merged, idsToDelete = idsToDelete)
    }

    private fun mergeStringListJson(rawLists: List<String?>): String? {
        val merged = linkedMapOf<String, String>()
        for (raw in rawLists) {
            if (raw.isNullOrBlank()) continue
            val decoded = runCatching {
                HttpClientFactory.json.decodeFromString<List<String>>(raw)
            }.getOrDefault(emptyList())
            for (item in decoded) {
                val clean = item.trim()
                if (clean.isNotEmpty()) {
                    merged.putIfAbsent(clean.lowercase(Locale.ROOT), clean)
                }
            }
        }
        return if (merged.isEmpty()) null else HttpClientFactory.json.encodeToString(merged.values.toList())
    }

    private fun mergeLibbyMapJson(group: List<BookEntity>): String? {
        val merged = mutableMapOf<String, LibraryAvailability>()
        val sortedByCheckTime = group.sortedBy { it.libbyCheckedAtEpochMs ?: 0L }
        for (book in sortedByCheckTime) {
            val mapRaw = book.libbyAvailabilityMapJson
            if (!mapRaw.isNullOrBlank()) {
                val decoded = runCatching {
                    HttpClientFactory.json.decodeFromString<Map<String, LibraryAvailability>>(mapRaw)
                }.getOrDefault(emptyMap())
                for ((k, v) in decoded) {
                    val existing = merged[k]
                    if (existing == null || v.checkedAtEpochMs >= existing.checkedAtEpochMs) {
                        merged[k] = v
                    }
                }
            }
            for (legacyRaw in listOf(book.libbyPinesAvailabilityJson, book.libbyFultonAvailabilityJson)) {
                if (legacyRaw.isNullOrBlank()) continue
                val decoded = runCatching {
                    HttpClientFactory.json.decodeFromString<LibraryAvailability>(legacyRaw)
                }.getOrNull() ?: continue
                val key = decoded.libraryKey.trim().lowercase(Locale.ROOT)
                if (key.isEmpty()) continue
                val existing = merged[key]
                if (existing == null || decoded.checkedAtEpochMs >= existing.checkedAtEpochMs) {
                    merged[key] = decoded
                }
            }
        }
        return if (merged.isEmpty()) null else HttpClientFactory.json.encodeToString(merged)
    }

    private fun shelfPriority(shelf: BookShelf): Int = when (shelf) {
        BookShelf.READING -> 0
        BookShelf.UP_NEXT -> 1
        BookShelf.FINISHED -> 2
        BookShelf.DNF -> 3
        BookShelf.BACKLOG -> 4
    }

    private fun pickBestTitle(group: List<BookEntity>): String {
        val candidates = group.map { it.title.trim() }.filter { it.isNotEmpty() }
        if (candidates.isEmpty()) return group.first().title
        return candidates.maxByOrNull { title ->
            var score = 0
            if (!title.contains('(')) score += 20
            if (title.contains(':')) score += 2
            val words = title.split(whitespaceRegex).filter { it.isNotEmpty() }
            val capitalizedWords = words.count { it.first().isUpperCase() }
            score += capitalizedWords * 3
            score += (title.length / 20).coerceAtMost(3)
            score
        } ?: candidates.first()
    }

    private fun pickBestAuthor(group: List<BookEntity>): String {
        // Prefer cleaned author from a Goodreads / ISBN-backed non-Hardcover row because
        // Hardcover's contributions array sometimes lists translators or foreword authors first.
        val goodreadsPreferred = group.firstOrNull {
            it.hardcoverId.isNullOrBlank() &&
                !it.author.isBlank() &&
                (!it.isbn13.isNullOrBlank() || it.communityRatingSource.equals("Goodreads", ignoreCase = true))
        }
        if (goodreadsPreferred != null) {
            return normalizeAuthor(goodreadsPreferred.author)
        }
        return group.map { normalizeAuthor(it.author) }
            .firstOrNull { it.isNotEmpty() }
            .orEmpty()
    }
}
