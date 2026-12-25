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
                parseSearchResponse(root, json)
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
                            contributions(limit: 5) {
                              contribution
                              author { name }
                            }
                          }
                        }
                      }
                    }
                """.trimIndent()
                val root = executeGraphQl(token, gql, JsonObject(emptyMap()))
                parseUserBooksResponse(root)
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
            root["data"].objOrNull()
                ?.get("insert_user_book").objOrNull()
                ?.get("id").strOrNull()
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
                val first = root["data"].objOrNull()?.get("books").arrOrNull()?.firstOrNull().objOrNull()
                    ?: return@runCatching null
                val title = first["title"].strOrNull() ?: return@runCatching null
                HardcoverReleaseInfo(
                    title = title,
                    releaseDate = first["release_date"].strOrNull(),
                    slug = first["slug"].strOrNull(),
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
            val parsed = json.parseToJsonElement(body).objOrNull()
                ?: error("Hardcover returned unexpected response format.")
            val errors = parsed["errors"].arrOrNull()
            if (errors != null && errors.isNotEmpty()) {
                val firstMsg = errors.first().objOrNull()?.get("message").strOrNull()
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

        fun parseSearchResponse(body: String, json: Json = HttpClientFactory.json): List<BookSearchResult> {
            val root = json.parseToJsonElement(body).objOrNull() ?: return emptyList()
            return parseSearchResponse(root, json)
        }

        fun parseSearchResponse(root: JsonObject, json: Json = HttpClientFactory.json): List<BookSearchResult> {
            val resultsElem = root["data"].objOrNull()
                ?.get("search").objOrNull()
                ?.get("results")

            val hits: JsonArray = when (resultsElem) {
                is JsonObject -> resultsElem["hits"].arrOrNull() ?: JsonArray(emptyList())
                is JsonPrimitive -> runCatching {
                    json.parseToJsonElement(resultsElem.content).objOrNull()?.get("hits").arrOrNull()
                }.getOrNull() ?: JsonArray(emptyList())
                else -> JsonArray(emptyList())
            }

            return hits.mapNotNull { elem ->
                val doc = elem.objOrNull()?.get("document").objOrNull() ?: return@mapNotNull null
                val title = doc["title"].strOrNull()?.takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
                val author = doc["author_names"].arrOrNull()?.firstOrNull().strOrNull()
                    ?: doc["cached_contributors"].arrOrNull()?.firstOrNull().objOrNull()
                        ?.get("author").objOrNull()?.get("name").strOrNull()
                    ?: ""
                val id = doc["id"].strOrNull()
                val slug = doc["slug"].strOrNull()
                val isbn13 = doc["isbns"].arrOrNull()
                    ?.mapNotNull { it.strOrNull() }
                    ?.firstOrNull { it.length == 13 }
                val coverUrl = doc["image"].objOrNull()?.get("url").strOrNull()
                    ?: doc["cover_url"].strOrNull()
                val pages = doc["pages"].intOrNullSafe()?.takeIf { it > 0 }
                val releaseDate = doc["release_date"].strOrNull()
                    ?: doc["release_year"].intOrNullSafe()?.toString()
                val rating = doc["rating"].doubleOrNullSafe()?.takeIf { it > 0.0 }
                val featuredSeries = doc["featured_series"].objOrNull()
                val seriesName = featuredSeries?.get("series").objOrNull()
                    ?.get("name").strOrNull()
                val seriesPosition = featuredSeries?.get("position").doubleOrNullSafe()
                val synopsis = doc["description"].strOrNull()?.trim()?.takeIf { it.isNotEmpty() }
                val genres = doc["genres"].arrOrNull().orEmpty()
                    .mapNotNull { it.strOrNull()?.trim()?.takeIf { g -> g.isNotEmpty() } }
                    .distinct()
                    .take(6)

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
                    synopsis = synopsis,
                    genres = genres,
                )
            }
        }

        fun parseUserBooksResponse(body: String, json: Json = HttpClientFactory.json): List<HardcoverUserBook> {
            val root = json.parseToJsonElement(body).objOrNull() ?: return emptyList()
            return parseUserBooksResponse(root)
        }

        fun parseUserBooksResponse(root: JsonObject): List<HardcoverUserBook> {
            val meElem = root["data"].objOrNull()?.get("me")
            val me = meElem.arrOrNull()?.firstOrNull().objOrNull()
                ?: meElem.objOrNull()
                ?: return emptyList()
            val userBooks = me["user_books"].arrOrNull() ?: return emptyList()
            return userBooks.mapNotNull { elem ->
                val obj = elem.objOrNull() ?: return@mapNotNull null
                val ubId = obj["id"].strOrNull() ?: return@mapNotNull null
                val bookId = obj["book_id"].intOrNullSafe() ?: return@mapNotNull null
                val statusId = obj["status_id"].intOrNullSafe() ?: 1
                val bookObj = obj["book"].objOrNull() ?: return@mapNotNull null
                val title = bookObj["title"].strOrNull()?.takeIf { it.isNotBlank() }
                    ?: return@mapNotNull null
                val contributions = bookObj["contributions"].arrOrNull().orEmpty().mapNotNull { it.objOrNull() }
                val primaryContribution = contributions.firstOrNull { contrib ->
                    val role = contrib["contribution"].strOrNull()?.trim()
                    (role.isNullOrEmpty() || role.equals("Author", ignoreCase = true)) &&
                        !contrib["author"].objOrNull()?.get("name").strOrNull().isNullOrBlank()
                } ?: contributions.firstOrNull { contrib ->
                    !contrib["author"].objOrNull()?.get("name").strOrNull().isNullOrBlank()
                }
                val author = primaryContribution?.get("author").objOrNull()?.get("name").strOrNull().orEmpty()
                HardcoverUserBook(
                    userBookId = ubId,
                    bookId = bookId,
                    slug = bookObj["slug"].strOrNull(),
                    title = title,
                    author = author,
                    statusId = statusId,
                    rating = obj["rating"].doubleOrNullSafe()?.takeIf { it > 0.0 },
                    coverUrl = bookObj["image"].objOrNull()?.get("url").strOrNull(),
                    pages = bookObj["pages"].intOrNullSafe(),
                    releaseYear = bookObj["release_year"].intOrNullSafe()?.toString(),
                )
            }
        }
    }
}
