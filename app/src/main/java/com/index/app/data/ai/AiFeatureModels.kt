package com.index.app.data.ai

import com.index.app.data.local.BookEntity
import com.index.app.data.local.WatchItemEntity
import com.index.app.domain.model.BookSearchResult
import com.index.app.domain.model.MediaType
import com.index.app.domain.model.WatchSearchResult

sealed class AiResult<out T> {
    data class Success<T>(val data: T, val fromCache: Boolean = false) : AiResult<T>()
    data class Error(val message: String) : AiResult<Nothing>()
}

enum class AiMediaKind(val displayName: String) {
    BOOK("Book"),
    MOVIE("Movie"),
    TV("TV"),
    ;

    fun toWatchMediaTypeOrNull(): MediaType? = when (this) {
        MOVIE -> MediaType.MOVIE
        TV -> MediaType.TV
        BOOK -> null
    }

    companion object {
        fun fromRaw(raw: String?): AiMediaKind = when (raw?.trim()?.uppercase()) {
            "MOVIE", "FILM" -> MOVIE
            "TV", "SHOW", "SERIES", "MINISERIES", "TV_SHOW" -> TV
            else -> BOOK
        }
    }
}

enum class AiMediaFilter(val displayName: String) {
    ANY("Any"),
    BOOK("Book"),
    MOVIE("Movie"),
    TV("TV"),
}

data class DiscoverRecommendation(
    val title: String,
    val creatorOrYear: String,
    val mediaKind: AiMediaKind,
    val whyItFits: String,
    val vibeTags: List<String> = emptyList(),
    val libbyHint: String? = null,
)

data class DiscoverRecommendationsResponse(
    val headline: String,
    val picks: List<DiscoverRecommendation>,
    val model: String,
    val generatedAtEpochMs: Long,
)

data class TasteProfileResponse(
    val headline: String,
    val summary: String,
    val recurringThemes: List<String>,
    val favoriteCreatorsAndGenres: List<String>,
    val blindSpots: List<String>,
    val wildcardPicks: List<DiscoverRecommendation>,
    val model: String,
    val generatedAtEpochMs: Long,
)

data class DecideTonightFilters(
    val mediaFilter: AiMediaFilter = AiMediaFilter.ANY,
    val myServicesOnly: Boolean = false,
    val libbyAvailableOnly: Boolean = false,
    val underTwoHoursOnly: Boolean = false,
    val moodConstraint: String = "",
)

data class DecideTonightCandidate(
    val candidateId: String,
    val title: String,
    val mediaKind: AiMediaKind,
    val book: BookEntity? = null,
    val watchItem: WatchItemEntity? = null,
    val summaryLine: String,
)

data class DecideTonightPick(
    val candidateId: String,
    val title: String,
    val mediaKind: AiMediaKind,
    val whyNow: String,
    val fitTag: String,
)

data class DecideTonightResponse(
    val headline: String,
    val picks: List<DecideTonightPick>,
    val model: String,
    val generatedAtEpochMs: Long,
)

data class PhotoExtractedItem(
    val title: String,
    val creator: String,
    val mediaKind: AiMediaKind,
    val year: Int? = null,
    val note: String? = null,
)

data class CatchUpCharacter(
    val name: String,
    val reminder: String,
)

data class CatchUpBrief(
    val boundaryLabel: String,
    val boundarySignature: String,
    val recapSummary: String,
    val keyCharacters: List<CatchUpCharacter>,
    val openThreads: List<String>,
    val spoilerGuardNote: String,
    val model: String,
    val generatedAtEpochMs: Long,
)

data class ResolvedAiMediaItem(
    val title: String,
    val creatorOrYear: String,
    val mediaKind: AiMediaKind,
    val bookMatch: BookSearchResult? = null,
    val watchMatch: WatchSearchResult? = null,
    val coverOrPosterUrl: String? = null,
    val subtitle: String = creatorOrYear,
    val alreadyInLibrary: Boolean = false,
    val existingItemId: Long? = null,
    val hintBadge: String? = null,
)
