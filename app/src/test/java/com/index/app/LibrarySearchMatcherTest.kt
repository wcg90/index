package com.index.app

import com.index.app.data.local.BookEntity
import com.index.app.data.local.WatchItemEntity
import com.index.app.domain.model.BookSearchResult
import com.index.app.domain.model.BookShelf
import com.index.app.domain.model.LibrarySearchMatcher
import com.index.app.domain.model.MediaType
import com.index.app.domain.model.WatchSearchResult
import com.index.app.domain.model.WatchShelf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LibrarySearchMatcherTest {

    @Test
    fun matchesBookQueryAcrossTitleAuthorSeriesAndIsbn() {
        val book = BookEntity(
            id = 1L,
            title = "Leviathan Wakes",
            author = "James S. A. Corey",
            seriesName = "The Expanse",
            isbn13 = "9780316129084",
            shelf = BookShelf.UP_NEXT,
        )

        assertTrue(LibrarySearchMatcher.matchesBookQuery(book, ""))
        assertTrue(LibrarySearchMatcher.matchesBookQuery(book, "   "))
        assertTrue(LibrarySearchMatcher.matchesBookQuery(book, "leviathan"))
        assertTrue(LibrarySearchMatcher.matchesBookQuery(book, "COREY"))
        assertTrue(LibrarySearchMatcher.matchesBookQuery(book, "expanse"))
        assertTrue(LibrarySearchMatcher.matchesBookQuery(book, "9780316129084"))
        assertFalse(LibrarySearchMatcher.matchesBookQuery(book, "Hyperion"))
    }

    @Test
    fun matchesWatchQueryByTitleCaseInsensitive() {
        val movie = WatchItemEntity(
            id = 1L,
            mediaType = MediaType.MOVIE,
            title = "Dune: Part Two",
            releaseYear = 2024,
            shelf = WatchShelf.WATCHLIST,
        )

        assertTrue(LibrarySearchMatcher.matchesWatchQuery(movie, ""))
        assertTrue(LibrarySearchMatcher.matchesWatchQuery(movie, "dune"))
        assertTrue(LibrarySearchMatcher.matchesWatchQuery(movie, "PART TWO"))
        assertFalse(LibrarySearchMatcher.matchesWatchQuery(movie, "Arrival"))
    }

    @Test
    fun findsMatchingBookByHardcoverIdAndIsbn() {
        val byHc = BookEntity(
            id = 10L,
            title = "Project Hail Mary",
            author = "Andy Weir",
            hardcoverId = "42",
        )
        val byIsbn = BookEntity(
            id = 20L,
            title = "Dune",
            author = "Frank Herbert",
            isbn13 = "9780441172719",
        )
        val library = listOf(byHc, byIsbn)

        val hcResult = BookSearchResult(
            title = "Different Edition Title",
            author = "Someone Else",
            hardcoverId = " 42 ",
        )
        assertEquals(byHc, LibrarySearchMatcher.findMatchingBook(hcResult, library))

        val isbnResult = BookSearchResult(
            title = "Dune (Anniversary Edition)",
            author = "F. Herbert",
            isbn13 = "9780441172719",
        )
        assertEquals(byIsbn, LibrarySearchMatcher.findMatchingBook(isbnResult, library))
    }

    @Test
    fun findsMatchingBookByBaseTitleWithCompatibleAuthors() {
        val corey = BookEntity(
            id = 1L,
            title = "Nemesis Games (The Expanse Book 5)",
            author = "James S. A. Corey",
        )
        val tolkien = BookEntity(
            id = 2L,
            title = "The Hobbit: There and Back Again",
            author = "J.R.R. Tolkien",
        )
        val blankAuthor = BookEntity(
            id = 3L,
            title = "Foundation",
            author = "",
        )
        val library = listOf(corey, tolkien, blankAuthor)

        assertEquals(
            corey,
            LibrarySearchMatcher.findMatchingBook(
                BookSearchResult(title = "Nemesis Games", author = "James S.A. Corey"),
                library,
            ),
        )
        assertEquals(
            tolkien,
            LibrarySearchMatcher.findMatchingBook(
                BookSearchResult(title = "The Hobbit", author = "Tolkien"),
                library,
            ),
        )
        assertEquals(
            blankAuthor,
            LibrarySearchMatcher.findMatchingBook(
                BookSearchResult(title = "Foundation", author = "Isaac Asimov"),
                library,
            ),
        )
    }

    @Test
    fun doesNotMatchBookWhenDifferentAuthorsShareTitleWithoutSharedIds() {
        val existing = BookEntity(
            id = 1L,
            title = "The Reckoning",
            author = "John Grisham",
        )
        val differentAuthorResult = BookSearchResult(
            title = "The Reckoning",
            author = "Sharon Kay Penman",
        )

        assertNull(LibrarySearchMatcher.findMatchingBook(differentAuthorResult, listOf(existing)))
    }

    @Test
    fun findsMatchingWatchItemByTmdbIdScopedToMediaType() {
        val movie = WatchItemEntity(
            id = 1L,
            mediaType = MediaType.MOVIE,
            tmdbId = 100,
            title = "Lock, Stock and Two Smoking Barrels",
            releaseYear = 1998,
        )
        val tv = WatchItemEntity(
            id = 2L,
            mediaType = MediaType.TV,
            tmdbId = 100,
            title = "I Am Not an Animal",
            releaseYear = 2004,
        )

        val movieResult = WatchSearchResult(
            tmdbId = 100,
            mediaType = MediaType.MOVIE,
            title = "Lock Stock",
            releaseYear = 1998,
        )
        val tvResult = WatchSearchResult(
            tmdbId = 100,
            mediaType = MediaType.TV,
            title = "Different TV Title",
            releaseYear = 2004,
        )

        assertEquals(movie, LibrarySearchMatcher.findMatchingWatchItem(movieResult, listOf(movie, tv)))
        assertEquals(tv, LibrarySearchMatcher.findMatchingWatchItem(tvResult, listOf(movie, tv)))
        assertNull(LibrarySearchMatcher.findMatchingWatchItem(movieResult, listOf(tv)))
    }

    @Test
    fun findsMatchingWatchItemByNormalizedTitleAndCompatibleYear() {
        val dune1984 = WatchItemEntity(
            id = 1L,
            mediaType = MediaType.MOVIE,
            title = "Dune",
            releaseYear = 1984,
        )
        val spiderManNoYear = WatchItemEntity(
            id = 2L,
            mediaType = MediaType.MOVIE,
            title = "Spider-Man: Into the Spider-Verse",
            releaseYear = null,
        )
        val library = listOf(dune1984, spiderManNoYear)

        val dune2021 = WatchSearchResult(
            tmdbId = 438631,
            mediaType = MediaType.MOVIE,
            title = "Dune",
            releaseYear = 2021,
        )
        val dune1984Result = WatchSearchResult(
            tmdbId = 841,
            mediaType = MediaType.MOVIE,
            title = "Dune",
            releaseYear = 1984,
        )
        val duneNullYearResult = WatchSearchResult(
            tmdbId = 999,
            mediaType = MediaType.MOVIE,
            title = "Dune",
            releaseYear = null,
        )
        val spiderResult = WatchSearchResult(
            tmdbId = 324857,
            mediaType = MediaType.MOVIE,
            title = "Spider Man Into the Spider Verse",
            releaseYear = 2018,
        )

        assertNull(LibrarySearchMatcher.findMatchingWatchItem(dune2021, library))
        assertEquals(dune1984, LibrarySearchMatcher.findMatchingWatchItem(dune1984Result, library))
        assertNotNull(LibrarySearchMatcher.findMatchingWatchItem(duneNullYearResult, library))
        assertEquals(spiderManNoYear, LibrarySearchMatcher.findMatchingWatchItem(spiderResult, library))
    }
}
