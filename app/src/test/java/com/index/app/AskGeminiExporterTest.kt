package com.index.app

import com.index.app.data.local.BookEntity
import com.index.app.data.local.WatchItemEntity
import com.index.app.data.repository.IndexRepository
import com.index.app.domain.model.BookShelf
import com.index.app.domain.model.CompletionHistoryHelper
import com.index.app.domain.model.MediaType
import com.index.app.domain.model.StreamingProvider
import com.index.app.domain.model.WatchShelf
import com.index.app.ui.AskGeminiExporter
import com.index.app.ui.GeminiPromptPreset
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AskGeminiExporterTest {

    private val books = listOf(
        BookEntity(title = "Dune", author = "Frank Herbert", shelf = BookShelf.FINISHED, personalRating = 5.0),
        BookEntity(
            title = "Piranesi",
            author = "Susanna Clarke",
            shelf = BookShelf.UP_NEXT,
            libbyPinesAvailabilityJson = """{"libraryKey":"gadd","ebook":{"overdriveId":"1","isAvailable":true,"availableCopies":1,"ownedCopies":1,"holdsCount":0},"checkedAtEpochMs":1}""",
        ),
    )
    private val watch = listOf(
        WatchItemEntity(
            mediaType = MediaType.MOVIE,
            title = "Arrival",
            releaseYear = 2016,
            runtimeMinutes = 116,
            shelf = WatchShelf.WATCHLIST,
            streamingProvidersJson = IndexRepository.encodeProviders(listOf(StreamingProvider(8, "Netflix"))),
        ),
        WatchItemEntity(
            mediaType = MediaType.MOVIE,
            title = "Long Epic",
            releaseYear = 2023,
            runtimeMinutes = 180,
            shelf = WatchShelf.WATCHLIST,
            streamingProvidersJson = IndexRepository.encodeProviders(listOf(StreamingProvider(350, "Apple TV+"))),
        ),
        WatchItemEntity(
            mediaType = MediaType.TV,
            title = "Severance",
            shelf = WatchShelf.WATCHED,
            personalRating = 5.0,
        ),
    )

    @Test
    fun buildsAllPresetsAndInjectsMoodConstraint() {
        GeminiPromptPreset.entries.forEach { preset ->
            val prompt = AskGeminiExporter.buildPrompt(
                books = books,
                watchItems = watch,
                preset = preset,
                subscribedProviderIds = setOf(8),
                moodConstraint = "cozy mystery",
            )
            assertTrue("Missing mood in $preset", prompt.contains("cozy mystery"))
            assertTrue("Prompt unexpectedly short for $preset", prompt.length > 40)
        }
    }

    @Test
    fun movieNightFiltersToSubscribedServicesAndNextBookTagsLibby() {
        val movieNight = AskGeminiExporter.buildPrompt(
            books = books,
            watchItems = watch,
            preset = GeminiPromptPreset.MOVIE_NIGHT,
            subscribedProviderIds = setOf(8),
        )
        assertTrue(movieNight.contains("Arrival"))
        assertTrue(movieNight.contains("Netflix"))
        assertFalse(movieNight.contains("Long Epic"))

        val nextBook = AskGeminiExporter.buildPrompt(
            books = books,
            watchItems = watch,
            preset = GeminiPromptPreset.NEXT_BOOK,
        )
        assertTrue(nextBook.contains("Piranesi"))
        assertTrue(nextBook.contains("[Libby Available]"))
        assertFalse(nextBook.contains("Severance"))

        val quickWatch = AskGeminiExporter.buildPrompt(
            books = books,
            watchItems = watch,
            preset = GeminiPromptPreset.QUICK_WATCH,
        )
        assertTrue(quickWatch.contains("Arrival"))
        assertFalse(quickWatch.contains("Long Epic"))
    }

    @Test
    fun includesRepeatCountsForRewatchedAndRereadItems() {
        val repeatBooks = listOf(
            BookEntity(
                title = "Dune",
                author = "Frank Herbert",
                shelf = BookShelf.FINISHED,
                personalRating = 5.0,
                completedDatesJson = CompletionHistoryHelper.encodeDates(listOf(1000L, 2000L, 3000L)),
            ),
            BookEntity(
                title = "Once Read",
                author = "Author",
                shelf = BookShelf.FINISHED,
                personalRating = 4.0,
                completedDatesJson = CompletionHistoryHelper.encodeDates(listOf(4000L)),
            ),
        )
        val repeatWatch = listOf(
            WatchItemEntity(
                mediaType = MediaType.MOVIE,
                title = "Heat",
                releaseYear = 1995,
                shelf = WatchShelf.WATCHED,
                personalRating = 5.0,
                completedDatesJson = CompletionHistoryHelper.encodeDates(listOf(1000L, 2000L)),
            ),
            WatchItemEntity(
                mediaType = MediaType.TV,
                title = "Severance",
                shelf = WatchShelf.WATCHED,
                personalRating = 5.0,
                completedDatesJson = CompletionHistoryHelper.encodeDates(listOf(1000L, 2000L)),
            ),
            WatchItemEntity(
                mediaType = MediaType.MOVIE,
                title = "Once Seen",
                releaseYear = 2024,
                shelf = WatchShelf.WATCHED,
                personalRating = 4.0,
                completedDatesJson = CompletionHistoryHelper.encodeDates(listOf(3000L)),
            ),
        )

        val prompt = AskGeminiExporter.buildPrompt(
            books = repeatBooks,
            watchItems = repeatWatch,
            preset = GeminiPromptPreset.ALL_AROUND,
        )
        assertTrue(prompt.contains("[read 3×]"))
        assertTrue(prompt.contains("Heat (1995) — 5/5 [watched 2×]"))
        assertTrue(prompt.contains("Severance — 5/5 [watched 2×]"))
        assertFalse(prompt.contains("Once Read — 4/5 [read"))
        assertFalse(prompt.contains("Once Seen (2024) — 4/5 [watched"))
    }
}
