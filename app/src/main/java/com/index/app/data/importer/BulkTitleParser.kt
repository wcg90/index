package com.index.app.data.importer

import com.index.app.domain.model.MediaType
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonPrimitive

data class ParsedBulkTitle(
    val title: String,
    val year: Int? = null,
    val mediaTypeHint: MediaType? = null,
)

/**
 * Parses Google TV Watchlist bulk sources:
 * - Google Takeout "Search Contributions" JSON
 * - Google Play Movies & TV CSV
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
        val records = CsvParser.parse(csvContent)
        val parsed = records.mapNotNull { row ->
            val rawTitle = row["Title"]
                ?: row["Name"]
                ?: row["Item Title"]
                ?: row["Movie"]
                ?: return@mapNotNull null
            val yearHint = row["Year"]?.toIntOrNull()
                ?: row["Release Year"]?.toIntOrNull()
            val typeHint = when {
                (row["Type"] ?: row["Content Type"] ?: row["Media Type"])
                    ?.contains("tv", ignoreCase = true) == true -> MediaType.TV
                (row["Type"] ?: row["Content Type"] ?: row["Media Type"])
                    ?.contains("show", ignoreCase = true) == true -> MediaType.TV
                (row["Type"] ?: row["Content Type"] ?: row["Media Type"])
                    ?.contains("movie", ignoreCase = true) == true -> MediaType.MOVIE
                else -> null
            }
            val single = parseSingleLine(rawTitle) ?: return@mapNotNull null
            single.copy(
                year = single.year ?: yearHint,
                mediaTypeHint = single.mediaTypeHint ?: typeHint,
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
            val token = hintMatch.groupValues[1].lowercase()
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

    private fun looksLikeGooglePlayCsv(content: String): Boolean {
        val firstLine = content.lineSequence().firstOrNull()?.lowercase() ?: return false
        return firstLine.contains(",") &&
            (firstLine.contains("title") || firstLine.contains("name")) &&
            (firstLine.contains("year") || firstLine.contains("type") ||
                firstLine.contains("date") || firstLine.contains("url") || firstLine.contains("rating"))
    }

    private fun isNoiseTitle(title: String): Boolean {
        val lower = title.lowercase()
        return lower == "watchlist" ||
            lower == "want to watch" ||
            lower == "saved" ||
            lower == "search contributions" ||
            lower.startsWith("http://") ||
            lower.startsWith("https://")
    }

    private fun deduplicate(items: List<ParsedBulkTitle>): List<ParsedBulkTitle> {
        val seen = LinkedHashMap<String, ParsedBulkTitle>()
        for (item in items) {
            val key = "${item.title.lowercase().trim()}|${item.year ?: ""}"
            val existing = seen[key]
            if (existing == null) {
                seen[key] = item
            } else if (existing.mediaTypeHint == null && item.mediaTypeHint != null) {
                seen[key] = existing.copy(mediaTypeHint = item.mediaTypeHint)
            }
        }
        return seen.values.toList()
    }
}
