package com.index.app.domain.model

import com.index.app.data.importer.BookDeduplicator
import com.index.app.data.local.BookEntity
import com.index.app.data.local.WatchItemEntity
import java.util.Locale

/**
 * Pure matching helpers for filtering local library items and detecting duplicates
 * against online catalog search results.
 */
object LibrarySearchMatcher {

    private val nonAlnumRegex = Regex("""[^a-z0-9\s]""")
    private val whitespaceRegex = Regex("""\s+""")

    fun matchesBookQuery(book: BookEntity, rawQuery: String): Boolean {
        val q = rawQuery.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) return true
        return book.title.lowercase(Locale.ROOT).contains(q) ||
            book.author.lowercase(Locale.ROOT).contains(q) ||
            (book.seriesName?.lowercase(Locale.ROOT)?.contains(q) == true) ||
            (book.isbn13?.lowercase(Locale.ROOT)?.contains(q) == true)
    }

    fun matchesWatchQuery(item: WatchItemEntity, rawQuery: String): Boolean {
        val q = rawQuery.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) return true
        return item.title.lowercase(Locale.ROOT).contains(q)
    }

    fun findMatchingBook(result: BookSearchResult, existingBooks: List<BookEntity>): BookEntity? {
        val resultHcId = result.hardcoverId?.trim()?.takeIf { it.isNotEmpty() }
        if (resultHcId != null) {
            existingBooks.firstOrNull { it.hardcoverId?.trim() == resultHcId }?.let { return it }
        }

        val resultIsbn = result.isbn13?.trim()?.takeIf { it.isNotEmpty() }
        if (resultIsbn != null) {
            existingBooks.firstOrNull { it.isbn13?.trim() == resultIsbn }?.let { return it }
        }

        val resultBaseTitle = BookDeduplicator.normalizeBaseTitle(result.title)
        if (resultBaseTitle.isEmpty()) return null

        return existingBooks.firstOrNull { book ->
            BookDeduplicator.normalizeBaseTitle(book.title) == resultBaseTitle &&
                authorsCompatible(result.author, book.author)
        }
    }

    fun findMatchingWatchItem(result: WatchSearchResult, existingItems: List<WatchItemEntity>): WatchItemEntity? {
        existingItems.firstOrNull {
            it.mediaType == result.mediaType && it.tmdbId != null && it.tmdbId == result.tmdbId
        }?.let { return it }

        val resultTitle = normalizeWatchTitle(result.title)
        if (resultTitle.isEmpty()) return null

        return existingItems.firstOrNull { item ->
            item.mediaType == result.mediaType &&
                normalizeWatchTitle(item.title) == resultTitle &&
                (item.releaseYear == null || result.releaseYear == null || item.releaseYear == result.releaseYear)
        }
    }

    private fun authorsCompatible(a: String, b: String): Boolean {
        val normA = normalizeAuthorText(a)
        val normB = normalizeAuthorText(b)
        if (normA.isEmpty() || normB.isEmpty()) return true
        if (normA == normB) return true

        val tokensA = normA.split(' ').filter { it.isNotEmpty() }
        val tokensB = normB.split(' ').filter { it.isNotEmpty() }
        if (tokensA.isEmpty() || tokensB.isEmpty()) return true

        val lastA = tokensA.last()
        val lastB = tokensB.last()
        return lastA == lastB || lastA in tokensB || lastB in tokensA
    }

    private fun normalizeAuthorText(raw: String): String =
        raw.lowercase(Locale.ROOT)
            .replace(nonAlnumRegex, " ")
            .replace(whitespaceRegex, " ")
            .trim()

    private fun normalizeWatchTitle(raw: String): String =
        raw.lowercase(Locale.ROOT)
            .replace(nonAlnumRegex, " ")
            .replace(whitespaceRegex, " ")
            .trim()
}
