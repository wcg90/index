package com.index.app.ui.watch

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.index.app.IndexAppContainer
import com.index.app.data.local.WatchItemEntity
import com.index.app.data.preferences.SettingsRepository
import com.index.app.data.preferences.UserSettings
import com.index.app.data.repository.IndexRepository
import com.index.app.domain.model.CompletionHistoryHelper
import com.index.app.domain.model.LibrarySearchMatcher
import com.index.app.domain.model.MediaType
import com.index.app.domain.model.TvProgressHelper
import com.index.app.domain.model.WatchSearchResult
import com.index.app.domain.model.WatchShelf
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale

enum class WatchSpecialFilter {
    ALL,
    MY_SERVICES,
    IN_THEATERS,
    ON_GOOGLE_TV,
}

enum class WatchSort(val displayName: String) {
    RECENTLY_ADDED("Added"),
    TITLE("Title A–Z"),
    MY_RATING("My Rating"),
    RT_SCORE("RT %"),
    IMDB_SCORE("IMDb"),
    RELEASE_YEAR("Year"),
    WATCHED_DATE("Watched"),
    MOST_WATCHED("Most Watched"),
}

data class WatchUiState(
    val allItems: List<WatchItemEntity> = emptyList(),
    val filteredItems: List<WatchItemEntity> = emptyList(),
    val selectedShelf: WatchShelf? = null,
    val selectedTag: String? = null,
    val allTags: List<String> = emptyList(),
    val specialFilter: WatchSpecialFilter = WatchSpecialFilter.ALL,
    val selectedProviderId: Int? = null,
    val selectedSort: WatchSort = WatchSort.RECENTLY_ADDED,
    val searchQuery: String = "",
    val useGridView: Boolean = false,
    val remoteResults: List<WatchSearchResult> = emptyList(),
    val isSearchingRemote: Boolean = false,
    val remoteError: String? = null,
    val inlineRemoteResults: List<WatchSearchResult> = emptyList(),
    val isSearchingInlineRemote: Boolean = false,
    val inlineRemoteError: String? = null,
    val inlineSearchedQuery: String = "",
    val addingTmdbIds: Set<Int> = emptySet(),
    val isRefreshingMetadata: Boolean = false,
    val statusMessage: String? = null,
    val canUndoDelete: Boolean = false,
)

class WatchViewModel(
    private val mediaType: MediaType,
    private val repository: IndexRepository,
    private val settingsRepository: SettingsRepository,
) : ViewModel() {

    private val selectedShelf = MutableStateFlow<WatchShelf?>(null)
    private val selectedTag = MutableStateFlow<String?>(null)
    private val specialFilter = MutableStateFlow(WatchSpecialFilter.ALL)
    private val selectedProviderId = MutableStateFlow<Int?>(null)
    private val selectedSort = MutableStateFlow(WatchSort.RECENTLY_ADDED)
    private val searchQuery = MutableStateFlow("")
    private val remoteResults = MutableStateFlow<List<WatchSearchResult>>(emptyList())
    private val isSearchingRemote = MutableStateFlow(false)
    private val remoteError = MutableStateFlow<String?>(null)
    private val inlineRemoteResults = MutableStateFlow<List<WatchSearchResult>>(emptyList())
    private val isSearchingInlineRemote = MutableStateFlow(false)
    private val inlineRemoteError = MutableStateFlow<String?>(null)
    private val inlineSearchedQuery = MutableStateFlow("")
    private val addingTmdbIds = MutableStateFlow<Set<Int>>(emptySet())
    private val isRefreshingMetadata = MutableStateFlow(false)
    private val statusMessage = MutableStateFlow<String?>(null)
    private val canUndoDelete = MutableStateFlow(false)
    private var lastDeletedItem: WatchItemEntity? = null
    private var inlineSearchJob: Job? = null

    private val filterFlow = combine(
        selectedShelf,
        specialFilter,
        selectedProviderId,
        selectedSort,
        combine(searchQuery, selectedTag) { q, t -> q to t },
    ) { shelf, special, providerId, sort, qtPair ->
        FilterParams(shelf, special, providerId, sort, qtPair.first, qtPair.second)
    }

    private val remoteFlow = combine(
        remoteResults,
        isSearchingRemote,
        remoteError,
        isRefreshingMetadata,
        combine(statusMessage, canUndoDelete) { m, u -> m to u },
    ) { results, searching, err, refreshing, muPair ->
        RemoteParams(results, searching, err, refreshing, muPair.first, muPair.second)
    }

    private val inlineSearchFlow = combine(
        inlineRemoteResults,
        isSearchingInlineRemote,
        inlineRemoteError,
        inlineSearchedQuery,
        addingTmdbIds,
    ) { results, searching, err, searchedQuery, addingIds ->
        InlineSearchParams(results, searching, err, searchedQuery, addingIds)
    }

    val uiState: StateFlow<WatchUiState> = combine(
        repository.observeWatchItems(mediaType),
        settingsRepository.settingsFlow,
        filterFlow,
        remoteFlow,
        inlineSearchFlow,
    ) { items, settings, filter, remote, inline ->
        val allTags = items
            .flatMap { IndexRepository.decodeStringList(it.tagsJson) }
            .distinctBy { it.lowercase(Locale.ROOT) }
            .sortedBy { it.lowercase(Locale.ROOT) }
        val filtered = applyFilters(items, settings, filter)
        val sorted = applySort(filtered, filter.sort)
        WatchUiState(
            allItems = items,
            filteredItems = sorted,
            selectedShelf = filter.shelf,
            selectedTag = filter.tag,
            allTags = allTags,
            specialFilter = filter.special,
            selectedProviderId = filter.providerId,
            selectedSort = filter.sort,
            searchQuery = filter.query,
            useGridView = settings.useGridView,
            remoteResults = remote.results,
            isSearchingRemote = remote.searching,
            remoteError = remote.error,
            inlineRemoteResults = inline.results,
            isSearchingInlineRemote = inline.searching,
            inlineRemoteError = inline.error,
            inlineSearchedQuery = inline.searchedQuery,
            addingTmdbIds = inline.addingIds,
            isRefreshingMetadata = remote.refreshing,
            statusMessage = remote.statusMessage,
            canUndoDelete = remote.canUndoDelete,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WatchUiState())

    private fun applyFilters(
        items: List<WatchItemEntity>,
        settings: UserSettings,
        filter: FilterParams,
    ): List<WatchItemEntity> {
        val subscribedIds = settings.selectedStreamingProviderIds
        return items.filter { item ->
            val shelfMatch = filter.shelf == null || item.shelf == filter.shelf
            val queryMatch = LibrarySearchMatcher.matchesWatchQuery(item, filter.query)
            val tagMatch = filter.tag == null || IndexRepository.decodeStringList(item.tagsJson)
                .any { it.equals(filter.tag, ignoreCase = true) }
            val providers = IndexRepository.decodeProviders(item.streamingProvidersJson)
            val specialMatch = when (filter.special) {
                WatchSpecialFilter.ALL -> true
                WatchSpecialFilter.MY_SERVICES -> providers.any { it.providerId in subscribedIds }
                WatchSpecialFilter.IN_THEATERS -> item.inTheaters
                WatchSpecialFilter.ON_GOOGLE_TV -> item.onGoogleTv
            }
            val providerMatch = filter.providerId == null || providers.any { it.providerId == filter.providerId }
            shelfMatch && queryMatch && tagMatch && specialMatch && providerMatch
        }
    }

    private fun applySort(items: List<WatchItemEntity>, sort: WatchSort): List<WatchItemEntity> = when (sort) {
        WatchSort.RECENTLY_ADDED -> items.sortedByDescending { it.addedAtEpochMs }
        WatchSort.TITLE -> items.sortedBy { it.title.lowercase(Locale.ROOT) }
        WatchSort.MY_RATING -> items.sortedWith(
            compareByDescending<WatchItemEntity> { it.personalRating ?: -1.0 }
                .thenBy { it.title.lowercase(Locale.ROOT) },
        )
        WatchSort.RT_SCORE -> items.sortedWith(
            compareByDescending<WatchItemEntity> { it.rtScore ?: -1 }
                .thenBy { it.title.lowercase(Locale.ROOT) },
        )
        WatchSort.IMDB_SCORE -> items.sortedWith(
            compareByDescending<WatchItemEntity> { it.imdbScore ?: -1.0 }
                .thenBy { it.title.lowercase(Locale.ROOT) },
        )
        WatchSort.RELEASE_YEAR -> items.sortedWith(
            compareByDescending<WatchItemEntity> { it.releaseYear ?: -1 }
                .thenBy { it.title.lowercase(Locale.ROOT) },
        )
        WatchSort.WATCHED_DATE -> items.sortedWith(
            compareByDescending<WatchItemEntity> { it.watchedAtEpochMs ?: -1L }
                .thenBy { it.title.lowercase(Locale.ROOT) },
        )
        WatchSort.MOST_WATCHED -> items.sortedWith(
            compareByDescending<WatchItemEntity> {
                CompletionHistoryHelper.completionCount(
                    it.completedDatesJson,
                    it.watchedAtEpochMs,
                    isCompletedShelf = it.shelf == WatchShelf.WATCHED,
                )
            }.thenByDescending { it.watchedAtEpochMs ?: -1L }
                .thenBy { it.title.lowercase(Locale.ROOT) },
        )
    }

    fun selectShelf(shelf: WatchShelf?) {
        selectedShelf.value = shelf
    }

    fun selectTag(tag: String?) {
        selectedTag.value = tag
    }

    fun toggleGridView() {
        viewModelScope.launch {
            val current = settingsRepository.getSnapshot().useGridView
            settingsRepository.setUseGridView(!current)
        }
    }

    fun selectSpecialFilter(filter: WatchSpecialFilter) {
        specialFilter.value = filter
        if (filter != WatchSpecialFilter.ALL) {
            selectedProviderId.value = null
        }
    }

    fun selectProvider(providerId: Int?) {
        selectedProviderId.value = providerId
        if (providerId != null) {
            specialFilter.value = WatchSpecialFilter.ALL
        }
    }

    fun selectSort(sort: WatchSort) {
        selectedSort.value = sort
    }

    fun updateSearchQuery(query: String) {
        searchQuery.value = query
        inlineSearchJob?.cancel()
        val trimmed = query.trim()
        if (trimmed.length < 2) {
            inlineRemoteResults.value = emptyList()
            inlineRemoteError.value = null
            isSearchingInlineRemote.value = false
            inlineSearchedQuery.value = ""
        } else {
            inlineRemoteError.value = null
            isSearchingInlineRemote.value = true
            inlineSearchJob = viewModelScope.launch {
                delay(300L)
                executeInlineRemoteSearch(trimmed)
            }
        }
    }

    fun triggerInlineRemoteSearchNow() {
        val trimmed = searchQuery.value.trim()
        if (trimmed.isEmpty()) return
        inlineSearchJob?.cancel()
        inlineSearchJob = viewModelScope.launch {
            executeInlineRemoteSearch(trimmed)
        }
    }

    private suspend fun executeInlineRemoteSearch(trimmedQuery: String) {
        val settings = settingsRepository.getSnapshot()
        if (!currentCoroutineContext().isActive || searchQuery.value.trim() != trimmedQuery) return
        if (settings.tmdbApiKey.isBlank()) {
            inlineRemoteResults.value = emptyList()
            inlineRemoteError.value = null
            isSearchingInlineRemote.value = false
            inlineSearchedQuery.value = trimmedQuery
            return
        }
        isSearchingInlineRemote.value = true
        inlineRemoteError.value = null
        try {
            val result = repository.searchWatchMedia(settings.tmdbApiKey, mediaType, trimmedQuery)
            if (!currentCoroutineContext().isActive || searchQuery.value.trim() != trimmedQuery) return
            result.fold(
                onSuccess = { results ->
                    inlineRemoteResults.value = results
                    inlineSearchedQuery.value = trimmedQuery
                },
                onFailure = { err ->
                    inlineRemoteResults.value = emptyList()
                    inlineRemoteError.value = err.message ?: "TMDB search failed"
                    inlineSearchedQuery.value = trimmedQuery
                },
            )
        } finally {
            if (searchQuery.value.trim() == trimmedQuery) {
                isSearchingInlineRemote.value = false
            }
        }
    }

    fun clearStatusMessage() {
        statusMessage.value = null
        canUndoDelete.value = false
    }

    fun searchRemote(query: String) {
        viewModelScope.launch {
            val settings = settingsRepository.getSnapshot()
            if (settings.tmdbApiKey.isBlank()) {
                remoteError.value = "Add your TMDB API key in Settings to search."
                return@launch
            }
            isSearchingRemote.value = true
            remoteError.value = null
            repository.searchWatchMedia(settings.tmdbApiKey, mediaType, query).fold(
                onSuccess = { remoteResults.value = it },
                onFailure = { remoteError.value = it.message ?: "TMDB search failed" },
            )
            isSearchingRemote.value = false
        }
    }

    fun clearRemoteSearch() {
        remoteResults.value = emptyList()
        remoteError.value = null
    }

    fun addFromTmdb(result: WatchSearchResult, shelf: WatchShelf) {
        if (result.tmdbId in addingTmdbIds.value) return
        viewModelScope.launch {
            addingTmdbIds.value = addingTmdbIds.value + result.tmdbId
            try {
                val settings = settingsRepository.getSnapshot()
                repository.addWatchItemFromTmdbWithStatus(
                    result = result,
                    tmdbApiKey = settings.tmdbApiKey,
                    omdbApiKey = settings.omdbApiKey,
                    shelf = shelf,
                ).fold(
                    onSuccess = { (item, isNew) ->
                        statusMessage.value = if (isNew) {
                            "Added ${item.title} to ${shelf.displayName}"
                        } else {
                            "${item.title} is already in your library (${item.shelf.displayName})."
                        }
                    },
                    onFailure = { statusMessage.value = "Failed to add: ${it.message}" },
                )
            } finally {
                addingTmdbIds.value = addingTmdbIds.value - result.tmdbId
            }
        }
    }

    fun saveItem(item: WatchItemEntity) {
        viewModelScope.launch {
            val watchedAt = if (item.shelf == WatchShelf.WATCHED) {
                item.watchedAtEpochMs ?: System.currentTimeMillis()
            } else {
                item.watchedAtEpochMs
            }
            val datesJson = if (item.shelf == WatchShelf.WATCHED && watchedAt != null && item.completedDatesJson == null) {
                CompletionHistoryHelper.encodeDates(listOf(watchedAt))
            } else {
                item.completedDatesJson
            }
            repository.saveWatchItem(
                item.copy(
                    watchedAtEpochMs = watchedAt,
                    completedDatesJson = datesJson,
                ),
            )
            if (item.id == 0L) {
                statusMessage.value = "Added ${item.title} to ${item.shelf.displayName}"
            }
        }
    }

    fun deleteItem(item: WatchItemEntity) {
        viewModelScope.launch {
            lastDeletedItem = item
            repository.deleteWatchItem(item)
            canUndoDelete.value = true
            statusMessage.value = "Deleted ${item.title}"
        }
    }

    fun undoDeleteItem() {
        val toRestore = lastDeletedItem ?: return
        lastDeletedItem = null
        canUndoDelete.value = false
        viewModelScope.launch {
            repository.saveWatchItem(toRestore.copy(id = 0, deletedAtEpochMs = null))
            statusMessage.value = "Restored ${toRestore.title}"
        }
    }

    fun quickMoveShelf(item: WatchItemEntity, shelf: WatchShelf) {
        val now = System.currentTimeMillis()
        val (datesJson, latestWatched) = if (shelf == WatchShelf.WATCHED && item.shelf != WatchShelf.WATCHED) {
            CompletionHistoryHelper.recordCompletionIfNewDay(item.completedDatesJson, item.watchedAtEpochMs, now)
        } else if (shelf == WatchShelf.WATCHED) {
            item.completedDatesJson to (item.watchedAtEpochMs ?: now)
        } else {
            item.completedDatesJson to item.watchedAtEpochMs
        }
        val updated = item.copy(
            shelf = shelf,
            watchedAtEpochMs = latestWatched,
            completedDatesJson = datesJson,
        )
        saveItem(updated)
        statusMessage.value = "Moved ${item.title} to ${shelf.displayName}"
    }

    fun logRewatch(item: WatchItemEntity, dateEpochMs: Long = System.currentTimeMillis()) {
        val (newJson, newLatest) = CompletionHistoryHelper.addCompletionDate(
            existingJson = item.completedDatesJson,
            existingPrimaryDate = item.watchedAtEpochMs,
            newDateEpochMs = dateEpochMs,
        )
        val newCount = CompletionHistoryHelper.decodeDates(newJson).size
        saveItem(
            item.copy(
                shelf = WatchShelf.WATCHED,
                completedDatesJson = newJson,
                watchedAtEpochMs = newLatest,
            ),
        )
        statusMessage.value = if (newCount > 1) {
            "Logged rewatch of ${item.title} (${newCount}×)"
        } else {
            "Logged watch date for ${item.title}"
        }
    }

    fun startRewatch(item: WatchItemEntity) {
        val preservedJson = CompletionHistoryHelper.encodeDates(
            CompletionHistoryHelper.effectiveDates(item.completedDatesJson, item.watchedAtEpochMs),
        )
        saveItem(
            item.copy(
                shelf = WatchShelf.WATCHING,
                currentSeason = if (item.mediaType == MediaType.TV) 1 else item.currentSeason,
                currentEpisode = if (item.mediaType == MediaType.TV) 0 else item.currentEpisode,
                completedDatesJson = preservedJson,
            ),
        )
        statusMessage.value = "Started rewatching ${item.title}"
    }

    fun removeCompletedDate(item: WatchItemEntity, indexInAscendingList: Int) {
        val (newJson, newLatest) = CompletionHistoryHelper.removeCompletionDateAt(
            existingJson = item.completedDatesJson,
            existingPrimaryDate = item.watchedAtEpochMs,
            indexInAscendingList = indexInAscendingList,
        )
        saveItem(
            item.copy(
                completedDatesJson = newJson,
                watchedAtEpochMs = newLatest,
            ),
        )
        statusMessage.value = "Removed date from ${item.title}"
    }

    fun toggleGoogleTv(item: WatchItemEntity) {
        viewModelScope.launch {
            repository.saveWatchItem(item.copy(onGoogleTv = !item.onGoogleTv))
        }
    }

    fun incrementEpisode(item: WatchItemEntity) {
        viewModelScope.launch {
            val counts = IndexRepository.decodeIntMap(item.seasonEpisodeCountsJson)
            val advance = TvProgressHelper.advanceEpisode(
                currentSeason = item.currentSeason,
                currentEpisode = item.currentEpisode,
                seasonEpisodeCounts = counts,
                seasonCount = item.seasonCount,
            )
            repository.saveWatchItem(
                item.copy(
                    currentSeason = advance.nextSeason,
                    currentEpisode = advance.nextEpisode,
                    shelf = WatchShelf.WATCHING,
                ),
            )
            if (advance.reachedSeriesFinale) {
                statusMessage.value = "Finished final episode of ${item.title}! Open details to mark Watched."
            }
        }
    }

    fun refreshMetadata(item: WatchItemEntity) {
        viewModelScope.launch {
            val settings = settingsRepository.getSnapshot()
            isRefreshingMetadata.value = true
            repository.refreshWatchMetadata(
                item = item,
                tmdbApiKey = settings.tmdbApiKey,
                omdbApiKey = settings.omdbApiKey,
                forceOmdb = true,
            ).fold(
                onSuccess = { statusMessage.value = "Updated metadata for ${it.title}" },
                onFailure = { statusMessage.value = it.message ?: "Refresh failed" },
            )
            isRefreshingMetadata.value = false
        }
    }

    fun refreshMissingMetadata() {
        viewModelScope.launch {
            if (isRefreshingMetadata.value) return@launch
            val settings = settingsRepository.getSnapshot()
            if (settings.tmdbApiKey.isBlank()) {
                statusMessage.value = "Add your TMDB API key in Settings first."
                return@launch
            }
            isRefreshingMetadata.value = true
            statusMessage.value = "Refreshing missing metadata…"
            repository.refreshMissingWatchMetadata(
                mediaType = mediaType,
                tmdbApiKey = settings.tmdbApiKey,
                omdbApiKey = settings.omdbApiKey,
            ).fold(
                onSuccess = { summary ->
                    statusMessage.value = if (summary.checked == 0) {
                        "All titles already have metadata."
                    } else {
                        "Updated ${summary.updated}/${summary.checked} title(s)" +
                            if (summary.failed > 0) " (${summary.failed} failed)." else "."
                    }
                },
                onFailure = { statusMessage.value = it.message ?: "Refresh failed" },
            )
            isRefreshingMetadata.value = false
        }
    }

    private data class FilterParams(
        val shelf: WatchShelf?,
        val special: WatchSpecialFilter,
        val providerId: Int?,
        val sort: WatchSort,
        val query: String,
        val tag: String?,
    )

    private data class RemoteParams(
        val results: List<WatchSearchResult>,
        val searching: Boolean,
        val error: String?,
        val refreshing: Boolean,
        val statusMessage: String?,
        val canUndoDelete: Boolean,
    )

    private data class InlineSearchParams(
        val results: List<WatchSearchResult>,
        val searching: Boolean,
        val error: String?,
        val searchedQuery: String,
        val addingIds: Set<Int>,
    )

    companion object {
        fun factory(container: IndexAppContainer, mediaType: MediaType): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    WatchViewModel(mediaType, container.repository, container.settingsRepository) as T
            }
    }
}
