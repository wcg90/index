package com.index.app.ai

import com.index.app.data.ai.CatchUpBoundaryHelper
import com.index.app.data.local.BookEntity
import com.index.app.data.local.WatchItemEntity
import com.index.app.domain.model.BookShelf
import com.index.app.domain.model.MediaType
import com.index.app.domain.model.WatchShelf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CatchUpBoundaryHelperTest {

    @Test
    fun tvBoundaryUsesSeasonEpisodeThenSeasonThenPremise() {
        val midShow = WatchItemEntity(
            mediaType = MediaType.TV,
            title = "Severance",
            shelf = WatchShelf.WATCHING,
            currentSeason = 2,
            currentEpisode = 4,
        )
        val b1 = CatchUpBoundaryHelper.forTvShow(midShow)
        assertEquals("Before S2E4", b1.label)
        assertEquals("tv_se:s2e4", b1.signature)
        assertFalse(b1.isCustomOverride)

        val newSeason = midShow.copy(currentSeason = 3, currentEpisode = null)
        val b2 = CatchUpBoundaryHelper.forTvShow(newSeason)
        assertEquals("Through Season 2", b2.label)
        assertEquals("tv_s:before_s3", b2.signature)

        val unstarted = midShow.copy(currentSeason = null, currentEpisode = null)
        val b3 = CatchUpBoundaryHelper.forTvShow(unstarted)
        assertEquals("Before S1E1 (Premise Only)", b3.label)
        assertEquals("tv_premise", b3.signature)
    }

    @Test
    fun bookBoundaryUsesPagePercentThenPriorSeriesBooksThenPremise() {
        val reading = BookEntity(
            title = "Dune",
            author = "Frank Herbert",
            shelf = BookShelf.READING,
            currentPage = 200,
            pageCount = 400,
        )
        val b1 = CatchUpBoundaryHelper.forBook(reading)
        assertEquals("Before p. 200 (~50%)", b1.label)
        assertEquals("book_page:200/400", b1.signature)

        val sequel = BookEntity(
            title = "Words of Radiance",
            author = "Brandon Sanderson",
            shelf = BookShelf.UP_NEXT,
            seriesName = "The Stormlight Archive",
            seriesPosition = 2.0,
        )
        val b2 = CatchUpBoundaryHelper.forBook(sequel)
        assertEquals("Prior books in The Stormlight Archive (before #2)", b2.label)
        assertTrue(b2.signature.startsWith("book_series:"))

        val standalone = BookEntity(title = "Piranesi", author = "Susanna Clarke", shelf = BookShelf.UP_NEXT)
        val b3 = CatchUpBoundaryHelper.forBook(standalone)
        assertEquals("Before Reading (Premise Only)", b3.label)
        assertEquals("book_premise", b3.signature)
    }

    @Test
    fun customOverrideTakesPrecedence() {
        val book = BookEntity(
            title = "Dune",
            author = "Frank Herbert",
            shelf = BookShelf.READING,
            currentPage = 200,
            pageCount = 400,
        )
        val b = CatchUpBoundaryHelper.forBook(book, customOverride = "  through Book One  ")
        assertTrue(b.isCustomOverride)
        assertEquals("through Book One", b.label)
        assertEquals("custom:through book one", b.signature)
    }
}
