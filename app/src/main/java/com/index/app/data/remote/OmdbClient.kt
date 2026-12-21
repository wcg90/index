package com.index.app.data.remote

import com.index.app.data.local.WatchItemEntity
import com.index.app.domain.model.OmdbRatings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.time.Year

class OmdbClient(
    private val client: OkHttpClient = HttpClientFactory.okHttpClient,
    private val json: Json = HttpClientFactory.json,
) {
    suspend fun fetchRatings(apiKey: String, imdbId: String): Result<OmdbRatings> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanKey = apiKey.trim()
            val cleanImdb = imdbId.trim()
            require(cleanKey.isNotBlank()) { "OMDb API key is missing" }
            require(cleanImdb.isNotBlank()) { "IMDb ID is missing" }

            val url = "https://www.omdbapi.com/".toHttpUrl().newBuilder()
                .addQueryParameter("apikey", cleanKey)
                .addQueryParameter("i", cleanImdb)
                .build()

            val request = Request.Builder().url(url).get().build()
            val body = client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    error("OMDb HTTP ${response.code}: ${response.message}")
                }
                response.body?.string() ?: error("Empty OMDb response")
            }

            val obj = json.parseToJsonElement(body).objOrNull() ?: return@runCatching OmdbRatings()
            if (obj["Response"].strOrNull() == "False") {
                return@runCatching OmdbRatings()
            }

            val imdbScore = obj["imdbRating"].strOrNull()
                ?.takeIf { it != "N/A" }
                ?.toDoubleOrNull()
            val metacriticScore = obj["Metascore"].strOrNull()
                ?.takeIf { it != "N/A" }
                ?.toIntOrNull()
            val rtScore = obj["Ratings"].arrOrNull()
                ?.firstOrNull {
                    it.objOrNull()?.get("Source").strOrNull() == "Rotten Tomatoes"
                }
                .objOrNull()?.get("Value").strOrNull()
                ?.removeSuffix("%")
                ?.toIntOrNull()

            OmdbRatings(
                rtScore = rtScore,
                imdbScore = imdbScore,
                metacriticScore = metacriticScore,
            )
        }
    }

    companion object {
        private const val ONE_DAY_MS = 24L * 60L * 60L * 1000L
        private const val SEVEN_DAYS_MS = 7L * ONE_DAY_MS

        /**
         * Protect OMDb's 1,000 requests/day free tier by caching older titles indefinitely
         * once populated, and only refreshing newly released titles every 7 days.
         */
        fun shouldRefreshOmdb(
            item: WatchItemEntity,
            nowEpochMs: Long = System.currentTimeMillis(),
            currentYear: Int = Year.now().value,
        ): Boolean {
            if (item.imdbId.isNullOrBlank()) return false
            val hasAnyScore = item.rtScore != null || item.imdbScore != null || item.metacriticScore != null
            if (!hasAnyScore) return true

            val isRecentRelease = item.releaseYear != null && item.releaseYear >= currentYear - 1
            if (!isRecentRelease) return false

            val lastUpdated = item.metadataUpdatedAtEpochMs ?: 0L
            return (nowEpochMs - lastUpdated) >= SEVEN_DAYS_MS
        }
    }
}
