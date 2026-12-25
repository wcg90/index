package com.index.app

import com.index.app.domain.model.TvProgressHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TvProgressHelperTest {

    @Test
    fun startsAtSeason1Episode1WhenUnstarted() {
        val result = TvProgressHelper.advanceEpisode(
            currentSeason = null,
            currentEpisode = null,
            seasonEpisodeCounts = mapOf(1 to 8, 2 to 10),
        )
        assertEquals(1, result.nextSeason)
        assertEquals(1, result.nextEpisode)
        assertFalse(result.reachedSeriesFinale)
    }

    @Test
    fun startsAndFlagsFinaleForSingleEpisodeSpecial() {
        val result = TvProgressHelper.advanceEpisode(
            currentSeason = null,
            currentEpisode = null,
            seasonEpisodeCounts = mapOf(1 to 1),
        )
        assertEquals(1, result.nextSeason)
        assertEquals(1, result.nextEpisode)
        assertTrue(result.reachedSeriesFinale)
    }

    @Test
    fun incrementsWithinSeasonAndRollsOverToNextSeason() {
        val counts = mapOf(1 to 3, 2 to 4)

        val mid = TvProgressHelper.advanceEpisode(1, 2, counts)
        assertEquals(1, mid.nextSeason)
        assertEquals(3, mid.nextEpisode)
        assertFalse(mid.reachedSeriesFinale)

        val rollover = TvProgressHelper.advanceEpisode(1, 3, counts)
        assertEquals(2, rollover.nextSeason)
        assertEquals(1, rollover.nextEpisode)
        assertFalse(rollover.reachedSeriesFinale)
    }

    @Test
    fun detectsSeriesFinaleOnLastEpisodeOfFinalSeason() {
        val counts = mapOf(1 to 8, 2 to 10)

        val reachingFinale = TvProgressHelper.advanceEpisode(2, 9, counts)
        assertEquals(2, reachingFinale.nextSeason)
        assertEquals(10, reachingFinale.nextEpisode)
        assertTrue(reachingFinale.reachedSeriesFinale)

        val afterFinale = TvProgressHelper.advanceEpisode(2, 10, counts)
        assertEquals(2, afterFinale.nextSeason)
        assertEquals(10, afterFinale.nextEpisode)
        assertTrue(afterFinale.reachedSeriesFinale)
    }

    @Test
    fun fallsBackToSimpleIncrementWhenSeasonCountsMissing() {
        val result = TvProgressHelper.advanceEpisode(
            currentSeason = 3,
            currentEpisode = 5,
            seasonEpisodeCounts = emptyMap(),
        )
        assertEquals(3, result.nextSeason)
        assertEquals(6, result.nextEpisode)
        assertFalse(result.reachedSeriesFinale)
    }

    @Test
    fun calculatesProgressAcrossSeasons() {
        assertNull(TvProgressHelper.calculateProgress(1, 1, emptyMap()))

        val summary = TvProgressHelper.calculateProgress(
            currentSeason = 2,
            currentEpisode = 3,
            seasonEpisodeCounts = mapOf(0 to 5, 1 to 10, 2 to 10),
        )
        assertNotNull(summary)
        assertEquals(13, summary?.watchedEpisodes)
        assertEquals(20, summary?.totalEpisodes)
        assertEquals(0.65f, summary?.fraction ?: 0f, 0.001f)
    }
}
