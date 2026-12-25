package com.index.app.data.remote

import com.index.app.domain.model.BookSearchResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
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
                "key,title,author_name,first_publish_year,isbn,cover_i,number_of_pages_median,ratings_average,subject",
            )
            .build()

        val body = execute(url.toString())
        val docs = json.parseToJsonElement(body).objOrNull()?.get("docs").arrOrNull() ?: JsonArray(emptyList())
        return docs.mapNotNull { elem ->
            val obj = elem.objOrNull() ?: return@mapNotNull null
            val title = obj["title"].strOrNull()?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val author = obj["author_name"].arrOrNull()?.firstOrNull().strOrNull().orEmpty()
            val isbns = obj["isbn"].arrOrNull()?.mapNotNull { it.strOrNull() }.orEmpty()
            val isbn13 = isbns.firstOrNull { it.length == 13 && it.startsWith("97") }
                ?: isbns.firstOrNull { it.length == 13 }
            val coverId = obj["cover_i"].intOrNullSafe()
            val coverUrl = coverId?.let { "https://covers.openlibrary.org/b/id/$it-M.jpg" }
            val pages = obj["number_of_pages_median"].intOrNullSafe()?.takeIf { it > 0 }
            val year = obj["first_publish_year"].intOrNullSafe()?.toString()
            val rating = obj["ratings_average"].doubleOrNullSafe()?.takeIf { it > 0.0 }
            val genres = obj["subject"].arrOrNull().orEmpty()
                .mapNotNull { it.strOrNull()?.trim()?.takeIf { s -> s.isNotEmpty() } }
                .distinct()
                .take(5)

            BookSearchResult(
                title = title,
                author = author,
                isbn13 = isbn13,
                coverUrl = coverUrl,
                pageCount = pages,
                releaseDate = year,
                communityRating = rating,
                communityRatingSource = if (rating != null) "Open Library" else null,
                openLibraryKey = obj["key"].strOrNull(),
                genres = genres,
            )
        }
    }

    private fun searchGoogleBooks(query: String): List<BookSearchResult> {
        val url = "https://www.googleapis.com/books/v1/volumes".toHttpUrl().newBuilder()
            .addQueryParameter("q", query)
            .addQueryParameter("maxResults", "12")
            .build()

        val body = execute(url.toString())
        val items = json.parseToJsonElement(body).objOrNull()?.get("items").arrOrNull() ?: JsonArray(emptyList())
        return items.mapNotNull { elem ->
            val info = elem.objOrNull()?.get("volumeInfo").objOrNull() ?: return@mapNotNull null
            val title = info["title"].strOrNull()?.takeIf { it.isNotBlank() }
                ?: return@mapNotNull null
            val author = info["authors"].arrOrNull()?.firstOrNull().strOrNull().orEmpty()
            val isbn13 = info["industryIdentifiers"].arrOrNull()
                ?.firstOrNull { it.objOrNull()?.get("type").strOrNull() == "ISBN_13" }
                .objOrNull()?.get("identifier").strOrNull()
            val thumbnail = info["imageLinks"].objOrNull()?.get("thumbnail").strOrNull()
                ?.replace("http://", "https://")
            val rating = info["averageRating"].doubleOrNullSafe()?.takeIf { it > 0.0 }
            val synopsis = info["description"].strOrNull()?.trim()?.takeIf { it.isNotEmpty() }
            val genres = info["categories"].arrOrNull().orEmpty()
                .mapNotNull { it.strOrNull()?.trim()?.takeIf { g -> g.isNotEmpty() } }
                .distinct()
                .take(5)

            BookSearchResult(
                title = title,
                author = author,
                isbn13 = isbn13,
                coverUrl = thumbnail,
                pageCount = info["pageCount"].intOrNullSafe()?.takeIf { it > 0 },
                releaseDate = info["publishedDate"].strOrNull(),
                communityRating = rating,
                communityRatingSource = if (rating != null) "Google Books" else null,
                synopsis = synopsis,
                genres = genres,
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
