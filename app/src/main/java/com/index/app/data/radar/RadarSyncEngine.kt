package com.index.app.data.radar

import android.content.Context
import com.index.app.data.local.RadarAlertEntity
import com.index.app.data.preferences.SettingsRepository
import com.index.app.data.remote.LibbyLinks
import com.index.app.data.repository.IndexRepository
import com.index.app.domain.model.BookShelf
import com.index.app.domain.model.LibraryAvailability
import com.index.app.domain.model.MediaType
import com.index.app.domain.model.RadarAlertType
import com.index.app.domain.model.WatchShelf
import kotlinx.coroutines.delay
import java.time.LocalDate

data class RadarSyncResult(
    val newAlerts: Int,
    val letterboxdImported: Int,
    val letterboxdUpdated: Int,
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

        // 1. Check Libby availability for UP_NEXT / BACKLOG books (respecting 24h TTL + throttling)
        val booksToCheck = repository.getAllBooksSnapshot()
            .filter { it.shelf == BookShelf.UP_NEXT || it.shelf == BookShelf.BACKLOG }
            .take(15)

        for (book in booksToCheck) {
            val prevPines = IndexRepository.decodeLibraryAvailability(book.libbyPinesAvailabilityJson)
            val prevFulton = IndexRepository.decodeLibraryAvailability(book.libbyFultonAvailabilityJson)
            val checked = repository.checkBookLibbyAvailability(
                book = book,
                pinesKey = settings.libbyPinesKey,
                fultonKey = settings.libbyFultonKey,
                force = false,
            ).getOrNull() ?: continue

            val newPines = IndexRepository.decodeLibraryAvailability(checked.libbyPinesAvailabilityJson)
            val newFulton = IndexRepository.decodeLibraryAvailability(checked.libbyFultonAvailabilityJson)

            if (becameAvailable(prevPines, newPines)) {
                val id = newPines?.ebook?.takeIf { it.isAvailable }?.overdriveId
                    ?: newPines?.audiobook?.takeIf { it.isAvailable }?.overdriveId
                val inserted = repository.insertRadarAlert(
                    RadarAlertEntity(
                        alertKey = "libby:${settings.libbyPinesKey}:${book.id}",
                        type = RadarAlertType.LIBBY_AVAILABLE,
                        title = book.title,
                        message = "Available at PINES (${checked.libbyPinesStatus})",
                        actionUrl = id?.let { LibbyLinks.titleUrl(settings.libbyPinesKey, it) },
                        createdAtEpochMs = now,
                    ),
                )
                if (inserted > 0) newAlerts++
            }
            if (becameAvailable(prevFulton, newFulton)) {
                val id = newFulton?.ebook?.takeIf { it.isAvailable }?.overdriveId
                    ?: newFulton?.audiobook?.takeIf { it.isAvailable }?.overdriveId
                val inserted = repository.insertRadarAlert(
                    RadarAlertEntity(
                        alertKey = "libby:${settings.libbyFultonKey}:${book.id}",
                        type = RadarAlertType.LIBBY_AVAILABLE,
                        title = book.title,
                        message = "Available at Fulton (${checked.libbyFultonStatus})",
                        actionUrl = id?.let { LibbyLinks.titleUrl(settings.libbyFultonKey, it) },
                        createdAtEpochMs = now,
                    ),
                )
                if (inserted > 0) newAlerts++
            }
            delay(200L)
        }

        // 2. Refresh watchlist movies/TV for subscribed streaming drops & upcoming air dates
        if (settings.tmdbApiKey.isNotBlank()) {
            val watchItems = repository.getAllWatchItemsSnapshot()
                .filter { it.tmdbId != null && (it.shelf == WatchShelf.WATCHLIST || it.shelf == WatchShelf.UP_NEXT || it.shelf == WatchShelf.WATCHING) }
                .take(20)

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
                if (latest.title != author.latestKnownBookTitle && date != null) {
                    val inserted = repository.insertRadarAlert(
                        RadarAlertEntity(
                            alertKey = "author:${author.id}:${latest.title.lowercase()}",
                            type = RadarAlertType.UPCOMING_RELEASE,
                            title = "${author.name}: ${latest.title}",
                            message = "Release date: $date",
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
}
