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
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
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
            val root = json.parseToJsonElement(body).jsonObject
            val results = root["results"]?.jsonArray ?: JsonArray(emptyList())
            results.mapNotNull { elem ->
                val obj = elem.jsonObject
                val mediaType = when (obj["media_type"]?.jsonPrimitive?.contentOrNull) {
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
            val root = json.parseToJsonElement(body).jsonObject
            val results = root["results"]?.jsonArray ?: JsonArray(emptyList())
            results.mapNotNull { parseSearchResult(it.jsonObject, mediaType) }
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

                val root = json.parseToJsonElement(execute(url, apiKey)).jsonObject
                val movieResult = root["movie_results"]?.jsonArray?.firstOrNull()?.jsonObject
                if (movieResult != null) {
                    return@runCatching parseSearchResult(movieResult, MediaType.MOVIE)
                }
                val tvResult = root["tv_results"]?.jsonArray?.firstOrNull()?.jsonObject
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
                .addQueryParameter("append_to_response", "external_ids,watch/providers,release_dates")
                .addQueryParameter("language", "en-US")
                .applyAuthParam(apiKey)
                .build()

            val obj = json.parseToJsonElement(execute(url, apiKey)).jsonObject
            val title = obj["title"]?.jsonPrimitive?.contentOrNull ?: ""
            val releaseDate = obj["release_date"]?.jsonPrimitive?.contentOrNull
            val releaseYear = releaseDate?.take(4)?.toIntOrNull()
            val posterPath = obj["poster_path"]?.jsonPrimitive?.contentOrNull
            val runtime = obj["runtime"]?.jsonPrimitive?.intOrNull?.takeIf { it > 0 }
            val imdbId = obj["imdb_id"]?.jsonPrimitive?.contentOrNull
                ?: obj["external_ids"]?.jsonObject?.get("imdb_id")?.jsonPrimitive?.contentOrNull
            val providers = parseUsFlatrateProviders(obj)
            val inTheaters = detectInTheaters(obj, releaseDate)

            val nextRelease = releaseDate?.take(10)?.takeIf { dateStr ->
                runCatching { LocalDate.parse(dateStr).isAfter(LocalDate.now()) }.getOrDefault(false)
            }

            WatchMetadataDetail(
                tmdbId = tmdbId,
                imdbId = imdbId?.takeIf { it.isNotBlank() },
                mediaType = MediaType.MOVIE,
                title = title,
                releaseYear = releaseYear,
                posterUrl = posterPath?.takeIf { it.isNotBlank() }?.let { "$posterBase$it" },
                runtimeMinutes = runtime,
                showStatus = obj["status"]?.jsonPrimitive?.contentOrNull,
                streamingProviders = providers,
                inTheaters = inTheaters,
                nextReleaseDate = nextRelease,
            )
        }
    }

    suspend fun getTvDetails(apiKey: String, tmdbId: Int): Result<WatchMetadataDetail> = withContext(Dispatchers.IO) {
        runCatching {
            require(apiKey.isNotBlank()) { "TMDB API key is missing" }
            val url = "$baseUrl/tv/$tmdbId".toHttpUrl().newBuilder()
                .addQueryParameter("append_to_response", "external_ids,watch/providers")
                .addQueryParameter("language", "en-US")
                .applyAuthParam(apiKey)
                .build()

            val obj = json.parseToJsonElement(execute(url, apiKey)).jsonObject
            val title = obj["name"]?.jsonPrimitive?.contentOrNull ?: ""
            val firstAir = obj["first_air_date"]?.jsonPrimitive?.contentOrNull
            val releaseYear = firstAir?.take(4)?.toIntOrNull()
            val posterPath = obj["poster_path"]?.jsonPrimitive?.contentOrNull
            val episodeRuntime = obj["episode_run_time"]?.jsonArray?.firstOrNull()?.jsonPrimitive?.intOrNull
                ?.takeIf { it > 0 }
            val seasons = obj["number_of_seasons"]?.jsonPrimitive?.intOrNull
            val imdbId = obj["external_ids"]?.jsonObject?.get("imdb_id")?.jsonPrimitive?.contentOrNull
            val providers = parseUsFlatrateProviders(obj)

            val nextAirDate = obj["next_episode_to_air"]?.jsonObject
                ?.get("air_date")?.jsonPrimitive?.contentOrNull
                ?.takeIf { it.isNotBlank() }

            WatchMetadataDetail(
                tmdbId = tmdbId,
                imdbId = imdbId?.takeIf { it.isNotBlank() },
                mediaType = MediaType.TV,
                title = title,
                releaseYear = releaseYear,
                posterUrl = posterPath?.takeIf { it.isNotBlank() }?.let { "$posterBase$it" },
                runtimeMinutes = episodeRuntime,
                seasonCount = seasons,
                showStatus = obj["status"]?.jsonPrimitive?.contentOrNull,
                streamingProviders = providers,
                inTheaters = false,
                nextReleaseDate = nextAirDate,
            )
        }
    }

    private fun parseSearchResult(obj: JsonObject, mediaType: MediaType): WatchSearchResult? {
        val id = obj["id"]?.jsonPrimitive?.intOrNull ?: return null
        val title = if (mediaType == MediaType.MOVIE) {
            obj["title"]?.jsonPrimitive?.contentOrNull
        } else {
            obj["name"]?.jsonPrimitive?.contentOrNull
        } ?: return null
        val dateStr = if (mediaType == MediaType.MOVIE) {
            obj["release_date"]?.jsonPrimitive?.contentOrNull
        } else {
            obj["first_air_date"]?.jsonPrimitive?.contentOrNull
        }
        val posterPath = obj["poster_path"]?.jsonPrimitive?.contentOrNull
        return WatchSearchResult(
            tmdbId = id,
            mediaType = mediaType,
            title = title,
            releaseYear = dateStr?.take(4)?.toIntOrNull(),
            posterUrl = posterPath?.takeIf { it.isNotBlank() }?.let { "$posterBase$it" },
            overview = obj["overview"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() },
            voteAverage = obj["vote_average"]?.jsonPrimitive?.doubleOrNull?.takeIf { it > 0.0 },
        )
    }

    private fun parseUsFlatrateProviders(root: JsonObject): List<StreamingProvider> {
        val usObj = root["watch/providers"]?.jsonObject
            ?.get("results")?.jsonObject
            ?.get("US")?.jsonObject
            ?: return emptyList()
        val flatrate = usObj["flatrate"]?.jsonArray ?: return emptyList()
        return flatrate.mapNotNull { elem ->
            val obj = elem.jsonObject
            val id = obj["provider_id"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
            val name = obj["provider_name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            StreamingProvider(
                providerId = id,
                providerName = name,
                logoPath = obj["logo_path"]?.jsonPrimitive?.contentOrNull,
            )
        }.distinctBy { it.providerId }
    }

    private fun detectInTheaters(root: JsonObject, releaseDateStr: String?): Boolean {
        val now = LocalDate.now()
        val windowStart = now.minusDays(75)
        val windowEnd = now.plusDays(14)

        val usDates = root["release_dates"]?.jsonObject
            ?.get("results")?.jsonArray
            ?.firstOrNull { it.jsonObject["iso_3166_1"]?.jsonPrimitive?.contentOrNull == "US" }
            ?.jsonObject?.get("release_dates")?.jsonArray

        if (usDates != null) {
            val hasRecentTheatrical = usDates.any { elem ->
                val obj = elem.jsonObject
                val type = obj["type"]?.jsonPrimitive?.intOrNull ?: 0
                if (type != 2 && type != 3) return@any false
                val date = obj["release_date"]?.jsonPrimitive?.contentOrNull?.take(10)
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
