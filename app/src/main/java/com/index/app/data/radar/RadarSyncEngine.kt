package com.index.app.data.radar

import android.content.Context
import com.index.app.data.local.RadarAlertEntity
import com.index.app.data.preferences.SettingsRepository
import com.index.app.data.remote.LibbyLinks
import com.index.app.data.remote.OverDriveClient
import com.index.app.data.repository.IndexRepository
import com.index.app.domain.model.BookShelf
import com.index.app.domain.model.LibraryAvailability
import com.index.app.domain.model.MediaType
import com.index.app.domain.model.RadarAlertTargetKind
import com.index.app.domain.model.RadarAlertType
import com.index.app.domain.model.WatchShelf
import kotlinx.coroutines.delay
import java.time.LocalDate

data class RadarSyncResult(
    val newAlerts: Int,
    val letterboxdImported: Int,
    val letterboxdUpdated: Int,
    val hardcoverSynced: Boolean = false,
)

class RadarSyncEngine(
    private val context: Context,
    private val repository: IndexRepository,
    private val settingsRepository: SettingsRepository,
) {
    suspend fun runFullSync(notifyIfEnabled: Boolean = true): RadarSyncResult {
        val settings = settingsRepository.getSnapshot()
        val now = System.currentTimeMillis()
        var newAlerts = 0
        var lbImported = 0
        var lbUpdated = 0
        var hcSynced = false

        // 1. Check Libby availability for UP_NEXT / BACKLOG books (stalest-first rotation, 24h TTL + throttling)
        val libraries = settings.libbyLibraries
        val booksToCheck = repository.getAllBooksSnapshot()
            .filter { it.shelf == BookShelf.UP_NEXT || it.shelf == BookShelf.BACKLOG }
            .sortedBy { it.libbyCheckedAtEpochMs ?: 0L }
            .take(MAX_BOOKS_PER_SYNC)

        if (libraries.isNotEmpty()) {
            for (book in booksToCheck) {
                val prevMap = IndexRepository.resolveLibbyAvailabilityMap(book, libraries)
                val checked = repository.checkBookLibbyAvailability(
                    book = book,
                    libraries = libraries,
                    force = false,
                ).getOrNull() ?: continue

                val newMap = IndexRepository.resolveLibbyAvailabilityMap(checked, libraries)
                for (lib in libraries) {
                    val key = lib.key.trim().lowercase()
                    val prevAvail = prevMap[key]
                    val nextAvail = newMap[key]
                    if (becameAvailable(prevAvail, nextAvail)) {
                        val id = nextAvail?.ebook?.takeIf { it.isAvailable }?.overdriveId
                            ?: nextAvail?.audiobook?.takeIf { it.isAvailable }?.overdriveId
                        val summary = nextAvail?.let { OverDriveClient.formatStatusSummary(it) } ?: "Available"
                        val inserted = repository.insertRadarAlert(
                            RadarAlertEntity(
                                alertKey = "libby:$key:${book.id}",
                                type = RadarAlertType.LIBBY_AVAILABLE,
                                title = book.title,
                                message = "Available at ${lib.displayName} ($summary)",
                                actionUrl = id?.let { LibbyLinks.titleUrl(key, it) },
                                createdAtEpochMs = now,
                                targetKind = RadarAlertTargetKind.BOOK,
                                targetItemId = book.id,
                            ),
                        )
                        if (inserted > 0) newAlerts++
                    }
                }
                delay(200L)
            }
        }

        // 2. Refresh watchlist movies/TV (stalest-first rotation) for streaming drops & upcoming air dates
        if (settings.tmdbApiKey.isNotBlank()) {
            val watchItems = repository.getAllWatchItemsSnapshot()
                .filter {
                    it.tmdbId != null && (
                        it.shelf == WatchShelf.WATCHLIST ||
                            it.shelf == WatchShelf.UP_NEXT ||
                            it.shelf == WatchShelf.WATCHING
                        )
                }
                .sortedBy { it.metadataUpdatedAtEpochMs ?: 0L }
                .take(MAX_WATCH_PER_SYNC)

            for (item in watchItems) {
                val prevProviders = IndexRepository.decodeProviders(item.streamingProvidersJson)
                    .map { it.providerId }.toSet()
                val refreshed = repository.refreshWatchMetadata(
                    item = item,
                    tmdbApiKey = settings.tmdbApiKey,
                    omdbApiKey = settings.omdbApiKey,
                    forceOmdb = false,
                ).getOrNull() ?: continue

                val newProviders = IndexRepository.decodeProviders(refreshed.streamingProvidersJson)
                val newlySubscribed = newProviders.filter {
                    it.providerId in settings.selectedStreamingProviderIds && it.providerId !in prevProviders
                }
                if (newlySubscribed.isNotEmpty() && item.shelf != WatchShelf.WATCHED) {
                    val names = newlySubscribed.joinToString(", ") { it.providerName }
                    val inserted = repository.insertRadarAlert(
                        RadarAlertEntity(
                            alertKey = "stream:${item.id}:${newlySubscribed.first().providerId}",
                            type = RadarAlertType.STREAMING_DROP,
                            title = item.title,
                            message = "Now streaming on $names",
                            actionUrl = IndexRepository.googleTvSearchUrl(item.title, item.releaseYear),
                            createdAtEpochMs = now,
                            targetKind = item.mediaType.name,
                            targetItemId = item.id,
                        ),
                    )
                    if (inserted > 0) newAlerts++
                }

                // Upcoming TV episode or future movie release within 14 days
                val nextDate = refreshed.nextReleaseDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                if (nextDate != null) {
                    val today = LocalDate.now()
                    if (!nextDate.isBefore(today) && !nextDate.isAfter(today.plusDays(14))) {
                        val label = if (item.mediaType == MediaType.TV) "Next episode" else "Releasing"
                        val inserted = repository.insertRadarAlert(
                            RadarAlertEntity(
                                alertKey = "release:${item.id}:$nextDate",
                                type = RadarAlertType.UPCOMING_RELEASE,
                                title = item.title,
                                message = "$label on $nextDate",
                                createdAtEpochMs = now,
                                targetKind = item.mediaType.name,
                                targetItemId = item.id,
                            ),
                        )
                        if (inserted > 0) newAlerts++
                    }
                }
                delay(150L)
            }
        }

        // 3. Check followed authors via Hardcover when PAT is set
        if (settings.hardcoverToken.isNotBlank()) {
            val authors = repository.getFollowedAuthorsSnapshot()
            for (author in authors) {
                val latest = repository.checkFollowedAuthorRelease(author, settings.hardcoverToken)
                    .getOrNull() ?: continue
                val date = latest.releaseDate?.take(10)
                if (shouldAlertAuthorRelease(author.latestKnownBookTitle, latest.title, date)) {
                    val inserted = repository.insertRadarAlert(
                        RadarAlertEntity(
                            alertKey = "author:${author.id}:${latest.title.lowercase()}",
                            type = RadarAlertType.UPCOMING_RELEASE,
                            title = "${author.name}: ${latest.title}",
                            message = "Release date: $date",
                            actionUrl = hardcoverBookUrl(latest.slug),
                            createdAtEpochMs = now,
                        ),
                    )
                    if (inserted > 0) newAlerts++
                }
                delay(200L)
            }
        }

        // 4. Letterboxd public RSS sync (optional, if username is configured)
        if (settings.letterboxdUsername.isNotBlank()) {
            repository.syncLetterboxdRss(
                username = settings.letterboxdUsername,
                tmdbApiKey = settings.tmdbApiKey,
                omdbApiKey = settings.omdbApiKey,
            ).onSuccess { summary ->
                lbImported = summary.importedCount
                lbUpdated = summary.updatedCount
                settingsRepository.recordLetterboxdSyncTimestamp(now)
                if (lbImported > 0 || lbUpdated > 0) {
                    val inserted = repository.insertRadarAlert(
                        RadarAlertEntity(
                            alertKey = "letterboxd:$now",
                            type = RadarAlertType.LETTERBOXD_SYNCED,
                            title = "Letterboxd RSS synced",
                            message = "$lbImported added, $lbUpdated updated",
                            createdAtEpochMs = now,
                        ),
                    )
                    if (inserted > 0) newAlerts++
                }
            }
        }

        // 5. Hardcover two-way auto-sync (optional, when enabled)
        if (settings.hardcoverAutoSync && settings.hardcoverToken.isNotBlank()) {
            repository.syncHardcoverTwoWay(settings.hardcoverToken).onSuccess {
                hcSynced = true
            }
        }

        settingsRepository.recordRadarSyncTimestamp(now)

        if (notifyIfEnabled && settings.radarAlertsEnabled) {
            val unnotified = repository.getUnnotifiedRadarAlerts()
            if (unnotified.isNotEmpty()) {
                RadarNotificationHelper.postGroupedSummary(context, unnotified)
                repository.markRadarAlertsNotified(unnotified.map { it.id })
            }
        }

        return RadarSyncResult(
            newAlerts = newAlerts,
            letterboxdImported = lbImported,
            letterboxdUpdated = lbUpdated,
            hardcoverSynced = hcSynced,
        )
    }

    private fun becameAvailable(
        prev: LibraryAvailability?,
        next: LibraryAvailability?,
    ): Boolean {
        if (next == null) return false
        val ebookNow = next.ebook?.isAvailable == true
        val ebookWas = prev?.ebook?.isAvailable == true
        val audioNow = next.audiobook?.isAvailable == true
        val audioWas = prev?.audiobook?.isAvailable == true
        return (ebookNow && !ebookWas) || (audioNow && !audioWas)
    }

    companion object {
        const val MAX_BOOKS_PER_SYNC = 20
        const val MAX_WATCH_PER_SYNC = 25
        const val BASELINE_ALERT_LOOKBACK_DAYS = 30L

        internal fun hardcoverBookUrl(slug: String?): String? =
            slug?.trim()?.takeIf { it.isNotEmpty() }?.let { "https://hardcover.app/books/$it" }

        internal fun shouldAlertAuthorRelease(
            previousKnownTitle: String?,
            latestTitle: String,
            releaseDate: String?,
            today: LocalDate = LocalDate.now(),
        ): Boolean {
            val cleanTitle = latestTitle.trim()
            if (cleanTitle.isEmpty()) return false
            val dateStr = releaseDate?.trim()?.take(10)?.takeIf { it.isNotEmpty() } ?: return false
            if (!previousKnownTitle.isNullOrBlank()) {
                return !cleanTitle.equals(previousKnownTitle.trim(), ignoreCase = true)
            }
            val parsed = runCatching { LocalDate.parse(dateStr) }.getOrNull() ?: return false
            return !parsed.isBefore(today.minusDays(BASELINE_ALERT_LOOKBACK_DAYS))
        }
    }
}
