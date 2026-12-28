package com.index.app.data.remote

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.w3c.dom.Element
import org.w3c.dom.Node
import org.xml.sax.InputSource
import java.io.StringReader
import java.time.LocalDate
import java.time.ZoneOffset
import javax.xml.parsers.DocumentBuilderFactory

data class LetterboxdRssEntry(
    val guid: String,
    val tmdbMovieId: Int?,
    val title: String,
    val releaseYear: Int?,
    val watchedDateEpochMs: Long?,
    val rating: Double?,
    val review: String?,
    val isRewatch: Boolean = false,
)

object LetterboxdRssParser {
    private val imgTagRegex = Regex("""<img[^>]*>""", RegexOption.IGNORE_CASE)
    private val htmlTagRegex = Regex("""<[^>]+>""")
    private val watchedBoilerplateRegex = Regex("""^Watched on [A-Za-z0-9,\s]+\.?$""", RegexOption.IGNORE_CASE)
    private val whitespaceRegex = Regex("""\s+""")

    fun parse(xmlContent: String): List<LetterboxdRssEntry> {
        if (xmlContent.isBlank()) return emptyList()

        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            isExpandEntityReferences = false
            runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
            runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
            runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
        }

        val doc = factory.newDocumentBuilder().parse(InputSource(StringReader(xmlContent.removePrefix("\uFEFF"))))
        val items = doc.getElementsByTagName("item")
        val results = mutableListOf<LetterboxdRssEntry>()

        for (i in 0 until items.length) {
            val itemNode = items.item(i)
            if (itemNode.nodeType != Node.ELEMENT_NODE) continue
            val elem = itemNode as Element

            val guid = childText(elem, "guid").orEmpty()
            // Ignore non-film RSS entries (lists, notes, etc.)
            if (guid.contains("letterboxd-list", ignoreCase = true)) continue

            val filmTitle = childTextByLocalName(elem, "filmTitle")?.takeIf { it.isNotBlank() }
            val tmdbMovieId = childTextByLocalName(elem, "movieId")?.toIntOrNull()
            if (filmTitle == null && tmdbMovieId == null) continue

            val filmYear = childTextByLocalName(elem, "filmYear")?.toIntOrNull()
            val rating = childTextByLocalName(elem, "memberRating")?.toDoubleOrNull()?.takeIf { it in 0.5..5.0 }
            val watchedDateStr = childTextByLocalName(elem, "watchedDate")?.takeIf { it.isNotBlank() }
            val watchedDateMs = watchedDateStr?.let { raw ->
                runCatching {
                    LocalDate.parse(raw.trim().take(10)).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
                }.getOrNull()
            }

            val rawDesc = childText(elem, "description").orEmpty()
            val review = extractReviewFromDescription(rawDesc)
            val isRewatch = childTextByLocalName(elem, "rewatch")?.equals("Yes", ignoreCase = true) == true
            val resolvedTitle = filmTitle ?: childText(elem, "title")?.substringBefore(" - ")?.trim().orEmpty()
            if (resolvedTitle.isBlank()) continue

            results.add(
                LetterboxdRssEntry(
                    guid = guid.ifBlank { "letterboxd:${resolvedTitle.lowercase()}:${filmYear ?: ""}:${watchedDateStr ?: ""}" },
                    tmdbMovieId = tmdbMovieId,
                    title = resolvedTitle,
                    releaseYear = filmYear,
                    watchedDateEpochMs = watchedDateMs,
                    rating = rating,
                    review = review,
                    isRewatch = isRewatch,
                ),
            )
        }
        return results
    }

    private fun extractReviewFromDescription(rawHtml: String): String? {
        if (rawHtml.isBlank()) return null
        val cleaned = rawHtml
            .replace(imgTagRegex, "")
            .replace("<br/>", "\n", ignoreCase = true)
            .replace("<br />", "\n", ignoreCase = true)
            .replace("<br>", "\n", ignoreCase = true)
            .replace("</p>", "\n\n", ignoreCase = true)
            .replace(htmlTagRegex, "")
            .replace("&amp;", "&")
            .replace("&lt;", "<")
            .replace("&gt;", ">")
            .replace("&quot;", "\"")
            .replace("&#39;", "'")
            .replace("&apos;", "'")

        val paragraphs = cleaned.lines()
            .map { it.replace(whitespaceRegex, " ").trim() }
            .filter { it.isNotEmpty() && !watchedBoilerplateRegex.matches(it) }

        return paragraphs.joinToString("\n").takeIf { it.isNotBlank() }
    }

    private fun childText(parent: Element, tagName: String): String? {
        val list = parent.getElementsByTagName(tagName)
        if (list.length == 0) return null
        return list.item(0)?.textContent?.trim()
    }

    private fun childTextByLocalName(parent: Element, localName: String): String? {
        val children = parent.childNodes
        for (i in 0 until children.length) {
            val node = children.item(i)
            if (node.nodeType != Node.ELEMENT_NODE) continue
            val nodeLocal = node.localName ?: node.nodeName.substringAfter(':')
            if (nodeLocal == localName) {
                return node.textContent?.trim()
            }
        }
        return null
    }
}

class LetterboxdRssClient(
    private val client: OkHttpClient = HttpClientFactory.okHttpClient,
) {
    suspend fun fetchFeed(username: String): Result<List<LetterboxdRssEntry>> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanUser = username.trim().removePrefix("@")
            require(cleanUser.isNotBlank()) { "Letterboxd username is empty" }
            val url = "https://letterboxd.com/$cleanUser/rss/"
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "IndexAndroid/1.0")
                .get()
                .build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    error("Letterboxd RSS HTTP ${response.code}: ${response.message}")
                }
                val xml = response.body?.string() ?: error("Empty Letterboxd RSS feed")
                LetterboxdRssParser.parse(xml)
            }
        }
    }
}
