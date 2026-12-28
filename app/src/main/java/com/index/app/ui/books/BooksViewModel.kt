package com.index.app.ui.books

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.index.app.IndexAppContainer
import com.index.app.data.importer.BookDeduplicator
import com.index.app.data.local.BookEntity
import com.index.app.data.local.FollowedAuthorEntity
import com.index.app.data.preferences.SettingsRepository
import com.index.app.data.remote.HardcoverClient
import com.index.app.data.repository.IndexRepository
import com.index.app.domain.model.BookFormat
import com.index.app.domain.model.BookSearchResult
import com.index.app.domain.model.BookShelf
import com.index.app.domain.model.CompletionHistoryHelper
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
    FINISHED_DATE("Finished"),
    MOST_READ("Most Read"),
}

data class BooksUiState(
    val allBooks: List<BookEntity> = emptyList(),
    val filteredBooks: List<BookEntity> = emptyList(),
    val selectedShelf: BookShelf? = null,
    val selectedFormat: BookFormat? = null,
    val selectedTag: String? = null,
    val libbyAvailableOnly: Boolean = false,
    val followedAuthorsOnly: Boolean = false,
    val allTags: List<String> = emptyList(),
    val selectedSort: BookSort = BookSort.RECENTLY_ADDED,
    val searchQuery: String = "",
    val groupBySeries: Boolean = false,
    val useGridView: Boolean = false,
    val remoteResults: List<BookSearchResult> = emptyList(),
    val isSearchingRemote: Boolean = false,
    val remoteError: String? = null,
    val inlineRemoteResults: List<BookSearchResult> = emptyList(),
    val isSearchingInlineRemote: Boolean = false,
    val inlineRemoteError: String? = null,
    val inlineSearchedQuery: String = "",
    val checkingLibbyBookId: Long? = null,
    val isBatchCheckingLibby: Boolean = false,
    val isRefreshingMetadata: Boolean = false,
    val statusMessage: String? = null,
    val canUndoDelete: Boolean = false,
    val canUndoFollow: Boolean = false,
    val libbyLibraries: List<ConfiguredLibbyLibrary> = ConfiguredLibbyLibrary.DEFAULT_LIBRARIES,
    val followedAuthorsByKey: Map<String, FollowedAuthorEntity> = emptyMap(),
    val hasHardcoverToken: Boolean = false,
) {
    fun findFollowedAuthor(rawAuthor: String): FollowedAuthorEntity? {
        val key = BooksViewModel.normalizeAuthorKey(rawAuthor)
        return if (key.isEmpty()) null else followedAuthorsByKey[key]
    }

    fun isAuthorFollowed(rawAuthor: String): Boolean = findFollowedAuthor(rawAuthor) != null
}

class BooksViewModel(
    private val repository: IndexRepository,
    private val settingsRepository: SettingsRepository,
    private val seedFollowedAuthorOnFollow: Boolean = true,
) : ViewModel() {

    private val selectedShelf = MutableStateFlow<BookShelf?>(null)
    private val selectedFormat = MutableStateFlow<BookFormat?>(null)
    private val selectedTag = MutableStateFlow<String?>(null)
    private val libbyAvailableOnly = MutableStateFlow(false)
    private val followedAuthorsOnly = MutableStateFlow(false)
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
    private val isRefreshingMetadata = MutableStateFlow(false)
    private val statusMessage = MutableStateFlow<String?>(null)
    private val canUndoDelete = MutableStateFlow(false)
    private val canUndoFollow = MutableStateFlow(false)
    private var lastDeletedBook: BookEntity? = null
    private var lastAuthorFollowAction: AuthorFollowUndo? = null
    private var inlineSearchJob: Job? = null

    private val filterFlow = combine(
        selectedShelf,
        selectedFormat,
        selectedSort,
        combine(searchQuery, selectedTag) { q, t -> q to t },
        combine(groupBySeries, libbyAvailableOnly, followedAuthorsOnly) { g, l, f -> Triple(g, l, f) },
    ) { shelf, fmt, sort, qtPair, glfTriple ->
        FilterParams(
            shelf = shelf,
            format = fmt,
            sort = sort,
            query = qtPair.first,
            tag = qtPair.second,
            groupBySeries = glfTriple.first,
            libbyAvailableOnly = glfTriple.second,
            followedAuthorsOnly = glfTriple.third,
        )
    }

    private val remoteFlow = combine(
        remoteResults,
        isSearchingRemote,
        remoteError,
        checkingLibbyBookId,
        combine(
            combine(isBatchCheckingLibby, isRefreshingMetadata) { b, r -> b to r },
            combine(statusMessage, canUndoDelete, canUndoFollow) { m, u, f -> Triple(m, u, f) },
        ) { br, muf -> br to muf },
    ) { results, searching, err, libbyId, tail ->
        RemoteParams(
            results = results,
            searching = searching,
            err = err,
            checkingLibbyBookId = libbyId,
            isBatchCheckingLibby = tail.first.first,
            isRefreshingMetadata = tail.first.second,
            statusMessage = tail.second.first,
            canUndoDelete = tail.second.second,
            canUndoFollow = tail.second.third,
        )
    }

    private val inlineSearchFlow = combine(
        inlineRemoteResults,
        isSearchingInlineRemote,
        inlineRemoteError,
        inlineSearchedQuery,
    ) { results, searching, err, searchedQuery ->
        InlineSearchParams(results, searching, err, searchedQuery)
    }

    private val libraryFlow = combine(
        repository.observeBooks(),
        repository.observeFollowedAuthors(),
    ) { books, authors -> books to authors }

    val uiState: StateFlow<BooksUiState> = combine(
        libraryFlow,
        settingsRepository.settingsFlow,
        filterFlow,
        remoteFlow,
        inlineSearchFlow,
    ) { (books, followedAuthors), settings, filter, remote, inline ->
        val followedAuthorsByKey = followedAuthors.associateBy { normalizeAuthorKey(it.name) }
        val allTags = books
            .flatMap { IndexRepository.decodeStringList(it.tagsJson) }
            .distinctBy { it.lowercase(Locale.ROOT) }
            .sortedBy { it.lowercase(Locale.ROOT) }
        val filtered = books.filter { book ->
            val shelfMatch = filter.shelf == null || book.shelf == filter.shelf
            val formatMatch = filter.format == null || book.preferredFormat == filter.format
            val queryMatch = LibrarySearchMatcher.matchesBookQuery(book, filter.query)
            val tagMatch = filter.tag == null || IndexRepository.decodeStringList(book.tagsJson)
                .any { it.equals(filter.tag, ignoreCase = true) }
            val libbyMatch = !filter.libbyAvailableOnly ||
                IndexRepository.resolveLibbyAvailabilityMap(book, settings.libbyLibraries).values.any { avail ->
                    avail.ebook?.isAvailable == true || avail.audiobook?.isAvailable == true
                }
            val followedMatch = !filter.followedAuthorsOnly ||
                (normalizeAuthorKey(book.author) in followedAuthorsByKey)
            shelfMatch && formatMatch && queryMatch && tagMatch && libbyMatch && followedMatch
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
            BookSort.FINISHED_DATE -> filtered.sortedWith(
                compareByDescending<BookEntity> { it.finishedAtEpochMs ?: -1L }
                    .thenBy { it.title.lowercase(Locale.ROOT) },
            )
            BookSort.MOST_READ -> filtered.sortedWith(
                compareByDescending<BookEntity> {
                    CompletionHistoryHelper.completionCount(
                        it.completedDatesJson,
                        it.finishedAtEpochMs,
                        isCompletedShelf = it.shelf == BookShelf.FINISHED,
                    )
                }.thenByDescending { it.finishedAtEpochMs ?: -1L }
                    .thenBy { it.title.lowercase(Locale.ROOT) },
            )
        }
        BooksUiState(
            allBooks = books,
            filteredBooks = sorted,
            selectedShelf = filter.shelf,
            selectedFormat = filter.format,
            selectedTag = filter.tag,
            libbyAvailableOnly = filter.libbyAvailableOnly,
            followedAuthorsOnly = filter.followedAuthorsOnly,
            allTags = allTags,
            selectedSort = filter.sort,
            searchQuery = filter.query,
            groupBySeries = filter.groupBySeries,
            useGridView = settings.useGridView,
            remoteResults = remote.results,
            isSearchingRemote = remote.searching,
            remoteError = remote.err,
            inlineRemoteResults = inline.results,
            isSearchingInlineRemote = inline.searching,
            inlineRemoteError = inline.err,
            inlineSearchedQuery = inline.searchedQuery,
            checkingLibbyBookId = remote.checkingLibbyBookId,
            isBatchCheckingLibby = remote.isBatchCheckingLibby,
            isRefreshingMetadata = remote.isRefreshingMetadata,
            statusMessage = remote.statusMessage,
            canUndoDelete = remote.canUndoDelete,
            canUndoFollow = remote.canUndoFollow,
            libbyLibraries = settings.libbyLibraries,
            followedAuthorsByKey = followedAuthorsByKey,
            hasHardcoverToken = HardcoverClient.normalizeToken(settings.hardcoverToken).isNotBlank(),
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), BooksUiState())

    fun selectShelf(shelf: BookShelf?) {
        selectedShelf.value = shelf
    }

    fun selectFormat(format: BookFormat?) {
        selectedFormat.value = format
    }

    fun selectTag(tag: String?) {
        selectedTag.value = tag
    }

    fun toggleLibbyAvailableOnly() {
        libbyAvailableOnly.value = !libbyAvailableOnly.value
    }

    fun toggleGridView() {
        viewModelScope.launch {
            val current = settingsRepository.getSnapshot().useGridView
            settingsRepository.setUseGridView(!current)
        }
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

    fun toggleFollowedAuthorsOnly() {
        followedAuthorsOnly.value = !followedAuthorsOnly.value
    }

    fun filterBooksByAuthor(rawAuthor: String) {
        val clean = BookDeduplicator.normalizeAuthor(rawAuthor)
        if (clean.isEmpty()) return
        selectedShelf.value = null
        selectedFormat.value = null
        selectedTag.value = null
        libbyAvailableOnly.value = false
        followedAuthorsOnly.value = false
        updateSearchQuery(clean)
    }

    fun toggleFollowAuthor(rawAuthor: String) {
        val clean = BookDeduplicator.normalizeAuthor(rawAuthor)
        if (clean.isEmpty()) return
        viewModelScope.launch {
            lastDeletedBook = null
            canUndoDelete.value = false
            val targetKey = normalizeAuthorKey(clean)
            val existing = repository.getFollowedAuthorsSnapshot()
                .firstOrNull { normalizeAuthorKey(it.name) == targetKey }
            if (existing != null) {
                repository.deleteFollowedAuthor(existing)
                lastAuthorFollowAction = AuthorFollowUndo(existing.name, wasFollowed = true)
                canUndoFollow.value = true
                statusMessage.value = "Unfollowed ${existing.name}"
            } else {
                val authorId = repository.addFollowedAuthor(clean)
                lastAuthorFollowAction = AuthorFollowUndo(clean, wasFollowed = false)
                canUndoFollow.value = true
                val token = settingsRepository.getSnapshot().hardcoverToken
                val hasToken = HardcoverClient.normalizeToken(token).isNotBlank()
                statusMessage.value = if (hasToken) {
                    "Following $clean on Radar"
                } else {
                    "Following $clean (add a Hardcover token in Settings for release alerts)"
                }
                if (seedFollowedAuthorOnFollow && hasToken && authorId > 0L) {
                    launch {
                        repository.seedFollowedAuthorLatestReleaseIfConfigured(authorId, token)
                    }
                }
            }
        }
    }

    fun undoFollowAuthor() {
        val action = lastAuthorFollowAction ?: return
        lastAuthorFollowAction = null
        canUndoFollow.value = false
        viewModelScope.launch {
            if (action.wasFollowed) {
                repository.addFollowedAuthor(action.authorName)
                statusMessage.value = "Following ${action.authorName} again"
            } else {
                val targetKey = normalizeAuthorKey(action.authorName)
                val existing = repository.getFollowedAuthorsSnapshot()
                    .firstOrNull { normalizeAuthorKey(it.name) == targetKey }
                if (existing != null) {
                    repository.deleteFollowedAuthor(existing)
                }
                statusMessage.value = "Unfollowed ${action.authorName}"
            }
        }
    }

    fun clearStatusMessage() {
        statusMessage.value = null
        canUndoDelete.value = false
        canUndoFollow.value = false
        lastAuthorFollowAction = null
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
                completedDatesJson = if (shelf == BookShelf.FINISHED) {
                    CompletionHistoryHelper.encodeDates(listOf(System.currentTimeMillis()))
                } else {
                    null
                },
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
            val datesJson = if (book.shelf == BookShelf.FINISHED && finishedAt != null && book.completedDatesJson == null) {
                CompletionHistoryHelper.encodeDates(listOf(finishedAt))
            } else {
                book.completedDatesJson
            }
            val toSave = book.copy(
                finishedAtEpochMs = finishedAt,
                completedDatesJson = datesJson,
            )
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
        viewModelScope.launch {
            lastAuthorFollowAction = null
            canUndoFollow.value = false
            lastDeletedBook = book
            repository.deleteBook(book)
            canUndoDelete.value = true
            statusMessage.value = "Deleted ${book.title}"
        }
    }

    fun undoDeleteBook() {
        val toRestore = lastDeletedBook ?: return
        lastDeletedBook = null
        canUndoDelete.value = false
        viewModelScope.launch {
            repository.saveBook(toRestore.copy(id = 0, deletedAtEpochMs = null))
            statusMessage.value = "Restored ${toRestore.title}"
        }
    }

    fun quickMoveShelf(book: BookEntity, shelf: BookShelf) {
        val now = System.currentTimeMillis()
        val (datesJson, latestFinished) = if (shelf == BookShelf.FINISHED && book.shelf != BookShelf.FINISHED) {
            CompletionHistoryHelper.recordCompletionIfNewDay(book.completedDatesJson, book.finishedAtEpochMs, now)
        } else if (shelf == BookShelf.FINISHED) {
            book.completedDatesJson to (book.finishedAtEpochMs ?: now)
        } else {
            book.completedDatesJson to book.finishedAtEpochMs
        }
        val updated = book.copy(
            shelf = shelf,
            startedAtEpochMs = if (shelf == BookShelf.READING) book.startedAtEpochMs ?: now else book.startedAtEpochMs,
            finishedAtEpochMs = latestFinished,
            completedDatesJson = datesJson,
            currentPage = if (shelf == BookShelf.FINISHED && book.pageCount != null) book.pageCount else book.currentPage,
        )
        saveBook(updated)
        statusMessage.value = "Moved ${book.title} to ${shelf.displayName}"
    }

    fun logReread(book: BookEntity, dateEpochMs: Long = System.currentTimeMillis()) {
        val (newJson, newLatest) = CompletionHistoryHelper.addCompletionDate(
            existingJson = book.completedDatesJson,
            existingPrimaryDate = book.finishedAtEpochMs,
            newDateEpochMs = dateEpochMs,
        )
        val newCount = CompletionHistoryHelper.decodeDates(newJson).size
        saveBook(
            book.copy(
                shelf = BookShelf.FINISHED,
                currentPage = book.pageCount ?: book.currentPage,
                completedDatesJson = newJson,
                finishedAtEpochMs = newLatest,
            ),
        )
        statusMessage.value = if (newCount > 1) {
            "Logged reread of ${book.title} (${newCount}×)"
        } else {
            "Logged finish date for ${book.title}"
        }
    }

    fun startReread(book: BookEntity) {
        val preservedJson = CompletionHistoryHelper.encodeDates(
            CompletionHistoryHelper.effectiveDates(book.completedDatesJson, book.finishedAtEpochMs),
        )
        saveBook(
            book.copy(
                shelf = BookShelf.READING,
                currentPage = 0,
                startedAtEpochMs = System.currentTimeMillis(),
                completedDatesJson = preservedJson,
            ),
        )
        statusMessage.value = "Started rereading ${book.title}"
    }

    fun removeCompletedDate(book: BookEntity, indexInAscendingList: Int) {
        val (newJson, newLatest) = CompletionHistoryHelper.removeCompletionDateAt(
            existingJson = book.completedDatesJson,
            existingPrimaryDate = book.finishedAtEpochMs,
            indexInAscendingList = indexInAscendingList,
        )
        saveBook(
            book.copy(
                completedDatesJson = newJson,
                finishedAtEpochMs = newLatest,
            ),
        )
        statusMessage.value = "Removed date from ${book.title}"
    }

    fun updateCurrentPage(book: BookEntity, newPage: Int) {
        val clamped = if (book.pageCount != null && book.pageCount > 0) {
            newPage.coerceIn(0, book.pageCount)
        } else {
            newPage.coerceAtLeast(0)
        }
        val now = System.currentTimeMillis()
        val isComplete = book.pageCount != null && book.pageCount > 0 && clamped >= book.pageCount
        val targetShelf = when {
            isComplete -> BookShelf.FINISHED
            book.shelf == BookShelf.BACKLOG || book.shelf == BookShelf.UP_NEXT -> BookShelf.READING
            else -> book.shelf
        }
        val (datesJson, latestFinished) = if (isComplete && book.shelf != BookShelf.FINISHED) {
            CompletionHistoryHelper.recordCompletionIfNewDay(book.completedDatesJson, book.finishedAtEpochMs, now)
        } else {
            book.completedDatesJson to (if (isComplete) book.finishedAtEpochMs ?: now else book.finishedAtEpochMs)
        }
        val updated = book.copy(
            currentPage = clamped,
            shelf = targetShelf,
            startedAtEpochMs = book.startedAtEpochMs ?: now,
            finishedAtEpochMs = latestFinished,
            completedDatesJson = datesJson,
        )
        saveBook(updated)
        if (isComplete) {
            statusMessage.value = "Finished ${book.title}!"
        }
    }

    fun refreshBookMetadata(book: BookEntity, onUpdated: (BookEntity) -> Unit = {}) {
        viewModelScope.launch {
            if (isRefreshingMetadata.value) return@launch
            isRefreshingMetadata.value = true
            val settings = settingsRepository.getSnapshot()
            repository.refreshBookMetadata(book, settings.hardcoverToken).fold(
                onSuccess = { updated ->
                    onUpdated(updated)
                    statusMessage.value = "Updated metadata for ${updated.title}"
                },
                onFailure = { err ->
                    statusMessage.value = err.message ?: "Metadata refresh failed"
                },
            )
            isRefreshingMetadata.value = false
        }
    }

    fun refreshMissingMetadata() {
        viewModelScope.launch {
            if (isRefreshingMetadata.value) return@launch
            isRefreshingMetadata.value = true
            statusMessage.value = "Refreshing missing book metadata…"
            val settings = settingsRepository.getSnapshot()
            repository.refreshMissingBookMetadata(settings.hardcoverToken).fold(
                onSuccess = { summary ->
                    statusMessage.value = if (summary.checked == 0) {
                        "All books already have metadata."
                    } else {
                        "Updated ${summary.updated}/${summary.checked} book(s)" +
                            if (summary.failed > 0) " (${summary.failed} failed)." else "."
                    }
                },
                onFailure = { err ->
                    statusMessage.value = err.message ?: "Metadata refresh failed"
                },
            )
            isRefreshingMetadata.value = false
        }
    }

    private data class AuthorFollowUndo(
        val authorName: String,
        val wasFollowed: Boolean,
    )

    private data class FilterParams(
        val shelf: BookShelf?,
        val format: BookFormat?,
        val sort: BookSort,
        val query: String,
        val tag: String?,
        val groupBySeries: Boolean,
        val libbyAvailableOnly: Boolean,
        val followedAuthorsOnly: Boolean,
    )

    private data class RemoteParams(
        val results: List<BookSearchResult>,
        val searching: Boolean,
        val err: String?,
        val checkingLibbyBookId: Long?,
        val isBatchCheckingLibby: Boolean,
        val isRefreshingMetadata: Boolean,
        val statusMessage: String?,
        val canUndoDelete: Boolean,
        val canUndoFollow: Boolean,
    )

    private data class InlineSearchParams(
        val results: List<BookSearchResult>,
        val searching: Boolean,
        val err: String?,
        val searchedQuery: String,
    )

    companion object {
        fun normalizeAuthorKey(raw: String): String =
            BookDeduplicator.normalizeAuthor(raw).lowercase(Locale.ROOT)

        fun factory(container: IndexAppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T =
                    BooksViewModel(container.repository, container.settingsRepository) as T
            }
    }
}
