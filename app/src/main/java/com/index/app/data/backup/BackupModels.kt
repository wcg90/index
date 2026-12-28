package com.index.app.data.backup

import com.index.app.data.local.BookEntity
import com.index.app.data.local.FollowedAuthorEntity
import com.index.app.data.local.WatchItemEntity
import com.index.app.domain.model.BookFormat
import com.index.app.domain.model.BookShelf
import com.index.app.domain.model.ConfiguredLibbyLibrary
import com.index.app.domain.model.MediaType
import com.index.app.domain.model.RadarFrequency
import com.index.app.domain.model.WatchShelf
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.UUID

data class RestoreSummary(
    val restoredBooks: Int,
    val restoredWatchItems: Int,
    val restoredAuthors: Int,
    val skippedCount: Int,
) {
    val totalRestored: Int
        get() = restoredBooks + restoredWatchItems + restoredAuthors
}

object BackupJsonCodec {
    val prettyJson = Json {
        prettyPrint = true
        encodeDefaults = true
        explicitNulls = true
    }

    val lenientJson = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }
}

@Serializable
data class BackupBook(
    val title: String,
    val author: String = "",
    @SerialName("series_name") val seriesName: String? = null,
    @SerialName("series_position") val seriesPosition: Double? = null,
    val isbn13: String? = null,
    @SerialName("cover_url") val coverUrl: String? = null,
    @SerialName("page_count") val pageCount: Int? = null,
    @SerialName("release_date") val releaseDate: String? = null,
    val shelf: String = BookShelf.BACKLOG.name,
    @SerialName("preferred_format") val preferredFormat: String = BookFormat.KINDLE.name,
    @SerialName("personal_rating") val personalRating: Double? = null,
    @SerialName("community_rating") val communityRating: Double? = null,
    @SerialName("community_rating_source") val communityRatingSource: String? = null,
    @SerialName("hardcover_id") val hardcoverId: String? = null,
    @SerialName("hardcover_slug") val hardcoverSlug: String? = null,
    @SerialName("hardcover_user_book_id") val hardcoverUserBookId: String? = null,
    @SerialName("libby_pines_status") val libbyPinesStatus: String? = null,
    @SerialName("libby_fulton_status") val libbyFultonStatus: String? = null,
    @SerialName("libby_pines_availability_json") val libbyPinesAvailabilityJson: String? = null,
    @SerialName("libby_fulton_availability_json") val libbyFultonAvailabilityJson: String? = null,
    @SerialName("libby_checked_at_epoch_ms") val libbyCheckedAtEpochMs: Long? = null,
    val notes: String? = null,
    @SerialName("added_at_epoch_ms") val addedAtEpochMs: Long = 0L,
    @SerialName("finished_at_epoch_ms") val finishedAtEpochMs: Long? = null,
    @SerialName("current_page") val currentPage: Int? = null,
    @SerialName("started_at_epoch_ms") val startedAtEpochMs: Long? = null,
    val synopsis: String? = null,
    @SerialName("genres_json") val genresJson: String? = null,
    @SerialName("tags_json") val tagsJson: String? = null,
    @SerialName("libby_availability_map_json") val libbyAvailabilityMapJson: String? = null,
    @SerialName("metadata_updated_at_epoch_ms") val metadataUpdatedAtEpochMs: Long? = null,
    @SerialName("sync_id") val syncId: String? = null,
    @SerialName("updated_at_epoch_ms") val updatedAtEpochMs: Long? = null,
    @SerialName("completed_dates_json") val completedDatesJson: String? = null,
)

@Serializable
data class BackupWatchItem(
    @SerialName("media_type") val mediaType: String,
    @SerialName("tmdb_id") val tmdbId: Int? = null,
    @SerialName("imdb_id") val imdbId: String? = null,
    val title: String,
    @SerialName("release_year") val releaseYear: Int? = null,
    @SerialName("poster_url") val posterUrl: String? = null,
    @SerialName("runtime_minutes") val runtimeMinutes: Int? = null,
    @SerialName("season_count") val seasonCount: Int? = null,
    @SerialName("current_season") val currentSeason: Int? = null,
    @SerialName("current_episode") val currentEpisode: Int? = null,
    @SerialName("show_status") val showStatus: String? = null,
    val shelf: String = WatchShelf.WATCHLIST.name,
    @SerialName("personal_rating") val personalRating: Double? = null,
    @SerialName("rt_score") val rtScore: Int? = null,
    @SerialName("imdb_score") val imdbScore: Double? = null,
    @SerialName("metacritic_score") val metacriticScore: Int? = null,
    @SerialName("streaming_providers_json") val streamingProvidersJson: String? = null,
    @SerialName("in_theaters") val inTheaters: Boolean = false,
    @SerialName("on_google_tv") val onGoogleTv: Boolean = false,
    @SerialName("letterboxd_guid") val letterboxdGuid: String? = null,
    @SerialName("next_release_date") val nextReleaseDate: String? = null,
    val notes: String? = null,
    @SerialName("added_at_epoch_ms") val addedAtEpochMs: Long = 0L,
    @SerialName("watched_at_epoch_ms") val watchedAtEpochMs: Long? = null,
    @SerialName("metadata_updated_at_epoch_ms") val metadataUpdatedAtEpochMs: Long? = null,
    val overview: String? = null,
    @SerialName("genres_json") val genresJson: String? = null,
    @SerialName("director_or_creator") val directorOrCreator: String? = null,
    @SerialName("trailer_url") val trailerUrl: String? = null,
    @SerialName("season_episode_counts_json") val seasonEpisodeCountsJson: String? = null,
    @SerialName("tags_json") val tagsJson: String? = null,
    @SerialName("sync_id") val syncId: String? = null,
    @SerialName("updated_at_epoch_ms") val updatedAtEpochMs: Long? = null,
    @SerialName("completed_dates_json") val completedDatesJson: String? = null,
)

@Serializable
data class BackupFollowedAuthor(
    val name: String,
    @SerialName("hardcover_author_id") val hardcoverAuthorId: String? = null,
    @SerialName("open_library_key") val openLibraryKey: String? = null,
    @SerialName("latest_known_book_title") val latestKnownBookTitle: String? = null,
    @SerialName("latest_known_release_date") val latestKnownReleaseDate: String? = null,
    @SerialName("last_checked_at_epoch_ms") val lastCheckedAtEpochMs: Long? = null,
    @SerialName("sync_id") val syncId: String? = null,
    @SerialName("updated_at_epoch_ms") val updatedAtEpochMs: Long? = null,
)

@Serializable
data class BackupPreferences(
    @SerialName("selected_streaming_provider_ids") val selectedStreamingProviderIds: List<Int> = emptyList(),
    @SerialName("libby_libraries") val libbyLibraries: List<ConfiguredLibbyLibrary> = emptyList(),
    @SerialName("radar_frequency") val radarFrequency: String? = RadarFrequency.DAILY.name,
    @SerialName("yearly_book_goal") val yearlyBookGoal: Int = 0,
    @SerialName("yearly_movie_goal") val yearlyMovieGoal: Int = 0,
    @SerialName("yearly_tv_goal") val yearlyTvGoal: Int = 0,
    @SerialName("use_dynamic_color") val useDynamicColor: Boolean = true,
    @SerialName("use_grid_view") val useGridView: Boolean? = null,
    @SerialName("tmdb_api_key") val tmdbApiKey: String? = null,
    @SerialName("omdb_api_key") val omdbApiKey: String? = null,
    @SerialName("hardcover_token") val hardcoverToken: String? = null,
    @SerialName("hardcover_auto_sync") val hardcoverAutoSync: Boolean? = null,
    @SerialName("letterboxd_username") val letterboxdUsername: String? = null,
    @SerialName("radar_alerts_enabled") val radarAlertsEnabled: Boolean? = null,
)

@Serializable
data class IndexBackupPayload(
    @SerialName("schema_version") val schemaVersion: Int = 2,
    val app: String = "Index",
    @SerialName("exported_at_utc") val exportedAtUtc: String,
    val books: List<BackupBook> = emptyList(),
    @SerialName("watch_items") val watchItems: List<BackupWatchItem> = emptyList(),
    @SerialName("followed_authors") val followedAuthors: List<BackupFollowedAuthor> = emptyList(),
    val preferences: BackupPreferences? = null,
)

fun BookEntity.toBackupBook(): BackupBook = BackupBook(
    title = title,
    author = author,
    seriesName = seriesName,
    seriesPosition = seriesPosition,
    isbn13 = isbn13,
    coverUrl = coverUrl,
    pageCount = pageCount,
    releaseDate = releaseDate,
    shelf = shelf.name,
    preferredFormat = preferredFormat.name,
    personalRating = personalRating,
    communityRating = communityRating,
    communityRatingSource = communityRatingSource,
    hardcoverId = hardcoverId,
    hardcoverSlug = hardcoverSlug,
    hardcoverUserBookId = hardcoverUserBookId,
    libbyPinesStatus = libbyPinesStatus,
    libbyFultonStatus = libbyFultonStatus,
    libbyPinesAvailabilityJson = libbyPinesAvailabilityJson,
    libbyFultonAvailabilityJson = libbyFultonAvailabilityJson,
    libbyCheckedAtEpochMs = libbyCheckedAtEpochMs,
    notes = notes,
    addedAtEpochMs = addedAtEpochMs,
    finishedAtEpochMs = finishedAtEpochMs,
    currentPage = currentPage,
    startedAtEpochMs = startedAtEpochMs,
    synopsis = synopsis,
    genresJson = genresJson,
    tagsJson = tagsJson,
    libbyAvailabilityMapJson = libbyAvailabilityMapJson,
    metadataUpdatedAtEpochMs = metadataUpdatedAtEpochMs,
    syncId = syncId,
    updatedAtEpochMs = updatedAtEpochMs,
    completedDatesJson = completedDatesJson,
)

fun BackupBook.toEntityOrNull(): BookEntity? {
    if (title.isBlank()) return null
    val parsedShelf = runCatching { BookShelf.valueOf(shelf) }.getOrNull() ?: BookShelf.BACKLOG
    val parsedFormat = runCatching { BookFormat.valueOf(preferredFormat) }.getOrNull() ?: BookFormat.KINDLE
    val addedAt = if (addedAtEpochMs > 0L) addedAtEpochMs else System.currentTimeMillis()
    return BookEntity(
        title = title.trim(),
        author = author.trim(),
        seriesName = seriesName,
        seriesPosition = seriesPosition,
        isbn13 = isbn13,
        coverUrl = coverUrl,
        pageCount = pageCount,
        releaseDate = releaseDate,
        shelf = parsedShelf,
        preferredFormat = parsedFormat,
        personalRating = personalRating?.coerceIn(0.5, 5.0),
        communityRating = communityRating,
        communityRatingSource = communityRatingSource,
        hardcoverId = hardcoverId,
        hardcoverSlug = hardcoverSlug,
        hardcoverUserBookId = hardcoverUserBookId,
        libbyPinesStatus = libbyPinesStatus,
        libbyFultonStatus = libbyFultonStatus,
        libbyPinesAvailabilityJson = libbyPinesAvailabilityJson,
        libbyFultonAvailabilityJson = libbyFultonAvailabilityJson,
        libbyCheckedAtEpochMs = libbyCheckedAtEpochMs,
        notes = notes,
        addedAtEpochMs = addedAt,
        finishedAtEpochMs = finishedAtEpochMs,
        currentPage = currentPage,
        startedAtEpochMs = startedAtEpochMs,
        synopsis = synopsis,
        genresJson = genresJson,
        tagsJson = tagsJson,
        libbyAvailabilityMapJson = libbyAvailabilityMapJson,
        metadataUpdatedAtEpochMs = metadataUpdatedAtEpochMs,
        syncId = syncId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString(),
        updatedAtEpochMs = updatedAtEpochMs?.takeIf { it > 0L } ?: addedAt,
        deletedAtEpochMs = null,
        completedDatesJson = completedDatesJson,
    )
}

fun WatchItemEntity.toBackupWatchItem(): BackupWatchItem = BackupWatchItem(
    mediaType = mediaType.name,
    tmdbId = tmdbId,
    imdbId = imdbId,
    title = title,
    releaseYear = releaseYear,
    posterUrl = posterUrl,
    runtimeMinutes = runtimeMinutes,
    seasonCount = seasonCount,
    currentSeason = currentSeason,
    currentEpisode = currentEpisode,
    showStatus = showStatus,
    shelf = shelf.name,
    personalRating = personalRating,
    rtScore = rtScore,
    imdbScore = imdbScore,
    metacriticScore = metacriticScore,
    streamingProvidersJson = streamingProvidersJson,
    inTheaters = inTheaters,
    onGoogleTv = onGoogleTv,
    letterboxdGuid = letterboxdGuid,
    nextReleaseDate = nextReleaseDate,
    notes = notes,
    addedAtEpochMs = addedAtEpochMs,
    watchedAtEpochMs = watchedAtEpochMs,
    metadataUpdatedAtEpochMs = metadataUpdatedAtEpochMs,
    overview = overview,
    genresJson = genresJson,
    directorOrCreator = directorOrCreator,
    trailerUrl = trailerUrl,
    seasonEpisodeCountsJson = seasonEpisodeCountsJson,
    tagsJson = tagsJson,
    syncId = syncId,
    updatedAtEpochMs = updatedAtEpochMs,
    completedDatesJson = completedDatesJson,
)

fun BackupWatchItem.toEntityOrNull(): WatchItemEntity? {
    if (title.isBlank()) return null
    val parsedType = runCatching { MediaType.valueOf(mediaType) }.getOrNull() ?: return null
    val parsedShelf = runCatching { WatchShelf.valueOf(shelf) }.getOrNull() ?: WatchShelf.WATCHLIST
    val addedAt = if (addedAtEpochMs > 0L) addedAtEpochMs else System.currentTimeMillis()
    return WatchItemEntity(
        mediaType = parsedType,
        tmdbId = tmdbId,
        imdbId = imdbId,
        title = title.trim(),
        releaseYear = releaseYear,
        posterUrl = posterUrl,
        runtimeMinutes = runtimeMinutes,
        seasonCount = seasonCount,
        currentSeason = currentSeason,
        currentEpisode = currentEpisode,
        showStatus = showStatus,
        shelf = parsedShelf,
        personalRating = personalRating?.coerceIn(0.5, 5.0),
        rtScore = rtScore,
        imdbScore = imdbScore,
        metacriticScore = metacriticScore,
        streamingProvidersJson = streamingProvidersJson,
        inTheaters = inTheaters,
        onGoogleTv = onGoogleTv,
        letterboxdGuid = letterboxdGuid,
        nextReleaseDate = nextReleaseDate,
        notes = notes,
        addedAtEpochMs = addedAt,
        watchedAtEpochMs = watchedAtEpochMs,
        metadataUpdatedAtEpochMs = metadataUpdatedAtEpochMs,
        overview = overview,
        genresJson = genresJson,
        directorOrCreator = directorOrCreator,
        trailerUrl = trailerUrl,
        seasonEpisodeCountsJson = seasonEpisodeCountsJson,
        tagsJson = tagsJson,
        syncId = syncId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString(),
        updatedAtEpochMs = updatedAtEpochMs?.takeIf { it > 0L } ?: addedAt,
        deletedAtEpochMs = null,
        completedDatesJson = completedDatesJson,
    )
}

fun FollowedAuthorEntity.toBackupAuthor(): BackupFollowedAuthor = BackupFollowedAuthor(
    name = name,
    hardcoverAuthorId = hardcoverAuthorId,
    openLibraryKey = openLibraryKey,
    latestKnownBookTitle = latestKnownBookTitle,
    latestKnownReleaseDate = latestKnownReleaseDate,
    lastCheckedAtEpochMs = lastCheckedAtEpochMs,
    syncId = syncId,
    updatedAtEpochMs = updatedAtEpochMs,
)

fun BackupFollowedAuthor.toEntityOrNull(): FollowedAuthorEntity? {
    if (name.isBlank()) return null
    return FollowedAuthorEntity(
        name = name.trim(),
        hardcoverAuthorId = hardcoverAuthorId,
        openLibraryKey = openLibraryKey,
        latestKnownBookTitle = latestKnownBookTitle,
        latestKnownReleaseDate = latestKnownReleaseDate,
        lastCheckedAtEpochMs = lastCheckedAtEpochMs,
        syncId = syncId?.takeIf { it.isNotBlank() } ?: UUID.randomUUID().toString(),
        updatedAtEpochMs = updatedAtEpochMs?.takeIf { it > 0L } ?: System.currentTimeMillis(),
        deletedAtEpochMs = null,
    )
}
