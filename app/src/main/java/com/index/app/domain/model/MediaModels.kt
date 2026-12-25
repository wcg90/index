package com.index.app.domain.model

import kotlinx.serialization.Serializable

enum class BookShelf(val displayName: String) {
    READING("Reading"),
    UP_NEXT("Up Next"),
    BACKLOG("Backlog"),
    FINISHED("Finished"),
    DNF("DNF"),
}

enum class BookFormat(val displayName: String) {
    AUDIBLE("Audible"),
    KINDLE("Kindle"),
    LIBBY_AUDIO("Libby Audio"),
    LIBBY_EBOOK("Libby eBook"),
    PRINT("Print"),
}

enum class MediaType(val displayName: String) {
    MOVIE("Movie"),
    TV("TV"),
}

enum class WatchShelf(val displayName: String) {
    WATCHING("Watching"),
    UP_NEXT("Up Next"),
    WATCHLIST("Watchlist"),
    WATCHED("Watched"),
}

@Serializable
data class StreamingProvider(
    val providerId: Int,
    val providerName: String,
    val logoPath: String? = null,
) {
    val logoUrl: String?
        get() = logoPath?.takeIf { it.isNotBlank() }?.let { "https://image.tmdb.org/t/p/w92$it" }
}

/**
 * Canonical US flatrate provider IDs from TMDB Watch Providers API.
 */
object StreamingCatalog {
    val canonicalProviders: List<StreamingProvider> = listOf(
        StreamingProvider(8, "Netflix"),
        StreamingProvider(1899, "Max"),
        StreamingProvider(337, "Disney+"),
        StreamingProvider(9, "Prime Video"),
        StreamingProvider(350, "Apple TV+"),
        StreamingProvider(15, "Hulu"),
        StreamingProvider(386, "Peacock"),
        StreamingProvider(531, "Paramount+"),
        StreamingProvider(258, "Criterion Channel"),
        StreamingProvider(191, "Kanopy"),
        StreamingProvider(212, "Hoopla"),
        StreamingProvider(73, "Tubi"),
    )

    val defaultSelectedIds: Set<Int> = setOf(8, 1899, 337, 9, 350, 15)

    fun nameFor(providerId: Int): String? =
        canonicalProviders.firstOrNull { it.providerId == providerId }?.providerName
}

data class BookSearchResult(
    val title: String,
    val author: String,
    val isbn13: String? = null,
    val coverUrl: String? = null,
    val pageCount: Int? = null,
    val releaseDate: String? = null,
    val seriesName: String? = null,
    val seriesPosition: Double? = null,
    val communityRating: Double? = null,
    val communityRatingSource: String? = null,
    val openLibraryKey: String? = null,
    val hardcoverId: String? = null,
    val hardcoverSlug: String? = null,
    val synopsis: String? = null,
    val genres: List<String> = emptyList(),
)

data class WatchSearchResult(
    val tmdbId: Int,
    val mediaType: MediaType,
    val title: String,
    val releaseYear: Int? = null,
    val posterUrl: String? = null,
    val overview: String? = null,
    val voteAverage: Double? = null,
)

data class WatchMetadataDetail(
    val tmdbId: Int,
    val imdbId: String? = null,
    val mediaType: MediaType,
    val title: String,
    val releaseYear: Int? = null,
    val posterUrl: String? = null,
    val runtimeMinutes: Int? = null,
    val seasonCount: Int? = null,
    val showStatus: String? = null,
    val streamingProviders: List<StreamingProvider> = emptyList(),
    val inTheaters: Boolean = false,
    val nextReleaseDate: String? = null,
    val overview: String? = null,
    val genres: List<String> = emptyList(),
    val directorOrCreator: String? = null,
    val trailerUrl: String? = null,
    val seasonEpisodeCounts: Map<Int, Int> = emptyMap(),
)

data class OmdbRatings(
    val rtScore: Int? = null,
    val imdbScore: Double? = null,
    val metacriticScore: Int? = null,
)
