package com.index.app.ui

import android.content.Context
import android.content.Intent
import com.index.app.data.local.BookEntity
import com.index.app.data.local.WatchItemEntity
import com.index.app.domain.model.BookShelf
import com.index.app.domain.model.MediaType
import com.index.app.domain.model.WatchShelf

object AskGeminiExporter {
    const val GEMINI_PACKAGE = "com.google.android.apps.bard"

    fun buildPrompt(
        books: List<BookEntity>,
        watchItems: List<WatchItemEntity>,
    ): String = buildString {
        appendLine("Here is my reading and watching log from Index. Please recommend 3 books, 3 movies, and 2 TV shows I should check out next based on my taste and ratings.")
        appendLine()

        val finishedBooks = books.filter { it.shelf == BookShelf.FINISHED }
            .sortedByDescending { it.personalRating ?: 0.0 }
            .take(25)
        if (finishedBooks.isNotEmpty()) {
            appendLine("## Finished Books (rated)")
            finishedBooks.forEach { b ->
                val rating = b.personalRating?.let { " — ${formatStar(it)}/5" } ?: ""
                val author = if (b.author.isNotBlank()) " by ${b.author}" else ""
                appendLine("- ${b.title}$author$rating")
            }
            appendLine()
        }

        val upNextBooks = books.filter { it.shelf == BookShelf.UP_NEXT || it.shelf == BookShelf.READING }.take(15)
        if (upNextBooks.isNotEmpty()) {
            appendLine("## Books Reading / Up Next")
            upNextBooks.forEach { b ->
                val author = if (b.author.isNotBlank()) " by ${b.author}" else ""
                appendLine("- ${b.title}$author [${b.shelf.displayName}]")
            }
            appendLine()
        }

        val watchedMovies = watchItems.filter { it.mediaType == MediaType.MOVIE && it.shelf == WatchShelf.WATCHED }
            .sortedByDescending { it.personalRating ?: 0.0 }
            .take(25)
        if (watchedMovies.isNotEmpty()) {
            appendLine("## Watched Movies")
            watchedMovies.forEach { m ->
                val year = m.releaseYear?.let { " ($it)" } ?: ""
                val rating = m.personalRating?.let { " — ${formatStar(it)}/5" } ?: ""
                appendLine("- ${m.title}$year$rating")
            }
            appendLine()
        }

        val watchedTv = watchItems.filter { it.mediaType == MediaType.TV && it.shelf == WatchShelf.WATCHED }
            .sortedByDescending { it.personalRating ?: 0.0 }
            .take(20)
        if (watchedTv.isNotEmpty()) {
            appendLine("## Watched TV Shows")
            watchedTv.forEach { t ->
                val rating = t.personalRating?.let { " — ${formatStar(it)}/5" } ?: ""
                appendLine("- ${t.title}$rating")
            }
            appendLine()
        }

        val upNextWatch = watchItems.filter { it.shelf == WatchShelf.UP_NEXT || it.shelf == WatchShelf.WATCHING }.take(15)
        if (upNextWatch.isNotEmpty()) {
            appendLine("## Movies / TV Watching or Up Next")
            upNextWatch.forEach { w ->
                appendLine("- ${w.title} (${w.mediaType.displayName}) [${w.shelf.displayName}]")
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

    private fun formatStar(value: Double): String =
        if (value % 1.0 == 0.0) value.toInt().toString() else "%.1f".format(value)
}
