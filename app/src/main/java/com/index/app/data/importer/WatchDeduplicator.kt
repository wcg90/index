package com.index.app.data.importer

import com.index.app.data.local.WatchItemEntity
import com.index.app.data.repository.IndexRepository
import com.index.app.domain.model.CompletionHistoryHelper
import com.index.app.domain.model.MediaType
import com.index.app.domain.model.WatchShelf
import java.util.Locale

data class MergedWatchPlan(
    val merged: WatchItemEntity,
    val idsToDelete: List<Long>,
)

data class DuplicateWatchPreview(
    val groupCount: Int,
    val duplicateRowCount: Int,
)

data class DuplicateWatchMergeSummary(
    val groupsMerged: Int,
    val rowsRemoved: Int,
)

/**
 * Finds and merges duplicate [WatchItemEntity] rows strictly within the same [MediaType]
 * (MOVIE never merges with TV) while preserving the richest metadata from every row.
 */
object WatchDeduplicator {

    private val parentheticalRegex = Regex("""\([^)]*\)""")
    private val nonAlnumRegex = Regex("""[^a-z0-9\s]""")
    private val whitespaceRegex = Regex("""\s+""")

    fun normalizeTitle(title: String): String =
        title.lowercase(Locale.ROOT)
            .replace(parentheticalRegex, " ")
            .replace(nonAlnumRegex, " ")
            .replace(whitespaceRegex, " ")
            .trim()

    fun findDuplicateGroups(items: List<WatchItemEntity>): List<List<WatchItemEntity>> {
        if (items.size < 2) return emptyList()
        return MediaType.entries.flatMap { type ->
            findDuplicatesWithinType(items.filter { it.mediaType == type })
        }
    }

    private fun findDuplicatesWithinType(items: List<WatchItemEntity>): List<List<WatchItemEntity>> {
        if (items.size < 2) return emptyList()

        val parent = IntArray(items.size) { it }
        fun find(x: Int): Int {
            var cur = x
            while (parent[cur] != cur) {
                parent[cur] = parent[parent[cur]]
                cur = parent[cur]
            }
            return cur
        }
        fun union(a: Int, b: Int) {
            val ra = find(a)
            val rb = find(b)
            if (ra != rb) parent[rb] = ra
        }

        val byTmdbId = mutableMapOf<Int, Int>()
        val byImdbId = mutableMapOf<String, Int>()
        val byTitleYear = mutableMapOf<String, Int>()

        items.forEachIndexed { idx, item ->
            item.tmdbId?.let { tid ->
                byTmdbId.putIfAbsent(tid, idx)?.let { union(it, idx) }
            }
            item.imdbId?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }?.let { iid ->
                byImdbId.putIfAbsent(iid, idx)?.let { union(it, idx) }
            }
            val norm = normalizeTitle(item.title)
            if (norm.isNotEmpty()) {
                val key = "$norm|${item.releaseYear ?: ""}"
                byTitleYear.putIfAbsent(key, idx)?.let { union(it, idx) }
            }
        }

        return items.indices
            .groupBy { find(it) }
            .values
            .filter { it.size > 1 }
            .map { indices -> indices.map { items[it] } }
    }

    fun mergeGroup(group: List<WatchItemEntity>): MergedWatchPlan {
        require(group.isNotEmpty()) { "Cannot merge empty watch item group" }
        if (group.size == 1) return MergedWatchPlan(group.first(), emptyList())

        val sorted = group.sortedWith(
            compareByDescending<WatchItemEntity> { it.tmdbId != null }
                .thenBy { it.id },
        )
        val primary = sorted.first()
        val idsToDelete = sorted.drop(1).map { it.id }

        val bestShelf = group.minByOrNull { shelfPriority(it.shelf) }?.shelf ?: primary.shelf
        val bestTitle = pickBestTitle(group)

        val maxProgress = group.mapNotNull { item ->
            if (item.currentSeason != null || item.currentEpisode != null) {
                (item.currentSeason ?: 1) to (item.currentEpisode ?: 0)
            } else {
                null
            }
        }.maxWithOrNull(compareBy<Pair<Int, Int>> { it.first }.thenBy { it.second })

        val mergedGenres = mergeStringLists(group.map { it.genresJson })
        val mergedTags = mergeStringLists(group.map { it.tagsJson })
        val notes = group.mapNotNull { it.notes?.trim()?.takeIf { s -> s.isNotEmpty() } }
            .distinct()
            .joinToString("\n\n")
            .takeIf { it.isNotEmpty() }
        val (mergedDatesJson, mergedLatestWatched) = CompletionHistoryHelper.mergeDatesByDay(
            group.map { CompletionHistoryHelper.effectiveDates(it.completedDatesJson, it.watchedAtEpochMs) },
        )

        val merged = primary.copy(
            tmdbId = group.firstNotNullOfOrNull { it.tmdbId },
            imdbId = group.firstNotNullOfOrNull { it.imdbId?.takeIf { s -> s.isNotBlank() } },
            title = bestTitle,
            releaseYear = group.firstNotNullOfOrNull { it.releaseYear },
            posterUrl = group.firstNotNullOfOrNull { it.posterUrl?.takeIf { s -> s.isNotBlank() } },
            runtimeMinutes = group.firstNotNullOfOrNull { it.runtimeMinutes?.takeIf { m -> m > 0 } },
            seasonCount = group.mapNotNull { it.seasonCount?.takeIf { s -> s > 0 } }.maxOrNull(),
            currentSeason = maxProgress?.first,
            currentEpisode = maxProgress?.second,
            showStatus = group.firstNotNullOfOrNull { it.showStatus?.takeIf { s -> s.isNotBlank() } },
            shelf = bestShelf,
            personalRating = group.firstNotNullOfOrNull { it.personalRating },
            rtScore = group.firstNotNullOfOrNull { it.rtScore },
            imdbScore = group.firstNotNullOfOrNull { it.imdbScore },
            metacriticScore = group.firstNotNullOfOrNull { it.metacriticScore },
            streamingProvidersJson = group.firstNotNullOfOrNull { it.streamingProvidersJson?.takeIf { s -> s.isNotBlank() && s != "[]" } }
                ?: group.firstNotNullOfOrNull { it.streamingProvidersJson },
            inTheaters = group.any { it.inTheaters },
            onGoogleTv = group.any { it.onGoogleTv },
            letterboxdGuid = group.firstNotNullOfOrNull { it.letterboxdGuid?.takeIf { s -> s.isNotBlank() } },
            nextReleaseDate = group.firstNotNullOfOrNull { it.nextReleaseDate?.takeIf { s -> s.isNotBlank() } },
            notes = notes,
            addedAtEpochMs = group.minOf { it.addedAtEpochMs },
            watchedAtEpochMs = mergedLatestWatched,
            completedDatesJson = mergedDatesJson,
            metadataUpdatedAtEpochMs = group.mapNotNull { it.metadataUpdatedAtEpochMs }.maxOrNull(),
            overview = group.firstNotNullOfOrNull { it.overview?.takeIf { s -> s.isNotBlank() } },
            genresJson = mergedGenres,
            directorOrCreator = group.firstNotNullOfOrNull { it.directorOrCreator?.takeIf { s -> s.isNotBlank() } },
            trailerUrl = group.firstNotNullOfOrNull { it.trailerUrl?.takeIf { s -> s.isNotBlank() } },
            seasonEpisodeCountsJson = group.firstNotNullOfOrNull { it.seasonEpisodeCountsJson?.takeIf { s -> s.isNotBlank() } },
            tagsJson = mergedTags,
        )

        return MergedWatchPlan(merged = merged, idsToDelete = idsToDelete)
    }

    private fun shelfPriority(shelf: WatchShelf): Int = when (shelf) {
        WatchShelf.WATCHING -> 0
        WatchShelf.UP_NEXT -> 1
        WatchShelf.WATCHED -> 2
        WatchShelf.WATCHLIST -> 3
    }

    private fun pickBestTitle(group: List<WatchItemEntity>): String {
        val candidates = group.map { it.title.trim() }.filter { it.isNotEmpty() }
        if (candidates.isEmpty()) return group.first().title
        return candidates.maxByOrNull { title ->
            var score = 0
            if (!title.contains('(')) score += 20
            if (title.contains(':')) score += 2
            val words = title.split(whitespaceRegex).filter { it.isNotEmpty() }
            score += words.count { it.first().isUpperCase() } * 3
            score += (title.length / 20).coerceAtMost(3)
            score
        } ?: candidates.first()
    }

    private fun mergeStringLists(rawLists: List<String?>): String? {
        val merged = linkedMapOf<String, String>()
        for (raw in rawLists) {
            IndexRepository.decodeStringList(raw).forEach { value ->
                val clean = value.trim()
                if (clean.isNotEmpty()) {
                    merged.putIfAbsent(clean.lowercase(Locale.ROOT), clean)
                }
            }
        }
        return IndexRepository.encodeStringList(merged.values.toList())
    }
}
