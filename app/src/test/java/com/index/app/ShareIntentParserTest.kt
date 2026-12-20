package com.index.app

import com.index.app.data.importer.ShareIntentParser
import com.index.app.data.importer.ShareMediaHint
import com.index.app.data.importer.ShareSource
import org.junit.Assert.assertEquals
import org.junit.Test

class ShareIntentParserTest {

    @Test
    fun parsesImdbUrlWithDirectImdbId() {
        val payload = ShareIntentParser.parse(
            text = "Check out Dune: Part Two https://www.imdb.com/title/tt15239678/?ref_=ext_shr_lnk",
            subject = "Dune: Part Two (2024) - IMDb",
        )
        assertEquals(ShareSource.IMDB, payload.source)
        assertEquals(ShareMediaHint.MOVIE_OR_TV, payload.mediaHint)
        assertEquals("tt15239678", payload.imdbId)
        assertEquals("Dune: Part Two", payload.titleQuery)
    }

    @Test
    fun parsesLibbyAndShareLibbyUrls() {
        val direct = ShareIntentParser.parse(
            text = "Check out this book on Libby: Project Hail Mary https://libbyapp.com/library/gadd/everything/page-1/5695889",
        )
        assertEquals(ShareSource.LIBBY, direct.source)
        assertEquals(ShareMediaHint.BOOK, direct.mediaHint)
        assertEquals("5695889", direct.overdriveId)
        assertEquals("Project Hail Mary", direct.titleQuery)

        val shareLink = ShareIntentParser.parse(
            text = "Listen to Leviathan Wakes on Libby https://share.libbyapp.com/title/537391",
        )
        assertEquals(ShareSource.LIBBY, shareLink.source)
        assertEquals(ShareMediaHint.BOOK, shareLink.mediaHint)
        assertEquals("537391", shareLink.overdriveId)
        assertEquals("Leviathan Wakes", shareLink.titleQuery)
    }

    @Test
    fun parsesKindleShare() {
        val payload = ShareIntentParser.parse(
            text = "Start reading this book for free: Piranesi by Susanna Clarke https://a.co/d/example123 https://www.amazon.com/dp/B083WD3X1G/ref=kindle",
        )
        assertEquals(ShareSource.KINDLE, payload.source)
        assertEquals(ShareMediaHint.BOOK, payload.mediaHint)
        assertEquals("Piranesi", payload.titleQuery)
    }

    @Test
    fun parsesAudibleShare() {
        val payload = ShareIntentParser.parse(
            text = "I'm listening to Dungeon Crawler Carl by Matt Dinniman on Audible https://www.audible.com/pd/Dungeon-Crawler-Carl-Audiobook/B08V8B2CGV",
        )
        assertEquals(ShareSource.AUDIBLE, payload.source)
        assertEquals(ShareMediaHint.BOOK, payload.mediaHint)
        assertEquals("B08V8B2CGV", payload.asinOrIsbn)
        assertEquals("Dungeon Crawler Carl", payload.titleQuery)
    }

    @Test
    fun parsesRedditBookAndMovieSubreddits() {
        val bookPost = ShareIntentParser.parse(
            text = "https://www.reddit.com/r/printSF/comments/abc123/hyperion_is_amazing/",
            subject = "Hyperion - Reddit",
        )
        assertEquals(ShareSource.REDDIT, bookPost.source)
        assertEquals(ShareMediaHint.BOOK, bookPost.mediaHint)
        assertEquals("Hyperion", bookPost.titleQuery)

        val moviePost = ShareIntentParser.parse(
            text = "https://www.reddit.com/r/movies/comments/xyz789/past_lives_discussion/",
            subject = "Past Lives (2023) - Reddit",
        )
        assertEquals(ShareSource.REDDIT, moviePost.source)
        assertEquals(ShareMediaHint.MOVIE_OR_TV, moviePost.mediaHint)
        assertEquals("Past Lives", moviePost.titleQuery)
    }

    @Test
    fun parsesNewsBlurShare() {
        val payload = ShareIntentParser.parse(
            text = "The Holdovers Review https://newsblur.com/story/12345 via NewsBlur",
        )
        assertEquals(ShareSource.NEWSBLUR, payload.source)
        assertEquals("The Holdovers Review", payload.titleQuery)
    }

    @Test
    fun parsesChromeWebShare() {
        val payload = ShareIntentParser.parse(
            text = "https://letterboxd.com/film/arrival-2016/",
            subject = "Arrival (2016) - Letterboxd",
        )
        assertEquals(ShareSource.CHROME, payload.source)
        assertEquals(ShareMediaHint.MOVIE_OR_TV, payload.mediaHint)
        assertEquals("Arrival", payload.titleQuery)
    }
}
