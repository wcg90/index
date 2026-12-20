package com.index.app.data.remote

import com.index.app.domain.model.LibraryAvailability
import com.index.app.domain.model.OverDriveFormatAvailability
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.Locale

object LibbyLinks {
    fun titleUrl(libraryKey: String, overdriveId: String): String =
        "https://libbyapp.com/library/${libraryKey.trim()}/everything/page-1/${overdriveId.trim()}"
}

/**
 * Queries OverDrive's public unauthenticated Thunder API:
 * `https://thunder.api.overdrive.com/v2/libraries/{libraryKey}/media?query=...`
 */
class OverDriveClient(
    private val client: OkHttpClient = HttpClientFactory.okHttpClient,
    private val json: Json = HttpClientFactory.json,
) {
    suspend fun checkAvailability(
        libraryKey: String,
        title: String,
        author: String = "",
        isbn13: String? = null,
        nowEpochMs: Long = System.currentTimeMillis(),
    ): Result<LibraryAvailability> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanLib = libraryKey.trim().lowercase(Locale.ROOT)
            require(cleanLib.isNotBlank()) { "Library key is blank" }

            // Try ISBN-13 query first if available, then fall back to title (+ author)
            if (!isbn13.isNullOrBlank()) {
                val isbnBody = fetchThunderMedia(cleanLib, isbn13.trim())
                val parsed = parseThunderResponse(
                    jsonBody = isbnBody,
                    libraryKey = cleanLib,
                    targetIsbn13 = isbn13,
                    targetTitle = title,
                    targetAuthor = author,
                    nowEpochMs = nowEpochMs,
                    json = json,
                )
                if (parsed.ebook != null || parsed.audiobook != null) {
                    return@runCatching parsed
                }
            }

            val textQuery = listOf(title.trim(), author.trim()).filter { it.isNotEmpty() }.joinToString(" ")
            val body = fetchThunderMedia(cleanLib, textQuery)
            parseThunderResponse(
                jsonBody = body,
                libraryKey = cleanLib,
                targetIsbn13 = isbn13,
                targetTitle = title,
                targetAuthor = author,
                nowEpochMs = nowEpochMs,
                json = json,
            )
        }
    }

    private fun fetchThunderMedia(libraryKey: String, query: String): String {
        val url = "https://thunder.api.overdrive.com/v2/libraries/$libraryKey/media"
            .toHttpUrl()
            .newBuilder()
            .addQueryParameter("query", query)
            .addQueryParameter("perPage", "15")
            .build()

        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "IndexAndroid/1.0")
            .header("Accept", "application/json")
            .get()
            .build()

        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                error("OverDrive HTTP ${response.code}: ${response.message}")
            }
            return response.body?.string() ?: error("Empty OverDrive response")
        }
    }

    companion object {
        const val CACHE_TTL_MS: Long = 24L * 60L * 60L * 1000L
        const val THROTTLE_DELAY_MS: Long = 350L

        fun isCacheFresh(checkedAtEpochMs: Long?, nowEpochMs: Long = System.currentTimeMillis()): Boolean =
            checkedAtEpochMs != null && (nowEpochMs - checkedAtEpochMs) < CACHE_TTL_MS

        fun parseThunderResponse(
            jsonBody: String,
            libraryKey: String,
            targetIsbn13: String?,
            targetTitle: String,
            targetAuthor: String,
            nowEpochMs: Long = System.currentTimeMillis(),
            json: Json = HttpClientFactory.json,
        ): LibraryAvailability {
            val root = json.parseToJsonElement(jsonBody).jsonObject
            val items = root["items"]?.jsonArray ?: JsonArray(emptyList())
            if (items.isEmpty()) {
                return LibraryAvailability(libraryKey = libraryKey, checkedAtEpochMs = nowEpochMs)
            }

            val cleanIsbn = targetIsbn13?.filter { it.isDigit() }?.takeIf { it.isNotEmpty() }
            val normTitle = normalize(targetTitle)
            val normAuthor = normalize(targetAuthor)

            val matchedItems = items.map { it.jsonObject }.filter { item ->
                if (cleanIsbn != null && itemHasIsbn(item, cleanIsbn)) {
                    true
                } else {
                    val itemTitle = normalize(item["title"]?.jsonPrimitive?.contentOrNull.orEmpty())
                    val itemCreator = normalize(item["firstCreatorName"]?.jsonPrimitive?.contentOrNull.orEmpty())
                    val titleMatches = itemTitle == normTitle ||
                        (normTitle.length >= 4 && itemTitle.startsWith(normTitle))
                    val authorMatches = normAuthor.isEmpty() ||
                        itemCreator.isEmpty() ||
                        itemCreator.contains(normAuthor) ||
                        normAuthor.contains(itemCreator.substringBeforeLast(' '))
                    titleMatches && authorMatches
                }
            }

            var bestEbook: OverDriveFormatAvailability? = null
            var bestAudio: OverDriveFormatAvailability? = null

            for (item in matchedItems) {
                val id = item["id"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() } ?: continue
                val typeId = item["type"]?.jsonObject?.get("id")?.jsonPrimitive?.contentOrNull
                    ?.lowercase(Locale.ROOT)
                val availableCopies = item["availableCopies"]?.jsonPrimitive?.intOrNull ?: 0
                val ownedCopies = item["ownedCopies"]?.jsonPrimitive?.intOrNull ?: 0
                val holdsCount = item["holdsCount"]?.jsonPrimitive?.intOrNull ?: 0
                val isAvailable = item["isAvailable"]?.jsonPrimitive?.booleanOrNull ?: (availableCopies > 0)
                val waitDays = item["estimatedWaitDays"]?.jsonPrimitive?.intOrNull

                val parsed = OverDriveFormatAvailability(
                    overdriveId = id,
                    isAvailable = isAvailable,
                    availableCopies = availableCopies,
                    ownedCopies = ownedCopies,
                    holdsCount = holdsCount,
                    estimatedWaitDays = waitDays,
                )

                when (typeId) {
                    "ebook" -> bestEbook = pickBetter(bestEbook, parsed)
                    "audiobook" -> bestAudio = pickBetter(bestAudio, parsed)
                }
            }

            return LibraryAvailability(
                libraryKey = libraryKey,
                ebook = bestEbook,
                audiobook = bestAudio,
                checkedAtEpochMs = nowEpochMs,
            )
        }

        fun formatStatusSummary(availability: LibraryAvailability): String {
            val parts = mutableListOf<String>()
            availability.ebook?.let { parts.add("eBook: ${formatOne(it)}") }
            availability.audiobook?.let { parts.add("Audio: ${formatOne(it)}") }
            return if (parts.isEmpty()) "Not in catalog" else parts.joinToString(" · ")
        }

        private fun formatOne(fmt: OverDriveFormatAvailability): String = when {
            fmt.isAvailable -> "Available (${fmt.availableCopies.coerceAtLeast(1)})"
            fmt.estimatedWaitDays != null -> "${fmt.holdsCount} holds (~${fmt.estimatedWaitDays}d)"
            fmt.holdsCount > 0 -> "${fmt.holdsCount} holds"
            fmt.ownedCopies > 0 -> "Checked out"
            else -> "Unavailable"
        }

        private fun pickBetter(
            current: OverDriveFormatAvailability?,
            candidate: OverDriveFormatAvailability,
        ): OverDriveFormatAvailability {
            if (current == null) return candidate
            if (!current.isAvailable && candidate.isAvailable) return candidate
            if (current.isAvailable == candidate.isAvailable &&
                candidate.availableCopies > current.availableCopies
            ) {
                return candidate
            }
            return current
        }

        private fun itemHasIsbn(item: JsonObject, cleanIsbn: String): Boolean {
            val topIsbn = item["isbn"]?.jsonPrimitive?.contentOrNull?.filter { it.isDigit() }
            if (topIsbn == cleanIsbn) return true
            val formats = item["formats"]?.jsonArray ?: return false
            return formats.any { fmt ->
                val identifiers = fmt.jsonObject["identifiers"]?.jsonArray ?: return@any false
                identifiers.any { idObj ->
                    val valClean = idObj.jsonObject["value"]?.jsonPrimitive?.contentOrNull?.filter { it.isDigit() }
                    valClean == cleanIsbn
                }
            }
        }

        private fun normalize(value: String): String =
            value.lowercase(Locale.ROOT)
                .replace(Regex("""[^a-z0-9\s]"""), " ")
                .replace(Regex("""\s+"""), " ")
                .trim()
    }
}
