package com.index.app.data.importer

enum class ShareSource(val displayName: String) {
    IMDB("IMDb"),
    LIBBY("Libby"),
    KINDLE("Kindle"),
    AUDIBLE("Audible"),
    REDDIT("Reddit"),
    NEWSBLUR("NewsBlur"),
    CHROME("Web / Chrome"),
    TEXT("Text"),
}

enum class ShareMediaHint {
    BOOK,
    MOVIE_OR_TV,
    UNKNOWN,
}

data class ParsedSharePayload(
    val source: ShareSource,
    val mediaHint: ShareMediaHint,
    val titleQuery: String,
    val url: String? = null,
    val imdbId: String? = null,
    val overdriveId: String? = null,
    val asinOrIsbn: String? = null,
)

/**
 * Extracts structured metadata clues from Android `ACTION_SEND` (`text/plain`) intents
 * across NewsBlur, Reddit, Chrome, Kindle, Audible, Libby, and IMDb.
 */
object ShareIntentParser {

    private val urlRegex = Regex("""https?://\S+""", RegexOption.IGNORE_CASE)
    private val imdbIdRegex = Regex("""imdb\.com/title/(tt\d+)""", RegexOption.IGNORE_CASE)
    private val libbyIdRegex = Regex("""(?:share\.)?libbyapp\.com/(?:[^/\s]+/)*(?:title|page-1)/(\d+)""", RegexOption.IGNORE_CASE)
    private val kindleAsinRegex = Regex("""(?:amazon\.com/(?:[^/\s]+/)*(?:dp|gp/product)|read\.amazon\.com[^?\s]*[?&]asin=)([A-Z0-9]{10})""", RegexOption.IGNORE_CASE)
    private val audibleAsinRegex = Regex("""audible\.com/(?:pd|ac)/[^?\s]*?/([A-Z0-9]{10})""", RegexOption.IGNORE_CASE)
    private val redditSubRegex = Regex("""reddit\.com/r/([A-Za-z0-9_]+)""", RegexOption.IGNORE_CASE)

    private val bookSubreddits = setOf(
        "books", "suggestmeabook", "fantasy", "scifi", "printsf", "audiobooks",
        "kindle", "literature", "reading", "nonfiction", "bookclub", "horrorlit",
    )
    private val watchSubreddits = setOf(
        "movies", "television", "netflix", "hulu", "appletv", "hbo", "max",
        "cinema", "criterion", "flicks", "boxoffice", "tvshows", "letterboxd",
    )

    private val trailingSiteSuffixRegex = Regex(
        """\s*[-–—|:]\s*(IMDb|Goodreads|Hardcover|Letterboxd|Rotten Tomatoes|Wikipedia|Audible\.com|Audible|Kindle|Amazon\.com|Amazon|Reddit|NewsBlur|The Movie Database|TMDB).*$""",
        RegexOption.IGNORE_CASE,
    )

    fun parse(text: String?, subject: String? = null): ParsedSharePayload {
        val rawText = text.orEmpty().trim()
        val rawSubject = subject.orEmpty().trim()
        val combined = listOf(rawSubject, rawText).filter { it.isNotBlank() }.joinToString("\n")

        val url = urlRegex.find(combined)?.value?.trimEnd('.', ',', ';', ')', ']')
        val imdbId = url?.let { imdbIdRegex.find(it)?.groupValues?.get(1) }
            ?: imdbIdRegex.find(combined)?.groupValues?.get(1)

        val lowerUrl = url.orEmpty().lowercase()
        val lowerCombined = combined.lowercase()

        val source = when {
            imdbId != null || "imdb.com" in lowerUrl -> ShareSource.IMDB
            "libbyapp.com" in lowerUrl || "on libby" in lowerCombined -> ShareSource.LIBBY
            "audible.com" in lowerUrl || "on audible" in lowerCombined -> ShareSource.AUDIBLE
            "read.amazon.com" in lowerUrl ||
                "a.co/d/" in lowerUrl ||
                "on kindle" in lowerCombined ||
                "start reading this book" in lowerCombined ||
                ("amazon.com" in lowerUrl && "kindle" in lowerCombined) -> ShareSource.KINDLE
            "reddit.com" in lowerUrl || "redd.it/" in lowerUrl -> ShareSource.REDDIT
            "newsblur.com" in lowerUrl || "via newsblur" in lowerCombined || "newsblur" in rawSubject.lowercase() -> ShareSource.NEWSBLUR
            url != null -> ShareSource.CHROME
            else -> ShareSource.TEXT
        }

        val overdriveId = if (source == ShareSource.LIBBY) {
            url?.let { libbyIdRegex.find(it)?.groupValues?.get(1) }
        } else {
            null
        }

        val asinOrIsbn = when (source) {
            ShareSource.KINDLE -> url?.let { kindleAsinRegex.find(it)?.groupValues?.get(1) }
            ShareSource.AUDIBLE -> url?.let { audibleAsinRegex.find(it)?.groupValues?.get(1) }
            else -> null
        }

        val mediaHint = when (source) {
            ShareSource.IMDB -> ShareMediaHint.MOVIE_OR_TV
            ShareSource.LIBBY, ShareSource.KINDLE, ShareSource.AUDIBLE -> ShareMediaHint.BOOK
            ShareSource.REDDIT -> {
                val sub = redditSubRegex.find(url.orEmpty())?.groupValues?.get(1)?.lowercase()
                when {
                    sub in bookSubreddits -> ShareMediaHint.BOOK
                    sub in watchSubreddits -> ShareMediaHint.MOVIE_OR_TV
                    else -> ShareMediaHint.UNKNOWN
                }
            }
            ShareSource.CHROME, ShareSource.NEWSBLUR -> when {
                "goodreads.com" in lowerUrl || "hardcover.app" in lowerUrl -> ShareMediaHint.BOOK
                "letterboxd.com" in lowerUrl || "rottentomatoes.com" in lowerUrl || "themoviedb.org" in lowerUrl ->
                    ShareMediaHint.MOVIE_OR_TV
                else -> ShareMediaHint.UNKNOWN
            }
            ShareSource.TEXT -> ShareMediaHint.UNKNOWN
        }

        val titleCandidate = extractTitle(rawSubject, rawText, url)
        return ParsedSharePayload(
            source = source,
            mediaHint = mediaHint,
            titleQuery = titleCandidate,
            url = url,
            imdbId = imdbId,
            overdriveId = overdriveId,
            asinOrIsbn = asinOrIsbn,
        )
    }

    private fun extractTitle(subject: String, text: String, url: String?): String {
        val textWithoutUrl = if (url != null) text.replace(url, " ") else text
        val candidate = subject.takeIf {
            it.isNotBlank() && !it.startsWith("http", ignoreCase = true)
        } ?: textWithoutUrl.lineSequence().map { it.trim() }.firstOrNull { it.isNotBlank() }.orEmpty()

        var cleaned = candidate
            .replace(Regex("""^check out this (?:book|audiobook|title)\s+(?:on libby)?[:\s-]*""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""^start reading this book for free[:\s-]*""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""^i['’]?m (?:reading|listening to)\s+""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""^listen to\s+""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""^check out ["“]?""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+on (?:kindle|audible|libby|reddit|newsblur)\.?$""", RegexOption.IGNORE_CASE), "")
            .replace(Regex("""\s+via newsblur\.?$""", RegexOption.IGNORE_CASE), "")
            .replace(trailingSiteSuffixRegex, "")
            .replace(Regex("""\s*\(\d{4}\)\s*$"""), "")
            .replace(Regex("""\s+"""), " ")
            .trim()
            .trim('"', '“', '”', '\'', '-', ':')

        // Strip trailing "by Author" boilerplate if it came from Kindle/Audible share text
        cleaned = cleaned.replace(Regex("""\s+by\s+[A-Z][^,]+$"""), "").trim()
        return cleaned
    }
}
