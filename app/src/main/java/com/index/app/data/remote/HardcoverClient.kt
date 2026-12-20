package com.index.app.data.remote

import com.index.app.data.preferences.SettingsRepository
import com.index.app.domain.model.BookSearchResult
import com.index.app.domain.model.BookShelf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

data class HardcoverUserBook(
    val userBookId: String,
    val bookId: Int,
    val slug: String? = null,
    val title: String,
    val author: String = "",
    val statusId: Int,
    val rating: Double? = null,
    val coverUrl: String? = null,
    val pages: Int? = null,
    val releaseYear: String? = null,
) {
    fun toShelf(): BookShelf = when (statusId) {
        2 -> BookShelf.READING
        3 -> BookShelf.FINISHED
        5 -> BookShelf.DNF
        else -> BookShelf.BACKLOG
    }
}

data class HardcoverReleaseInfo(
    val title: String,
    val releaseDate: String?,
    val slug: String? = null,
)

class HardcoverClient(
    private val client: OkHttpClient = HttpClientFactory.okHttpClient,
    private val json: Json = HttpClientFactory.json,
) {
    private val endpoint = "https://api.hardcover.app/v1/graphql"
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    suspend fun searchBooks(rawToken: String, query: String): Result<List<BookSearchResult>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val token = normalizeToken(rawToken)
                require(token.isNotBlank()) { "Hardcover token is missing" }
                val trimmed = query.trim()
                if (trimmed.isEmpty()) return@runCatching emptyList()

                val gql = """
                    query SearchBooks(${'$'}query: String!) {
                      search(query: ${'$'}query, query_type: "Book", per_page: 12, page: 1) {
                        results
                      }
                    }
                """.trimIndent()
                val variables = buildJsonObject { put("query", trimmed) }
                val root = executeGraphQl(token, gql, variables)
                val resultsObj = root["data"]?.jsonObject
                    ?.get("search")?.jsonObject
                    ?.get("results")

                val hits: JsonArray = when (resultsObj) {
                    is JsonObject -> resultsObj["hits"]?.jsonArray ?: JsonArray(emptyList())
                    is JsonPrimitive -> runCatching {
                        json.parseToJsonElement(resultsObj.content).jsonObject["hits"]?.jsonArray
                    }.getOrNull() ?: JsonArray(emptyList())
                    else -> JsonArray(emptyList())
                }

                hits.mapNotNull { elem ->
                    val doc = elem.jsonObject["document"]?.jsonObject ?: return@mapNotNull null
                    val title = doc["title"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                        ?: return@mapNotNull null
                    val author = doc["author_names"]?.jsonArray?.firstOrNull()?.jsonPrimitive?.contentOrNull
                        ?: doc["cached_contributors"]?.jsonArray?.firstOrNull()?.jsonObject
                            ?.get("author")?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull
                        ?: ""
                    val id = doc["id"]?.jsonPrimitive?.contentOrNull
                    val slug = doc["slug"]?.jsonPrimitive?.contentOrNull
                    val isbn13 = doc["isbns"]?.jsonArray
                        ?.mapNotNull { it.jsonPrimitive.contentOrNull }
                        ?.firstOrNull { it.length == 13 }
                    val coverUrl = doc["image"]?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull
                        ?: doc["cover_url"]?.jsonPrimitive?.contentOrNull
                    val pages = doc["pages"]?.jsonPrimitive?.intOrNull?.takeIf { it > 0 }
                    val releaseDate = doc["release_date"]?.jsonPrimitive?.contentOrNull
                        ?: doc["release_year"]?.jsonPrimitive?.intOrNull?.toString()
                    val rating = doc["rating"]?.jsonPrimitive?.doubleOrNull?.takeIf { it > 0.0 }
                    val featuredSeries = doc["featured_series"]?.jsonObject
                    val seriesName = featuredSeries?.get("series")?.jsonObject
                        ?.get("name")?.jsonPrimitive?.contentOrNull
                    val seriesPosition = featuredSeries?.get("position")?.jsonPrimitive?.doubleOrNull

                    BookSearchResult(
                        title = title,
                        author = author,
                        isbn13 = isbn13,
                        coverUrl = coverUrl,
                        pageCount = pages,
                        releaseDate = releaseDate,
                        seriesName = seriesName,
                        seriesPosition = seriesPosition,
                        communityRating = rating,
                        communityRatingSource = if (rating != null) "Hardcover" else null,
                        hardcoverId = id,
                        hardcoverSlug = slug,
                    )
                }
            }
        }

    suspend fun fetchUserBooks(rawToken: String): Result<List<HardcoverUserBook>> =
        withContext(Dispatchers.IO) {
            runCatching {
                val token = normalizeToken(rawToken)
                require(token.isNotBlank()) { "Hardcover token is missing" }
                val gql = """
                    query MyUserBooks {
                      me {
                        user_books(limit: 250) {
                          id
                          book_id
                          status_id
                          rating
                          book {
                            title
                            slug
                            pages
                            release_year
                            image { url }
                            contributions(limit: 1) {
                              author { name }
                            }
                          }
                        }
                      }
                    }
                """.trimIndent()
                val root = executeGraphQl(token, gql, JsonObject(emptyMap()))
                val me = root["data"]?.jsonObject?.get("me")?.jsonArray?.firstOrNull()?.jsonObject
                    ?: return@runCatching emptyList()
                val userBooks = me["user_books"]?.jsonArray ?: return@runCatching emptyList()
                userBooks.mapNotNull { elem ->
                    val obj = elem.jsonObject
                    val ubId = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
                    val bookId = obj["book_id"]?.jsonPrimitive?.intOrNull ?: return@mapNotNull null
                    val statusId = obj["status_id"]?.jsonPrimitive?.intOrNull ?: 1
                    val bookObj = obj["book"]?.jsonObject ?: return@mapNotNull null
                    val title = bookObj["title"]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                        ?: return@mapNotNull null
                    val author = bookObj["contributions"]?.jsonArray?.firstOrNull()?.jsonObject
                        ?.get("author")?.jsonObject?.get("name")?.jsonPrimitive?.contentOrNull.orEmpty()
                    HardcoverUserBook(
                        userBookId = ubId,
                        bookId = bookId,
                        slug = bookObj["slug"]?.jsonPrimitive?.contentOrNull,
                        title = title,
                        author = author,
                        statusId = statusId,
                        rating = obj["rating"]?.jsonPrimitive?.doubleOrNull?.takeIf { it > 0.0 },
                        coverUrl = bookObj["image"]?.jsonObject?.get("url")?.jsonPrimitive?.contentOrNull,
                        pages = bookObj["pages"]?.jsonPrimitive?.intOrNull,
                        releaseYear = bookObj["release_year"]?.jsonPrimitive?.intOrNull?.toString(),
                    )
                }
            }
        }

    suspend fun upsertUserBook(
        rawToken: String,
        bookId: Int,
        shelf: BookShelf,
        rating: Double?,
    ): Result<String?> = withContext(Dispatchers.IO) {
        runCatching {
            val token = normalizeToken(rawToken)
            require(token.isNotBlank()) { "Hardcover token is missing" }
            val statusId = shelfToStatusId(shelf)
            val gql = """
                mutation UpsertUserBook(${'$'}bookId: Int!, ${'$'}statusId: Int!, ${'$'}rating: numeric) {
                  insert_user_book(object: { book_id: ${'$'}bookId, status_id: ${'$'}statusId, rating: ${'$'}rating }) {
                    id
                  }
                }
            """.trimIndent()
            val variables = buildJsonObject {
                put("bookId", bookId)
                put("statusId", statusId)
                if (rating != null && rating > 0.0) put("rating", rating)
            }
            val root = executeGraphQl(token, gql, variables)
            root["data"]?.jsonObject
                ?.get("insert_user_book")?.jsonObject
                ?.get("id")?.jsonPrimitive?.contentOrNull
        }
    }

    suspend fun fetchAuthorLatestRelease(rawToken: String, authorName: String): Result<HardcoverReleaseInfo?> =
        withContext(Dispatchers.IO) {
            runCatching {
                val token = normalizeToken(rawToken)
                if (token.isBlank() || authorName.isBlank()) return@runCatching null
                val gql = """
                    query AuthorLatest(${'$'}name: String!) {
                      books(
                        where: { contributions: { author: { name: { _ilike: ${'$'}name } } }, release_date: { _is_null: false } }
                        order_by: { release_date: desc }
                        limit: 1
                      ) {
                        title
                        slug
                        release_date
                      }
                    }
                """.trimIndent()
                val variables = buildJsonObject { put("name", authorName.trim()) }
                val root = executeGraphQl(token, gql, variables)
                val first = root["data"]?.jsonObject?.get("books")?.jsonArray?.firstOrNull()?.jsonObject
                    ?: return@runCatching null
                val title = first["title"]?.jsonPrimitive?.contentOrNull ?: return@runCatching null
                HardcoverReleaseInfo(
                    title = title,
                    releaseDate = first["release_date"]?.jsonPrimitive?.contentOrNull,
                    slug = first["slug"]?.jsonPrimitive?.contentOrNull,
                )
            }
        }

    private fun executeGraphQl(token: String, query: String, variables: JsonObject): JsonObject {
        val payload = buildJsonObject {
            put("query", query)
            put("variables", variables)
        }.toString()

        val request = Request.Builder()
            .url(endpoint)
            .header("Authorization", "Bearer $token")
            .header("Content-Type", "application/json")
            .post(payload.toRequestBody(jsonMediaType))
            .build()

        client.newCall(request).execute().use { response ->
            val body = response.body?.string().orEmpty()
            if (!response.isSuccessful) {
                error("Hardcover HTTP ${response.code}: ${response.message}")
            }
            val parsed = json.parseToJsonElement(body).jsonObject
            val errors = parsed["errors"]?.jsonArray
            if (errors != null && errors.isNotEmpty()) {
                val firstMsg = errors.first().jsonObject["message"]?.jsonPrimitive?.contentOrNull
                    ?: "GraphQL error"
                error("Hardcover error: $firstMsg")
            }
            return parsed
        }
    }

    companion object {
        fun normalizeToken(raw: String): String = SettingsRepository.stripBearerPrefix(raw)

        fun shelfToStatusId(shelf: BookShelf): Int = when (shelf) {
            BookShelf.BACKLOG, BookShelf.UP_NEXT -> 1
            BookShelf.READING -> 2
            BookShelf.FINISHED -> 3
            BookShelf.DNF -> 5
        }
    }
}
