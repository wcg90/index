package com.index.app

import com.index.app.data.importer.BulkTitleParser
import com.index.app.domain.model.MediaType
import com.index.app.domain.model.WatchShelf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BulkTitleParserTest {

    @Test
    fun parsesPlainPastedListWithBulletsYearsHintsAndDedup() {
        val input = """
            # My Google TV Watchlist
            - Dune: Part Two (2024)
            1. Severance (TV)
            * Arrival - 2016
            dune: part two (2024)
            Andor (TV Series) [2022]
            https://www.google.com/collections
            Watchlist
        """.trimIndent()

        val parsed = BulkTitleParser.parseAuto(input)
        assertEquals(4, parsed.size)

        assertEquals("Dune: Part Two", parsed[0].title)
        assertEquals(2024, parsed[0].year)
        assertNull(parsed[0].mediaTypeHint)

        assertEquals("Severance", parsed[1].title)
        assertEquals(MediaType.TV, parsed[1].mediaTypeHint)

        assertEquals("Arrival", parsed[2].title)
        assertEquals(2016, parsed[2].year)

        assertEquals("Andor", parsed[3].title)
        assertEquals(2022, parsed[3].year)
        assertEquals(MediaType.TV, parsed[3].mediaTypeHint)
    }

    @Test
    fun parsesGoogleTakeoutSearchContributionsJson() {
        val json = """
            {
              "contributions": [
                {"title": "Past Lives (2023)", "description": "Film"},
                {"title": "The Bear", "description": "TV show"},
                {"title": "Saved"}
              ]
            }
        """.trimIndent()

        val parsed = BulkTitleParser.parseAuto(json)
        assertEquals(2, parsed.size)
        assertEquals("Past Lives", parsed[0].title)
        assertEquals(2023, parsed[0].year)
        assertEquals(MediaType.MOVIE, parsed[0].mediaTypeHint)
        assertEquals("The Bear", parsed[1].title)
        assertEquals(MediaType.TV, parsed[1].mediaTypeHint)
    }

    @Test
    fun parsesGooglePlayMoviesCsv() {
        val csv = """
            Title,Year,Type
            "Blade Runner 2049",2017,Movie
            "Succession",2018,TV Show
        """.trimIndent()

        val parsed = BulkTitleParser.parseAuto(csv)
        assertEquals(2, parsed.size)
        assertEquals("Blade Runner 2049", parsed[0].title)
        assertEquals(2017, parsed[0].year)
        assertEquals(MediaType.MOVIE, parsed[0].mediaTypeHint)
        assertEquals("Succession", parsed[1].title)
        assertEquals(MediaType.TV, parsed[1].mediaTypeHint)
    }

    @Test
    fun parsesSnakeCaseGoogleTvAndSofaExportCsv() {
        val csv = """
            title,year,media_type,source,tmdb_id,status
            Crystal Lake,,TV,Google TV Watchlist,,watchlist
            Hokum,2026,MOVIE,Google Watchlist,,watchlist
            Cape Fear,,TV,Sofa Export,277439,finished
            Widow's Bay,,TV,Sofa Export,270476,watched
            The Pitt,,TV,Sofa Export,250307,logbook
            In the Dark (Murphy Mason),,TV,Sofa Export,,partial_excerpt
            Source Code,,MOVIE,Sofa Export,45612,watchlist
        """.trimIndent()

        val parsed = BulkTitleParser.parseAuto(csv)
        assertEquals(7, parsed.size)

        val crystalLake = parsed[0]
        assertEquals("Crystal Lake", crystalLake.title)
        assertNull(crystalLake.year)
        assertEquals(MediaType.TV, crystalLake.mediaTypeHint)
        assertNull(crystalLake.tmdbId)
        assertEquals(WatchShelf.WATCHLIST, crystalLake.shelf)
        assertTrue(crystalLake.onGoogleTv)

        val hokum = parsed[1]
        assertEquals("Hokum", hokum.title)
        assertEquals(2026, hokum.year)
        assertEquals(MediaType.MOVIE, hokum.mediaTypeHint)
        assertNull(hokum.tmdbId)
        assertEquals(WatchShelf.WATCHLIST, hokum.shelf)
        assertTrue(hokum.onGoogleTv)

        val capeFear = parsed[2]
        assertEquals(MediaType.TV, capeFear.mediaTypeHint)
        assertEquals(277439, capeFear.tmdbId)
        assertEquals(WatchShelf.WATCHED, capeFear.shelf)
        assertFalse(capeFear.onGoogleTv)

        val widowsBay = parsed[3]
        assertEquals(270476, widowsBay.tmdbId)
        assertEquals(WatchShelf.WATCHED, widowsBay.shelf)
        assertFalse(widowsBay.onGoogleTv)

        val thePitt = parsed[4]
        assertEquals(250307, thePitt.tmdbId)
        assertEquals(WatchShelf.WATCHED, thePitt.shelf)
        assertFalse(thePitt.onGoogleTv)

        val inTheDark = parsed[5]
        assertEquals(MediaType.TV, inTheDark.mediaTypeHint)
        assertNull(inTheDark.tmdbId)
        assertEquals(WatchShelf.WATCHLIST, inTheDark.shelf)
        assertFalse(inTheDark.onGoogleTv)

        val sourceCode = parsed[6]
        assertEquals(MediaType.MOVIE, sourceCode.mediaTypeHint)
        assertEquals(45612, sourceCode.tmdbId)
        assertEquals(WatchShelf.WATCHLIST, sourceCode.shelf)
        assertFalse(sourceCode.onGoogleTv)
    }

    @Test
    fun unwrapsSingleColumnQuotedCsvExportedFromGoogleSheets() {
        val csv = """
            "title,year,media_type,source,tmdb_id,status"
            "Crystal Lake,,TV,Google TV Watchlist,,watchlist"
            "Cape Fear,,TV,Sofa Export,277439,finished"
        """.trimIndent()

        val parsed = BulkTitleParser.parseAuto(csv)
        assertEquals(2, parsed.size)
        assertEquals("Crystal Lake", parsed[0].title)
        assertEquals(MediaType.TV, parsed[0].mediaTypeHint)
        assertTrue(parsed[0].onGoogleTv)
        assertEquals("Cape Fear", parsed[1].title)
        assertEquals(277439, parsed[1].tmdbId)
        assertEquals(WatchShelf.WATCHED, parsed[1].shelf)
        assertFalse(parsed[1].onGoogleTv)
    }
}
