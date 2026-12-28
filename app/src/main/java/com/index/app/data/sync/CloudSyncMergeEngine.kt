package com.index.app.data.sync

import com.index.app.data.importer.BookDeduplicator
import com.index.app.data.importer.WatchDeduplicator
import com.index.app.data.remote.HttpClientFactory
import com.index.app.domain.model.CompletionHistoryHelper
import com.index.app.domain.model.LibraryAvailability
import kotlinx.serialization.encodeToString
import java.util.Locale

data class CloudSyncMergeResult(
    val mergedLocalSnapshot: CloudSyncSnapshot,
    val mergedRemoteSnapshot: CloudSyncSnapshot,
    val localChanged: Boolean,
    val remoteChanged: Boolean,
    val replacedBookSyncIds: Map<String, String> = emptyMap(),
    val replacedWatchSyncIds: Map<String, String> = emptyMap(),
    val replacedAuthorSyncIds: Map<String, String> = emptyMap(),
)

/**
 * Pure-Kotlin deterministic two-way merge engine for Index Cloud Sync.
 *
 * Strategy:
 * - Exact `syncId` matching with record-level LWW on user edits (`updatedAtEpochMs`).
 * - Independent metadata merge using `metadataUpdatedAtEpochMs`, `libbyCheckedAtEpochMs`,
 *   and `lastCheckedAtEpochMs` so background refreshes never overwrite offline user edits.
 * - First-sync canonical deduplication between active unpaired items (adopting remote `syncId`
 *   and smart-merging user fields + missing metadata/IDs/tags).
 * - Tombstone retention window (90 days).
 * - Per-field LWW for portable preferences, with opt-in secret handling that preserves both
 *   local and remote secrets untouched when `syncApiKeys == false`.
 */
object CloudSyncMergeEngine {

    const val TOMBSTONE_RETENTION_MS: Long = 90L * 24 * 60 * 60 * 1000L

    fun merge(
        local: CloudSyncSnapshot,
        remote: CloudSyncSnapshot?,
        syncApiKeys: Boolean,
        nowEpochMs: Long,
    ): CloudSyncMergeResult {
        val cutoff = nowEpochMs - TOMBSTONE_RETENTION_MS

        if (remote == null) {
            val prunedBooks = local.books.filterNot { isExpiredTombstone(it.deletedAtEpochMs, cutoff) }.sortedBy { it.syncId }
            val prunedWatch = local.watchItems.filterNot { isExpiredTombstone(it.deletedAtEpochMs, cutoff) }.sortedBy { it.syncId }
            val prunedAuthors = local.followedAuthors.filterNot { isExpiredTombstone(it.deletedAtEpochMs, cutoff) }.sortedBy { it.syncId }
            val remotePrefs = if (syncApiKeys) local.preferences else stripSecrets(local.preferences)

            val mergedLocal = local.copy(
                schemaVersion = CloudSyncSnapshot.CURRENT_SCHEMA_VERSION,
                updatedAtEpochMs = nowEpochMs,
                books = prunedBooks,
                watchItems = prunedWatch,
                followedAuthors = prunedAuthors,
            )
            val mergedRemote = mergedLocal.copy(preferences = remotePrefs)
            val localChanged = prunedBooks.size != local.books.size ||
                prunedWatch.size != local.watchItems.size ||
                prunedAuthors.size != local.followedAuthors.size

            return CloudSyncMergeResult(
                mergedLocalSnapshot = mergedLocal,
                mergedRemoteSnapshot = mergedRemote,
                localChanged = localChanged,
                remoteChanged = true,
            )
        }

        val booksMerge = mergeBooks(local.books, remote.books, cutoff)
        val watchMerge = mergeWatchItems(local.watchItems, remote.watchItems, cutoff)
        val authorsMerge = mergeAuthors(local.followedAuthors, remote.followedAuthors, cutoff)
        val prefsMerge = mergePreferences(local.preferences, remote.preferences, syncApiKeys)

        val mergedLocal = CloudSyncSnapshot(
            schemaVersion = CloudSyncSnapshot.CURRENT_SCHEMA_VERSION,
            app = "Index",
            deviceId = local.deviceId,
            updatedAtEpochMs = nowEpochMs,
            books = booksMerge.items,
            watchItems = watchMerge.items,
            followedAuthors = authorsMerge.items,
            preferences = prefsMerge.localMerged,
        )
        val mergedRemote = CloudSyncSnapshot(
            schemaVersion = CloudSyncSnapshot.CURRENT_SCHEMA_VERSION,
            app = "Index",
            deviceId = local.deviceId,
            updatedAtEpochMs = nowEpochMs,
            books = booksMerge.items,
            watchItems = watchMerge.items,
            followedAuthors = authorsMerge.items,
            preferences = prefsMerge.remoteMerged,
        )

        val localChanged = normalizeForCompare(local) != normalizeForCompare(mergedLocal)
        val remoteChanged = normalizeForCompare(remote) != normalizeForCompare(mergedRemote)

        return CloudSyncMergeResult(
            mergedLocalSnapshot = mergedLocal,
            mergedRemoteSnapshot = mergedRemote,
            localChanged = localChanged,
            remoteChanged = remoteChanged,
            replacedBookSyncIds = booksMerge.replacedLocalSyncIds,
            replacedWatchSyncIds = watchMerge.replacedLocalSyncIds,
            replacedAuthorSyncIds = authorsMerge.replacedLocalSyncIds,
        )
    }

    private data class CollectionMerge<T>(
        val items: List<T>,
        val replacedLocalSyncIds: Map<String, String>,
    )

    private fun mergeBooks(
        localList: List<SyncBook>,
        remoteList: List<SyncBook>,
        cutoff: Long,
    ): CollectionMerge<SyncBook> {
        val localById = localList.associateBy { it.syncId }.toMutableMap()
        val remoteById = remoteList.associateBy { it.syncId }.toMutableMap()
        val result = mutableListOf<SyncBook>()
        val replaced = mutableMapOf<String, String>()

        // 1. Exact syncId pairs
        val commonIds = localById.keys.intersect(remoteById.keys).toList()
        for (id in commonIds) {
            val l = localById.remove(id)!!
            val r = remoteById.remove(id)!!
            result.add(mergeBookPair(l, r, isCanonicalDedupe = false))
        }

        // 2. Active-vs-active canonical deduplication for unpaired items
        val remainingRemoteActive = remoteById.values.filter { it.deletedAtEpochMs == null }.toMutableList()
        val matchedLocalIds = mutableListOf<String>()
        val matchedRemoteIds = mutableListOf<String>()

        for (l in localById.values.filter { it.deletedAtEpochMs == null }) {
            val match = remainingRemoteActive.firstOrNull { booksMatchCanonically(l, it) } ?: continue
            remainingRemoteActive.remove(match)
            matchedLocalIds.add(l.syncId)
            matchedRemoteIds.add(match.syncId)
            replaced[l.syncId] = match.syncId
            result.add(mergeBookPair(l, match, isCanonicalDedupe = true))
        }
        matchedLocalIds.forEach { localById.remove(it) }
        matchedRemoteIds.forEach { remoteById.remove(it) }

        // 3. Remaining unpaired items
        result.addAll(localById.values)
        result.addAll(remoteById.values)

        // 4. Filter expired tombstones and sort deterministically
        val finalItems = result
            .filterNot { isExpiredTombstone(it.deletedAtEpochMs, cutoff) }
            .sortedBy { it.syncId }

        return CollectionMerge(finalItems, replaced)
    }

    private fun mergeBookPair(
        local: SyncBook,
        remote: SyncBook,
        isCanonicalDedupe: Boolean,
    ): SyncBook {
        val localDeleted = local.deletedAtEpochMs != null
        val remoteDeleted = remote.deletedAtEpochMs != null

        val localWins = if (local.updatedAtEpochMs != remote.updatedAtEpochMs) {
            local.updatedAtEpochMs > remote.updatedAtEpochMs
        } else if (isCanonicalDedupe && !localDeleted && !remoteDeleted) {
            bookRichnessScore(local) > bookRichnessScore(remote)
        } else {
            false // deterministic tie-break: remote wins
        }

        val winner = if (localWins) local else remote
        val loser = if (localWins) remote else local
        val unifiedSyncId = if (isCanonicalDedupe) remote.syncId else winner.syncId
        val maxUpdated = maxOf(local.updatedAtEpochMs, remote.updatedAtEpochMs)

        // Delete vs edit or delete vs delete: winner determines tombstoned state.
        if (winner.deletedAtEpochMs != null) {
            return winner.copy(syncId = unifiedSyncId, updatedAtEpochMs = maxUpdated)
        }

        // Merge cached metadata independently by fresher metadata timestamp.
        val localMetaTs = local.metadataUpdatedAtEpochMs ?: -1L
        val remoteMetaTs = remote.metadataUpdatedAtEpochMs ?: -1L
        val fresherMeta = if (localMetaTs > remoteMetaTs) local else remote
        val olderMeta = if (localMetaTs > remoteMetaTs) remote else local

        val localLibbyTs = local.libbyCheckedAtEpochMs ?: -1L
        val remoteLibbyTs = remote.libbyCheckedAtEpochMs ?: -1L
        val fresherLibby = if (localLibbyTs > remoteLibbyTs) local else remote
        val olderLibby = if (localLibbyTs > remoteLibbyTs) remote else local

        val mergedNotes = if (isCanonicalDedupe && !localDeleted && !remoteDeleted) {
            mergeDistinctText(winner.notes, loser.notes)
        } else {
            winner.notes
        }
        val (mergedBookDatesJson, mergedFinishedAt) = if (isCanonicalDedupe && !localDeleted && !remoteDeleted) {
            val (json, latest) = CompletionHistoryHelper.mergeDatesByDay(
                listOf(
                    CompletionHistoryHelper.effectiveDates(local.completedDatesJson, local.finishedAtEpochMs),
                    CompletionHistoryHelper.effectiveDates(remote.completedDatesJson, remote.finishedAtEpochMs),
                ),
            )
            json to (latest ?: winner.finishedAtEpochMs ?: loser.finishedAtEpochMs)
        } else {
            val resolvedJson = if (winner.completedDatesJson == null &&
                loser.completedDatesJson != null &&
                winner.finishedAtEpochMs == loser.finishedAtEpochMs
            ) {
                loser.completedDatesJson
            } else {
                winner.completedDatesJson
            }
            resolvedJson to winner.finishedAtEpochMs
        }

        return winner.copy(
            syncId = unifiedSyncId,
            updatedAtEpochMs = maxUpdated,
            deletedAtEpochMs = null,
            // User-editable fields (fill blanks on first-sync dedupe)
            title = winner.title.ifBlank { loser.title },
            author = winner.author.ifBlank { loser.author },
            seriesName = winner.seriesName?.takeIf { it.isNotBlank() } ?: loser.seriesName,
            seriesPosition = winner.seriesPosition ?: loser.seriesPosition,
            isbn13 = winner.isbn13?.takeIf { it.isNotBlank() } ?: loser.isbn13,
            releaseDate = winner.releaseDate?.takeIf { it.isNotBlank() } ?: loser.releaseDate,
            pageCount = winner.pageCount?.takeIf { it > 0 } ?: loser.pageCount,
            notes = mergedNotes,
            personalRating = if (isCanonicalDedupe) (winner.personalRating ?: loser.personalRating) else winner.personalRating,
            currentPage = if (isCanonicalDedupe) (winner.currentPage ?: loser.currentPage) else winner.currentPage,
            addedAtEpochMs = minPositive(local.addedAtEpochMs, remote.addedAtEpochMs),
            startedAtEpochMs = if (isCanonicalDedupe) minPositiveNullable(local.startedAtEpochMs, remote.startedAtEpochMs) else winner.startedAtEpochMs,
            finishedAtEpochMs = mergedFinishedAt,
            completedDatesJson = mergedBookDatesJson,
            tagsJson = if (isCanonicalDedupe && !localDeleted && !remoteDeleted) {
                mergeStringListJson(winner.tagsJson, loser.tagsJson)
            } else {
                winner.tagsJson
            },
            // Hardcover identity links (preserve if either has them)
            hardcoverId = winner.hardcoverId?.takeIf { it.isNotBlank() } ?: loser.hardcoverId,
            hardcoverSlug = winner.hardcoverSlug?.takeIf { it.isNotBlank() } ?: loser.hardcoverSlug,
            hardcoverUserBookId = winner.hardcoverUserBookId?.takeIf { it.isNotBlank() } ?: loser.hardcoverUserBookId,
            // Cached metadata (fresher metadataUpdatedAtEpochMs wins, fallback to non-null)
            coverUrl = fresherMeta.coverUrl?.takeIf { it.isNotBlank() } ?: olderMeta.coverUrl,
            synopsis = fresherMeta.synopsis?.takeIf { it.isNotBlank() } ?: olderMeta.synopsis,
            communityRating = fresherMeta.communityRating ?: olderMeta.communityRating,
            communityRatingSource = fresherMeta.communityRatingSource?.takeIf { it.isNotBlank() } ?: olderMeta.communityRatingSource,
            genresJson = mergeStringListJson(fresherMeta.genresJson, olderMeta.genresJson),
            metadataUpdatedAtEpochMs = maxPositiveNullable(local.metadataUpdatedAtEpochMs, remote.metadataUpdatedAtEpochMs),
            // Cached Libby availability (fresher libbyCheckedAtEpochMs wins, fallback to non-null)
            libbyPinesStatus = fresherLibby.libbyPinesStatus?.takeIf { it.isNotBlank() } ?: olderLibby.libbyPinesStatus,
            libbyFultonStatus = fresherLibby.libbyFultonStatus?.takeIf { it.isNotBlank() } ?: olderLibby.libbyFultonStatus,
            libbyPinesAvailabilityJson = fresherLibby.libbyPinesAvailabilityJson?.takeIf { it.isNotBlank() } ?: olderLibby.libbyPinesAvailabilityJson,
            libbyFultonAvailabilityJson = fresherLibby.libbyFultonAvailabilityJson?.takeIf { it.isNotBlank() } ?: olderLibby.libbyFultonAvailabilityJson,
            libbyAvailabilityMapJson = mergeLibbyMapJson(olderLibby.libbyAvailabilityMapJson, fresherLibby.libbyAvailabilityMapJson),
            libbyCheckedAtEpochMs = maxPositiveNullable(local.libbyCheckedAtEpochMs, remote.libbyCheckedAtEpochMs),
        )
    }

    private fun booksMatchCanonically(a: SyncBook, b: SyncBook): Boolean {
        val isbnA = a.isbn13?.filter { it.isDigit() }?.takeIf { it.isNotEmpty() }
        val isbnB = b.isbn13?.filter { it.isDigit() }?.takeIf { it.isNotEmpty() }
        if (isbnA != null && isbnB != null && isbnA == isbnB) return true

        val hcA = a.hardcoverId?.trim()?.takeIf { it.isNotEmpty() }
        val hcB = b.hardcoverId?.trim()?.takeIf { it.isNotEmpty() }
        if (hcA != null && hcB != null && hcA == hcB) return true

        val baseA = BookDeduplicator.normalizeBaseTitle(a.title)
        val baseB = BookDeduplicator.normalizeBaseTitle(b.title)
        if (baseA.isEmpty() || baseA != baseB) return false

        val authA = BookDeduplicator.normalizeAuthor(a.author).lowercase(Locale.ROOT)
        val authB = BookDeduplicator.normalizeAuthor(b.author).lowercase(Locale.ROOT)
        return (authA.isEmpty() && authB.isEmpty()) || (authA.isNotEmpty() && authA == authB)
    }

    private fun bookRichnessScore(book: SyncBook): Int {
        var score = 0
        if (book.personalRating != null) score += 4
        if ((book.currentPage ?: 0) > 0) score += 3
        if (!book.notes.isNullOrBlank()) score += 2
        if (book.finishedAtEpochMs != null) score += 2
        if (!book.completedDatesJson.isNullOrBlank()) score += 1
        if (!book.hardcoverId.isNullOrBlank()) score += 1
        return score
    }

    private fun mergeWatchItems(
        localList: List<SyncWatchItem>,
        remoteList: List<SyncWatchItem>,
        cutoff: Long,
    ): CollectionMerge<SyncWatchItem> {
        val localById = localList.associateBy { it.syncId }.toMutableMap()
        val remoteById = remoteList.associateBy { it.syncId }.toMutableMap()
        val result = mutableListOf<SyncWatchItem>()
        val replaced = mutableMapOf<String, String>()

        val commonIds = localById.keys.intersect(remoteById.keys).toList()
        for (id in commonIds) {
            val l = localById.remove(id)!!
            val r = remoteById.remove(id)!!
            result.add(mergeWatchPair(l, r, isCanonicalDedupe = false))
        }

        val remainingRemoteActive = remoteById.values.filter { it.deletedAtEpochMs == null }.toMutableList()
        val matchedLocalIds = mutableListOf<String>()
        val matchedRemoteIds = mutableListOf<String>()

        for (l in localById.values.filter { it.deletedAtEpochMs == null }) {
            val match = remainingRemoteActive.firstOrNull { watchMatchesCanonically(l, it) } ?: continue
            remainingRemoteActive.remove(match)
            matchedLocalIds.add(l.syncId)
            matchedRemoteIds.add(match.syncId)
            replaced[l.syncId] = match.syncId
            result.add(mergeWatchPair(l, match, isCanonicalDedupe = true))
        }
        matchedLocalIds.forEach { localById.remove(it) }
        matchedRemoteIds.forEach { remoteById.remove(it) }

        result.addAll(localById.values)
        result.addAll(remoteById.values)

        val finalItems = result
            .filterNot { isExpiredTombstone(it.deletedAtEpochMs, cutoff) }
            .sortedBy { it.syncId }

        return CollectionMerge(finalItems, replaced)
    }

    private fun mergeWatchPair(
        local: SyncWatchItem,
        remote: SyncWatchItem,
        isCanonicalDedupe: Boolean,
    ): SyncWatchItem {
        val localDeleted = local.deletedAtEpochMs != null
        val remoteDeleted = remote.deletedAtEpochMs != null

        val localWins = if (local.updatedAtEpochMs != remote.updatedAtEpochMs) {
            local.updatedAtEpochMs > remote.updatedAtEpochMs
        } else if (isCanonicalDedupe && !localDeleted && !remoteDeleted) {
            watchRichnessScore(local) > watchRichnessScore(remote)
        } else {
            false
        }

        val winner = if (localWins) local else remote
        val loser = if (localWins) remote else local
        val unifiedSyncId = if (isCanonicalDedupe) remote.syncId else winner.syncId
        val maxUpdated = maxOf(local.updatedAtEpochMs, remote.updatedAtEpochMs)

        if (winner.deletedAtEpochMs != null) {
            return winner.copy(syncId = unifiedSyncId, updatedAtEpochMs = maxUpdated)
        }

        val localMetaTs = local.metadataUpdatedAtEpochMs ?: -1L
        val remoteMetaTs = remote.metadataUpdatedAtEpochMs ?: -1L
        val fresherMeta = if (localMetaTs > remoteMetaTs) local else remote
        val olderMeta = if (localMetaTs > remoteMetaTs) remote else local

        val mergedNotes = if (isCanonicalDedupe && !localDeleted && !remoteDeleted) {
            mergeDistinctText(winner.notes, loser.notes)
        } else {
            winner.notes
        }
        val (mergedWatchDatesJson, mergedWatchedAt) = if (isCanonicalDedupe && !localDeleted && !remoteDeleted) {
            val (json, latest) = CompletionHistoryHelper.mergeDatesByDay(
                listOf(
                    CompletionHistoryHelper.effectiveDates(local.completedDatesJson, local.watchedAtEpochMs),
                    CompletionHistoryHelper.effectiveDates(remote.completedDatesJson, remote.watchedAtEpochMs),
                ),
            )
            json to (latest ?: winner.watchedAtEpochMs ?: loser.watchedAtEpochMs)
        } else {
            val resolvedJson = if (winner.completedDatesJson == null &&
                loser.completedDatesJson != null &&
                winner.watchedAtEpochMs == loser.watchedAtEpochMs
            ) {
                loser.completedDatesJson
            } else {
                winner.completedDatesJson
            }
            resolvedJson to winner.watchedAtEpochMs
        }

        return winner.copy(
            syncId = unifiedSyncId,
            updatedAtEpochMs = maxUpdated,
            deletedAtEpochMs = null,
            // IDs (preserve across both)
            tmdbId = winner.tmdbId ?: loser.tmdbId,
            imdbId = winner.imdbId?.takeIf { it.isNotBlank() } ?: loser.imdbId,
            letterboxdGuid = winner.letterboxdGuid?.takeIf { it.isNotBlank() } ?: loser.letterboxdGuid,
            // User fields
            title = winner.title.ifBlank { loser.title },
            releaseYear = winner.releaseYear ?: loser.releaseYear,
            notes = mergedNotes,
            personalRating = if (isCanonicalDedupe) (winner.personalRating ?: loser.personalRating) else winner.personalRating,
            currentSeason = if (isCanonicalDedupe) (winner.currentSeason ?: loser.currentSeason) else winner.currentSeason,
            currentEpisode = if (isCanonicalDedupe) (winner.currentEpisode ?: loser.currentEpisode) else winner.currentEpisode,
            onGoogleTv = if (isCanonicalDedupe) (local.onGoogleTv || remote.onGoogleTv) else winner.onGoogleTv,
            addedAtEpochMs = minPositive(local.addedAtEpochMs, remote.addedAtEpochMs),
            watchedAtEpochMs = mergedWatchedAt,
            completedDatesJson = mergedWatchDatesJson,
            tagsJson = if (isCanonicalDedupe && !localDeleted && !remoteDeleted) {
                mergeStringListJson(winner.tagsJson, loser.tagsJson)
            } else {
                winner.tagsJson
            },
            // Cached metadata (fresher metadataUpdatedAtEpochMs wins, fallback to non-null)
            posterUrl = fresherMeta.posterUrl?.takeIf { it.isNotBlank() } ?: olderMeta.posterUrl,
            runtimeMinutes = fresherMeta.runtimeMinutes?.takeIf { it > 0 } ?: olderMeta.runtimeMinutes,
            seasonCount = fresherMeta.seasonCount?.takeIf { it > 0 } ?: olderMeta.seasonCount,
            showStatus = fresherMeta.showStatus?.takeIf { it.isNotBlank() } ?: olderMeta.showStatus,
            rtScore = fresherMeta.rtScore ?: olderMeta.rtScore,
            imdbScore = fresherMeta.imdbScore ?: olderMeta.imdbScore,
            metacriticScore = fresherMeta.metacriticScore ?: olderMeta.metacriticScore,
            streamingProvidersJson = fresherMeta.streamingProvidersJson?.takeIf { it.isNotBlank() && it != "[]" }
                ?: olderMeta.streamingProvidersJson?.takeIf { it.isNotBlank() && it != "[]" }
                ?: fresherMeta.streamingProvidersJson
                ?: olderMeta.streamingProvidersJson,
            inTheaters = if (fresherMeta.metadataUpdatedAtEpochMs != null) fresherMeta.inTheaters else (local.inTheaters || remote.inTheaters),
            nextReleaseDate = fresherMeta.nextReleaseDate?.takeIf { it.isNotBlank() } ?: olderMeta.nextReleaseDate,
            overview = fresherMeta.overview?.takeIf { it.isNotBlank() } ?: olderMeta.overview,
            genresJson = mergeStringListJson(fresherMeta.genresJson, olderMeta.genresJson),
            directorOrCreator = fresherMeta.directorOrCreator?.takeIf { it.isNotBlank() } ?: olderMeta.directorOrCreator,
            trailerUrl = fresherMeta.trailerUrl?.takeIf { it.isNotBlank() } ?: olderMeta.trailerUrl,
            seasonEpisodeCountsJson = fresherMeta.seasonEpisodeCountsJson?.takeIf { it.isNotBlank() }
                ?: olderMeta.seasonEpisodeCountsJson,
            metadataUpdatedAtEpochMs = maxPositiveNullable(local.metadataUpdatedAtEpochMs, remote.metadataUpdatedAtEpochMs),
        )
    }

    private fun watchMatchesCanonically(a: SyncWatchItem, b: SyncWatchItem): Boolean {
        if (a.mediaType != b.mediaType) return false
        if (a.tmdbId != null && b.tmdbId != null && a.tmdbId == b.tmdbId) return true
        val imdbA = a.imdbId?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
        val imdbB = b.imdbId?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotEmpty() }
        if (imdbA != null && imdbB != null && imdbA == imdbB) return true

        val titleA = WatchDeduplicator.normalizeTitle(a.title)
        val titleB = WatchDeduplicator.normalizeTitle(b.title)
        if (titleA.isEmpty() || titleA != titleB) return false
        return a.releaseYear == b.releaseYear || a.releaseYear == null || b.releaseYear == null
    }

    private fun watchRichnessScore(item: SyncWatchItem): Int {
        var score = 0
        if (item.personalRating != null) score += 4
        if (item.currentSeason != null || item.currentEpisode != null) score += 3
        if (!item.notes.isNullOrBlank()) score += 2
        if (item.watchedAtEpochMs != null) score += 2
        if (!item.completedDatesJson.isNullOrBlank()) score += 1
        if (item.tmdbId != null) score += 1
        return score
    }

    private fun mergeAuthors(
        localList: List<SyncFollowedAuthor>,
        remoteList: List<SyncFollowedAuthor>,
        cutoff: Long,
    ): CollectionMerge<SyncFollowedAuthor> {
        val localById = localList.associateBy { it.syncId }.toMutableMap()
        val remoteById = remoteList.associateBy { it.syncId }.toMutableMap()
        val result = mutableListOf<SyncFollowedAuthor>()
        val replaced = mutableMapOf<String, String>()

        val commonIds = localById.keys.intersect(remoteById.keys).toList()
        for (id in commonIds) {
            val l = localById.remove(id)!!
            val r = remoteById.remove(id)!!
            result.add(mergeAuthorPair(l, r, isCanonicalDedupe = false))
        }

        val remainingRemoteActive = remoteById.values.filter { it.deletedAtEpochMs == null }.toMutableList()
        val matchedLocalIds = mutableListOf<String>()
        val matchedRemoteIds = mutableListOf<String>()

        for (l in localById.values.filter { it.deletedAtEpochMs == null }) {
            val key = normalizeAuthorName(l.name)
            if (key.isEmpty()) continue
            val match = remainingRemoteActive.firstOrNull { normalizeAuthorName(it.name) == key } ?: continue
            remainingRemoteActive.remove(match)
            matchedLocalIds.add(l.syncId)
            matchedRemoteIds.add(match.syncId)
            replaced[l.syncId] = match.syncId
            result.add(mergeAuthorPair(l, match, isCanonicalDedupe = true))
        }
        matchedLocalIds.forEach { localById.remove(it) }
        matchedRemoteIds.forEach { remoteById.remove(it) }

        result.addAll(localById.values)
        result.addAll(remoteById.values)

        val finalItems = result
            .filterNot { isExpiredTombstone(it.deletedAtEpochMs, cutoff) }
            .sortedBy { it.syncId }

        return CollectionMerge(finalItems, replaced)
    }

    private fun mergeAuthorPair(
        local: SyncFollowedAuthor,
        remote: SyncFollowedAuthor,
        isCanonicalDedupe: Boolean,
    ): SyncFollowedAuthor {
        val localWins = local.updatedAtEpochMs > remote.updatedAtEpochMs
        val winner = if (localWins) local else remote
        val loser = if (localWins) remote else local
        val unifiedSyncId = if (isCanonicalDedupe) remote.syncId else winner.syncId
        val maxUpdated = maxOf(local.updatedAtEpochMs, remote.updatedAtEpochMs)

        if (winner.deletedAtEpochMs != null) {
            return winner.copy(syncId = unifiedSyncId, updatedAtEpochMs = maxUpdated)
        }

        val localCheckTs = local.lastCheckedAtEpochMs ?: -1L
        val remoteCheckTs = remote.lastCheckedAtEpochMs ?: -1L
        val fresherCheck = if (localCheckTs > remoteCheckTs) local else remote
        val olderCheck = if (localCheckTs > remoteCheckTs) remote else local

        return winner.copy(
            syncId = unifiedSyncId,
            updatedAtEpochMs = maxUpdated,
            deletedAtEpochMs = null,
            name = winner.name.ifBlank { loser.name },
            hardcoverAuthorId = winner.hardcoverAuthorId?.takeIf { it.isNotBlank() } ?: loser.hardcoverAuthorId,
            openLibraryKey = winner.openLibraryKey?.takeIf { it.isNotBlank() } ?: loser.openLibraryKey,
            latestKnownBookTitle = fresherCheck.latestKnownBookTitle?.takeIf { it.isNotBlank() } ?: olderCheck.latestKnownBookTitle,
            latestKnownReleaseDate = fresherCheck.latestKnownReleaseDate?.takeIf { it.isNotBlank() } ?: olderCheck.latestKnownReleaseDate,
            lastCheckedAtEpochMs = maxPositiveNullable(local.lastCheckedAtEpochMs, remote.lastCheckedAtEpochMs),
        )
    }

    private data class PrefsMerge(
        val localMerged: SyncPreferences,
        val remoteMerged: SyncPreferences,
    )

    private fun mergePreferences(
        local: SyncPreferences,
        remote: SyncPreferences,
        syncApiKeys: Boolean,
    ): PrefsMerge {
        val providers = mergeField(
            local.selectedStreamingProviderIds?.let { it.copy(value = it.value.sorted().distinct()) },
            remote.selectedStreamingProviderIds?.let { it.copy(value = it.value.sorted().distinct()) },
        )
        val libs = mergeField(local.libbyLibraries, remote.libbyLibraries)
        val bookGoal = mergeField(local.yearlyBookGoal, remote.yearlyBookGoal)
        val movieGoal = mergeField(local.yearlyMovieGoal, remote.yearlyMovieGoal)
        val tvGoal = mergeField(local.yearlyTvGoal, remote.yearlyTvGoal)
        val radarFreq = mergeField(local.radarFrequency, remote.radarFrequency)
        val letterboxd = mergeField(local.letterboxdUsername, remote.letterboxdUsername)
        val hcAuto = mergeField(local.hardcoverAutoSync, remote.hardcoverAutoSync)

        val tmdbMerged = if (syncApiKeys) mergeField(local.tmdbApiKey, remote.tmdbApiKey) else null
        val omdbMerged = if (syncApiKeys) mergeField(local.omdbApiKey, remote.omdbApiKey) else null
        val hcTokenMerged = if (syncApiKeys) mergeField(local.hardcoverToken, remote.hardcoverToken) else null

        val base = SyncPreferences(
            selectedStreamingProviderIds = providers,
            libbyLibraries = libs,
            yearlyBookGoal = bookGoal,
            yearlyMovieGoal = movieGoal,
            yearlyTvGoal = tvGoal,
            radarFrequency = radarFreq,
            letterboxdUsername = letterboxd,
            hardcoverAutoSync = hcAuto,
        )

        return if (syncApiKeys) {
            val withSecrets = base.copy(
                tmdbApiKey = tmdbMerged,
                omdbApiKey = omdbMerged,
                hardcoverToken = hcTokenMerged,
            )
            PrefsMerge(withSecrets, withSecrets)
        } else {
            PrefsMerge(
                localMerged = base.copy(
                    tmdbApiKey = local.tmdbApiKey,
                    omdbApiKey = local.omdbApiKey,
                    hardcoverToken = local.hardcoverToken,
                ),
                remoteMerged = base.copy(
                    tmdbApiKey = remote.tmdbApiKey,
                    omdbApiKey = remote.omdbApiKey,
                    hardcoverToken = remote.hardcoverToken,
                ),
            )
        }
    }

    private fun <T> mergeField(
        local: TimestampedValue<T>?,
        remote: TimestampedValue<T>?,
    ): TimestampedValue<T>? = when {
        local == null -> remote
        remote == null -> local
        local.updatedAtEpochMs > remote.updatedAtEpochMs -> local
        else -> remote
    }

    private fun stripSecrets(prefs: SyncPreferences): SyncPreferences = prefs.copy(
        tmdbApiKey = null,
        omdbApiKey = null,
        hardcoverToken = null,
    )

    private fun isExpiredTombstone(deletedAtEpochMs: Long?, cutoffEpochMs: Long): Boolean =
        deletedAtEpochMs != null && deletedAtEpochMs < cutoffEpochMs

    private fun normalizeForCompare(snapshot: CloudSyncSnapshot): CloudSyncSnapshot = snapshot.copy(
        deviceId = "",
        updatedAtEpochMs = 0L,
        books = snapshot.books.sortedBy { it.syncId },
        watchItems = snapshot.watchItems.sortedBy { it.syncId },
        followedAuthors = snapshot.followedAuthors.sortedBy { it.syncId },
        preferences = snapshot.preferences.copy(
            selectedStreamingProviderIds = snapshot.preferences.selectedStreamingProviderIds?.let {
                it.copy(value = it.value.sorted().distinct())
            },
        ),
    )

    private fun normalizeAuthorName(name: String): String =
        BookDeduplicator.normalizeAuthor(name).lowercase(Locale.ROOT)

    private fun mergeDistinctText(first: String?, second: String?): String? {
        val parts = listOfNotNull(first?.trim()?.takeIf { it.isNotEmpty() }, second?.trim()?.takeIf { it.isNotEmpty() })
            .distinct()
        return if (parts.isEmpty()) null else parts.joinToString("\n\n")
    }

    private fun mergeStringListJson(firstRaw: String?, secondRaw: String?): String? {
        val merged = linkedMapOf<String, String>()
        for (raw in listOf(firstRaw, secondRaw)) {
            if (raw.isNullOrBlank()) continue
            val decoded = runCatching {
                HttpClientFactory.json.decodeFromString<List<String>>(raw)
            }.getOrDefault(emptyList())
            for (item in decoded) {
                val clean = item.trim()
                if (clean.isNotEmpty()) {
                    merged.putIfAbsent(clean.lowercase(Locale.ROOT), clean)
                }
            }
        }
        return if (merged.isEmpty()) null else HttpClientFactory.json.encodeToString(merged.values.toList())
    }

    private fun mergeLibbyMapJson(olderRaw: String?, fresherRaw: String?): String? {
        val merged = mutableMapOf<String, LibraryAvailability>()
        for (raw in listOf(olderRaw, fresherRaw)) {
            if (raw.isNullOrBlank()) continue
            val decoded = runCatching {
                HttpClientFactory.json.decodeFromString<Map<String, LibraryAvailability>>(raw)
            }.getOrDefault(emptyMap())
            for ((k, v) in decoded) {
                val existing = merged[k]
                if (existing == null || v.checkedAtEpochMs >= existing.checkedAtEpochMs) {
                    merged[k] = v
                }
            }
        }
        return if (merged.isEmpty()) null else HttpClientFactory.json.encodeToString(merged)
    }

    private fun minPositive(a: Long, b: Long): Long = when {
        a > 0L && b > 0L -> minOf(a, b)
        a > 0L -> a
        else -> b
    }

    private fun minPositiveNullable(a: Long?, b: Long?): Long? = when {
        a != null && b != null -> minOf(a, b)
        else -> a ?: b
    }

    private fun maxPositiveNullable(a: Long?, b: Long?): Long? = when {
        a != null && b != null -> maxOf(a, b)
        else -> a ?: b
    }
}
