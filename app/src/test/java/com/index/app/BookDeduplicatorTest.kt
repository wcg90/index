package com.index.app

import com.index.app.data.importer.BookDeduplicator
import com.index.app.data.local.BookEntity
import com.index.app.domain.model.BookShelf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class BookDeduplicatorTest {

    @Test
    fun mergesGoodreadsAndHardcoverDuplicatesPreservingBestFields() {
        val hcCapital = BookEntity(
            id = 10,
            title = "Capital in the Twenty-First Century",
            author = "Arthur Goldhammer",
            coverUrl = "https://assets.hardcover.app/capital.jpg",
            shelf = BookShelf.BACKLOG,
            hardcoverId = "1783",
            hardcoverSlug = "capital-in-the-twenty-first-century",
            addedAtEpochMs = 2000L,
        )
        val grCapital = BookEntity(
            id = 20,
            title = "Capital in the Twenty First Century",
            author = "Thomas   Piketty",
            isbn13 = "9780674430006",
            pageCount = 696,
            shelf = BookShelf.BACKLOG,
            personalRating = 4.5,
            communityRating = 4.02,
            communityRatingSource = "Goodreads",
            addedAtEpochMs = 1000L,
        )

        val groups = BookDeduplicator.findDuplicateGroups(listOf(hcCapital, grCapital))
        assertEquals(1, groups.size)

        val plan = BookDeduplicator.mergeGroup(groups.first())
        assertEquals(10L, plan.merged.id)
        assertEquals(listOf(20L), plan.idsToDelete)
        assertEquals("Thomas Piketty", plan.merged.author)
        assertEquals("1783", plan.merged.hardcoverId)
        assertEquals("9780674430006", plan.merged.isbn13)
        assertEquals("https://assets.hardcover.app/capital.jpg", plan.merged.coverUrl)
        assertEquals(4.5, plan.merged.personalRating ?: 0.0, 0.001)
        assertEquals(1000L, plan.merged.addedAtEpochMs)
    }

    @Test
    fun prefersHigherIntentShelfAndCleanerTitleAcrossVariants() {
        val fallUpNext = BookEntity(
            id = 1,
            title = "The Fall of Hyperion",
            author = "Dan Simmons",
            isbn13 = "9788576576792",
            shelf = BookShelf.UP_NEXT,
            hardcoverId = "369986",
        )
        val fallBacklog = BookEntity(
            id = 2,
            title = "The Fall of Hyperion",
            author = "Dan Simmons",
            isbn13 = "9780553288209",
            shelf = BookShelf.BACKLOG,
            hardcoverId = "369986",
        )
        val nemesisClean = BookEntity(
            id = 3,
            title = "Nemesis Games",
            author = "James S. A. Corey",
            shelf = BookShelf.FINISHED,
            hardcoverId = "431010",
        )
        val nemesisParen = BookEntity(
            id = 4,
            title = "Nemesis Games (The Expanse Book 5)",
            author = "James S.A. Corey",
            shelf = BookShelf.FINISHED,
        )
        val popularLower = BookEntity(
            id = 5,
            title = "Popular crime",
            author = "Bill James",
            shelf = BookShelf.FINISHED,
            hardcoverId = "762223",
        )
        val popularSub = BookEntity(
            id = 6,
            title = "Popular Crime: Reflections on the Celebration of Violence",
            author = "Bill James",
            isbn13 = "9781416552734",
            shelf = BookShelf.FINISHED,
            communityRatingSource = "Goodreads",
        )
        val distinct = BookEntity(
            id = 7,
            title = "Hyperion",
            author = "Dan Simmons",
            shelf = BookShelf.FINISHED,
        )

        val groups = BookDeduplicator.findDuplicateGroups(
            listOf(fallUpNext, fallBacklog, nemesisClean, nemesisParen, popularLower, popularSub, distinct),
        )
        assertEquals(3, groups.size)

        val fallMerged = BookDeduplicator.mergeGroup(groups.first { it.any { b -> b.id == 1L } }).merged
        assertEquals(BookShelf.UP_NEXT, fallMerged.shelf)

        val nemesisMerged = BookDeduplicator.mergeGroup(groups.first { it.any { b -> b.id == 3L } }).merged
        assertEquals("Nemesis Games", nemesisMerged.title)

        val popularMerged = BookDeduplicator.mergeGroup(groups.first { it.any { b -> b.id == 5L } }).merged
        assertTrue(popularMerged.title.startsWith("Popular Crime"))
    }
}
