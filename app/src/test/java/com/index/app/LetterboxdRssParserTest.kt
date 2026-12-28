package com.index.app

import com.index.app.data.remote.LetterboxdRssParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneOffset

class LetterboxdRssParserTest {

    @Test
    fun parsesFilmEntriesAndIgnoresListsAndBoilerplate() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <rss version="2.0"
                 xmlns:letterboxd="https://letterboxd.com"
                 xmlns:tmdb="https://themoviedb.org">
              <channel>
                <title>Letterboxd - testuser</title>
                <item>
                  <title>Dune: Part Two, 2024 - ★★★★½</title>
                  <guid isPermaLink="false">letterboxd-review-101</guid>
                  <letterboxd:watchedDate>2025-03-10</letterboxd:watchedDate>
                  <letterboxd:filmTitle>Dune: Part Two</letterboxd:filmTitle>
                  <letterboxd:filmYear>2024</letterboxd:filmYear>
                  <letterboxd:memberRating>4.5</letterboxd:memberRating>
                  <tmdb:movieId>693134</tmdb:movieId>
                  <description><![CDATA[<p><img src="https://example.com/poster.jpg"/></p><p>Watched on March 10, 2025.</p><p>Incredible sound &amp; scale.</p>]]></description>
                </item>
                <item>
                  <title>Arrival, 2016 - ★★★★★</title>
                  <guid isPermaLink="false">letterboxd-watch-102</guid>
                  <letterboxd:watchedDate>2025-03-08</letterboxd:watchedDate>
                  <letterboxd:filmTitle>Arrival</letterboxd:filmTitle>
                  <letterboxd:filmYear>2016</letterboxd:filmYear>
                  <letterboxd:memberRating>5.0</letterboxd:memberRating>
                  <tmdb:movieId>329865</tmdb:movieId>
                  <description><![CDATA[<p><img src="https://example.com/arrival.jpg"/></p><p>Watched on March 8, 2025.</p>]]></description>
                </item>
                <item>
                  <title>Best Sci-Fi of the Decade</title>
                  <guid isPermaLink="false">letterboxd-list-999</guid>
                  <description><![CDATA[<p>A curated list of films.</p>]]></description>
                </item>
              </channel>
            </rss>
        """.trimIndent()

        val entries = LetterboxdRssParser.parse(xml)
        assertEquals(2, entries.size)

        val dune = entries[0]
        assertEquals("letterboxd-review-101", dune.guid)
        assertEquals(693134, dune.tmdbMovieId)
        assertEquals("Dune: Part Two", dune.title)
        assertEquals(2024, dune.releaseYear)
        assertEquals(4.5, dune.rating ?: 0.0, 0.001)
        assertEquals("Incredible sound & scale.", dune.review)
        val expectedMs = LocalDate.of(2025, 3, 10).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        assertEquals(expectedMs, dune.watchedDateEpochMs)

        val arrival = entries[1]
        assertEquals("letterboxd-watch-102", arrival.guid)
        assertEquals(329865, arrival.tmdbMovieId)
        assertNull(arrival.review)
        assertFalse(arrival.isRewatch)
    }

    @Test
    fun parsesRewatchFlagFromLetterboxdRss() {
        val xml = """
            <?xml version="1.0" encoding="utf-8"?>
            <rss version="2.0"
                 xmlns:letterboxd="https://letterboxd.com"
                 xmlns:tmdb="https://themoviedb.org">
              <channel>
                <item>
                  <title>Arrival, 2016 - ★★★★★</title>
                  <guid isPermaLink="false">letterboxd-watch-201</guid>
                  <letterboxd:watchedDate>2026-12-27</letterboxd:watchedDate>
                  <letterboxd:rewatch>Yes</letterboxd:rewatch>
                  <letterboxd:filmTitle>Arrival</letterboxd:filmTitle>
                  <letterboxd:filmYear>2016</letterboxd:filmYear>
                  <letterboxd:memberRating>5.0</letterboxd:memberRating>
                  <tmdb:movieId>329865</tmdb:movieId>
                </item>
              </channel>
            </rss>
        """.trimIndent()

        val entry = LetterboxdRssParser.parse(xml).single()
        assertTrue(entry.isRewatch)
        assertEquals(329865, entry.tmdbMovieId)
    }
}
