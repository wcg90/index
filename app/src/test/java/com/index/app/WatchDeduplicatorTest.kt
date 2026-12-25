package com.index.app

import com.index.app.data.importer.WatchDeduplicator
import com.index.app.data.local.WatchItemEntity
import com.index.app.domain.model.MediaType
import com.index.app.domain.model.WatchShelf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WatchDeduplicatorTest {

    @Test
    fun mergesMovieDuplicatesByTmdbOrTitleYearWithoutCrossingMediaType() {
        val m1 = WatchItemEntity(
            id = 1,
            mediaType = MediaType.MOVIE,
            title = "Dune (2021)",
            releaseYear = 2021,
            shelf = WatchShelf.WATCHLIST,
            personalRating = 4.5,
            onGoogleTv = true,
            tagsJson = """["imax"]""",
            addedAtEpochMs = 100L,
        )
        val m2 = WatchItemEntity(
            id = 2,
            mediaType = MediaType.MOVIE,
            tmdbId = 438631,
            imdbId = "tt1160419",
            title = "Dune",
            releaseYear = 2021,
            shelf = WatchShelf.WATCHED,
            rtScore = 83,
            imdbScore = 8.0,
            overview = "Paul Atreides arrives on Arrakis.",
            genresJson = """["Science Fiction"]""",
            tagsJson = """["favorite","IMAX"]""",
            notes = "Great score",
            addedAtEpochMs = 500L,
        )
        val tvSameTitle = WatchItemEntity(
            id = 3,
            mediaType = MediaType.TV,
            title = "Dune",
            releaseYear = 2021,
            shelf = WatchShelf.WATCHLIST,
        )

        val groups = WatchDeduplicator.findDuplicateGroups(listOf(m1, m2, tvSameTitle))
        assertEquals(1, groups.size)

        val plan = WatchDeduplicator.mergeGroup(groups.first())
        assertEquals(2L, plan.merged.id)
        assertEquals(listOf(1L), plan.idsToDelete)
        assertEquals(WatchShelf.WATCHED, plan.merged.shelf)
        assertEquals("Dune", plan.merged.title)
        assertEquals(4.5, plan.merged.personalRating ?: 0.0, 0.001)
        assertEquals(83, plan.merged.rtScore)
        assertTrue(plan.merged.onGoogleTv)
        assertEquals(100L, plan.merged.addedAtEpochMs)
        assertEquals("Paul Atreides arrives on Arrakis.", plan.merged.overview)
        assertTrue(plan.merged.tagsJson?.contains("imax") == true)
        assertTrue(plan.merged.tagsJson?.contains("favorite") == true)
    }

    @Test
    fun keepsHighestTvEpisodeProgressWhenMerging() {
        val showA = WatchItemEntity(
            id = 10,
            mediaType = MediaType.TV,
            tmdbId = 95396,
            title = "Severance",
            shelf = WatchShelf.WATCHING,
            currentSeason = 1,
            currentEpisode = 8,
        )
        val showB = WatchItemEntity(
            id = 11,
            mediaType = MediaType.TV,
            tmdbId = 95396,
            title = "Severance",
            shelf = WatchShelf.UP_NEXT,
            currentSeason = 2,
            currentEpisode = 3,
            seasonEpisodeCountsJson = """{"1":9,"2":10}""",
        )

        val merged = WatchDeduplicator.mergeGroup(listOf(showA, showB)).merged
        assertEquals(WatchShelf.WATCHING, merged.shelf)
        assertEquals(2, merged.currentSeason)
        assertEquals(3, merged.currentEpisode)
        assertEquals("""{"1":9,"2":10}""", merged.seasonEpisodeCountsJson)
    }
}
