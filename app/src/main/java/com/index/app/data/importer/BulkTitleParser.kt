package com.index.app.data.importer

import com.index.app.domain.model.MediaType
import com.index.app.domain.model.WatchShelf
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.util.Locale

data class ParsedBulkTitle(
    val title: String,
    val year: Int? = null,
    val mediaTypeHint: MediaType? = null,
    val tmdbId: Int? = null,
    val shelf: WatchShelf = WatchShelf.WATCHLIST,
    val onGoogleTv: Boolean = true,
)

/**
 * Parses bulk Movie/TV import sources:
 * - Google Takeout "Search Contributions" JSON
 * - Google Play Movies & TV CSV / Sofa Export CSV / custom CSV (`title,year,media_type,source,tmdb_id,status`)
 * - Plain pasted newline-separated title list (e.g., copied from google.com/collections)
 */
object BulkTitleParser {

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
    }

    private val leadingMarkerRegex = Regex("""^\s*(?:[-*•·]|\d+[.)])\s+""")
    private val mediaHintRegex = Regex("""\s*\((TV(?:\s+Show|\s+Series)?|Series|Show|Movie|Film)\)\s*""", RegexOption.IGNORE_CASE)
    private val trailingYearRegex = Regex("""\s*[\[(](\d{4})[\])]\s*$""")
    private val inlineDashYearRegex = Regex("""\s*[-–—]\s*(\d{4})\s*$""")

    fun parseAuto(rawInput: String): List<ParsedBulkTitle> {
        val cleaned = rawInput.removePrefix("\uFEFF").trim()
        if (cleaned.isEmpty()) return emptyList()

        return when {
            cleaned.startsWith("{") || cleaned.startsWith("[") -> parseTakeoutJson(cleaned)
            looksLikeGooglePlayCsv(cleaned) -> parseGooglePlayCsv(cleaned)
            else -> parsePlainList(cleaned)
        }
    }

    fun parsePlainList(rawInput: String): List<ParsedBulkTitle> {
        val lines = rawInput.removePrefix("\uFEFF").lines()
        val parsed = lines.mapNotNull { line -> parseSingleLine(line) }
        return deduplicate(parsed)
    }

    fun parseGooglePlayCsv(csvContent: String): List<ParsedBulkTitle> {
        val normalizedCsv = unwrapSingleColumnCsv(csvContent)
        val records = CsvParser.parse(normalizedCsv)
        val parsed = records.mapNotNull { rawRow ->
            val row = rawRow.entries.associate { (k, v) -> k.trim().lowercase(Locale.ROOT) to v.trim() }

            val rawTitle = row.firstNonBlank("title", "name", "item title", "item_title", "movie")
                ?: return@mapNotNull null

            val yearHint = row.firstNonBlank("year", "release year", "release_year")
                ?.toIntOrNull()
                ?.takeIf { it in 1888..2035 }

            val rawType = row.firstNonBlank("media_type", "media type", "type", "content type", "content_type")
            val typeHint = when {
                rawType == null -> null
                rawType.equals("tv", ignoreCase = true) ||
                    rawType.contains("tv", ignoreCase = true) ||
                    rawType.contains("series", ignoreCase = true) ||
                    rawType.contains("show", ignoreCase = true) -> MediaType.TV
                rawType.contains("movie", ignoreCase = true) ||
                    rawType.contains("film", ignoreCase = true) -> MediaType.MOVIE
                else -> null
            }

            val tmdbId = row.firstNonBlank("tmdb_id", "tmdb id", "tmdbid")
                ?.toIntOrNull()
                ?.takeIf { it > 0 }

            val shelf = mapShelf(row.firstNonBlank("status", "shelf", "list"))

            val source = row.firstNonBlank("source")
            val onGoogleTv = source.isNullOrBlank() || source.contains("google", ignoreCase = true)

            val single = parseSingleLine(rawTitle) ?: return@mapNotNull null
            single.copy(
                year = single.year ?: yearHint,
                mediaTypeHint = single.mediaTypeHint ?: typeHint,
                tmdbId = tmdbId,
                shelf = shelf,
                onGoogleTv = onGoogleTv,
            )
        }
        return deduplicate(parsed)
    }

    fun parseTakeoutJson(rawJson: String): List<ParsedBulkTitle> {
        val element = runCatching { json.parseToJsonElement(rawJson) }.getOrNull()
            ?: return parsePlainList(rawJson)

        val collected = mutableListOf<ParsedBulkTitle>()
        collectTakeoutTitles(element, collected)
        return deduplicate(collected)
    }

    private fun collectTakeoutTitles(element: JsonElement, out: MutableList<ParsedBulkTitle>) {
        when (element) {
            is JsonArray -> element.forEach { collectTakeoutTitles(it, out) }
            is JsonObject -> {
                val explicitTitle = listOf("title", "name", "itemTitle", "label")
                    .firstNotNullOfOrNull { key ->
                        element[key]?.takeIf { it is kotlinx.serialization.json.JsonPrimitive }
                            ?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
                    }

                val subtitle = listOf("description", "subtitle", "type", "category", "mediaType")
                    .firstNotNullOfOrNull { key ->
                        element[key]?.takeIf { it is kotlinx.serialization.json.JsonPrimitive }
                            ?.jsonPrimitive?.contentOrNull
                    }

                if (explicitTitle != null && !isNoiseTitle(explicitTitle)) {
                    val hint = when {
                        subtitle?.contains("tv", ignoreCase = true) == true -> MediaType.TV
                        subtitle?.contains("series", ignoreCase = true) == true -> MediaType.TV
                        subtitle?.contains("show", ignoreCase = true) == true -> MediaType.TV
                        subtitle?.contains("film", ignoreCase = true) == true -> MediaType.MOVIE
                        subtitle?.contains("movie", ignoreCase = true) == true -> MediaType.MOVIE
                        else -> null
                    }
                    val parsed = parseSingleLine(explicitTitle)
                    if (parsed != null) {
                        out.add(parsed.copy(mediaTypeHint = parsed.mediaTypeHint ?: hint))
                    }
                } else {
                    element.values.forEach { child ->
                        if (child is JsonObject || child is JsonArray) {
                            collectTakeoutTitles(child, out)
                        }
                    }
                }
            }
            else -> Unit
        }
    }

    private fun parseSingleLine(rawLine: String): ParsedBulkTitle? {
        var line = rawLine.trim()
        if (line.isEmpty() || line.startsWith("#")) return null

        line = line.replace(leadingMarkerRegex, "").trim()
        if (line.isEmpty()) return null

        var mediaHint: MediaType? = null
        val hintMatch = mediaHintRegex.find(line)
        if (hintMatch != null) {
            val token = hintMatch.groupValues[1].lowercase(Locale.ROOT)
            mediaHint = if (token.startsWith("tv") || token == "series" || token == "show") {
                MediaType.TV
            } else {
                MediaType.MOVIE
            }
            line = line.removeRange(hintMatch.range).trim()
        }

        var year: Int? = null
        val trailingMatch = trailingYearRegex.find(line)
        if (trailingMatch != null) {
            year = trailingMatch.groupValues[1].toIntOrNull()?.takeIf { it in 1888..2035 }
            if (year != null) {
                line = line.removeRange(trailingMatch.range).trim()
            }
        } else {
            val dashMatch = inlineDashYearRegex.find(line)
            if (dashMatch != null) {
                year = dashMatch.groupValues[1].toIntOrNull()?.takeIf { it in 1888..2035 }
                if (year != null) {
                    line = line.removeRange(dashMatch.range).trim()
                }
            }
        }

        val cleanTitle = line.trim().trim('"', '\'', ',', ';')
        if (cleanTitle.isEmpty() || isNoiseTitle(cleanTitle)) return null

        return ParsedBulkTitle(
            title = cleanTitle,
            year = year,
            mediaTypeHint = mediaHint,
        )
    }

    private fun mapShelf(rawStatus: String?): WatchShelf = when (rawStatus?.trim()?.lowercase(Locale.ROOT)) {
        "finished", "watched", "logbook", "completed" -> WatchShelf.WATCHED
        "watching", "in_progress", "currently_watching" -> WatchShelf.WATCHING
        "up_next", "up next" -> WatchShelf.UP_NEXT
        else -> WatchShelf.WATCHLIST
    }

    private fun unwrapSingleColumnCsv(content: String): String {
        val rows = CsvParser.parseRows(content).filter { row -> row.any { it.isNotBlank() } }
        if (rows.isEmpty() || rows.any { it.size != 1 }) return content
        val header = rows.first().first().trim().lowercase(Locale.ROOT)
        val looksLikeCsvHeader = header.contains(",") &&
            (header.contains("title") || header.contains("name"))
        return if (looksLikeCsvHeader) {
            rows.joinToString("\n") { it.first() }
        } else {
            content
        }
    }

    private fun looksLikeGooglePlayCsv(content: String): Boolean {
        val firstLine = content.lineSequence().firstOrNull()?.lowercase(Locale.ROOT) ?: return false
        return firstLine.contains(",") &&
            (firstLine.contains("title") || firstLine.contains("name")) &&
            (firstLine.contains("year") || firstLine.contains("type") ||
                firstLine.contains("media_type") || firstLine.contains("tmdb_id") ||
                firstLine.contains("status") || firstLine.contains("source") ||
                firstLine.contains("date") || firstLine.contains("url") || firstLine.contains("rating"))
    }

    private fun isNoiseTitle(title: String): Boolean {
        val lower = title.lowercase(Locale.ROOT)
        return lower == "watchlist" ||
            lower == "want to watch" ||
            lower == "saved" ||
            lower == "search contributions" ||
            lower.startsWith("http://") ||
            lower.startsWith("https://")
    }

    private fun Map<String, String>.firstNonBlank(vararg keys: String): String? =
        keys.firstNotNullOfOrNull { key -> this[key]?.takeIf { it.isNotBlank() } }

    private fun deduplicate(items: List<ParsedBulkTitle>): List<ParsedBulkTitle> {
        val seen = LinkedHashMap<String, ParsedBulkTitle>()
        for (item in items) {
            val key = "${item.title.lowercase(Locale.ROOT).trim()}|${item.year ?: ""}"
            val existing = seen[key]
            if (existing == null) {
                seen[key] = item
            } else {
                val mergedShelf = if (existing.shelf == WatchShelf.WATCHED || item.shelf == WatchShelf.WATCHED) {
                    WatchShelf.WATCHED
                } else {
                    existing.shelf
                }
                seen[key] = existing.copy(
                    mediaTypeHint = existing.mediaTypeHint ?: item.mediaTypeHint,
                    tmdbId = existing.tmdbId ?: item.tmdbId,
                    shelf = mergedShelf,
                    onGoogleTv = existing.onGoogleTv || item.onGoogleTv,
                )
            }
        }
        return seen.values.toList()
    }
}
