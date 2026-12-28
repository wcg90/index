package com.index.app.ui

import android.content.Context
import android.content.Intent
import com.index.app.data.local.BookEntity
import com.index.app.data.local.WatchItemEntity
import com.index.app.data.repository.IndexRepository
import com.index.app.domain.model.BookShelf
import com.index.app.domain.model.CompletionHistoryHelper
import com.index.app.domain.model.MediaType
import com.index.app.domain.model.StreamingCatalog
import com.index.app.domain.model.WatchShelf

enum class GeminiPromptPreset(
    val displayName: String,
    val description: String,
) {
    ALL_AROUND("All-Around", "3 books, 3 movies, and 2 TV shows tailored to your taste"),
    NEXT_BOOK("Next Book", "Book picks using your ratings, Reading/Up Next, and Libby"),
    MOVIE_NIGHT("Movie Night", "Movies currently on your subscribed streaming services"),
    QUICK_WATCH("Quick Watch", "Tight movies under 2 hours & short miniseries"),
    BINGEABLE_TV("Bingeable TV", "TV series recs based on your top-rated shows"),
    TASTE_PROFILE("Taste Profile", "Analyze patterns across your ratings, genres, and eras"),
}

object AskGeminiExporter {
    const val GEMINI_PACKAGE = "com.google.android.apps.bard"

    fun buildPrompt(
        books: List<BookEntity>,
        watchItems: List<WatchItemEntity>,
        preset: GeminiPromptPreset = GeminiPromptPreset.ALL_AROUND,
        subscribedProviderIds: Set<Int> = emptySet(),
        moodConstraint: String = "",
    ): String = buildString {
        val cleanMood = moodConstraint.trim()
        val myServiceNames = subscribedProviderIds
            .mapNotNull { StreamingCatalog.nameFor(it) }
            .sorted()

        when (preset) {
            GeminiPromptPreset.ALL_AROUND -> {
                appendLine("Here is my reading and watching log from Index. Please recommend 3 books, 3 movies, and 2 TV shows I should check out next based on my taste and ratings.")
            }
            GeminiPromptPreset.NEXT_BOOK -> {
                appendLine("Here is my reading log from Index. Please recommend 5 books I should read next, prioritizing ones matching my favorite authors/genres and noting which ones are likely easy to borrow via Libby.")
            }
            GeminiPromptPreset.MOVIE_NIGHT -> {
                val svcText = if (myServiceNames.isNotEmpty()) {
                    " on my streaming services (${myServiceNames.joinToString(", ")})"
                } else {
                    ""
                }
                appendLine("I'm picking a movie to watch tonight$svcText. Please pick 3 great options from my Watchlist first (or suggest 2 new movies) and briefly explain why each fits my taste.")
            }
            GeminiPromptPreset.QUICK_WATCH -> {
                appendLine("I want something tight and rewarding under 2 hours (a concise movie or a short miniseries / 30-minute show). Based on my Index log below, give me 5 great picks.")
            }
            GeminiPromptPreset.BINGEABLE_TV -> {
                appendLine("Based on my TV log and ratings from Index below, recommend 5 bingeable TV shows I haven't watched yet and note their season count and vibe.")
            }
            GeminiPromptPreset.TASTE_PROFILE -> {
                appendLine("Analyze my Index reading and watching history below and give me a crisp taste profile: recurring themes, favorite genres/creators, blind spots worth exploring, and 3 wildcard recommendations.")
            }
        }

        if (cleanMood.isNotEmpty()) {
            appendLine()
            appendLine("Extra mood or constraint: $cleanMood")
        }
        appendLine()

        val includeBooks = preset in setOf(
            GeminiPromptPreset.ALL_AROUND,
            GeminiPromptPreset.NEXT_BOOK,
            GeminiPromptPreset.TASTE_PROFILE,
        )
        val includeMovies = preset in setOf(
            GeminiPromptPreset.ALL_AROUND,
            GeminiPromptPreset.MOVIE_NIGHT,
            GeminiPromptPreset.QUICK_WATCH,
            GeminiPromptPreset.TASTE_PROFILE,
        )
        val includeTv = preset in setOf(
            GeminiPromptPreset.ALL_AROUND,
            GeminiPromptPreset.QUICK_WATCH,
            GeminiPromptPreset.BINGEABLE_TV,
            GeminiPromptPreset.TASTE_PROFILE,
        )

        if (includeBooks) {
            val finishedBooks = books.filter { it.shelf == BookShelf.FINISHED }
                .sortedByDescending { it.personalRating ?: 0.0 }
                .take(25)
            if (finishedBooks.isNotEmpty()) {
                appendLine("## Finished Books (rated)")
                finishedBooks.forEach { b ->
                    val rating = b.personalRating?.let { " — ${formatStar(it)}/5" } ?: ""
                    val author = if (b.author.isNotBlank()) " by ${b.author}" else ""
                    val genres = genreHint(b.genresJson)
                    val repeats = repeatHint(b.completedDatesJson, b.finishedAtEpochMs, "read")
                    appendLine("- ${b.title}$author$rating$genres$repeats")
                }
                appendLine()
            }

            val upNextBooks = books.filter { it.shelf == BookShelf.UP_NEXT || it.shelf == BookShelf.READING }.take(15)
            if (upNextBooks.isNotEmpty()) {
                appendLine("## Books Reading / Up Next")
                upNextBooks.forEach { b ->
                    val author = if (b.author.isNotBlank()) " by ${b.author}" else ""
                    val libbyHint = if (preset == GeminiPromptPreset.NEXT_BOOK) {
                        val avail = IndexRepository.resolveLibbyAvailabilityMap(b)
                        if (avail.values.any { it.ebook?.isAvailable == true || it.audiobook?.isAvailable == true }) {
                            " [Libby Available]"
                        } else ""
                    } else ""
                    appendLine("- ${b.title}$author [${b.shelf.displayName}]$libbyHint")
                }
                appendLine()
            }
        }

        if (includeMovies) {
            val watchedMovies = watchItems.filter { it.mediaType == MediaType.MOVIE && it.shelf == WatchShelf.WATCHED }
                .sortedByDescending { it.personalRating ?: 0.0 }
                .take(25)
            if (watchedMovies.isNotEmpty()) {
                appendLine("## Watched Movies")
                watchedMovies.forEach { m ->
                    val year = m.releaseYear?.let { " ($it)" } ?: ""
                    val runtime = m.runtimeMinutes?.let { " ${it}m" } ?: ""
                    val rating = m.personalRating?.let { " — ${formatStar(it)}/5" } ?: ""
                    val repeats = repeatHint(m.completedDatesJson, m.watchedAtEpochMs, "watched")
                    appendLine("- ${m.title}$year$runtime$rating${genreHint(m.genresJson)}$repeats")
                }
                appendLine()
            }

            if (preset == GeminiPromptPreset.MOVIE_NIGHT) {
                val candidates = watchItems.filter {
                    it.mediaType == MediaType.MOVIE &&
                        (it.shelf == WatchShelf.WATCHLIST || it.shelf == WatchShelf.UP_NEXT)
                }.filter { movie ->
                    if (subscribedProviderIds.isEmpty()) true
                    else IndexRepository.decodeProviders(movie.streamingProvidersJson)
                        .any { it.providerId in subscribedProviderIds }
                }.take(20)
                if (candidates.isNotEmpty()) {
                    appendLine("## Movie Watchlist on My Services")
                    candidates.forEach { m ->
                        val providers = IndexRepository.decodeProviders(m.streamingProvidersJson)
                            .filter { it.providerId in subscribedProviderIds }
                            .joinToString(", ") { it.providerName }
                        val svcSuffix = if (providers.isNotEmpty()) " [$providers]" else ""
                        val runtime = m.runtimeMinutes?.let { " ${it}m" } ?: ""
                        appendLine("- ${m.title}${m.releaseYear?.let { " ($it)" } ?: ""}$runtime$svcSuffix")
                    }
                    appendLine()
                }
            } else if (preset == GeminiPromptPreset.QUICK_WATCH) {
                val shortWatchlist = watchItems.filter {
                    it.mediaType == MediaType.MOVIE &&
                        (it.shelf == WatchShelf.WATCHLIST || it.shelf == WatchShelf.UP_NEXT) &&
                        (it.runtimeMinutes == null || it.runtimeMinutes <= 120)
                }.take(15)
                if (shortWatchlist.isNotEmpty()) {
                    appendLine("## Short Movies on Watchlist (<= 120m)")
                    shortWatchlist.forEach { m ->
                        val runtime = m.runtimeMinutes?.let { " (${it}m)" } ?: ""
                        appendLine("- ${m.title}$runtime")
                    }
                    appendLine()
                }
            }
        }

        if (includeTv) {
            val watchedTv = watchItems.filter { it.mediaType == MediaType.TV && it.shelf == WatchShelf.WATCHED }
                .sortedByDescending { it.personalRating ?: 0.0 }
                .take(20)
            if (watchedTv.isNotEmpty()) {
                appendLine("## Watched TV Shows")
                watchedTv.forEach { t ->
                    val rating = t.personalRating?.let { " — ${formatStar(it)}/5" } ?: ""
                    val repeats = repeatHint(t.completedDatesJson, t.watchedAtEpochMs, "watched")
                    appendLine("- ${t.title}$rating${genreHint(t.genresJson)}$repeats")
                }
                appendLine()
            }

            val activeTv = watchItems.filter {
                it.mediaType == MediaType.TV &&
                    (it.shelf == WatchShelf.UP_NEXT || it.shelf == WatchShelf.WATCHING)
            }.take(15)
            if (activeTv.isNotEmpty()) {
                appendLine("## TV Watching / Up Next")
                activeTv.forEach { t ->
                    appendLine("- ${t.title} [${t.shelf.displayName}]")
                }
                appendLine()
            }
        }

        if (preset == GeminiPromptPreset.ALL_AROUND) {
            val upNextWatch = watchItems.filter { it.shelf == WatchShelf.UP_NEXT || it.shelf == WatchShelf.WATCHING }.take(15)
            if (upNextWatch.isNotEmpty()) {
                appendLine("## Movies / TV Watching or Up Next")
                upNextWatch.forEach { w ->
                    appendLine("- ${w.title} (${w.mediaType.displayName}) [${w.shelf.displayName}]")
                }
            }
        }
    }.trim()

    fun launchShare(context: Context, prompt: String) {
        val directIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, prompt)
            setPackage(GEMINI_PACKAGE)
        }
        val canOpenGemini = directIntent.resolveActivity(context.packageManager) != null
        if (canOpenGemini) {
            runCatching {
                context.startActivity(directIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            }
        }
        val fallback = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, prompt)
        }
        context.startActivity(
            Intent.createChooser(fallback, "Ask Gemini about your Index").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    private fun genreHint(genresJson: String?): String {
        val list = IndexRepository.decodeStringList(genresJson).take(2)
        return if (list.isEmpty()) "" else " (${list.joinToString(", ")})"
    }

    private fun repeatHint(
        completedDatesJson: String?,
        primaryDateEpochMs: Long?,
        verb: String,
    ): String {
        val count = CompletionHistoryHelper.effectiveDates(completedDatesJson, primaryDateEpochMs).size
        return if (count > 1) " [$verb ${count}×]" else ""
    }

    private fun formatStar(value: Double): String =
        if (value % 1.0 == 0.0) value.toInt().toString() else "%.1f".format(value)
}
