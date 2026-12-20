package com.index.app

import com.index.app.data.importer.BulkTitleParser
import com.index.app.domain.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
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
}
