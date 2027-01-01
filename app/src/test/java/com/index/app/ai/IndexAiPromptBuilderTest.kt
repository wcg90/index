package com.index.app.ai

import com.index.app.data.ai.AiMediaFilter
import com.index.app.data.ai.AiMediaKind
import com.index.app.data.ai.DecideTonightFilters
import com.index.app.data.ai.IndexAiPromptBuilder
import com.index.app.data.local.BookEntity
import com.index.app.data.local.WatchItemEntity
import com.index.app.domain.model.BookShelf
import com.index.app.domain.model.MediaType
import com.index.app.domain.model.WatchShelf
import com.index.app.ui.GeminiPromptPreset
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], application = android.app.Application::class)
class IndexAiPromptBuilderTest {

    @Test
    fun discoverPromptAppendsLibraryExclusions() {
        val books = listOf(
            BookEntity(id = 1, title = "Dune", author = "Frank Herbert", shelf = BookShelf.FINISHED, personalRating = 5.0),
        )
        val watch = listOf(
            WatchItemEntity(id = 2, mediaType = MediaType.MOVIE, title = "Arrival", shelf = WatchShelf.WATCHED, personalRating = 5.0),
        )
        val prompt = IndexAiPromptBuilder.buildDiscoverPrompt(
            books = books,
            watchItems = watch,
            preset = GeminiPromptPreset.ALL_AROUND,
            subscribedProviderIds = setOf(8),
            moodConstraint = "moody sci-fi",
        )
        assertTrue(prompt.contains("Already in My Library"))
        assertTrue(prompt.contains("Dune"))
        assertTrue(prompt.contains("Arrival"))
        assertTrue(prompt.contains("moody sci-fi"))
    }

    @Test
    fun decideTonightFiltersApplyHardConstraintsLocally() {
        val books = listOf(
            BookEntity(
                id = 1,
                title = "Short Novella",
                author = "Author A",
                shelf = BookShelf.UP_NEXT,
                pageCount = 140,
                libbyPinesAvailabilityJson = """{"libraryKey":"gadd","ebook":{"overdriveId":"123","isAvailable":true,"ownedCopies":1,"availableCopies":1,"holdsCount":0,"estimatedWaitDays":null}}""",
            ),
            BookEntity(
                id = 2,
                title = "Long Epic",
                author = "Author B",
                shelf = BookShelf.UP_NEXT,
                pageCount = 900,
            ),
            BookEntity(
                id = 3,
                title = "Already Finished",
                author = "Author C",
                shelf = BookShelf.FINISHED,
                pageCount = 120,
            ),
        )
        val movies = listOf(
            WatchItemEntity(
                id = 10,
                mediaType = MediaType.MOVIE,
                title = "Tight Thriller",
                shelf = WatchShelf.WATCHLIST,
                runtimeMinutes = 98,
                streamingProvidersJson = """[{"providerId":8,"providerName":"Netflix"}]""",
            ),
            WatchItemEntity(
                id = 11,
                mediaType = MediaType.MOVIE,
                title = "Three Hour Epic",
                shelf = WatchShelf.WATCHLIST,
                runtimeMinutes = 185,
                streamingProvidersJson = """[{"providerId":8,"providerName":"Netflix"}]""",
            ),
            WatchItemEntity(
                id = 12,
                mediaType = MediaType.MOVIE,
                title = "Unlisted Stream",
                shelf = WatchShelf.WATCHLIST,
                runtimeMinutes = 95,
                streamingProvidersJson = """[{"providerId":999,"providerName":"Other"}]""",
            ),
        )

        val quickMovies = IndexAiPromptBuilder.filterBacklogCandidates(
            books = books,
            watchItems = movies,
            subscribedProviderIds = setOf(8),
            filters = DecideTonightFilters(
                mediaFilter = AiMediaFilter.MOVIE,
                myServicesOnly = true,
                underTwoHoursOnly = true,
            ),
        )
        assertEquals(listOf("watch:10"), quickMovies.map { it.candidateId })

        val libbyShortBooks = IndexAiPromptBuilder.filterBacklogCandidates(
            books = books,
            watchItems = movies,
            subscribedProviderIds = setOf(8),
            filters = DecideTonightFilters(
                mediaFilter = AiMediaFilter.BOOK,
                libbyAvailableOnly = true,
                underTwoHoursOnly = true,
            ),
        )
        assertEquals(listOf("book:1"), libbyShortBooks.map { it.candidateId })
    }

    @Test
    fun parseDecideTonightRejectsHallucinatedCandidateIds() {
        val json = JSONObject(
            """
            {
              "headline": "Tonight's lineup",
              "picks": [
                {"candidate_id": "book:1", "title": "Short Novella", "media_kind": "BOOK", "why_now": "Quick read.", "fit_tag": "Quick Win"},
                {"candidate_id": "book:999", "title": "Invented Book", "media_kind": "BOOK", "why_now": "Fake.", "fit_tag": "No"}
              ]
            }
            """.trimIndent(),
        )
        val parsed = IndexAiPromptBuilder.parseDecideTonightResponse(
            json = json,
            validCandidateIds = setOf("book:1"),
            model = "gemini-3.5-flash-lite",
            generatedAtEpochMs = 123L,
        )
        assertNotNull(parsed)
        assertEquals(1, parsed!!.picks.size)
        assertEquals("book:1", parsed.picks[0].candidateId)
    }

    @Test
    fun parsePhotoExtractedItemsDeduplicatesAndValidatesYear() {
        val json = JSONObject(
            """
            {
              "items": [
                {"title": "Piranesi", "creator": "Susanna Clarke", "media_kind": "BOOK", "year": 2020},
                {"title": "piranesi", "creator": "Susanna Clarke", "media_kind": "BOOK", "year": 2020},
                {"title": "Heat", "creator": "Michael Mann", "media_kind": "MOVIE", "year": 1995},
                {"title": "Bad Year Show", "creator": "", "media_kind": "TV", "year": 0}
              ]
            }
            """.trimIndent(),
        )
        val items = IndexAiPromptBuilder.parsePhotoExtractedItems(json)
        assertEquals(3, items.size)
        assertEquals(AiMediaKind.BOOK, items[0].mediaKind)
        assertEquals(2020, items[0].year)
        assertEquals(AiMediaKind.MOVIE, items[1].mediaKind)
        assertNull(items[2].year)
    }

    @Test
    fun parseTasteProfileAndCatchUpBrief() {
        val tasteJson = JSONObject(
            """
            {
              "headline": "Speculative Precision",
              "summary": "You love taut ideas and crisp craft.",
              "recurring_themes": ["Memory", "Isolation"],
              "favorite_creators_and_genres": ["Sci-Fi", "Denis Villeneuve"],
              "blind_spots": ["Classic noir"],
              "wildcard_picks": [
                {"title": "Solaris", "creator_or_year": "Stanislaw Lem", "media_kind": "BOOK", "why_it_fits": "Fits your taste.", "vibe_tags": ["Cerebral"]}
              ]
            }
            """.trimIndent(),
        )
        val profile = IndexAiPromptBuilder.parseTasteProfileResponse(tasteJson, "gemini-helium", 10L)
        assertNotNull(profile)
        assertEquals(2, profile!!.recurringThemes.size)
        assertEquals(1, profile.wildcardPicks.size)

        val catchUpJson = JSONObject(
            """
            {
              "boundary_label": "Before S2E1",
              "recap_summary": "Season 1 set up the mystery.",
              "key_characters": [{"name": "Mark", "reminder": "Team lead."}],
              "open_threads": ["Who is behind it?"],
              "spoiler_guard_note": "Stopped before Season 2."
            }
            """.trimIndent(),
        )
        val brief = IndexAiPromptBuilder.parseCatchUpBrief(catchUpJson, "tv_s:before_s2", "gemini-3.5-flash-lite", 20L)
        assertNotNull(brief)
        assertEquals("Before S2E1", brief!!.boundaryLabel)
        assertEquals(1, brief.keyCharacters.size)
        assertEquals("tv_s:before_s2", brief.boundarySignature)
    }
}
