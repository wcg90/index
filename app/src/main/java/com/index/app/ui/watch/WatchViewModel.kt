package com.index.app.ui.watch

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.index.app.IndexAppContainer
import com.index.app.data.local.WatchItemEntity
import com.index.app.data.preferences.SettingsRepository
import com.index.app.data.preferences.UserSettings
import com.index.app.data.repository.IndexRepository
import com.index.app.domain.model.MediaType
import com.index.app.domain.model.WatchSearchResult
import com.index.app.domain.model.WatchShelf
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class WatchSpecialFilter {
    ALL,
    MY_SERVICES,
    IN_THEATERS,
    ON_GOOGLE_TV,
}

data class WatchUiState(
    val allItems: List<WatchItemEntity> = emptyList(),
    val filteredItems: List<WatchItemEntity> = emptyList(),
    val selectedShelf: WatchShelf? = null,
    val specialFilter: WatchSpecialFilter = WatchSpecialFilter.ALL,
    val selectedProviderId: Int? = null,
    val searchQuery: String = "",
    val remoteResults: List<WatchSearchResult> = emptyList(),
    val isSearchingRemote: Boolean = false,
    val remoteError: String? = null,
    val isRefreshingMetadata: Boolean = false,
    val statusMessage: String? = null,
)

class WatchViewModel(
    private val mediaType: MediaType,
    private val repository: IndexRepository,
    private val settingsRepository: SettingsRepository,
) : ViewModel() {

    private val selectedShelf = MutableStateFlow<WatchShelf?>(null)
    private val specialFilter = MutableStateFlow(WatchSpecialFilter.ALL)
    private val selectedProviderId = MutableStateFlow<Int?>(null)
    private val searchQuery = MutableStateFlow("")
    private val remoteResults = MutableStateFlow<List<WatchSearchResult>>(emptyList())
    private val isSearchingRemote = MutableStateFlow(false)
    private val remoteError = MutableStateFlow<String?>(null)
    private val isRefreshingMetadata = MutableStateFlow(false)
    private val statusMessage = MutableStateFlow<String?>(null)

    private val filterFlow = combine(
        selectedShelf,
        specialFilter,
        selectedProviderId,
        searchQuery,
    ) { shelf, special, providerId, query ->
        FilterParams(shelf, special, providerId, query)
    }

    private val remoteFlow = combine(
        remoteResults,
        isSearchingRemote,
        remoteError,
        isRefreshingMetadata,
        statusMessage,
    ) { results, searching, err, refreshing, msg ->
        RemoteParams(results, searching, err, refreshing, msg)
    }

    val uiState: StateFlow<WatchUiState> = combine(
        repository.observeWatchItems(mediaType),
        settingsRepository.settingsFlow,
        filterFlow,
        remoteFlow,
    ) { items, settings, filter, remote ->
        val filtered = applyFilters(items, settings, filter)
        WatchUiState(
            allItems = items,
            filteredItems = filtered,
            selectedShelf = filter.shelf,
            specialFilter = filter.special,
            selectedProviderId = filter.providerId,
            searchQuery = filter.query,
            remoteResults = remote.results,
            isSearchingRemote = remote.searching,
            remoteError = remote.error,
            isRefreshingMetadata = remote.refreshing,
            statusMessage = remote.statusMessage,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), WatchUiState())

    private fun applyFilters(
        items: List<WatchItemEntity>,
        settings: UserSettings,
        filter: FilterParams,
    ): List<WatchItemEntity> {
        val q = filter.query.trim().lowercase()
        val subscribedIds = settings.selectedStreamingProviderIds
        return items.filter { item ->
            val shelfMatch = filter.shelf == null || item.shelf == filter.shelf
            val queryMatch = q.isEmpty() || item.title.lowercase().contains(q)
            val providers = IndexRepository.decodeProviders(item.streamingProvidersJson)
            val specialMatch = when (filter.special) {
                WatchSpecialFilter.ALL -> true
                WatchSpecialFilter.MY_SERVICES -> providers.any { it.providerId in subscribedIds }
                WatchSpecialFilter.IN_THEATERS -> item.inTheaters
                WatchSpecialFilter.ON_GOOGLE_TV -> item.onGoogleTv
            }
            val providerMatch = filter.providerId == null || providers.any { it.providerId == filter.providerId }
            shelfMatch && queryMatch && specialMatch && providerMatch
        }
    }

    fun selectShelf(shelf: WatchShelf?) {
        selectedShelf.value = shelf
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

    fun updateSearchQuery(query: String) {
        searchQuery.value = query
    }

    fun clearStatusMessage() {
        statusMessage.value = null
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
        viewModelScope.launch {
            val settings = settingsRepository.getSnapshot()
            repository.addWatchItemFromTmdb(
                result = result,
                tmdbApiKey = settings.tmdbApiKey,
                omdbApiKey = settings.omdbApiKey,
                shelf = shelf,
            ).fold(
                onSuccess = { statusMessage.value = "Added ${it.title}" },
                onFailure = { statusMessage.value = "Failed to add: ${it.message}" },
            )
        }
    }

    fun saveItem(item: WatchItemEntity) {
        viewModelScope.launch {
            val watchedAt = if (item.shelf == WatchShelf.WATCHED) {
                item.watchedAtEpochMs ?: System.currentTimeMillis()
            } else {
                item.watchedAtEpochMs
            }
            repository.saveWatchItem(item.copy(watchedAtEpochMs = watchedAt))
        }
    }

    fun deleteItem(item: WatchItemEntity) {
        viewModelScope.launch { repository.deleteWatchItem(item) }
    }

    fun toggleGoogleTv(item: WatchItemEntity) {
        viewModelScope.launch {
            repository.saveWatchItem(item.copy(onGoogleTv = !item.onGoogleTv))
        }
    }

    fun incrementEpisode(item: WatchItemEntity) {
        viewModelScope.launch {
            val season = item.currentSeason ?: 1
            val nextEp = (item.currentEpisode ?: 0) + 1
            repository.saveWatchItem(
                item.copy(
                    currentSeason = season,
                    currentEpisode = nextEp,
                    shelf = WatchShelf.WATCHING,
                ),
            )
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

    private data class FilterParams(
        val shelf: WatchShelf?,
        val special: WatchSpecialFilter,
        val providerId: Int?,
        val query: String,
    )

    private data class RemoteParams(
        val results: List<WatchSearchResult>,
        val searching: Boolean,
        val error: String?,
        val refreshing: Boolean,
        val statusMessage: String?,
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
