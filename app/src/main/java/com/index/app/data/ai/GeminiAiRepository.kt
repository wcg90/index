package com.index.app.data.ai

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.index.app.data.importer.BookDeduplicator
import com.index.app.data.importer.WatchDeduplicator
import com.index.app.data.local.AiCacheDao
import com.index.app.data.local.AiCacheEntity
import com.index.app.data.local.BookEntity
import com.index.app.data.local.WatchItemEntity
import com.index.app.data.preferences.SettingsRepository
import com.index.app.data.repository.IndexRepository
import com.index.app.domain.model.BookFormat
import com.index.app.domain.model.BookShelf
import com.index.app.domain.model.MediaType
import com.index.app.domain.model.WatchShelf
import com.index.app.ui.GeminiPromptPreset
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONObject
import java.util.Locale

class GeminiAiRepository(
    context: Context,
    private val aiCacheDao: AiCacheDao,
    private val apiKeyStore: GeminiApiKeyStore,
    private val settingsRepository: SettingsRepository,
    private val indexRepository: IndexRepository,
    private val restClient: GeminiRestClient = GeminiRestClient(),
    private val isOnline: () -> Boolean = { hasValidatedInternet(context.applicationContext) },
) {

    fun observeDiscoverCache(preset: GeminiPromptPreset): Flow<DiscoverRecommendationsResponse?> =
        aiCacheDao.observeByKey(discoverCacheKey(preset)).map { entity ->
            entity?.let {
                runCatching {
                    IndexAiPromptBuilder.parseDiscoverResponse(
                        json = JSONObject(it.payloadJson),
                        model = it.model,
                        generatedAtEpochMs = it.generatedAtEpochMs,
                    )
                }.getOrNull()
            }
        }

    fun observeTasteProfileCache(): Flow<TasteProfileResponse?> =
        aiCacheDao.observeByKey(CACHE_KEY_TASTE_PROFILE).map { entity ->
            entity?.let {
                runCatching {
                    IndexAiPromptBuilder.parseTasteProfileResponse(
                        json = JSONObject(it.payloadJson),
                        model = it.model,
                        generatedAtEpochMs = it.generatedAtEpochMs,
                    )
                }.getOrNull()
            }
        }

    fun observeDecideTonightCache(): Flow<DecideTonightResponse?> =
        aiCacheDao.observeByKey(CACHE_KEY_DECIDE_TONIGHT).map { entity ->
            entity?.let {
                runCatching {
                    IndexAiPromptBuilder.parseDecideTonightResponse(
                        json = JSONObject(it.payloadJson),
                        validCandidateIds = null,
                        model = it.model,
                        generatedAtEpochMs = it.generatedAtEpochMs,
                    )
                }.getOrNull()
            }
        }

    fun observeLatestCatchUp(itemKey: String): Flow<CatchUpBrief?> =
        aiCacheDao.observeLatestForItem(KIND_CATCH_UP, itemKey).map { entity ->
            entity?.let {
                runCatching {
                    IndexAiPromptBuilder.parseCatchUpBrief(
                        json = JSONObject(it.payloadJson),
                        boundarySignature = it.boundarySignature.orEmpty(),
                        model = it.model,
                        generatedAtEpochMs = it.generatedAtEpochMs,
                    )
                }.getOrNull()
            }
        }

    suspend fun generateDiscover(
        preset: GeminiPromptPreset,
        moodConstraint: String,
        forceRefresh: Boolean = false,
    ): AiResult<DiscoverRecommendationsResponse> {
        val cacheKey = discoverCacheKey(preset)
        if (!forceRefresh && moodConstraint.isBlank()) {
            aiCacheDao.getByKey(cacheKey)?.let { cached ->
                runCatching {
                    IndexAiPromptBuilder.parseDiscoverResponse(
                        json = JSONObject(cached.payloadJson),
                        model = cached.model,
                        generatedAtEpochMs = cached.generatedAtEpochMs,
                    )
                }.getOrNull()?.let { return AiResult.Success(it, fromCache = true) }
            }
        }

        val apiKey = apiKeyStore.readKey()
            ?: return AiResult.Error("Add a Gemini API key in Settings first.")
        if (!isOnline()) return AiResult.Error("No internet connection. Try again when online.")

        val settings = settingsRepository.getSnapshot()
        val books = indexRepository.getAllBooksSnapshot()
        val watchItems = indexRepository.getAllWatchItemsSnapshot()
        val prompt = IndexAiPromptBuilder.buildDiscoverPrompt(
            books = books,
            watchItems = watchItems,
            preset = preset,
            subscribedProviderIds = settings.selectedStreamingProviderIds,
            moodConstraint = moodConstraint,
        )

        val result = restClient.generateStructuredJsonResult(
            apiKey = apiKey,
            systemInstruction = IndexAiPromptBuilder.DISCOVER_SYSTEM_INSTRUCTION,
            userInput = prompt,
            schema = IndexAiPromptBuilder.discoverSchema(),
            modelOverride = settings.geminiModel.modelId,
            thinkingLevel = settings.geminiModel.thinkingLevel,
        )
        val payload = when (result) {
            is GeminiJsonResult.Error -> return AiResult.Error(result.message)
            is GeminiJsonResult.Success -> result.json
        }
        val now = System.currentTimeMillis()
        val parsed = IndexAiPromptBuilder.parseDiscoverResponse(
            json = payload,
            model = settings.geminiModel.modelId,
            generatedAtEpochMs = now,
        ) ?: return AiResult.Error("Received an incomplete response from Gemini.")

        aiCacheDao.upsert(
            AiCacheEntity(
                cacheKey = cacheKey,
                kind = KIND_DISCOVER,
                payloadJson = payload.toString(),
                model = settings.geminiModel.modelId,
                generatedAtEpochMs = now,
            ),
        )
        return AiResult.Success(parsed, fromCache = false)
    }

    suspend fun generateTasteProfile(
        moodConstraint: String = "",
        forceRefresh: Boolean = false,
    ): AiResult<TasteProfileResponse> {
        if (!forceRefresh && moodConstraint.isBlank()) {
            aiCacheDao.getByKey(CACHE_KEY_TASTE_PROFILE)?.let { cached ->
                runCatching {
                    IndexAiPromptBuilder.parseTasteProfileResponse(
                        json = JSONObject(cached.payloadJson),
                        model = cached.model,
                        generatedAtEpochMs = cached.generatedAtEpochMs,
                    )
                }.getOrNull()?.let { return AiResult.Success(it, fromCache = true) }
            }
        }

        val apiKey = apiKeyStore.readKey()
            ?: return AiResult.Error("Add a Gemini API key in Settings first.")
        if (!isOnline()) return AiResult.Error("No internet connection. Try again when online.")

        val settings = settingsRepository.getSnapshot()
        val books = indexRepository.getAllBooksSnapshot()
        val watchItems = indexRepository.getAllWatchItemsSnapshot()
        val prompt = IndexAiPromptBuilder.buildDiscoverPrompt(
            books = books,
            watchItems = watchItems,
            preset = GeminiPromptPreset.TASTE_PROFILE,
            subscribedProviderIds = settings.selectedStreamingProviderIds,
            moodConstraint = moodConstraint,
        )

        val result = restClient.generateStructuredJsonResult(
            apiKey = apiKey,
            systemInstruction = IndexAiPromptBuilder.TASTE_PROFILE_SYSTEM_INSTRUCTION,
            userInput = prompt,
            schema = IndexAiPromptBuilder.tasteProfileSchema(),
            modelOverride = settings.geminiModel.modelId,
            thinkingLevel = settings.geminiModel.thinkingLevel,
        )
        val payload = when (result) {
            is GeminiJsonResult.Error -> return AiResult.Error(result.message)
            is GeminiJsonResult.Success -> result.json
        }
        val now = System.currentTimeMillis()
        val parsed = IndexAiPromptBuilder.parseTasteProfileResponse(
            json = payload,
            model = settings.geminiModel.modelId,
            generatedAtEpochMs = now,
        ) ?: return AiResult.Error("Received an incomplete Taste Profile from Gemini.")

        aiCacheDao.upsert(
            AiCacheEntity(
                cacheKey = CACHE_KEY_TASTE_PROFILE,
                kind = KIND_TASTE_PROFILE,
                payloadJson = payload.toString(),
                model = settings.geminiModel.modelId,
                generatedAtEpochMs = now,
            ),
        )
        return AiResult.Success(parsed, fromCache = false)
    }

    suspend fun generateDecideTonight(
        filters: DecideTonightFilters,
    ): AiResult<DecideTonightResponse> {
        val apiKey = apiKeyStore.readKey()
            ?: return AiResult.Error("Add a Gemini API key in Settings first.")
        if (!isOnline()) return AiResult.Error("No internet connection. Try again when online.")

        val settings = settingsRepository.getSnapshot()
        val books = indexRepository.getAllBooksSnapshot()
        val watchItems = indexRepository.getAllWatchItemsSnapshot()
        val candidates = IndexAiPromptBuilder.filterBacklogCandidates(
            books = books,
            watchItems = watchItems,
            subscribedProviderIds = settings.selectedStreamingProviderIds,
            filters = filters,
        )
        if (candidates.isEmpty()) {
            return AiResult.Error("No backlog items match those filters. Try loosening a toggle.")
        }

        val prompt = IndexAiPromptBuilder.buildDecideTonightPrompt(
            candidates = candidates,
            tasteBooks = books,
            tasteWatchItems = watchItems,
            subscribedProviderIds = settings.selectedStreamingProviderIds,
            filters = filters,
        )
        val validIds = candidates.map { it.candidateId }.toSet()

        val result = restClient.generateStructuredJsonResult(
            apiKey = apiKey,
            systemInstruction = IndexAiPromptBuilder.DECIDE_TONIGHT_SYSTEM_INSTRUCTION,
            userInput = prompt,
            schema = IndexAiPromptBuilder.decideTonightSchema(),
            modelOverride = settings.geminiModel.modelId,
            thinkingLevel = settings.geminiModel.thinkingLevel,
        )
        val payload = when (result) {
            is GeminiJsonResult.Error -> return AiResult.Error(result.message)
            is GeminiJsonResult.Success -> result.json
        }
        val now = System.currentTimeMillis()
        val parsed = IndexAiPromptBuilder.parseDecideTonightResponse(
            json = payload,
            validCandidateIds = validIds,
            model = settings.geminiModel.modelId,
            generatedAtEpochMs = now,
        ) ?: return AiResult.Error("Gemini didn't return valid picks from your backlog. Try again.")

        aiCacheDao.upsert(
            AiCacheEntity(
                cacheKey = CACHE_KEY_DECIDE_TONIGHT,
                kind = KIND_DECIDE_TONIGHT,
                payloadJson = payload.toString(),
                model = settings.geminiModel.modelId,
                generatedAtEpochMs = now,
            ),
        )
        return AiResult.Success(parsed, fromCache = false)
    }

    suspend fun extractTitlesFromImage(
        imagePayload: EncodedImagePayload,
    ): AiResult<List<PhotoExtractedItem>> {
        val apiKey = apiKeyStore.readKey()
            ?: return AiResult.Error("Add a Gemini API key in Settings first.")
        if (!isOnline()) return AiResult.Error("No internet connection. Try again when online.")

        val settings = settingsRepository.getSnapshot()
        val prompt =
            "Extract all distinct, clearly legible book, movie, and TV show titles from this image. " +
                "Include author/creator and year only if visible."

        val result = restClient.generateStructuredJsonWithImageResult(
            apiKey = apiKey,
            systemInstruction = IndexAiPromptBuilder.PHOTO_EXTRACTION_SYSTEM_INSTRUCTION,
            userText = prompt,
            imageBase64 = imagePayload.base64,
            imageMimeType = imagePayload.mimeType,
            schema = IndexAiPromptBuilder.photoExtractionSchema(),
            modelOverride = settings.geminiModel.modelId,
            thinkingLevel = settings.geminiModel.thinkingLevel,
        )
        val payload = when (result) {
            is GeminiJsonResult.Error -> return AiResult.Error(result.message)
            is GeminiJsonResult.Success -> result.json
        }
        val items = IndexAiPromptBuilder.parsePhotoExtractedItems(payload)
        if (items.isEmpty()) {
            return AiResult.Error("No legible book, movie, or TV titles were found in this image.")
        }
        return AiResult.Success(items, fromCache = false)
    }

    suspend fun generateBookCatchUp(
        book: BookEntity,
        customBoundaryOverride: String = "",
        forceRefresh: Boolean = false,
    ): AiResult<CatchUpBrief> {
        val itemKey = bookItemKey(book.id)
        val boundary = CatchUpBoundaryHelper.forBook(book, customBoundaryOverride)
        return generateCatchUpInternal(
            itemKey = itemKey,
            boundary = boundary,
            prompt = IndexAiPromptBuilder.buildBookCatchUpPrompt(book, boundary),
            forceRefresh = forceRefresh,
        )
    }

    suspend fun generateTvCatchUp(
        item: WatchItemEntity,
        customBoundaryOverride: String = "",
        forceRefresh: Boolean = false,
    ): AiResult<CatchUpBrief> {
        val itemKey = tvItemKey(item.id)
        val boundary = CatchUpBoundaryHelper.forTvShow(item, customBoundaryOverride)
        return generateCatchUpInternal(
            itemKey = itemKey,
            boundary = boundary,
            prompt = IndexAiPromptBuilder.buildTvCatchUpPrompt(item, boundary),
            forceRefresh = forceRefresh,
        )
    }

    private suspend fun generateCatchUpInternal(
        itemKey: String,
        boundary: CatchUpBoundary,
        prompt: String,
        forceRefresh: Boolean,
    ): AiResult<CatchUpBrief> {
        val cacheKey = "catchup:$itemKey:${boundary.signature}"
        if (!forceRefresh) {
            aiCacheDao.getByKey(cacheKey)?.let { cached ->
                runCatching {
                    IndexAiPromptBuilder.parseCatchUpBrief(
                        json = JSONObject(cached.payloadJson),
                        boundarySignature = boundary.signature,
                        model = cached.model,
                        generatedAtEpochMs = cached.generatedAtEpochMs,
                    )
                }.getOrNull()?.let { return AiResult.Success(it, fromCache = true) }
            }
        }

        val apiKey = apiKeyStore.readKey()
            ?: return AiResult.Error("Add a Gemini API key in Settings first.")
        if (!isOnline()) return AiResult.Error("No internet connection. Try again when online.")

        val settings = settingsRepository.getSnapshot()
        val result = restClient.generateStructuredJsonResult(
            apiKey = apiKey,
            systemInstruction = IndexAiPromptBuilder.CATCH_UP_SYSTEM_INSTRUCTION,
            userInput = prompt,
            schema = IndexAiPromptBuilder.catchUpSchema(),
            modelOverride = settings.geminiModel.modelId,
            thinkingLevel = settings.geminiModel.thinkingLevel,
        )
        val payload = when (result) {
            is GeminiJsonResult.Error -> return AiResult.Error(result.message)
            is GeminiJsonResult.Success -> result.json
        }
        val now = System.currentTimeMillis()
        val parsed = IndexAiPromptBuilder.parseCatchUpBrief(
            json = payload,
            boundarySignature = boundary.signature,
            model = settings.geminiModel.modelId,
            generatedAtEpochMs = now,
        ) ?: return AiResult.Error("Received an incomplete catch-up brief. Try again.")

        aiCacheDao.upsert(
            AiCacheEntity(
                cacheKey = cacheKey,
                kind = KIND_CATCH_UP,
                itemKey = itemKey,
                boundarySignature = boundary.signature,
                payloadJson = payload.toString(),
                model = settings.geminiModel.modelId,
                generatedAtEpochMs = now,
            ),
        )
        return AiResult.Success(parsed, fromCache = false)
    }

    /**
     * Resolves AI-suggested or photo-extracted titles against local library + metadata APIs
     * with bounded concurrency (`Semaphore(3)`) to avoid hammering upstream services.
     */
    suspend fun resolveMediaItems(
        items: List<Triple<String, String, AiMediaKind>>,
        yearHints: List<Int?> = emptyList(),
    ): List<ResolvedAiMediaItem> = coroutineScope {
        val settings = settingsRepository.getSnapshot()
        val existingBooks = indexRepository.getAllBooksSnapshot()
        val existingWatch = indexRepository.getAllWatchItemsSnapshot()
        val semaphore = Semaphore(3)

        items.mapIndexed { idx, (title, creatorOrYear, kind) ->
            async {
                semaphore.withPermit {
                    val yearHint = yearHints.getOrNull(idx)
                        ?: YEAR_REGEX.find(creatorOrYear)?.value?.toIntOrNull()
                    resolveSingleItem(
                        title = title,
                        creatorOrYear = creatorOrYear,
                        kind = kind,
                        yearHint = yearHint,
                        hardcoverToken = settings.hardcoverToken,
                        tmdbApiKey = settings.tmdbApiKey,
                        existingBooks = existingBooks,
                        existingWatch = existingWatch,
                    )
                }
            }
        }.awaitAll()
    }

    private suspend fun resolveSingleItem(
        title: String,
        creatorOrYear: String,
        kind: AiMediaKind,
        yearHint: Int?,
        hardcoverToken: String,
        tmdbApiKey: String,
        existingBooks: List<BookEntity>,
        existingWatch: List<WatchItemEntity>,
    ): ResolvedAiMediaItem {
        if (kind == AiMediaKind.BOOK) {
            val baseTarget = BookDeduplicator.normalizeBaseTitle(title)
            val localMatch = existingBooks.firstOrNull {
                baseTarget.isNotEmpty() && BookDeduplicator.normalizeBaseTitle(it.title) == baseTarget
            }
            val query = listOf(title.trim(), creatorOrYear.trim())
                .filter { it.isNotEmpty() && !it.matches(Regex("^\\d{4}$")) }
                .joinToString(" ")
            val bookMatch = runCatching {
                indexRepository.searchBooks(query.ifBlank { title }, hardcoverToken).getOrNull()
            }.getOrNull()?.let { results ->
                results.firstOrNull {
                    baseTarget.isNotEmpty() && BookDeduplicator.normalizeBaseTitle(it.title) == baseTarget
                } ?: results.firstOrNull()
            }
            val finalLocalMatch = localMatch ?: bookMatch?.let { m ->
                existingBooks.firstOrNull { b ->
                    (!m.isbn13.isNullOrBlank() && b.isbn13 == m.isbn13) ||
                        (!m.hardcoverId.isNullOrBlank() && b.hardcoverId == m.hardcoverId)
                }
            }
            val libbyBadge = finalLocalMatch?.let { b ->
                val map = IndexRepository.resolveLibbyAvailabilityMap(b)
                if (map.values.any { it.ebook?.isAvailable == true || it.audiobook?.isAvailable == true }) {
                    "Libby Available"
                } else {
                    null
                }
            }
            return ResolvedAiMediaItem(
                title = bookMatch?.title ?: title,
                creatorOrYear = bookMatch?.author?.takeIf { it.isNotBlank() } ?: creatorOrYear,
                mediaKind = kind,
                bookMatch = bookMatch,
                coverOrPosterUrl = bookMatch?.coverUrl ?: finalLocalMatch?.coverUrl,
                subtitle = listOfNotNull(
                    (bookMatch?.author ?: creatorOrYear).takeIf { it.isNotBlank() },
                    bookMatch?.pageCount?.takeIf { it > 0 }?.let { "${it}p" },
                ).joinToString(" · "),
                alreadyInLibrary = finalLocalMatch != null,
                existingItemId = finalLocalMatch?.id,
                hintBadge = libbyBadge,
            )
        } else {
            val mediaType = kind.toWatchMediaTypeOrNull() ?: MediaType.MOVIE
            val normTitle = WatchDeduplicator.normalizeTitle(title)
            val localMatch = existingWatch.firstOrNull { w ->
                w.mediaType == mediaType &&
                    WatchDeduplicator.normalizeTitle(w.title) == normTitle &&
                    (yearHint == null || w.releaseYear == null || w.releaseYear == yearHint)
            }
            val watchMatch = if (tmdbApiKey.isNotBlank()) {
                runCatching {
                    indexRepository.searchWatchMedia(tmdbApiKey, mediaType, title, yearHint).getOrNull()
                }.getOrNull()?.let { results ->
                    results.firstOrNull { WatchDeduplicator.normalizeTitle(it.title) == normTitle }
                        ?: results.firstOrNull()
                }
            } else {
                null
            }
            val finalLocalMatch = localMatch ?: watchMatch?.let { m ->
                existingWatch.firstOrNull { it.mediaType == mediaType && it.tmdbId == m.tmdbId }
            }
            return ResolvedAiMediaItem(
                title = watchMatch?.title ?: title,
                creatorOrYear = watchMatch?.releaseYear?.toString() ?: yearHint?.toString() ?: creatorOrYear,
                mediaKind = kind,
                watchMatch = watchMatch,
                coverOrPosterUrl = watchMatch?.posterUrl ?: finalLocalMatch?.posterUrl,
                subtitle = listOfNotNull(
                    (watchMatch?.releaseYear?.toString() ?: yearHint?.toString() ?: creatorOrYear)
                        .takeIf { it.isNotBlank() },
                    watchMatch?.voteAverage?.takeIf { it > 0.0 }?.let {
                        String.format(Locale.US, "TMDB %.1f", it)
                    },
                ).joinToString(" · "),
                alreadyInLibrary = finalLocalMatch != null,
                existingItemId = finalLocalMatch?.id,
            )
        }
    }

    suspend fun quickAddResolvedItem(
        resolved: ResolvedAiMediaItem,
        bookShelf: BookShelf = BookShelf.UP_NEXT,
        watchShelf: WatchShelf = WatchShelf.WATCHLIST,
    ): Result<Long> = runCatching {
        val settings = settingsRepository.getSnapshot()
        if (resolved.mediaKind == AiMediaKind.BOOK) {
            val match = resolved.bookMatch
            val entity = if (match != null) {
                BookEntity(
                    title = match.title,
                    author = match.author,
                    seriesName = match.seriesName,
                    seriesPosition = match.seriesPosition,
                    isbn13 = match.isbn13,
                    coverUrl = match.coverUrl,
                    pageCount = match.pageCount,
                    releaseDate = match.releaseDate,
                    shelf = bookShelf,
                    preferredFormat = BookFormat.KINDLE,
                    communityRating = match.communityRating,
                    communityRatingSource = match.communityRatingSource,
                    hardcoverId = match.hardcoverId,
                    hardcoverSlug = match.hardcoverSlug,
                    synopsis = match.synopsis,
                    genresJson = IndexRepository.encodeStringList(match.genres),
                )
            } else {
                BookEntity(
                    title = resolved.title,
                    author = resolved.creatorOrYear,
                    shelf = bookShelf,
                    preferredFormat = BookFormat.KINDLE,
                )
            }
            val savedId = indexRepository.saveBook(entity)
            savedId
        } else {
            val mediaType = resolved.mediaKind.toWatchMediaTypeOrNull() ?: MediaType.MOVIE
            val match = resolved.watchMatch
            if (match != null && settings.tmdbApiKey.isNotBlank()) {
                val (saved, _) = indexRepository.addWatchItemFromTmdbWithStatus(
                    result = match,
                    tmdbApiKey = settings.tmdbApiKey,
                    omdbApiKey = settings.omdbApiKey,
                    shelf = watchShelf,
                ).getOrThrow()
                saved.id
            } else {
                indexRepository.saveWatchItem(
                    WatchItemEntity(
                        mediaType = mediaType,
                        title = resolved.title,
                        releaseYear = resolved.creatorOrYear.toIntOrNull(),
                        shelf = watchShelf,
                    ),
                )
            }
        }
    }

    suspend fun startReadingBook(book: BookEntity): Long {
        val now = System.currentTimeMillis()
        return indexRepository.saveBook(
            book.copy(
                shelf = BookShelf.READING,
                startedAtEpochMs = book.startedAtEpochMs ?: now,
            ),
        )
    }

    suspend fun startWatchingItem(item: WatchItemEntity): Long =
        indexRepository.saveWatchItem(item.copy(shelf = WatchShelf.WATCHING))

    suspend fun clearAllCache() {
        aiCacheDao.clearAll()
    }

    companion object {
        const val KIND_DISCOVER = "DISCOVER"
        const val KIND_TASTE_PROFILE = "TASTE_PROFILE"
        const val KIND_DECIDE_TONIGHT = "DECIDE_TONIGHT"
        const val KIND_CATCH_UP = "CATCH_UP"

        const val CACHE_KEY_TASTE_PROFILE = "taste_profile"
        const val CACHE_KEY_DECIDE_TONIGHT = "decide_tonight"

        private val YEAR_REGEX = Regex("\\b(19|20)\\d{2}\\b")

        fun discoverCacheKey(preset: GeminiPromptPreset): String = "discover:${preset.name}"
        fun bookItemKey(bookId: Long): String = "book:$bookId"
        fun tvItemKey(watchId: Long): String = "tv:$watchId"

        fun hasValidatedInternet(context: Context): Boolean = runCatching {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
                ?: return false
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        }.getOrDefault(false)
    }
}
