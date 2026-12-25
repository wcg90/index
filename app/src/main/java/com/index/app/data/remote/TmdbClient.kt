package com.index.app.data.remote

import com.index.app.domain.model.MediaType
import com.index.app.domain.model.StreamingProvider
import com.index.app.domain.model.WatchMetadataDetail
import com.index.app.domain.model.WatchSearchResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.time.LocalDate

class TmdbClient(
    private val client: OkHttpClient = HttpClientFactory.okHttpClient,
    private val json: Json = HttpClientFactory.json,
) {
    private val baseUrl = "https://api.themoviedb.org/3"
    private val posterBase = "https://image.tmdb.org/t/p/w500"

    suspend fun searchMovies(apiKey: String, query: String, year: Int? = null): Result<List<WatchSearchResult>> =
        search(apiKey = apiKey, mediaType = MediaType.MOVIE, query = query, year = year)

    suspend fun searchTv(apiKey: String, query: String, year: Int? = null): Result<List<WatchSearchResult>> =
        search(apiKey = apiKey, mediaType = MediaType.TV, query = query, year = year)

    suspend fun searchMulti(apiKey: String, query: String): Result<List<WatchSearchResult>> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = query.trim()
            if (trimmed.isEmpty() || apiKey.isBlank()) return@runCatching emptyList()
            val url = "$baseUrl/search/multi".toHttpUrl().newBuilder()
                .addQueryParameter("query", trimmed)
                .addQueryParameter("include_adult", "false")
                .addQueryParameter("language", "en-US")
                .applyAuthParam(apiKey)
                .build()

            val body = execute(url, apiKey)
            val root = json.parseToJsonElement(body).objOrNull() ?: return@runCatching emptyList()
            val results = root["results"].arrOrNull() ?: JsonArray(emptyList())
            results.mapNotNull { elem ->
                val obj = elem.objOrNull() ?: return@mapNotNull null
                val mediaType = when (obj["media_type"].strOrNull()) {
                    "movie" -> MediaType.MOVIE
                    "tv" -> MediaType.TV
                    else -> return@mapNotNull null
                }
                parseSearchResult(obj, mediaType)
            }
        }
    }

    private suspend fun search(
        apiKey: String,
        mediaType: MediaType,
        query: String,
        year: Int?,
    ): Result<List<WatchSearchResult>> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = query.trim()
            if (trimmed.isEmpty() || apiKey.isBlank()) return@runCatching emptyList()
            val endpoint = if (mediaType == MediaType.MOVIE) "search/movie" else "search/tv"
            val builder = "$baseUrl/$endpoint".toHttpUrl().newBuilder()
                .addQueryParameter("query", trimmed)
                .addQueryParameter("include_adult", "false")
                .addQueryParameter("language", "en-US")
                .applyAuthParam(apiKey)

            if (year != null) {
                val yearParam = if (mediaType == MediaType.MOVIE) "year" else "first_air_date_year"
                builder.addQueryParameter(yearParam, year.toString())
            }

            val body = execute(builder.build(), apiKey)
            val root = json.parseToJsonElement(body).objOrNull() ?: return@runCatching emptyList()
            val results = root["results"].arrOrNull() ?: JsonArray(emptyList())
            results.mapNotNull { elem -> elem.objOrNull()?.let { parseSearchResult(it, mediaType) } }
        }
    }

    suspend fun findByImdbId(apiKey: String, imdbId: String): Result<WatchSearchResult?> =
        withContext(Dispatchers.IO) {
            runCatching {
                val cleanImdb = imdbId.trim()
                if (cleanImdb.isEmpty() || apiKey.isBlank()) return@runCatching null
                val url = "$baseUrl/find/$cleanImdb".toHttpUrl().newBuilder()
                    .addQueryParameter("external_source", "imdb_id")
                    .addQueryParameter("language", "en-US")
                    .applyAuthParam(apiKey)
                    .build()

                val root = json.parseToJsonElement(execute(url, apiKey)).objOrNull() ?: return@runCatching null
                val movieResult = root["movie_results"].arrOrNull()?.firstOrNull().objOrNull()
                if (movieResult != null) {
                    return@runCatching parseSearchResult(movieResult, MediaType.MOVIE)
                }
                val tvResult = root["tv_results"].arrOrNull()?.firstOrNull().objOrNull()
                if (tvResult != null) {
                    return@runCatching parseSearchResult(tvResult, MediaType.TV)
                }
                null
            }
        }

    suspend fun getMovieDetails(apiKey: String, tmdbId: Int): Result<WatchMetadataDetail> = withContext(Dispatchers.IO) {
        runCatching {
            require(apiKey.isNotBlank()) { "TMDB API key is missing" }
            val url = "$baseUrl/movie/$tmdbId".toHttpUrl().newBuilder()
                .addQueryParameter("append_to_response", "external_ids,watch/providers,release_dates,credits,videos")
                .addQueryParameter("language", "en-US")
                .applyAuthParam(apiKey)
                .build()

            val obj = json.parseToJsonElement(execute(url, apiKey)).objOrNull()
                ?: error("TMDB returned unexpected movie response")
            parseMovieDetails(obj, tmdbId)
        }
    }

    suspend fun getTvDetails(apiKey: String, tmdbId: Int): Result<WatchMetadataDetail> = withContext(Dispatchers.IO) {
        runCatching {
            require(apiKey.isNotBlank()) { "TMDB API key is missing" }
            val url = "$baseUrl/tv/$tmdbId".toHttpUrl().newBuilder()
                .addQueryParameter("append_to_response", "external_ids,watch/providers,videos")
                .addQueryParameter("language", "en-US")
                .applyAuthParam(apiKey)
                .build()

            val obj = json.parseToJsonElement(execute(url, apiKey)).objOrNull()
                ?: error("TMDB returned unexpected TV response")
            parseTvDetails(obj, tmdbId)
        }
    }

    internal fun parseMovieDetails(obj: JsonObject, tmdbId: Int): WatchMetadataDetail {
        val title = obj["title"].strOrNull() ?: ""
        val releaseDate = obj["release_date"].strOrNull()
        val releaseYear = releaseDate?.take(4)?.toIntOrNull()
        val posterPath = obj["poster_path"].strOrNull()
        val runtime = obj["runtime"].intOrNullSafe()?.takeIf { it > 0 }
        val imdbId = obj["imdb_id"].strOrNull()
            ?: obj["external_ids"].objOrNull()?.get("imdb_id").strOrNull()
        val providers = parseUsFlatrateProviders(obj)
        val inTheaters = detectInTheaters(obj, releaseDate)

        val nextRelease = releaseDate?.take(10)?.takeIf { dateStr ->
            runCatching { LocalDate.parse(dateStr).isAfter(LocalDate.now()) }.getOrDefault(false)
        }

        val overview = obj["overview"].strOrNull()?.trim()?.takeIf { it.isNotEmpty() }
        val genres = parseGenres(obj)
        val director = parseDirector(obj)
        val trailerUrl = parseYouTubeTrailerUrl(obj)

        return WatchMetadataDetail(
            tmdbId = tmdbId,
            imdbId = imdbId?.takeIf { it.isNotBlank() },
            mediaType = MediaType.MOVIE,
            title = title,
            releaseYear = releaseYear,
            posterUrl = posterPath?.takeIf { it.isNotBlank() }?.let { "$posterBase$it" },
            runtimeMinutes = runtime,
            showStatus = obj["status"].strOrNull(),
            streamingProviders = providers,
            inTheaters = inTheaters,
            nextReleaseDate = nextRelease,
            overview = overview,
            genres = genres,
            directorOrCreator = director,
            trailerUrl = trailerUrl,
        )
    }

    internal fun parseTvDetails(obj: JsonObject, tmdbId: Int): WatchMetadataDetail {
        val title = obj["name"].strOrNull() ?: ""
        val firstAir = obj["first_air_date"].strOrNull()
        val releaseYear = firstAir?.take(4)?.toIntOrNull()
        val posterPath = obj["poster_path"].strOrNull()
        val episodeRuntime = obj["episode_run_time"].arrOrNull()?.firstOrNull().intOrNullSafe()
            ?.takeIf { it > 0 }
        val seasons = obj["number_of_seasons"].intOrNullSafe()
        val imdbId = obj["external_ids"].objOrNull()?.get("imdb_id").strOrNull()
        val providers = parseUsFlatrateProviders(obj)

        val nextAirDate = obj["next_episode_to_air"].objOrNull()
            ?.get("air_date").strOrNull()
            ?.takeIf { it.isNotBlank() }

        val overview = obj["overview"].strOrNull()?.trim()?.takeIf { it.isNotEmpty() }
        val genres = parseGenres(obj)
        val creators = parseCreators(obj)
        val trailerUrl = parseYouTubeTrailerUrl(obj)
        val seasonEpisodeCounts = parseSeasonEpisodeCounts(obj)

        return WatchMetadataDetail(
            tmdbId = tmdbId,
            imdbId = imdbId?.takeIf { it.isNotBlank() },
            mediaType = MediaType.TV,
            title = title,
            releaseYear = releaseYear,
            posterUrl = posterPath?.takeIf { it.isNotBlank() }?.let { "$posterBase$it" },
            runtimeMinutes = episodeRuntime,
            seasonCount = seasons,
            showStatus = obj["status"].strOrNull(),
            streamingProviders = providers,
            inTheaters = false,
            nextReleaseDate = nextAirDate,
            overview = overview,
            genres = genres,
            directorOrCreator = creators,
            trailerUrl = trailerUrl,
            seasonEpisodeCounts = seasonEpisodeCounts,
        )
    }

    private fun parseGenres(obj: JsonObject): List<String> =
        obj["genres"].arrOrNull().orEmpty()
            .mapNotNull { it.objOrNull()?.get("name").strOrNull()?.trim()?.takeIf { n -> n.isNotEmpty() } }
            .distinct()

    private fun parseDirector(obj: JsonObject): String? {
        val crew = obj["credits"].objOrNull()?.get("crew").arrOrNull() ?: return null
        val directors = crew.mapNotNull { elem ->
            val member = elem.objOrNull() ?: return@mapNotNull null
            if (member["job"].strOrNull().equals("Director", ignoreCase = true)) {
                member["name"].strOrNull()?.trim()?.takeIf { it.isNotEmpty() }
            } else {
                null
            }
        }.distinct()
        return directors.takeIf { it.isNotEmpty() }?.joinToString(", ")
    }

    private fun parseCreators(obj: JsonObject): String? {
        val creators = obj["created_by"].arrOrNull().orEmpty()
            .mapNotNull { it.objOrNull()?.get("name").strOrNull()?.trim()?.takeIf { n -> n.isNotEmpty() } }
            .distinct()
        return creators.takeIf { it.isNotEmpty() }?.joinToString(", ")
    }

    private fun parseYouTubeTrailerUrl(obj: JsonObject): String? {
        val videos = obj["videos"].objOrNull()?.get("results").arrOrNull() ?: return null
        val youtubeVideos = videos.mapNotNull { elem ->
            val v = elem.objOrNull() ?: return@mapNotNull null
            val site = v["site"].strOrNull() ?: return@mapNotNull null
            if (!site.equals("YouTube", ignoreCase = true)) return@mapNotNull null
            val key = v["key"].strOrNull()?.trim()?.takeIf { it.isNotEmpty() } ?: return@mapNotNull null
            val type = v["type"].strOrNull().orEmpty()
            val official = v["official"].boolOrNullSafe() ?: false
            Triple(key, type, official)
        }
        val best = youtubeVideos.firstOrNull { it.second.equals("Trailer", ignoreCase = true) && it.third }
            ?: youtubeVideos.firstOrNull { it.second.equals("Trailer", ignoreCase = true) }
            ?: youtubeVideos.firstOrNull { it.second.equals("Teaser", ignoreCase = true) && it.third }
            ?: youtubeVideos.firstOrNull { it.second.equals("Teaser", ignoreCase = true) }
        return best?.let { "https://www.youtube.com/watch?v=${it.first}" }
    }

    private fun parseSeasonEpisodeCounts(obj: JsonObject): Map<Int, Int> {
        val seasonsArr = obj["seasons"].arrOrNull() ?: return emptyMap()
        val result = linkedMapOf<Int, Int>()
        for (elem in seasonsArr) {
            val s = elem.objOrNull() ?: continue
            val number = s["season_number"].intOrNullSafe() ?: continue
            val count = s["episode_count"].intOrNullSafe() ?: continue
            if (number > 0 && count > 0) {
                result[number] = count
            }
        }
        return result
    }

    private fun parseSearchResult(obj: JsonObject, mediaType: MediaType): WatchSearchResult? {
        val id = obj["id"].intOrNullSafe() ?: return null
        val title = if (mediaType == MediaType.MOVIE) {
            obj["title"].strOrNull()
        } else {
            obj["name"].strOrNull()
        } ?: return null
        val dateStr = if (mediaType == MediaType.MOVIE) {
            obj["release_date"].strOrNull()
        } else {
            obj["first_air_date"].strOrNull()
        }
        val posterPath = obj["poster_path"].strOrNull()
        return WatchSearchResult(
            tmdbId = id,
            mediaType = mediaType,
            title = title,
            releaseYear = dateStr?.take(4)?.toIntOrNull(),
            posterUrl = posterPath?.takeIf { it.isNotBlank() }?.let { "$posterBase$it" },
            overview = obj["overview"].strOrNull()?.takeIf { it.isNotBlank() },
            voteAverage = obj["vote_average"].doubleOrNullSafe()?.takeIf { it > 0.0 },
        )
    }

    private fun parseUsFlatrateProviders(root: JsonObject): List<StreamingProvider> {
        val usObj = root["watch/providers"].objOrNull()
            ?.get("results").objOrNull()
            ?.get("US").objOrNull()
            ?: return emptyList()
        val flatrate = usObj["flatrate"].arrOrNull() ?: return emptyList()
        return flatrate.mapNotNull { elem ->
            val obj = elem.objOrNull() ?: return@mapNotNull null
            val id = obj["provider_id"].intOrNullSafe() ?: return@mapNotNull null
            val name = obj["provider_name"].strOrNull() ?: return@mapNotNull null
            StreamingProvider(
                providerId = id,
                providerName = name,
                logoPath = obj["logo_path"].strOrNull(),
            )
        }.distinctBy { it.providerId }
    }

    private fun detectInTheaters(root: JsonObject, releaseDateStr: String?): Boolean {
        val now = LocalDate.now()
        val windowStart = now.minusDays(75)
        val windowEnd = now.plusDays(14)

        val usDates = root["release_dates"].objOrNull()
            ?.get("results").arrOrNull()
            ?.firstOrNull { it.objOrNull()?.get("iso_3166_1").strOrNull() == "US" }
            .objOrNull()?.get("release_dates").arrOrNull()

        if (usDates != null) {
            val hasRecentTheatrical = usDates.any { elem ->
                val obj = elem.objOrNull() ?: return@any false
                val type = obj["type"].intOrNullSafe() ?: 0
                if (type != 2 && type != 3) return@any false
                val date = obj["release_date"].strOrNull()?.take(10)
                    ?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
                    ?: return@any false
                !date.isBefore(windowStart) && !date.isAfter(windowEnd)
            }
            if (hasRecentTheatrical) return true
        }

        val parsed = releaseDateStr?.take(10)?.let { runCatching { LocalDate.parse(it) }.getOrNull() }
        return parsed != null && !parsed.isBefore(windowStart) && !parsed.isAfter(now)
    }

    private fun isBearerToken(apiKey: String): Boolean = apiKey.trim().length > 40 && apiKey.contains('.')

    private fun HttpUrl.Builder.applyAuthParam(apiKey: String): HttpUrl.Builder =
        if (isBearerToken(apiKey)) this else addQueryParameter("api_key", apiKey.trim())

    private fun execute(url: HttpUrl, apiKey: String): String {
        val reqBuilder = Request.Builder().url(url).get()
        if (isBearerToken(apiKey)) {
            reqBuilder.header("Authorization", "Bearer ${apiKey.trim()}")
        }
        client.newCall(reqBuilder.build()).execute().use { response ->
            if (!response.isSuccessful) {
                error("TMDB HTTP ${response.code}: ${response.message}")
            }
            return response.body?.string() ?: error("Empty TMDB response")
        }
    }
}
