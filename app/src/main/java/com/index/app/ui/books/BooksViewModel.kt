package com.index.app.ui.books

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.index.app.IndexAppContainer
import com.index.app.data.importer.BookDeduplicator
import com.index.app.data.local.BookEntity
import com.index.app.data.preferences.SettingsRepository
import com.index.app.data.repository.IndexRepository
import com.index.app.domain.model.BookFormat
import com.index.app.domain.model.BookSearchResult
import com.index.app.domain.model.BookShelf
import com.index.app.domain.model.ConfiguredLibbyLibrary
import com.index.app.domain.model.LibrarySearchMatcher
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

enum class BookSort(val displayName: String) {
    RECENTLY_ADDED("Added"),
    TITLE("Title A–Z"),
    MY_RATING("My Rating"),
    COMMUNITY_RATING("Community"),
    SERIES("Series"),
}

data class BooksUiState(
    val allBooks: List<BookEntity> = emptyList(),
    val filteredBooks: List<BookEntity> = emptyList(),
    val selectedShelf: BookShelf? = null,
    val selectedFormat: BookFormat? = null,
    val selectedSort: BookSort = BookSort.RECENTLY_ADDED,
    val searchQuery: String = "",
    val groupBySeries: Boolean = false,
    val remoteResults: List<BookSearchResult> = emptyList(),
    val isSearchingRemote: Boolean = false,
    val remoteError: String? = null,
    val inlineRemoteResults: List<BookSearchResult> = emptyList(),
    val isSearchingInlineRemote: Boolean = false,
    val inlineRemoteError: String? = null,
    val inlineSearchedQuery: String = "",
    val checkingLibbyBookId: Long? = null,
    val isBatchCheckingLibby: Boolean = false,
    val statusMessage: String? = null,
    val libbyLibraries: List<ConfiguredLibbyLibrary> = ConfiguredLibbyLibrary.DEFAULT_LIBRARIES,
)

class BooksViewModel(
    private val repository: IndexRepository,
    private val settingsRepository: SettingsRepository,
) : ViewModel() {

    private val selectedShelf = MutableStateFlow<BookShelf?>(null)
    private val selectedFormat = MutableStateFlow<BookFormat?>(null)
    private val selectedSort = MutableStateFlow(BookSort.RECENTLY_ADDED)
    private val searchQuery = MutableStateFlow("")
    private val groupBySeries = MutableStateFlow(false)
    private val remoteResults = MutableStateFlow<List<BookSearchResult>>(emptyList())
    private val isSearchingRemote = MutableStateFlow(false)
    private val remoteError = MutableStateFlow<String?>(null)
    private val inlineRemoteResults = MutableStateFlow<List<BookSearchResult>>(emptyList())
    private val isSearchingInlineRemote = MutableStateFlow(false)
    private val inlineRemoteError = MutableStateFlow<String?>(null)
    private val inlineSearchedQuery = MutableStateFlow("")
    private val checkingLibbyBookId = MutableStateFlow<Long?>(null)
    private val isBatchCheckingLibby = MutableStateFlow(false)
    private val statusMessage = MutableStateFlow<String?>(null)
    private var inlineSearchJob: Job? = null

    private val filterFlow = combine(
        selectedShelf,
        selectedFormat,
        selectedSort,
        searchQuery,
        groupBySeries,
    ) { shelf, fmt, sort, query, group ->
        FilterParams(shelf, fmt, sort, query, group)
    }

    private val remoteFlow = combine(
        remoteResults,
        isSearchingRemote,
        remoteError,
        checkingLibbyBookId,
        combine(isBatchCheckingLibby, statusMessage) { batch, msg -> batch to msg },
    ) { results, searching, err, libbyId, batchPair ->
        RemoteParams(results, searching, err, libbyId, batchPair.first, batchPair.second)
    }

    private val inlineSearchFlow = combine(
        inlineRemoteResults,
        isSearchingInlineRemote,
        inlineRemoteError,
        inlineSearchedQuery,
    ) { results, searching, err, searchedQuery ->
        InlineSearchParams(results, searching, err, searchedQuery)
    }

    val uiState: StateFlow<BooksUiState> = combine(
        repository.observeBooks(),
        settingsRepository.settingsFlow,
        filterFlow,
        remoteFlow,
        inlineSearchFlow,
    ) { books, settings, filter, remote, inline ->
        val filtered = books.filter { book ->
            val shelfMatch = filter.shelf == null || book.shelf == filter.shelf
            val formatMatch = filter.format == null || book.preferredFormat == filter.format
            val queryMatch = LibrarySearchMatcher.matchesBookQuery(book, filter.query)
            shelfMatch && formatMatch && queryMatch
        }
        val sorted = when (filter.sort) {
            BookSort.RECENTLY_ADDED -> filtered.sortedByDescending { it.addedAtEpochMs }
            BookSort.TITLE -> filtered.sortedBy { it.title.lowercase(Locale.ROOT) }
            BookSort.MY_RATING -> filtered.sortedWith(
                compareByDescending<BookEntity> { it.personalRating ?: -1.0 }
                    .thenBy { it.title.lowercase(Locale.ROOT) },
            )
            BookSort.COMMUNITY_RATING -> filtered.sortedWith(
                compareByDescending<BookEntity> { it.communityRating ?: -1.0 }
                    .thenBy { it.title.lowercase(Locale.ROOT) },
            )
            BookSort.SERIES -> filtered.sortedWith(
                compareBy<BookEntity> { it.seriesName.isNullOrBlank() }
                    .thenBy { it.seriesName?.lowercase(Locale.ROOT).orEmpty() }
                    .thenBy { it.seriesPosition ?: Double.MAX_VALUE }
                    .thenBy { it.title.lowercase(Locale.ROOT) },
            )
        }
        BooksUiState(
            allBooks = books,
            filteredBooks = sorted,
            selectedShelf = filter.shelf,
            selectedFormat = filter.format,
            selectedSort = filter.sort,
            searchQuery = filter.query,
            groupBySeries = filter.groupBySeries,
            remoteResults = remote.results,
            isSearchingRemote = remote.searching,
            remoteError = remote.err,
            inlineRemoteResults = inline.results,
            isSearchingInlineRemote = inline.searching,
            inlineRemoteError = inline.err,
            inlineSearchedQuery = inline.searchedQuery,
            checkingLibbyBookId = remote.checkingLibbyBookId,
            isBatchCheckingLibby = remote.isBatchCheckingLibby,
            statusMessage = remote.statusMessage,
            libbyLibraries = settings.libbyLibraries,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BooksUiState())

    fun selectShelf(shelf: BookShelf?) {
        selectedShelf.value = shelf
    }

    fun selectFormat(format: BookFormat?) {
        selectedFormat.value = format
    }

    fun selectSort(sort: BookSort) {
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
        isSearchingInlineRemote.value = true
        inlineRemoteError.value = null
        try {
            val settings = settingsRepository.getSnapshot()
            val result = repository.searchBooks(trimmedQuery, settings.hardcoverToken)
            if (!currentCoroutineContext().isActive || searchQuery.value.trim() != trimmedQuery) return
            result.fold(
                onSuccess = { results ->
                    inlineRemoteResults.value = results
                    inlineSearchedQuery.value = trimmedQuery
                },
                onFailure = { err ->
                    inlineRemoteResults.value = emptyList()
                    inlineRemoteError.value = err.message ?: "Search failed"
                    inlineSearchedQuery.value = trimmedQuery
                },
            )
        } finally {
            if (searchQuery.value.trim() == trimmedQuery) {
                isSearchingInlineRemote.value = false
            }
        }
    }

    fun toggleGroupBySeries() {
        groupBySeries.value = !groupBySeries.value
    }

    fun clearStatusMessage() {
        statusMessage.value = null
    }

    fun searchRemote(query: String) {
        viewModelScope.launch {
            isSearchingRemote.value = true
            remoteError.value = null
            val settings = settingsRepository.getSnapshot()
            repository.searchBooks(query, settings.hardcoverToken).fold(
                onSuccess = { remoteResults.value = it },
                onFailure = { remoteError.value = it.message ?: "Search failed" },
            )
            isSearchingRemote.value = false
        }
    }

    fun clearRemoteSearch() {
        remoteResults.value = emptyList()
        remoteError.value = null
    }

    fun addFromSearch(result: BookSearchResult, shelf: BookShelf, format: BookFormat) {
        viewModelScope.launch {
            val existing = LibrarySearchMatcher.findMatchingBook(result, repository.getAllBooksSnapshot())
            if (existing != null) {
                statusMessage.value = "${existing.title} is already in your library (${existing.shelf.displayName})."
                return@launch
            }
            val settings = settingsRepository.getSnapshot()
            val newBook = BookEntity(
                title = result.title,
                author = BookDeduplicator.normalizeAuthor(result.author),
                seriesName = result.seriesName,
                seriesPosition = result.seriesPosition,
                isbn13 = result.isbn13,
                coverUrl = result.coverUrl,
                pageCount = result.pageCount,
                releaseDate = result.releaseDate,
                shelf = shelf,
                preferredFormat = format,
                communityRating = result.communityRating,
                communityRatingSource = result.communityRatingSource,
                hardcoverId = result.hardcoverId,
                hardcoverSlug = result.hardcoverSlug,
                synopsis = result.synopsis,
                genresJson = IndexRepository.encodeStringList(result.genres),
                finishedAtEpochMs = if (shelf == BookShelf.FINISHED) System.currentTimeMillis() else null,
                metadataUpdatedAtEpochMs = System.currentTimeMillis(),
            )
            val savedId = repository.saveBook(newBook)
            if (settings.hardcoverAutoSync && !newBook.hardcoverId.isNullOrBlank()) {
                launch {
                    repository.pushBookToHardcoverIfEnabled(
                        book = newBook.copy(id = savedId),
                        rawToken = settings.hardcoverToken,
                        autoSyncEnabled = settings.hardcoverAutoSync,
                    )
                }
            }
            statusMessage.value = "Added ${result.title} to ${shelf.displayName}"
        }
    }

    fun checkLibby(book: BookEntity, onUpdated: (BookEntity) -> Unit) {
        viewModelScope.launch {
            checkingLibbyBookId.value = book.id
            val settings = settingsRepository.getSnapshot()
            repository.checkBookLibbyAvailability(
                book = book,
                libraries = settings.libbyLibraries,
                force = true,
            ).onSuccess { updated ->
                onUpdated(updated)
            }
            checkingLibbyBookId.value = null
        }
    }

    fun checkLibbyForUpNext() {
        viewModelScope.launch {
            if (isBatchCheckingLibby.value) return@launch
            isBatchCheckingLibby.value = true
            statusMessage.value = "Checking Libby for Reading / Up Next…"
            val settings = settingsRepository.getSnapshot()
            val summary = repository.checkLibbyForActiveBooks(
                libraries = settings.libbyLibraries,
                force = false,
            )
            statusMessage.value = if (summary.checked == 0) {
                "No Reading or Up Next books to check."
            } else {
                "Checked ${summary.checked} book(s): ${summary.highlighted} available now."
            }
            isBatchCheckingLibby.value = false
        }
    }

    fun saveBook(book: BookEntity) {
        viewModelScope.launch {
            val finishedAt = if (book.shelf == BookShelf.FINISHED) {
                book.finishedAtEpochMs ?: System.currentTimeMillis()
            } else {
                book.finishedAtEpochMs
            }
            val toSave = book.copy(finishedAtEpochMs = finishedAt)
            val savedId = repository.saveBook(toSave)
            if (book.id == 0L) {
                statusMessage.value = "Added ${book.title} to ${book.shelf.displayName}"
            }
            val settings = settingsRepository.getSnapshot()
            if (settings.hardcoverAutoSync && !toSave.hardcoverId.isNullOrBlank()) {
                launch {
                    repository.pushBookToHardcoverIfEnabled(
                        book = toSave.copy(id = savedId),
                        rawToken = settings.hardcoverToken,
                        autoSyncEnabled = settings.hardcoverAutoSync,
                    )
                }
            }
        }
    }

    fun deleteBook(book: BookEntity) {
        viewModelScope.launch { repository.deleteBook(book) }
    }

    private data class FilterParams(
        val shelf: BookShelf?,
        val format: BookFormat?,
        val sort: BookSort,
        val query: String,
        val groupBySeries: Boolean,
    )

    private data class RemoteParams(
        val results: List<BookSearchResult>,
        val searching: Boolean,
        val err: String?,
        val checkingLibbyBookId: Long?,
        val isBatchCheckingLibby: Boolean,
        val statusMessage: String?,
    )

    private data class InlineSearchParams(
        val results: List<BookSearchResult>,
        val searching: Boolean,
        val err: String?,
        val searchedQuery: String,
    )

    companion object {
        fun factory(container: IndexAppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    BooksViewModel(container.repository, container.settingsRepository) as T
            }
    }
}
