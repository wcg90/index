package com.index.app.data.ai

import com.index.app.data.local.BookEntity
import com.index.app.data.local.WatchItemEntity
import com.index.app.domain.model.BookShelf
import java.util.Locale

data class CatchUpBoundary(
    val label: String,
    val signature: String,
    val promptInstruction: String,
    val isCustomOverride: Boolean = false,
)

object CatchUpBoundaryHelper {

    fun forBook(
        book: BookEntity,
        customOverride: String = "",
    ): CatchUpBoundary {
        val cleanOverride = customOverride.trim()
        if (cleanOverride.isNotEmpty()) {
            return CatchUpBoundary(
                label = cleanOverride,
                signature = "custom:${cleanOverride.lowercase(Locale.ROOT)}",
                promptInstruction =
                    "STRICT SPOILER BOUNDARY (user-specified): Only cover events and context up to " +
                        "\"$cleanOverride\" for \"${book.title}\". Do NOT mention, hint at, or reveal " +
                        "anything that happens after that point.",
                isCustomOverride = true,
            )
        }

        val page = book.currentPage?.takeIf { it > 0 }
        if (book.shelf == BookShelf.READING && page != null) {
            val totalPages = book.pageCount?.takeIf { it > 0 }
            val pctText = if (totalPages != null) {
                val pct = ((page.toDouble() / totalPages.toDouble()) * 100.0).toInt().coerceIn(1, 99)
                " (~$pct%)"
            } else {
                ""
            }
            val sig = if (totalPages != null) "book_page:$page/$totalPages" else "book_page:$page"
            return CatchUpBoundary(
                label = "Before p. $page$pctText",
                signature = sig,
                promptInstruction =
                    "STRICT SPOILER BOUNDARY: The reader is currently at page $page$pctText of " +
                        "\"${book.title}\". Because page counts vary by edition, stop conservatively " +
                        "a bit BEFORE that mark (earlier than $pctText of the plot). Only summarize " +
                        "setup, characters, and earlier threads already established prior to this point. " +
                        "Do NOT spoil twists, deaths, endings, or later chapters.",
            )
        }

        val seriesName = book.seriesName?.trim()?.takeIf { it.isNotEmpty() }
        val seriesPos = book.seriesPosition
        if (seriesName != null && seriesPos != null && seriesPos > 1.0) {
            val posLabel = formatSeriesPos(seriesPos)
            return CatchUpBoundary(
                label = "Prior books in $seriesName (before #$posLabel)",
                signature = "book_series:${seriesName.lowercase(Locale.ROOT)}:#$posLabel",
                promptInstruction =
                    "STRICT SPOILER BOUNDARY: Recap ONLY the earlier books in the \"$seriesName\" " +
                        "series that come before #$posLabel (\"${book.title}\"). Do NOT reveal " +
                        "ANY plot events, twists, or character fates from \"${book.title}\" itself.",
            )
        }

        return CatchUpBoundary(
            label = "Before Reading (Premise Only)",
            signature = "book_premise",
            promptInstruction =
                "STRICT SPOILER BOUNDARY: The reader has not started \"${book.title}\" yet. " +
                    "Provide a spoiler-free premise primer: setting, tone, core premise, and " +
                    "main starting characters only. Do NOT reveal twists or plot resolutions.",
        )
    }

    fun forTvShow(
        item: WatchItemEntity,
        customOverride: String = "",
    ): CatchUpBoundary {
        val cleanOverride = customOverride.trim()
        if (cleanOverride.isNotEmpty()) {
            return CatchUpBoundary(
                label = cleanOverride,
                signature = "custom:${cleanOverride.lowercase(Locale.ROOT)}",
                promptInstruction =
                    "STRICT SPOILER BOUNDARY (user-specified): Only cover events of the TV show " +
                        "\"${item.title}\" up to \"$cleanOverride\". Do NOT mention, hint at, or " +
                        "foreshadow anything that occurs after that boundary.",
                isCustomOverride = true,
            )
        }

        val season = item.currentSeason?.takeIf { it > 0 }
        val episode = item.currentEpisode?.takeIf { it > 0 }

        if (season != null && episode != null) {
            return CatchUpBoundary(
                label = "Before S${season}E${episode}",
                signature = "tv_se:s${season}e${episode}",
                promptInstruction =
                    "STRICT SPOILER BOUNDARY: The viewer is about to watch Season $season Episode $episode " +
                        "(S${season}E${episode}) of \"${item.title}\". Recap what came BEFORE S${season}E${episode}. " +
                        "Do NOT reveal, tease, or hint at anything from S${season}E${episode} or any later episode/season.",
            )
        }

        if (season != null && season > 1) {
            val prevSeason = season - 1
            return CatchUpBoundary(
                label = "Through Season $prevSeason",
                signature = "tv_s:before_s$season",
                promptInstruction =
                    "STRICT SPOILER BOUNDARY: The viewer is starting Season $season of \"${item.title}\". " +
                        "Recap Seasons 1 through $prevSeason only. Do NOT reveal or hint at anything from " +
                        "Season $season or any later season.",
            )
        }

        return CatchUpBoundary(
            label = "Before S1E1 (Premise Only)",
            signature = "tv_premise",
            promptInstruction =
                "STRICT SPOILER BOUNDARY: The viewer has not started \"${item.title}\" yet. " +
                    "Give a spoiler-free premise primer: setup, tone, world, and lead characters " +
                    "as introduced at the start of Episode 1. Do NOT spoil twists, deaths, or later arcs.",
        )
    }

    private fun formatSeriesPos(pos: Double): String =
        if (pos % 1.0 == 0.0) pos.toInt().toString() else pos.toString()
}
