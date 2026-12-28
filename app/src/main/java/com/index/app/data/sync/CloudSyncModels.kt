package com.index.app.data.sync

import com.index.app.data.local.BookEntity
import com.index.app.data.local.FollowedAuthorEntity
import com.index.app.data.local.WatchItemEntity
import com.index.app.domain.model.BookFormat
import com.index.app.domain.model.BookShelf
import com.index.app.domain.model.ConfiguredLibbyLibrary
import com.index.app.domain.model.MediaType
import com.index.app.domain.model.WatchShelf
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

object CloudSyncJsonCodec {
    val json = Json {
        encodeDefaults = true
        ignoreUnknownKeys = true
        isLenient = true
        explicitNulls = true
    }
}

@Serializable
data class TimestampedValue<T>(
    val value: T,
    @SerialName("updated_at_epoch_ms") val updatedAtEpochMs: Long = 0L,
)

@Serializable
data class SyncBook(
    @SerialName("sync_id") val syncId: String,
    @SerialName("updated_at_epoch_ms") val updatedAtEpochMs: Long,
    @SerialName("deleted_at_epoch_ms") val deletedAtEpochMs: Long? = null,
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
    @SerialName("completed_dates_json") val completedDatesJson: String? = null,
)

@Serializable
data class SyncWatchItem(
    @SerialName("sync_id") val syncId: String,
    @SerialName("updated_at_epoch_ms") val updatedAtEpochMs: Long,
    @SerialName("deleted_at_epoch_ms") val deletedAtEpochMs: Long? = null,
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
    @SerialName("completed_dates_json") val completedDatesJson: String? = null,
)

@Serializable
data class SyncFollowedAuthor(
    @SerialName("sync_id") val syncId: String,
    @SerialName("updated_at_epoch_ms") val updatedAtEpochMs: Long,
    @SerialName("deleted_at_epoch_ms") val deletedAtEpochMs: Long? = null,
    val name: String,
    @SerialName("hardcover_author_id") val hardcoverAuthorId: String? = null,
    @SerialName("open_library_key") val openLibraryKey: String? = null,
    @SerialName("latest_known_book_title") val latestKnownBookTitle: String? = null,
    @SerialName("latest_known_release_date") val latestKnownReleaseDate: String? = null,
    @SerialName("last_checked_at_epoch_ms") val lastCheckedAtEpochMs: Long? = null,
)

@Serializable
data class SyncPreferences(
    @SerialName("selected_streaming_provider_ids") val selectedStreamingProviderIds: TimestampedValue<List<Int>>? = null,
    @SerialName("libby_libraries") val libbyLibraries: TimestampedValue<List<ConfiguredLibbyLibrary>>? = null,
    @SerialName("yearly_book_goal") val yearlyBookGoal: TimestampedValue<Int>? = null,
    @SerialName("yearly_movie_goal") val yearlyMovieGoal: TimestampedValue<Int>? = null,
    @SerialName("yearly_tv_goal") val yearlyTvGoal: TimestampedValue<Int>? = null,
    @SerialName("radar_frequency") val radarFrequency: TimestampedValue<String>? = null,
    @SerialName("letterboxd_username") val letterboxdUsername: TimestampedValue<String>? = null,
    @SerialName("hardcover_auto_sync") val hardcoverAutoSync: TimestampedValue<Boolean>? = null,
    // Opt-in secrets — only synced when cloudSyncApiKeysEnabled is true on a device.
    @SerialName("tmdb_api_key") val tmdbApiKey: TimestampedValue<String>? = null,
    @SerialName("omdb_api_key") val omdbApiKey: TimestampedValue<String>? = null,
    @SerialName("hardcover_token") val hardcoverToken: TimestampedValue<String>? = null,
)

@Serializable
data class CloudSyncSnapshot(
    @SerialName("schema_version") val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val app: String = "Index",
    @SerialName("device_id") val deviceId: String = "",
    @SerialName("updated_at_epoch_ms") val updatedAtEpochMs: Long = 0L,
    val books: List<SyncBook> = emptyList(),
    @SerialName("watch_items") val watchItems: List<SyncWatchItem> = emptyList(),
    @SerialName("followed_authors") val followedAuthors: List<SyncFollowedAuthor> = emptyList(),
    val preferences: SyncPreferences = SyncPreferences(),
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 1
    }
}

fun BookEntity.toSyncBook(): SyncBook = SyncBook(
    syncId = syncId,
    updatedAtEpochMs = updatedAtEpochMs,
    deletedAtEpochMs = deletedAtEpochMs,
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
    completedDatesJson = completedDatesJson,
)

fun SyncBook.toEntity(): BookEntity = BookEntity(
    id = 0L,
    title = title,
    author = author,
    seriesName = seriesName,
    seriesPosition = seriesPosition,
    isbn13 = isbn13,
    coverUrl = coverUrl,
    pageCount = pageCount,
    releaseDate = releaseDate,
    shelf = runCatching { BookShelf.valueOf(shelf) }.getOrDefault(BookShelf.BACKLOG),
    preferredFormat = runCatching { BookFormat.valueOf(preferredFormat) }.getOrDefault(BookFormat.KINDLE),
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
    deletedAtEpochMs = deletedAtEpochMs,
    completedDatesJson = completedDatesJson,
)

fun WatchItemEntity.toSyncWatchItem(): SyncWatchItem = SyncWatchItem(
    syncId = syncId,
    updatedAtEpochMs = updatedAtEpochMs,
    deletedAtEpochMs = deletedAtEpochMs,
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
    completedDatesJson = completedDatesJson,
)

fun SyncWatchItem.toEntityOrNull(): WatchItemEntity? {
    val parsedType = runCatching { MediaType.valueOf(mediaType) }.getOrNull() ?: return null
    return WatchItemEntity(
        id = 0L,
        mediaType = parsedType,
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
        shelf = runCatching { WatchShelf.valueOf(shelf) }.getOrDefault(WatchShelf.WATCHLIST),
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
        deletedAtEpochMs = deletedAtEpochMs,
        completedDatesJson = completedDatesJson,
    )
}

fun FollowedAuthorEntity.toSyncAuthor(): SyncFollowedAuthor = SyncFollowedAuthor(
    syncId = syncId,
    updatedAtEpochMs = updatedAtEpochMs,
    deletedAtEpochMs = deletedAtEpochMs,
    name = name,
    hardcoverAuthorId = hardcoverAuthorId,
    openLibraryKey = openLibraryKey,
    latestKnownBookTitle = latestKnownBookTitle,
    latestKnownReleaseDate = latestKnownReleaseDate,
    lastCheckedAtEpochMs = lastCheckedAtEpochMs,
)

fun SyncFollowedAuthor.toEntity(): FollowedAuthorEntity = FollowedAuthorEntity(
    id = 0L,
    name = name,
    hardcoverAuthorId = hardcoverAuthorId,
    openLibraryKey = openLibraryKey,
    latestKnownBookTitle = latestKnownBookTitle,
    latestKnownReleaseDate = latestKnownReleaseDate,
    lastCheckedAtEpochMs = lastCheckedAtEpochMs,
    syncId = syncId,
    updatedAtEpochMs = updatedAtEpochMs,
    deletedAtEpochMs = deletedAtEpochMs,
)
