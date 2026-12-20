package com.index.app

import com.index.app.data.importer.GoodreadsCsvParser
import com.index.app.domain.model.BookShelf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class GoodreadsCsvParserTest {

    @Test
    fun parsesGoodreadsExportWithBomSeriesIsbnAndMultilineReview() {
        val emptyIsbn = "=\"\""
        val csv = "\uFEFF" + """
            Title,Author,ISBN13,My Rating,Average Rating,Number of Pages,Year Published,Original Publication Year,Date Read,Date Added,Exclusive Shelf,My Review
            "Dune (Dune, #1)",Frank Herbert,="9780441172719",5,4.28,688,1990,1965,2024/03/15,2024/01/10,read,"Incredible world-building.
            ""Spice must flow"", indeed!"
            Project Hail Mary,Andy Weir,="9780593135204",0,4.51,496,2021,2021,,2024/05/01,currently-reading,""
            The Way of Kings (The Stormlight Archive #1),Brandon Sanderson,="9780765326355",4.5,4.66,1007,2010,2010,,2024/06/02,to-read,"On the big pile"
            Random Book,Jane Doe,$emptyIsbn,0,3.50,250,2022,2022,,2024/06/03,did-not-finish,
        """.trimIndent()

        val books = GoodreadsCsvParser.parse(csv, nowEpochMs = 1_700_000_000_000L)
        assertEquals(4, books.size)

        val dune = books[0]
        assertEquals("Dune", dune.title)
        assertEquals("Dune", dune.seriesName)
        assertEquals(1.0, dune.seriesPosition ?: 0.0, 0.001)
        assertEquals("Frank Herbert", dune.author)
        assertEquals("9780441172719", dune.isbn13)
        assertEquals(5.0, dune.personalRating ?: 0.0, 0.001)
        assertEquals(4.28, dune.communityRating ?: 0.0, 0.001)
        assertEquals("Goodreads", dune.communityRatingSource)
        assertEquals(688, dune.pageCount)
        assertEquals("1965", dune.releaseDate)
        assertEquals(BookShelf.FINISHED, dune.shelf)
        assertNotNull(dune.finishedAtEpochMs)
        assertEquals(true, dune.notes?.contains("\"Spice must flow\""))

        val phm = books[1]
        assertEquals("Project Hail Mary", phm.title)
        assertNull(phm.seriesName)
        assertNull(phm.personalRating)
        assertEquals(BookShelf.READING, phm.shelf)

        val wok = books[2]
        assertEquals("The Way of Kings", wok.title)
        assertEquals("The Stormlight Archive", wok.seriesName)
        assertEquals(1.0, wok.seriesPosition ?: 0.0, 0.001)
        assertEquals(BookShelf.BACKLOG, wok.shelf)

        val dnf = books[3]
        assertNull(dnf.isbn13)
        assertEquals(BookShelf.DNF, dnf.shelf)
    }

    @Test
    fun mapsUpNextShelfAndFractionalSeriesPosition() {
        val csv = """
            Title,Author,ISBN13,My Rating,Average Rating,Exclusive Shelf
            "Edgedancer (The Stormlight Archive, #2.5)",Brandon Sanderson,="9781250166548",4,4.2,up-next
        """.trimIndent()

        val books = GoodreadsCsvParser.parse(csv)
        assertEquals(1, books.size)
        assertEquals("Edgedancer", books[0].title)
        assertEquals("The Stormlight Archive", books[0].seriesName)
        assertEquals(2.5, books[0].seriesPosition ?: 0.0, 0.001)
        assertEquals(BookShelf.UP_NEXT, books[0].shelf)
    }
}
