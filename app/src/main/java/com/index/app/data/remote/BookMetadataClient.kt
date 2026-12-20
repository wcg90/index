package com.index.app.data.remote

import com.index.app.domain.model.BookSearchResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request

/**
 * Free fallback book search using Open Library Search API and Google Books API.
 * Used when no Hardcover Personal Access Token is configured (or as fallback).
 */
class BookMetadataClient(
    private val client: OkHttpClient = HttpClientFactory.okHttpClient,
    private val json: Json = HttpClientFactory.json,
) {
    suspend fun searchBooks(query: String): Result<List<BookSearchResult>> = withContext(Dispatchers.IO) {
        runCatching {
            val trimmed = query.trim()
            if (trimmed.isEmpty()) return@runCatching emptyList()

            val openLibrary = runCatching { searchOpenLibrary(trimmed) }.getOrDefault(emptyList())
            if (openLibrary.size >= 5) {
                return@runCatching openLibrary
            }

            val googleBooks = runCatching { searchGoogleBooks(trimmed) }.getOrDefault(emptyList())
            val merged = (openLibrary + googleBooks).distinctBy { result ->
                result.isbn13?.takeIf { it.isNotBlank() }
                    ?: "${result.title.lowercase().trim()}|${result.author.lowercase().trim()}"
            }
            merged
        }
    }

    private fun searchOpenLibrary(query: String): List<BookSearchResult> {
        val url = "https://openlibrary.org/search.json".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("limit", "12")
            .addQueryParameter(
                "fields",
                "key,title,author_name,first_publish_year,isbn,cover_i,number_of_pages_median,ratings_average",
            )
            .build()

        val body = execute(url.toString())
        val docs = json.parseToJsonElement(body).jsonObject["docs"]?.jsonArray ?: JsonArray(emptyList())
        return docs.mapNotNull { elem ->
            val obj = elem.jsonObject
            val title = obj["title"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val author = obj["author_name"]?.jsonArray?.firstOrNull()?.jsonPrimitive?.contentOrNull.orEmpty()
            val isbns = obj["isbn"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
            val isbn13 = isbns.firstOrNull { it.length == 13 && it.startsWith("97") }
                ?: isbns.firstOrNull { it.length == 13 }
            val coverId = obj["cover_i"]?.jsonPrimitive?.intOrNull
            val coverUrl = coverId?.let { "https://covers.openlibrary.org/b/id/$it-M.jpg" }
            val pages = obj["number_of_pages_median"]?.jsonPrimitive?.intOrNull?.takeIf { it > 0 }
            val year = obj["first_publish_year"]?.jsonPrimitive?.intOrNull?.toString()
            val rating = obj["ratings_average"]?.jsonPrimitive?.doubleOrNull?.takeIf { it > 0.0 }

            BookSearchResult(
                title = title,
                author = author,
                isbn13 = isbn13,
                coverUrl = coverUrl,
                pageCount = pages,
                releaseDate = year,
                communityRating = rating,
                communityRatingSource = if (rating != null) "Open Library" else null,
                openLibraryKey = obj["key"]?.jsonPrimitive?.contentOrNull,
            )
        }
    }

    private fun searchGoogleBooks(query: String): List<BookSearchResult> {
        val url = "https://www.googleapis.com/books/v1/volumes".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("maxResults", "12")
            .build()

        val body = execute(url.toString())
        val items = json.parseToJsonElement(body).jsonObject["items"]?.jsonArray ?: JsonArray(emptyList())
        return items.mapNotNull { elem ->
            val info = elem.jsonObject["volumeInfo"]?.jsonObject ?: return@mapNotNull null
            val title = info["title"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val author = info["authors"]?.jsonArray?.firstOrNull()?.jsonPrimitive?.contentOrNull.orEmpty()
            val isbn13 = info["industryIdentifiers"]?.jsonArray
                ?.firstOrNull { it.jsonObject["type"]?.jsonPrimitive?.contentOrNull == "ISBN_13" }
                ?.jsonObject?.get("identifier")?.jsonPrimitive?.contentOrNull
            val thumbnail = info["imageLinks"]?.jsonObject?.get("thumbnail")?.jsonPrimitive?.contentOrNull
                ?.replace("http://", "https://")
            val rating = info["averageRating"]?.jsonPrimitive?.doubleOrNull?.takeIf { it > 0.0 }

            BookSearchResult(
                title = title,
                author = author,
                isbn13 = isbn13,
                coverUrl = thumbnail,
                pageCount = info["pageCount"]?.jsonPrimitive?.intOrNull?.takeIf { it > 0 },
                releaseDate = info["publishedDate"]?.jsonPrimitive?.contentOrNull,
                communityRating = rating,
                communityRatingSource = if (rating != null) "Google Books" else null,
            )
        }
    }

    private fun execute(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "IndexAndroid/1.0")
            .get()
            .build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                error("HTTP ${response.code}: ${response.message}")
            }
            return response.body?.string() ?: error("Empty response")
        }
    }
}
