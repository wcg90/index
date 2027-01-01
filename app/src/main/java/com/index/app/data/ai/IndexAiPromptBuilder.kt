package com.index.app.data.ai

import com.index.app.data.local.BookEntity
import com.index.app.data.local.WatchItemEntity
import com.index.app.data.repository.IndexRepository
import com.index.app.domain.model.BookShelf
import com.index.app.domain.model.MediaType
import com.index.app.domain.model.StreamingCatalog
import com.index.app.domain.model.WatchShelf
import com.index.app.ui.AskGeminiExporter
import com.index.app.ui.GeminiPromptPreset
import org.json.JSONArray
import org.json.JSONObject

object IndexAiPromptBuilder {

    const val MAX_DECIDE_CANDIDATES = 60

    const val DISCOVER_SYSTEM_INSTRUCTION =
        "You are Index, a sharp personal curator for books, movies, and TV shows. " +
            "Recommend titles that genuinely match the user's ratings, themes, and mood constraint. " +
            "NEVER recommend any title listed in the exclusion list of titles already in the user's library. " +
            "Be specific, concise, and opinionated — avoid generic blockbusters unless they truly fit. " +
            "Return only valid JSON matching the schema."

    const val TASTE_PROFILE_SYSTEM_INSTRUCTION =
        "You are Index, a perceptive literary and film critic analyzing one user's personal rating log. " +
            "Identify concrete patterns across genres, tone, creators, eras, and repeat reads/watches, " +
            "spot interesting blind spots worth exploring, and suggest 3 wildcard picks NOT in the user's library. " +
            "Be concise, vivid, and grounded strictly in the provided history. Return only valid JSON matching the schema."

    const val DECIDE_TONIGHT_SYSTEM_INSTRUCTION =
        "You are Index helping a user choose ONE thing to read or watch tonight strictly from their own backlog. " +
            "Return up to 3 ranked picks using ONLY exact candidate_id values provided in the candidate list. " +
            "Never invent titles or IDs. Match the user's mood and constraints crisply and give a punchy 1-sentence reason for each pick. " +
            "Return only valid JSON matching the schema."

    const val PHOTO_EXTRACTION_SYSTEM_INSTRUCTION =
        "You extract book, movie, and TV show titles visible in photos or screenshots " +
            "(bookshelves, bookstore tables, book covers, streaming app screens, watchlists, TV guides, or notes). " +
            "Return every clearly legible title as a structured item with media_kind (BOOK, MOVIE, or TV), " +
            "creator (author/director if visible, else empty string), and optional release year. " +
            "Skip publishers, prices, UI chrome, shelf labels, blurry unreadable text, and duplicate mentions of the same title. " +
            "Return at most 30 distinct items. Return only valid JSON matching the schema."

    const val CATCH_UP_SYSTEM_INSTRUCTION =
        "You are Index creating a spoiler-free \"Previously On…\" catch-up brief so a reader or viewer can jump right back in. " +
            "Obey the STRICT SPOILER BOUNDARY in the user prompt with zero exceptions — never foreshadow twists, betrayals, deaths, or resolutions beyond the boundary. " +
            "If you are uncertain whether a detail falls before or after the boundary, leave it out. " +
            "Use clean, punchy prose and concise bullet items. Return only valid JSON matching the schema."

    // --- Schemas ---

    private fun recommendationItemSchema(): JSONObject = JSONObject().apply {
        put("type", "object")
        put(
            "properties",
            JSONObject().apply {
                put("title", JSONObject().put("type", "string").put("description", "Exact canonical title"))
                put("creator_or_year", JSONObject().put("type", "string").put("description", "Author name for books, or release year (e.g. '2023') for movies/TV"))
                put(
                    "media_kind",
                    JSONObject()
                        .put("type", "string")
                        .put("enum", JSONArray().put("BOOK").put("MOVIE").put("TV")),
                )
                put("why_it_fits", JSONObject().put("type", "string").put("description", "1-2 concise sentences tied to user's taste"))
                put(
                    "vibe_tags",
                    JSONObject()
                        .put("type", "array")
                        .put("items", JSONObject().put("type", "string"))
                        .put("description", "2-3 short mood/style tags"),
                )
                put("libby_hint", JSONObject().put("type", "string").put("description", "Optional brief Libby/streaming availability note or empty string"))
            },
        )
        put(
            "required",
            JSONArray()
                .put("title")
                .put("creator_or_year")
                .put("media_kind")
                .put("why_it_fits")
                .put("vibe_tags"),
        )
        put("additionalProperties", false)
    }

    fun discoverSchema(): JSONObject = JSONObject().apply {
        put("type", "object")
        put(
            "properties",
            JSONObject().apply {
                put("headline", JSONObject().put("type", "string").put("description", "Short editorial hook (<= 80 chars)"))
                put(
                    "picks",
                    JSONObject()
                        .put("type", "array")
                        .put("items", recommendationItemSchema())
                        .put("description", "4 to 8 tailored recommendations not already in the library"),
                )
            },
        )
        put("required", JSONArray().put("headline").put("picks"))
        put("additionalProperties", false)
    }

    fun tasteProfileSchema(): JSONObject = JSONObject().apply {
        put("type", "object")
        put(
            "properties",
            JSONObject().apply {
                put("headline", JSONObject().put("type", "string").put("description", "Punchy one-line taste archetype (<= 70 chars)"))
                put("summary", JSONObject().put("type", "string").put("description", "2-3 crisp sentences capturing overall taste"))
                put("recurring_themes", JSONObject().put("type", "array").put("items", JSONObject().put("type", "string")))
                put("favorite_creators_and_genres", JSONObject().put("type", "array").put("items", JSONObject().put("type", "string")))
                put("blind_spots", JSONObject().put("type", "array").put("items", JSONObject().put("type", "string")))
                put("wildcard_picks", JSONObject().put("type", "array").put("items", recommendationItemSchema()))
            },
        )
        put(
            "required",
            JSONArray()
                .put("headline")
                .put("summary")
                .put("recurring_themes")
                .put("favorite_creators_and_genres")
                .put("blind_spots")
                .put("wildcard_picks"),
        )
        put("additionalProperties", false)
    }

    fun decideTonightSchema(): JSONObject = JSONObject().apply {
        put("type", "object")
        put(
            "properties",
            JSONObject().apply {
                put("headline", JSONObject().put("type", "string").put("description", "Short tonight-focused line (<= 75 chars)"))
                put(
                    "picks",
                    JSONObject()
                        .put("type", "array")
                        .put(
                            "items",
                            JSONObject().apply {
                                put("type", "object")
                                put("properties", JSONObject().apply {
                                    put("candidate_id", JSONObject().put("type", "string").put("description", "Exact candidate_id from provided list (e.g. 'book:12' or 'watch:5')"))
                                    put("title", JSONObject().put("type", "string"))
                                    put(
                                        "media_kind",
                                        JSONObject()
                                            .put("type", "string")
                                            .put("enum", JSONArray().put("BOOK").put("MOVIE").put("TV")),
                                    )
                                    put("why_now", JSONObject().put("type", "string").put("description", "1-2 concise sentences explaining why this fits tonight"))
                                    put("fit_tag", JSONObject().put("type", "string").put("description", "Short 1-3 word badge like 'Best Match' or 'Quick Win'"))
                                })
                                put("required", JSONArray().put("candidate_id").put("title").put("media_kind").put("why_now").put("fit_tag"))
                                put("additionalProperties", false)
                            },
                        )
                        .put("description", "Up to 3 ranked picks strictly from the candidate list"),
                )
            },
        )
        put("required", JSONArray().put("headline").put("picks"))
        put("additionalProperties", false)
    }

    fun photoExtractionSchema(): JSONObject = JSONObject().apply {
        put("type", "object")
        put(
            "properties",
            JSONObject().apply {
                put(
                    "items",
                    JSONObject()
                        .put("type", "array")
                        .put(
                            "items",
                            JSONObject().apply {
                                put("type", "object")
                                put(
                                    "properties",
                                    JSONObject().apply {
                                        put("title", JSONObject().put("type", "string"))
                                        put("creator", JSONObject().put("type", "string").put("description", "Author for books, director/creator if visible, else empty string"))
                                        put(
                                            "media_kind",
                                            JSONObject()
                                                .put("type", "string")
                                                .put("enum", JSONArray().put("BOOK").put("MOVIE").put("TV")),
                                        )
                                        put("year", JSONObject().put("type", "integer").put("description", "Release year if visible, else 0"))
                                        put("note", JSONObject().put("type", "string").put("description", "Optional brief context like 'cover' or 'spine'"))
                                    },
                                )
                                put("required", JSONArray().put("title").put("creator").put("media_kind"))
                                put("additionalProperties", false)
                            },
                        ),
                )
            },
        )
        put("required", JSONArray().put("items"))
        put("additionalProperties", false)
    }

    fun catchUpSchema(): JSONObject = JSONObject().apply {
        put("type", "object")
        put(
            "properties",
            JSONObject().apply {
                put("boundary_label", JSONObject().put("type", "string").put("description", "Short label of spoiler boundary honored"))
                put("recap_summary", JSONObject().put("type", "string").put("description", "2-4 short paragraphs recapping only up to the spoiler boundary"))
                put(
                    "key_characters",
                    JSONObject()
                        .put("type", "array")
                        .put(
                            "items",
                            JSONObject().apply {
                                put("type", "object")
                                put("properties", JSONObject().apply {
                                    put("name", JSONObject().put("type", "string"))
                                    put("reminder", JSONObject().put("type", "string").put("description", "1 crisp spoiler-free line reminding who they are"))
                                })
                                put("required", JSONArray().put("name").put("reminder"))
                                put("additionalProperties", false)
                            },
                        ),
                )
                put("open_threads", JSONObject().put("type", "array").put("items", JSONObject().put("type", "string")))
                put("spoiler_guard_note", JSONObject().put("type", "string").put("description", "One-line reassurance stating where the recap stopped"))
            },
        )
        put(
            "required",
            JSONArray()
                .put("boundary_label")
                .put("recap_summary")
                .put("key_characters")
                .put("open_threads")
                .put("spoiler_guard_note"),
        )
        put("additionalProperties", false)
    }

    // --- Prompt Builders ---

    fun buildDiscoverPrompt(
        books: List<BookEntity>,
        watchItems: List<WatchItemEntity>,
        preset: GeminiPromptPreset,
        subscribedProviderIds: Set<Int>,
        moodConstraint: String,
    ): String = buildString {
        appendLine(
            AskGeminiExporter.buildPrompt(
                books = books,
                watchItems = watchItems,
                preset = preset,
                subscribedProviderIds = subscribedProviderIds,
                moodConstraint = moodConstraint,
            ),
        )
        val exclusions = buildExclusionTitles(books, watchItems)
        if (exclusions.isNotEmpty()) {
            appendLine()
            appendLine("## Already in My Library — DO NOT Recommend These")
            appendLine(exclusions.joinToString("; "))
        }
    }

    fun buildExclusionTitles(
        books: List<BookEntity>,
        watchItems: List<WatchItemEntity>,
        limit: Int = 180,
    ): List<String> = buildList {
        books.sortedByDescending { it.updatedAtEpochMs }.forEach { b ->
            val clean = b.title.trim()
            if (clean.isNotEmpty()) add(clean)
        }
        watchItems.sortedByDescending { it.updatedAtEpochMs }.forEach { w ->
            val clean = w.title.trim()
            if (clean.isNotEmpty()) add(clean)
        }
    }.distinctBy { it.lowercase() }.take(limit)

    fun filterBacklogCandidates(
        books: List<BookEntity>,
        watchItems: List<WatchItemEntity>,
        subscribedProviderIds: Set<Int>,
        filters: DecideTonightFilters,
        maxCandidates: Int = MAX_DECIDE_CANDIDATES,
    ): List<DecideTonightCandidate> {
        val candidates = mutableListOf<DecideTonightCandidate>()

        val includeBooks = filters.mediaFilter == AiMediaFilter.ANY || filters.mediaFilter == AiMediaFilter.BOOK
        val includeMovies = filters.mediaFilter == AiMediaFilter.ANY || filters.mediaFilter == AiMediaFilter.MOVIE
        val includeTv = filters.mediaFilter == AiMediaFilter.ANY || filters.mediaFilter == AiMediaFilter.TV

        if (includeBooks) {
            val activeBooks = books.filter {
                it.shelf == BookShelf.UP_NEXT || it.shelf == BookShelf.READING
            }.filter { book ->
                if (filters.libbyAvailableOnly) {
                    val map = IndexRepository.resolveLibbyAvailabilityMap(book)
                    map.values.any { it.ebook?.isAvailable == true || it.audiobook?.isAvailable == true }
                } else {
                    true
                }
            }.filter { book ->
                if (filters.underTwoHoursOnly) {
                    // For books, treat short novellas/reads (<= 200 pages) as quick reads only when explicit.
                    book.pageCount != null && book.pageCount <= 200
                } else {
                    true
                }
            }.sortedWith(
                compareByDescending<BookEntity> { it.shelf == BookShelf.READING }
                    .thenByDescending { it.communityRating ?: 0.0 }
                    .thenByDescending { it.addedAtEpochMs },
            )

            activeBooks.forEach { book ->
                val genres = IndexRepository.decodeStringList(book.genresJson).take(2).joinToString(", ")
                val pages = book.pageCount?.let { "${it}p" } ?: ""
                val libby = if (IndexRepository.resolveLibbyAvailabilityMap(book).values.any {
                        it.ebook?.isAvailable == true || it.audiobook?.isAvailable == true
                    }
                ) {
                    "Libby Available"
                } else {
                    ""
                }
                val meta = listOfNotNull(
                    book.author.takeIf { it.isNotBlank() },
                    pages.takeIf { it.isNotBlank() },
                    genres.takeIf { it.isNotBlank() },
                    book.shelf.displayName,
                    libby.takeIf { it.isNotBlank() },
                ).joinToString(" · ")
                candidates.add(
                    DecideTonightCandidate(
                        candidateId = "book:${book.id}",
                        title = book.title,
                        mediaKind = AiMediaKind.BOOK,
                        book = book,
                        summaryLine = "[book:${book.id}] BOOK: ${book.title} ($meta)",
                    ),
                )
            }
        }

        if (includeMovies || includeTv) {
            val activeWatch = watchItems.filter { item ->
                val typeAllowed = (item.mediaType == MediaType.MOVIE && includeMovies) ||
                    (item.mediaType == MediaType.TV && includeTv)
                typeAllowed && item.shelf in setOf(
                    WatchShelf.WATCHLIST,
                    WatchShelf.UP_NEXT,
                    WatchShelf.WATCHING,
                )
            }.filter { item ->
                if (filters.myServicesOnly && subscribedProviderIds.isNotEmpty()) {
                    IndexRepository.decodeProviders(item.streamingProvidersJson)
                        .any { it.providerId in subscribedProviderIds }
                } else {
                    true
                }
            }.filter { item ->
                if (filters.underTwoHoursOnly) {
                    when (item.mediaType) {
                        MediaType.MOVIE -> item.runtimeMinutes != null && item.runtimeMinutes <= 120
                        MediaType.TV -> item.runtimeMinutes == null || item.runtimeMinutes <= 60
                    }
                } else {
                    true
                }
            }.sortedWith(
                compareByDescending<WatchItemEntity> { it.shelf == WatchShelf.WATCHING }
                    .thenByDescending { it.shelf == WatchShelf.UP_NEXT }
                    .thenByDescending { it.rtScore ?: 0 }
                    .thenByDescending { it.imdbScore ?: 0.0 }
                    .thenByDescending { it.addedAtEpochMs },
            )

            activeWatch.forEach { item ->
                val kind = if (item.mediaType == MediaType.MOVIE) AiMediaKind.MOVIE else AiMediaKind.TV
                val myServices = IndexRepository.decodeProviders(item.streamingProvidersJson)
                    .filter { it.providerId in subscribedProviderIds }
                    .joinToString(", ") { it.providerName }
                val genres = IndexRepository.decodeStringList(item.genresJson).take(2).joinToString(", ")
                val runtime = item.runtimeMinutes?.let { "${it}m" } ?: ""
                val rt = item.rtScore?.let { "RT $it%" } ?: ""
                val year = item.releaseYear?.toString() ?: ""
                val meta = listOfNotNull(
                    year.takeIf { it.isNotBlank() },
                    runtime.takeIf { it.isNotBlank() },
                    genres.takeIf { it.isNotBlank() },
                    rt.takeIf { it.isNotBlank() },
                    item.shelf.displayName,
                    myServices.takeIf { it.isNotBlank() }?.let { "on $it" },
                ).joinToString(" · ")
                candidates.add(
                    DecideTonightCandidate(
                        candidateId = "watch:${item.id}",
                        title = item.title,
                        mediaKind = kind,
                        watchItem = item,
                        summaryLine = "[watch:${item.id}] ${kind.name}: ${item.title} ($meta)",
                    ),
                )
            }
        }

        return candidates.take(maxCandidates)
    }

    fun buildDecideTonightPrompt(
        candidates: List<DecideTonightCandidate>,
        tasteBooks: List<BookEntity>,
        tasteWatchItems: List<WatchItemEntity>,
        subscribedProviderIds: Set<Int>,
        filters: DecideTonightFilters,
    ): String = buildString {
        val mood = filters.moodConstraint.trim()
        val myServiceNames = subscribedProviderIds
            .mapNotNull { StreamingCatalog.nameFor(it) }
            .sorted()
        appendLine("Pick up to 3 best options for tonight STRICTLY from the candidate backlog below.")
        if (mood.isNotEmpty()) {
            appendLine("Mood or request: $mood")
        }
        val activeFlags = buildList {
            if (filters.mediaFilter != AiMediaFilter.ANY) add("Media=${filters.mediaFilter.displayName}")
            if (filters.myServicesOnly && myServiceNames.isNotEmpty()) {
                add("Streaming=${myServiceNames.joinToString(", ")}")
            }
            if (filters.libbyAvailableOnly) add("LibbyAvailable=true")
            if (filters.underTwoHoursOnly) add("Under2Hours=true")
        }
        if (activeFlags.isNotEmpty()) {
            appendLine("Pre-applied constraints: ${activeFlags.joinToString(" | ")}")
        }
        appendLine()

        val favorites = buildList {
            tasteBooks.filter { it.shelf == BookShelf.FINISHED && (it.personalRating ?: 0.0) >= 4.0 }
                .sortedByDescending { it.personalRating ?: 0.0 }
                .take(8)
                .forEach { add("${it.title} (${it.personalRating}/5)") }
            tasteWatchItems.filter { it.shelf == WatchShelf.WATCHED && (it.personalRating ?: 0.0) >= 4.0 }
                .sortedByDescending { it.personalRating ?: 0.0 }
                .take(10)
                .forEach { add("${it.title} (${it.personalRating}/5)") }
        }
        if (favorites.isNotEmpty()) {
            appendLine("## High-Rated Taste Signals")
            appendLine(favorites.joinToString("; "))
            appendLine()
        }

        appendLine("## Candidates (Choose ONLY from these candidate_id values)")
        candidates.forEach { appendLine(it.summaryLine) }
    }.trim()

    fun buildBookCatchUpPrompt(
        book: BookEntity,
        boundary: CatchUpBoundary,
    ): String = buildString {
        appendLine("Create a spoiler-free catch-up brief for the book \"${book.title}\".")
        if (book.author.isNotBlank()) appendLine("Author: ${book.author}")
        book.seriesName?.takeIf { it.isNotBlank() }?.let { series ->
            val pos = book.seriesPosition?.let { " #$it" } ?: ""
            appendLine("Series: $series$pos")
        }
        book.releaseDate?.takeIf { it.isNotBlank() }?.let { appendLine("Release date: $it") }
        book.pageCount?.takeIf { it > 0 }?.let { appendLine("Length: $it pages") }
        appendLine()
        appendLine(boundary.promptInstruction)
        book.notes?.trim()?.takeIf { it.isNotEmpty() }?.let {
            appendLine()
            appendLine("Reader's own notes so far (safe context): $it")
        }
    }.trim()

    fun buildTvCatchUpPrompt(
        item: WatchItemEntity,
        boundary: CatchUpBoundary,
    ): String = buildString {
        appendLine("Create a spoiler-free \"Previously On…\" catch-up brief for the TV series \"${item.title}\".")
        item.releaseYear?.let { appendLine("First aired: $it") }
        item.directorOrCreator?.takeIf { it.isNotBlank() }?.let { appendLine("Creator: $it") }
        item.seasonCount?.takeIf { it > 0 }?.let { appendLine("Total seasons known: $it") }
        appendLine()
        appendLine(boundary.promptInstruction)
        item.notes?.trim()?.takeIf { it.isNotEmpty() }?.let {
            appendLine()
            appendLine("Viewer's own notes so far (safe context): $it")
        }
    }.trim()

    // --- Parsers ---

    fun parseDiscoverResponse(
        json: JSONObject,
        model: String,
        generatedAtEpochMs: Long,
    ): DiscoverRecommendationsResponse? {
        val headline = json.optString("headline", "").trim()
        val picksArr = json.optJSONArray("picks") ?: return null
        val picks = parseRecommendationsArray(picksArr)
        if (picks.isEmpty()) return null
        return DiscoverRecommendationsResponse(
            headline = headline.ifEmpty { "Tailored Picks from Your Index" },
            picks = picks,
            model = model,
            generatedAtEpochMs = generatedAtEpochMs,
        )
    }

    fun parseTasteProfileResponse(
        json: JSONObject,
        model: String,
        generatedAtEpochMs: Long,
    ): TasteProfileResponse? {
        val headline = json.optString("headline", "").trim()
        val summary = json.optString("summary", "").trim()
        if (headline.isEmpty() || summary.isEmpty()) return null
        return TasteProfileResponse(
            headline = headline,
            summary = summary,
            recurringThemes = parseStringArray(json.optJSONArray("recurring_themes")),
            favoriteCreatorsAndGenres = parseStringArray(json.optJSONArray("favorite_creators_and_genres")),
            blindSpots = parseStringArray(json.optJSONArray("blind_spots")),
            wildcardPicks = json.optJSONArray("wildcard_picks")?.let(::parseRecommendationsArray).orEmpty(),
            model = model,
            generatedAtEpochMs = generatedAtEpochMs,
        )
    }

    fun parseDecideTonightResponse(
        json: JSONObject,
        validCandidateIds: Set<String>?,
        model: String,
        generatedAtEpochMs: Long,
    ): DecideTonightResponse? {
        val headline = json.optString("headline", "").trim()
        val arr = json.optJSONArray("picks") ?: return null
        val picks = buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val cid = obj.optString("candidate_id", "").trim()
                val title = obj.optString("title", "").trim()
                val whyNow = obj.optString("why_now", "").trim()
                val fitTag = obj.optString("fit_tag", "").trim().ifEmpty { "Pick" }
                if (cid.isEmpty() || title.isEmpty() || whyNow.isEmpty()) continue
                if (validCandidateIds != null && cid !in validCandidateIds) continue
                add(
                    DecideTonightPick(
                        candidateId = cid,
                        title = title,
                        mediaKind = AiMediaKind.fromRaw(obj.optString("media_kind")),
                        whyNow = whyNow,
                        fitTag = fitTag,
                    ),
                )
            }
        }
        if (picks.isEmpty()) return null
        return DecideTonightResponse(
            headline = headline.ifEmpty { "Top Picks from Your Backlog" },
            picks = picks,
            model = model,
            generatedAtEpochMs = generatedAtEpochMs,
        )
    }

    fun parsePhotoExtractedItems(json: JSONObject): List<PhotoExtractedItem> {
        val arr = json.optJSONArray("items") ?: return emptyList()
        val seen = mutableSetOf<String>()
        return buildList {
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i) ?: continue
                val title = obj.optString("title", "").trim()
                if (title.isEmpty()) continue
                val kind = AiMediaKind.fromRaw(obj.optString("media_kind"))
                val dedupeKey = "${kind.name}:${title.lowercase()}"
                if (!seen.add(dedupeKey)) continue
                val creator = obj.optString("creator", "").trim()
                val rawYear = obj.optInt("year", 0)
                val year = rawYear.takeIf { it in 1880..2100 }
                val note = obj.optString("note", "").trim().takeIf { it.isNotEmpty() }
                add(
                    PhotoExtractedItem(
                        title = title,
                        creator = creator,
                        mediaKind = kind,
                        year = year,
                        note = note,
                    ),
                )
            }
        }
    }

    fun parseCatchUpBrief(
        json: JSONObject,
        boundarySignature: String,
        model: String,
        generatedAtEpochMs: Long,
    ): CatchUpBrief? {
        val recapSummary = json.optString("recap_summary", "").trim()
        if (recapSummary.isEmpty()) return null
        val boundaryLabel = json.optString("boundary_label", "").trim().ifEmpty { "Spoiler-free" }
        val spoilerGuardNote = json.optString("spoiler_guard_note", "").trim()
        val charsArr = json.optJSONArray("key_characters")
        val characters = buildList {
            if (charsArr != null) {
                for (i in 0 until charsArr.length()) {
                    val obj = charsArr.optJSONObject(i) ?: continue
                    val name = obj.optString("name", "").trim()
                    val reminder = obj.optString("reminder", "").trim()
                    if (name.isNotEmpty() && reminder.isNotEmpty()) {
                        add(CatchUpCharacter(name = name, reminder = reminder))
                    }
                }
            }
        }
        val threads = parseStringArray(json.optJSONArray("open_threads"))
        return CatchUpBrief(
            boundaryLabel = boundaryLabel,
            boundarySignature = boundarySignature,
            recapSummary = recapSummary,
            keyCharacters = characters,
            openThreads = threads,
            spoilerGuardNote = spoilerGuardNote,
            model = model,
            generatedAtEpochMs = generatedAtEpochMs,
        )
    }

    private fun parseRecommendationsArray(arr: JSONArray): List<DiscoverRecommendation> = buildList {
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val title = obj.optString("title", "").trim()
            val why = obj.optString("why_it_fits", "").trim()
            if (title.isEmpty() || why.isEmpty()) continue
            add(
                DiscoverRecommendation(
                    title = title,
                    creatorOrYear = obj.optString("creator_or_year", "").trim(),
                    mediaKind = AiMediaKind.fromRaw(obj.optString("media_kind")),
                    whyItFits = why,
                    vibeTags = parseStringArray(obj.optJSONArray("vibe_tags")).take(4),
                    libbyHint = obj.optString("libby_hint", "").trim().takeIf { it.isNotEmpty() },
                ),
            )
        }
    }

    private fun parseStringArray(arr: JSONArray?): List<String> = buildList {
        if (arr == null) return@buildList
        for (i in 0 until arr.length()) {
            val s = arr.optString(i, "").trim()
            if (s.isNotEmpty()) add(s)
        }
    }
}
