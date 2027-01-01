package com.index.app.ui.books

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LocalLibrary
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PersonRemove
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.index.app.data.ai.GeminiAiRepository
import com.index.app.data.importer.BookDeduplicator
import com.index.app.data.local.BookEntity
import com.index.app.data.local.FollowedAuthorEntity
import com.index.app.data.remote.OverDriveClient
import com.index.app.data.repository.IndexRepository
import com.index.app.domain.model.BookFormat
import com.index.app.domain.model.BookSearchResult
import com.index.app.domain.model.BookShelf
import com.index.app.domain.model.CompletionHistoryHelper
import com.index.app.domain.model.ConfiguredLibbyLibrary
import com.index.app.domain.model.LibrarySearchMatcher
import java.util.Locale

private enum class BookSearchScope(val label: String) {
    ALL("All"),
    LIBRARY("My List"),
    CATALOG("Add New"),
}

@Composable
fun BooksScreen(
    viewModel: BooksViewModel,
    searchFocusRequester: FocusRequester = remember { FocusRequester() },
    focusSearchTrigger: Int = 0,
    authorFilterTrigger: Int = 0,
    isExpandedLayout: Boolean = false,
    selectedBookId: Long? = null,
    onSelectBook: (Long?) -> Unit = {},
    onOpenAdd: () -> Unit,
    onOpenAddManual: (title: String, shelf: BookShelf, format: BookFormat) -> Unit,
    aiRepository: GeminiAiRepository? = null,
    hasGeminiKey: Boolean = false,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var editingBook by remember { mutableStateOf<BookEntity?>(null) }
    var sortMenuExpanded by remember { mutableStateOf(false) }
    var shelfMenuExpanded by remember { mutableStateOf(false) }
    var formatMenuExpanded by remember { mutableStateOf(false) }
    var searchScope by remember { mutableStateOf(BookSearchScope.ALL) }
    var expandAllLocalMatches by remember { mutableStateOf(false) }
    var quickAddShelf by remember(state.selectedShelf) {
        mutableStateOf(state.selectedShelf ?: BookShelf.UP_NEXT)
    }
    var quickAddFormat by remember(state.selectedFormat) {
        mutableStateOf(state.selectedFormat ?: BookFormat.KINDLE)
    }
    val listState = rememberLazyListState()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val snackbarHostState = remember { SnackbarHostState() }
    val trimmedQuery = state.searchQuery.trim()
    val selectedBook = remember(selectedBookId, state.allBooks) {
        selectedBookId?.let { id -> state.allBooks.firstOrNull { it.id == id } }
    }
    val authorBookCounts = remember(state.allBooks) {
        state.allBooks
            .map { BooksViewModel.normalizeAuthorKey(it.author) }
            .filter { it.isNotEmpty() }
            .groupingBy { it }
            .eachCount()
    }
    val filterByAuthor: (String) -> Unit = { rawAuthor ->
        val clean = BookDeduplicator.normalizeAuthor(rawAuthor)
        if (clean.isNotEmpty()) {
            searchScope = BookSearchScope.LIBRARY
            viewModel.filterBooksByAuthor(clean)
            if (!isExpandedLayout) onSelectBook(null)
        }
    }

    LaunchedEffect(authorFilterTrigger) {
        if (authorFilterTrigger > 0) {
            searchScope = BookSearchScope.LIBRARY
        }
    }

    LaunchedEffect(focusSearchTrigger) {
        if (focusSearchTrigger > 0) {
            runCatching { searchFocusRequester.requestFocus() }
            keyboardController?.show()
        }
    }

    LaunchedEffect(trimmedQuery) {
        expandAllLocalMatches = false
        if (trimmedQuery.isEmpty()) {
            searchScope = BookSearchScope.ALL
        }
    }

    LaunchedEffect(state.statusMessage, state.canUndoDelete, state.canUndoFollow) {
        state.statusMessage?.let { msg ->
            val hasUndo = state.canUndoDelete || state.canUndoFollow
            val result = snackbarHostState.showSnackbar(
                message = msg,
                actionLabel = if (hasUndo) "Undo" else null,
                duration = if (hasUndo) SnackbarDuration.Long else SnackbarDuration.Short,
            )
            if (result == SnackbarResult.ActionPerformed && hasUndo) {
                if (state.canUndoDelete) {
                    viewModel.undoDeleteBook()
                } else {
                    viewModel.undoFollowAuthor()
                }
            } else {
                viewModel.clearStatusMessage()
            }
        }
    }

    // Compact / Medium full-screen detail view
    if (!isExpandedLayout && selectedBook != null) {
        Box(modifier = Modifier.fillMaxSize()) {
            BookDetailView(
                book = selectedBook,
                libbyLibraries = state.libbyLibraries,
                isCheckingLibby = state.checkingLibbyBookId == selectedBook.id,
                isRefreshingMetadata = state.isRefreshingMetadata,
                isSidePane = false,
                onBack = { onSelectBook(null) },
                onEdit = { editingBook = selectedBook },
                onDelete = { toDelete ->
                    viewModel.deleteBook(toDelete)
                    onSelectBook(null)
                },
                onQuickMoveShelf = { shelf -> viewModel.quickMoveShelf(selectedBook, shelf) },
                onUpdatePage = { page -> viewModel.updateCurrentPage(selectedBook, page) },
                onCheckLibby = { viewModel.checkLibby(selectedBook) {} },
                onRefreshMetadata = { viewModel.refreshBookMetadata(selectedBook) },
                followedAuthor = state.findFollowedAuthor(selectedBook.author),
                authorBookCount = authorBookCounts[BooksViewModel.normalizeAuthorKey(selectedBook.author)] ?: 0,
                onToggleFollowAuthor = viewModel::toggleFollowAuthor,
                onFilterByAuthor = filterByAuthor,
                onLogReread = { dateMs -> viewModel.logReread(selectedBook, dateMs) },
                onStartReread = { viewModel.startReread(selectedBook) },
                onRemoveCompletedDate = { idx -> viewModel.removeCompletedDate(selectedBook, idx) },
                aiRepository = aiRepository,
                hasGeminiKey = hasGeminiKey,
            )
            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    } else {
        Box(modifier = Modifier.fillMaxSize()) {
            Row(modifier = Modifier.fillMaxSize()) {
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        OutlinedTextField(
                            value = state.searchQuery,
                            onValueChange = viewModel::updateSearchQuery,
                            placeholder = { Text("Search or add books…") },
                            leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                            trailingIcon = {
                                if (state.searchQuery.isNotEmpty()) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        if (state.isSearchingInlineRemote) {
                                            CircularProgressIndicator(
                                                modifier = Modifier.size(16.dp),
                                                strokeWidth = 2.dp,
                                            )
                                        }
                                        IconButton(onClick = { viewModel.updateSearchQuery("") }) {
                                            Icon(Icons.Filled.Close, contentDescription = "Clear search")
                                        }
                                    }
                                }
                            },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            keyboardActions = KeyboardActions(
                                onSearch = {
                                    viewModel.triggerInlineRemoteSearchNow()
                                    focusManager.clearFocus()
                                },
                            ),
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(searchFocusRequester),
                        )
                        IconButton(onClick = viewModel::toggleGridView) {
                            Icon(
                                imageVector = if (state.useGridView) Icons.AutoMirrored.Filled.ViewList else Icons.Filled.GridView,
                                contentDescription = if (state.useGridView) "Switch to list view" else "Switch to grid view",
                            )
                        }
                    }

                    if (trimmedQuery.isEmpty()) {
                        // Shelf filters + Series grouping toggle
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            FilterChip(
                                selected = state.selectedShelf == null,
                                onClick = { viewModel.selectShelf(null) },
                                label = { Text("All (${state.allBooks.size})") },
                            )
                            BookShelf.entries.forEach { shelf ->
                                val count = state.allBooks.count { it.shelf == shelf }
                                FilterChip(
                                    selected = state.selectedShelf == shelf,
                                    onClick = { viewModel.selectShelf(if (state.selectedShelf == shelf) null else shelf) },
                                    label = { Text("${shelf.displayName} ($count)") },
                                )
                            }
                            FilterChip(
                                selected = state.groupBySeries,
                                onClick = viewModel::toggleGroupBySeries,
                                leadingIcon = {
                                    Icon(Icons.Filled.Layers, contentDescription = null, modifier = Modifier.size(16.dp))
                                },
                                label = { Text("Group Series") },
                            )
                        }

                        // Sort, Libby Available, Check Libby, Refresh Missing, Format & Tag chips
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Box {
                                AssistChip(
                                    onClick = { sortMenuExpanded = true },
                                    leadingIcon = {
                                        Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = null, modifier = Modifier.size(16.dp))
                                    },
                                    label = { Text("Sort: ${state.selectedSort.displayName}") },
                                )
                                DropdownMenu(
                                    expanded = sortMenuExpanded,
                                    onDismissRequest = { sortMenuExpanded = false },
                                ) {
                                    BookSort.entries.forEach { option ->
                                        DropdownMenuItem(
                                            text = { Text(option.displayName) },
                                            onClick = {
                                                viewModel.selectSort(option)
                                                sortMenuExpanded = false
                                            },
                                        )
                                    }
                                }
                            }
                            FilterChip(
                                selected = state.libbyAvailableOnly,
                                onClick = viewModel::toggleLibbyAvailableOnly,
                                leadingIcon = {
                                    Icon(Icons.Filled.LocalLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                                },
                                label = { Text("Libby Available") },
                            )
                            if (state.followedAuthorsByKey.isNotEmpty() || state.followedAuthorsOnly) {
                                FilterChip(
                                    selected = state.followedAuthorsOnly,
                                    onClick = viewModel::toggleFollowedAuthorsOnly,
                                    leadingIcon = {
                                        Icon(Icons.Filled.Radar, contentDescription = null, modifier = Modifier.size(16.dp))
                                    },
                                    label = { Text("Followed Authors") },
                                )
                            }
                            AssistChip(
                                onClick = viewModel::checkLibbyForUpNext,
                                enabled = !state.isBatchCheckingLibby,
                                leadingIcon = {
                                    if (state.isBatchCheckingLibby) {
                                        CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                    } else {
                                        Icon(Icons.Filled.LocalLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                                    }
                                },
                                label = { Text("Check Libby") },
                            )
                            if (state.allBooks.isNotEmpty()) {
                                AssistChip(
                                    onClick = viewModel::refreshMissingMetadata,
                                    enabled = !state.isRefreshingMetadata,
                                    leadingIcon = {
                                        if (state.isRefreshingMetadata) {
                                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                        } else {
                                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                        }
                                    },
                                    label = { Text("Refresh Missing") },
                                )
                            }
                            BookFormat.entries.forEach { format ->
                                FilterChip(
                                    selected = state.selectedFormat == format,
                                    onClick = {
                                        viewModel.selectFormat(if (state.selectedFormat == format) null else format)
                                    },
                                    label = { Text(format.displayName) },
                                )
                            }
                            state.allTags.forEach { tag ->
                                FilterChip(
                                    selected = state.selectedTag.equals(tag, ignoreCase = true),
                                    onClick = {
                                        viewModel.selectTag(if (state.selectedTag.equals(tag, ignoreCase = true)) null else tag)
                                    },
                                    label = { Text("#$tag") },
                                )
                            }
                        }
                    } else {
                        // Single compact unified Search & Add bar above the keyboard
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState())
                                .padding(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            FilterChip(
                                selected = searchScope == BookSearchScope.ALL,
                                onClick = { searchScope = BookSearchScope.ALL },
                                label = { Text("All") },
                            )
                            FilterChip(
                                selected = searchScope == BookSearchScope.LIBRARY,
                                onClick = { searchScope = BookSearchScope.LIBRARY },
                                label = { Text("My List (${state.filteredBooks.size})") },
                            )
                            FilterChip(
                                selected = searchScope == BookSearchScope.CATALOG,
                                onClick = { searchScope = BookSearchScope.CATALOG },
                                leadingIcon = if (state.isSearchingInlineRemote) {
                                    {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(14.dp),
                                            strokeWidth = 2.dp,
                                        )
                                    }
                                } else {
                                    null
                                },
                                label = {
                                    Text(
                                        if (state.inlineSearchedQuery == trimmedQuery && !state.isSearchingInlineRemote) {
                                            "Add New (${state.inlineRemoteResults.size})"
                                        } else {
                                            "Add New"
                                        },
                                    )
                                },
                            )
                            Box {
                                AssistChip(
                                    onClick = { shelfMenuExpanded = true },
                                    label = { Text("To: ${quickAddShelf.displayName}") },
                                    trailingIcon = {
                                        Icon(Icons.Filled.ArrowDropDown, contentDescription = null, modifier = Modifier.size(18.dp))
                                    },
                                )
                                DropdownMenu(
                                    expanded = shelfMenuExpanded,
                                    onDismissRequest = { shelfMenuExpanded = false },
                                ) {
                                    BookShelf.entries.forEach { option ->
                                        DropdownMenuItem(
                                            text = { Text(option.displayName) },
                                            onClick = {
                                                quickAddShelf = option
                                                shelfMenuExpanded = false
                                            },
                                        )
                                    }
                                }
                            }
                            Box {
                                AssistChip(
                                    onClick = { formatMenuExpanded = true },
                                    label = { Text(quickAddFormat.displayName) },
                                    trailingIcon = {
                                        Icon(Icons.Filled.ArrowDropDown, contentDescription = null, modifier = Modifier.size(18.dp))
                                    },
                                )
                                DropdownMenu(
                                    expanded = formatMenuExpanded,
                                    onDismissRequest = { formatMenuExpanded = false },
                                ) {
                                    BookFormat.entries.forEach { option ->
                                        DropdownMenuItem(
                                            text = { Text(option.displayName) },
                                            onClick = {
                                                quickAddFormat = option
                                                formatMenuExpanded = false
                                            },
                                        )
                                    }
                                }
                            }
                            AssistChip(
                                onClick = { onOpenAddManual(trimmedQuery, quickAddShelf, quickAddFormat) },
                                leadingIcon = {
                                    Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                },
                                label = { Text("Manual") },
                            )
                        }
                    }

                    if (trimmedQuery.isEmpty()) {
                        if (state.filteredBooks.isEmpty()) {
                            EmptyBooksState(
                                hasAnyBooks = state.allBooks.isNotEmpty(),
                                onOpenAdd = onOpenAdd,
                            )
                        } else if (state.useGridView) {
                            LazyVerticalGrid(
                                columns = GridCells.Adaptive(minSize = 132.dp),
                                contentPadding = PaddingValues(16.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                items(state.filteredBooks, key = { it.id }) { book ->
                                    BookGridTile(
                                        book = book,
                                        isAuthorFollowed = state.isAuthorFollowed(book.author),
                                        onClick = { onSelectBook(book.id) },
                                    )
                                }
                            }
                        } else {
                            LazyColumn(
                                state = listState,
                                modifier = Modifier.fillMaxSize(),
                                contentPadding = PaddingValues(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                if (state.groupBySeries) {
                                    val grouped = state.filteredBooks.groupBy {
                                        it.seriesName?.takeIf { s -> s.isNotBlank() } ?: "Standalone"
                                    }
                                    val sortedGroups = grouped.entries.sortedWith(
                                        compareBy<Map.Entry<String, List<BookEntity>>> { it.key == "Standalone" }
                                            .thenBy { it.key.lowercase(Locale.ROOT) },
                                    )
                                    sortedGroups.forEach { (groupTitle, itemsInGroup) ->
                                        item(key = "header_$groupTitle") {
                                            Text(
                                                text = "$groupTitle (${itemsInGroup.size})",
                                                style = MaterialTheme.typography.titleSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier.padding(top = 8.dp, bottom = 2.dp),
                                            )
                                        }
                                        val sortedItems = itemsInGroup.sortedBy { it.seriesPosition ?: Double.MAX_VALUE }
                                        items(sortedItems, key = { it.id }) { book ->
                                            BookCard(
                                                book = book,
                                                libbyLibraries = state.libbyLibraries,
                                                isSelected = isExpandedLayout && selectedBookId == book.id,
                                                followedAuthor = state.findFollowedAuthor(book.author),
                                                authorBookCount = authorBookCounts[BooksViewModel.normalizeAuthorKey(book.author)] ?: 0,
                                                onClick = { onSelectBook(book.id) },
                                                onQuickMoveShelf = { shelf -> viewModel.quickMoveShelf(book, shelf) },
                                                onToggleFollowAuthor = viewModel::toggleFollowAuthor,
                                                onFilterByAuthor = filterByAuthor,
                                            )
                                        }
                                    }
                                } else {
                                    items(state.filteredBooks, key = { it.id }) { book ->
                                        BookCard(
                                            book = book,
                                            libbyLibraries = state.libbyLibraries,
                                            isSelected = isExpandedLayout && selectedBookId == book.id,
                                            followedAuthor = state.findFollowedAuthor(book.author),
                                            authorBookCount = authorBookCounts[BooksViewModel.normalizeAuthorKey(book.author)] ?: 0,
                                            onClick = { onSelectBook(book.id) },
                                            onQuickMoveShelf = { shelf -> viewModel.quickMoveShelf(book, shelf) },
                                            onToggleFollowAuthor = viewModel::toggleFollowAuthor,
                                            onFilterByAuthor = filterByAuthor,
                                        )
                                    }
                                }
                            }
                        }
                    } else {
                        val otherFilterMatches = if (state.filteredBooks.isEmpty() &&
                            (state.selectedShelf != null || state.selectedFormat != null || state.selectedTag != null ||
                                state.libbyAvailableOnly || state.followedAuthorsOnly)
                        ) {
                            state.allBooks.count { LibrarySearchMatcher.matchesBookQuery(it, trimmedQuery) }
                        } else {
                            0
                        }
                        val visibleLocalBooks = if (searchScope == BookSearchScope.ALL && !expandAllLocalMatches) {
                            state.filteredBooks.take(2)
                        } else {
                            state.filteredBooks
                        }

                        LazyColumn(
                            state = listState,
                            modifier = Modifier.fillMaxSize(),
                            contentPadding = PaddingValues(16.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            if (searchScope != BookSearchScope.CATALOG) {
                                if (state.filteredBooks.isNotEmpty()) {
                                    item(key = "local_search_header") {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = "In Your Library (${state.filteredBooks.size})",
                                                style = MaterialTheme.typography.titleSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                            if (searchScope == BookSearchScope.ALL && state.filteredBooks.size > 2) {
                                                TextButton(
                                                    onClick = { expandAllLocalMatches = !expandAllLocalMatches },
                                                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                                ) {
                                                    Text(
                                                        if (expandAllLocalMatches) "Show fewer"
                                                        else "Show all (${state.filteredBooks.size})",
                                                    )
                                                }
                                            }
                                        }
                                    }

                                    if (searchScope == BookSearchScope.ALL) {
                                        items(visibleLocalBooks, key = { "compact_${it.id}" }) { book ->
                                            CompactBookRow(
                                                book = book,
                                                followedAuthor = state.findFollowedAuthor(book.author),
                                                authorBookCount = authorBookCounts[BooksViewModel.normalizeAuthorKey(book.author)] ?: 0,
                                                onClick = { onSelectBook(book.id) },
                                                onToggleFollowAuthor = viewModel::toggleFollowAuthor,
                                                onFilterByAuthor = filterByAuthor,
                                            )
                                        }
                                    } else {
                                        items(state.filteredBooks, key = { it.id }) { book ->
                                            BookCard(
                                                book = book,
                                                libbyLibraries = state.libbyLibraries,
                                                isSelected = isExpandedLayout && selectedBookId == book.id,
                                                followedAuthor = state.findFollowedAuthor(book.author),
                                                authorBookCount = authorBookCounts[BooksViewModel.normalizeAuthorKey(book.author)] ?: 0,
                                                onClick = { onSelectBook(book.id) },
                                                onQuickMoveShelf = { shelf -> viewModel.quickMoveShelf(book, shelf) },
                                                onToggleFollowAuthor = viewModel::toggleFollowAuthor,
                                                onFilterByAuthor = filterByAuthor,
                                            )
                                        }
                                    }
                                } else if (searchScope == BookSearchScope.LIBRARY) {
                                    item(key = "no_local_matches") {
                                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                            Text(
                                                text = "No books in your library match \"$trimmedQuery\".",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                            if (otherFilterMatches > 0) {
                                                TextButton(
                                                    onClick = {
                                                        viewModel.selectShelf(null)
                                                        viewModel.selectFormat(null)
                                                        viewModel.selectTag(null)
                                                        if (state.libbyAvailableOnly) viewModel.toggleLibbyAvailableOnly()
                                                        if (state.followedAuthorsOnly) viewModel.toggleFollowedAuthorsOnly()
                                                    },
                                                    contentPadding = PaddingValues(0.dp),
                                                ) {
                                                    Text("Show $otherFilterMatches in other filters")
                                                }
                                            }
                                        }
                                    }
                                }
                            }

                            if (searchScope != BookSearchScope.LIBRARY) {
                                item(key = "add_new_header") {
                                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        if (searchScope == BookSearchScope.ALL && state.filteredBooks.isNotEmpty()) {
                                            HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                                        }
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = "Add New Books",
                                                style = MaterialTheme.typography.titleSmall,
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                            if (state.isSearchingInlineRemote) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(14.dp),
                                                    strokeWidth = 2.dp,
                                                )
                                            }
                                        }
                                    }
                                }

                                if (trimmedQuery.length < 2 &&
                                    state.inlineSearchedQuery != trimmedQuery &&
                                    !state.isSearchingInlineRemote
                                ) {
                                    item(key = "short_query_hint") {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = "Type at least 2 characters to search online catalog.",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                                modifier = Modifier.weight(1f),
                                            )
                                            TextButton(onClick = viewModel::triggerInlineRemoteSearchNow) {
                                                Text("Search")
                                            }
                                        }
                                    }
                                } else if (state.isSearchingInlineRemote && state.inlineRemoteResults.isEmpty()) {
                                    item(key = "remote_loading") {
                                        Row(
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                                            modifier = Modifier.padding(vertical = 6.dp),
                                        ) {
                                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                            Text(
                                                text = "Searching catalog for \"$trimmedQuery\"…",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                } else if (state.inlineRemoteError != null) {
                                    item(key = "remote_error") {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically,
                                        ) {
                                            Text(
                                                text = state.inlineRemoteError.orEmpty(),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.error,
                                                modifier = Modifier.weight(1f),
                                            )
                                            TextButton(onClick = viewModel::triggerInlineRemoteSearchNow) {
                                                Text("Retry")
                                            }
                                        }
                                    }
                                } else {
                                    itemsIndexed(
                                        items = state.inlineRemoteResults,
                                        key = { idx, r ->
                                            "remote_book_${idx}_${r.hardcoverId ?: r.isbn13 ?: r.openLibraryKey ?: r.title}"
                                        },
                                    ) { _, result ->
                                        val existingBook = LibrarySearchMatcher.findMatchingBook(result, state.allBooks)
                                        RemoteBookResultCard(
                                            result = result,
                                            existingBook = existingBook,
                                            followedAuthor = state.findFollowedAuthor(result.author),
                                            authorBookCount = authorBookCounts[BooksViewModel.normalizeAuthorKey(result.author)] ?: 0,
                                            onAdd = { viewModel.addFromSearch(result, quickAddShelf, quickAddFormat) },
                                            onOpenExisting = { book -> onSelectBook(book.id) },
                                            onToggleFollowAuthor = viewModel::toggleFollowAuthor,
                                            onFilterByAuthor = filterByAuthor,
                                        )
                                    }
                                    if (!state.isSearchingInlineRemote &&
                                        state.inlineRemoteError == null &&
                                        state.inlineSearchedQuery == trimmedQuery &&
                                        state.inlineRemoteResults.isEmpty()
                                    ) {
                                        item(key = "no_remote_matches") {
                                            Text(
                                                text = "No online catalog matches found for \"$trimmedQuery\".",
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                }

                                item(key = "manual_add_book") {
                                    OutlinedButton(
                                        onClick = { onOpenAddManual(trimmedQuery, quickAddShelf, quickAddFormat) },
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 4.dp),
                                    ) {
                                        Icon(Icons.Filled.Add, contentDescription = null)
                                        Spacer(Modifier.width(6.dp))
                                        Text(
                                            text = "Add \"$trimmedQuery\" manually",
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Side-by-side detail pane on Expanded layouts (>= 840dp)
                if (isExpandedLayout) {
                    VerticalDivider()
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    ) {
                        if (selectedBook != null) {
                            BookDetailView(
                                book = selectedBook,
                                libbyLibraries = state.libbyLibraries,
                                isCheckingLibby = state.checkingLibbyBookId == selectedBook.id,
                                isRefreshingMetadata = state.isRefreshingMetadata,
                                isSidePane = true,
                                onBack = { onSelectBook(null) },
                                onEdit = { editingBook = selectedBook },
                                onDelete = { toDelete ->
                                    viewModel.deleteBook(toDelete)
                                    onSelectBook(null)
                                },
                                onQuickMoveShelf = { shelf -> viewModel.quickMoveShelf(selectedBook, shelf) },
                                onUpdatePage = { page -> viewModel.updateCurrentPage(selectedBook, page) },
                                onCheckLibby = { viewModel.checkLibby(selectedBook) {} },
                                onRefreshMetadata = { viewModel.refreshBookMetadata(selectedBook) },
                                followedAuthor = state.findFollowedAuthor(selectedBook.author),
                                authorBookCount = authorBookCounts[BooksViewModel.normalizeAuthorKey(selectedBook.author)] ?: 0,
                                onToggleFollowAuthor = viewModel::toggleFollowAuthor,
                                onFilterByAuthor = filterByAuthor,
                                onLogReread = { dateMs -> viewModel.logReread(selectedBook, dateMs) },
                                onStartReread = { viewModel.startReread(selectedBook) },
                                onRemoveCompletedDate = { idx -> viewModel.removeCompletedDate(selectedBook, idx) },
                                aiRepository = aiRepository,
                                hasGeminiKey = hasGeminiKey,
                            )
                        } else {
                            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Text(
                                    text = "Select a book to inspect details",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }

            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier.align(Alignment.BottomCenter),
            )
        }
    }

    editingBook?.let { book ->
        val latest = state.allBooks.firstOrNull { it.id == book.id } ?: book
        BookDetailSheet(
            book = latest,
            libbyLibraries = state.libbyLibraries,
            isCheckingLibby = state.checkingLibbyBookId == latest.id,
            onCheckLibby = { viewModel.checkLibby(latest) { editingBook = it } },
            onDismiss = { editingBook = null },
            onSave = { updated ->
                viewModel.saveBook(updated)
                editingBook = null
            },
            onDelete = { toDelete ->
                viewModel.deleteBook(toDelete)
                editingBook = null
                onSelectBook(null)
            },
        )
    }
}

@Composable
private fun BookGridTile(
    book: BookEntity,
    isAuthorFollowed: Boolean = false,
    onClick: () -> Unit,
) {
    val readCount = remember(book.completedDatesJson, book.finishedAtEpochMs) {
        CompletionHistoryHelper.effectiveDates(book.completedDatesJson, book.finishedAtEpochMs).size
    }
    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(2f / 3f)
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                if (!book.coverUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = book.coverUrl,
                        contentDescription = book.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.Book,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(32.dp),
                    )
                }
                if (readCount > 1) {
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.94f),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .align(Alignment.TopStart)
                            .padding(6.dp),
                    ) {
                        Text(
                            text = "${readCount}×",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                        )
                    }
                }
                book.personalRating?.let { rating ->
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.92f),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(6.dp),
                    ) {
                        Text(
                            text = "★ ${formatRating(rating)}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 5.dp, vertical = 2.dp),
                        )
                    }
                }
            }
            Column(modifier = Modifier.padding(8.dp)) {
                Text(
                    text = book.title,
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (book.author.isNotBlank()) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(3.dp),
                    ) {
                        if (isAuthorFollowed) {
                            Icon(
                                imageVector = Icons.Filled.Radar,
                                contentDescription = "Followed on Radar",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(12.dp),
                            )
                        }
                        Text(
                            text = book.author,
                            style = MaterialTheme.typography.bodySmall,
                            color = if (isAuthorFollowed) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Text(
                    text = book.shelf.displayName,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                )
                if (book.shelf == BookShelf.READING && book.pageCount != null && book.pageCount > 0) {
                    Spacer(Modifier.height(4.dp))
                    LinearProgressIndicator(
                        progress = { ((book.currentPage ?: 0).toFloat() / book.pageCount.toFloat()).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        }
    }
}

@Composable
private fun AuthorNameWithMenu(
    authorName: String,
    followedAuthor: FollowedAuthorEntity?,
    authorBookCount: Int,
    textStyle: TextStyle = MaterialTheme.typography.bodyMedium,
    onToggleFollowAuthor: (String) -> Unit,
    onFilterByAuthor: (String) -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Box {
        if (followedAuthor != null) {
            Surface(
                color = MaterialTheme.colorScheme.secondaryContainer,
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable { menuExpanded = true },
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        imageVector = Icons.Filled.Radar,
                        contentDescription = "Followed on Radar",
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(13.dp),
                    )
                    Text(
                        text = authorName,
                        style = textStyle,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        } else {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable { menuExpanded = true }
                    .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = authorName,
                    style = textStyle,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Icon(
                    imageVector = Icons.Filled.ArrowDropDown,
                    contentDescription = "Author options",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.size(16.dp),
                )
            }
        }
        DropdownMenu(
            expanded = menuExpanded,
            onDismissRequest = { menuExpanded = false },
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = authorName,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (!followedAuthor?.latestKnownBookTitle.isNullOrBlank()) {
                    val date = followedAuthor?.latestKnownReleaseDate?.let { " ($it)" }.orEmpty()
                    Text(
                        text = "Latest: ${followedAuthor?.latestKnownBookTitle}$date",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            HorizontalDivider()
            DropdownMenuItem(
                leadingIcon = {
                    Icon(
                        imageVector = if (followedAuthor != null) Icons.Filled.PersonRemove else Icons.Filled.PersonAdd,
                        contentDescription = null,
                    )
                },
                text = {
                    Text(if (followedAuthor != null) "Unfollow on Radar" else "Follow on Radar")
                },
                onClick = {
                    menuExpanded = false
                    onToggleFollowAuthor(authorName)
                },
            )
            DropdownMenuItem(
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Filled.Search,
                        contentDescription = null,
                    )
                },
                text = {
                    Text(
                        if (authorBookCount > 1) "Show all $authorBookCount books" else "Show books by author",
                    )
                },
                onClick = {
                    menuExpanded = false
                    onFilterByAuthor(authorName)
                },
            )
        }
    }
}

@Composable
private fun CompactBookRow(
    book: BookEntity,
    followedAuthor: FollowedAuthorEntity?,
    authorBookCount: Int,
    onClick: () -> Unit,
    onToggleFollowAuthor: (String) -> Unit,
    onFilterByAuthor: (String) -> Unit,
) {
    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(34.dp)
                    .height(50.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                if (!book.coverUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = book.coverUrl,
                        contentDescription = book.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.Book,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = book.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (book.author.isNotBlank()) {
                    AuthorNameWithMenu(
                        authorName = book.author,
                        followedAuthor = followedAuthor,
                        authorBookCount = authorBookCount,
                        textStyle = MaterialTheme.typography.bodySmall,
                        onToggleFollowAuthor = onToggleFollowAuthor,
                        onFilterByAuthor = onFilterByAuthor,
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            SmallBadge(
                text = book.shelf.displayName,
                container = MaterialTheme.colorScheme.primaryContainer,
                content = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
    }
}

@Composable
private fun RemoteBookResultCard(
    result: BookSearchResult,
    existingBook: BookEntity?,
    followedAuthor: FollowedAuthorEntity?,
    authorBookCount: Int,
    onAdd: () -> Unit,
    onOpenExisting: (BookEntity) -> Unit,
    onToggleFollowAuthor: (String) -> Unit,
    onFilterByAuthor: (String) -> Unit,
) {
    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                if (existingBook != null) onOpenExisting(existingBook) else onAdd()
            },
        shape = RoundedCornerShape(14.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                modifier = Modifier
                    .width(44.dp)
                    .height(66.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                if (!result.coverUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = result.coverUrl,
                        contentDescription = result.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        imageVector = Icons.Filled.Book,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = result.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (result.author.isNotBlank()) {
                    AuthorNameWithMenu(
                        authorName = result.author,
                        followedAuthor = followedAuthor,
                        authorBookCount = authorBookCount,
                        textStyle = MaterialTheme.typography.bodySmall,
                        onToggleFollowAuthor = onToggleFollowAuthor,
                        onFilterByAuthor = onFilterByAuthor,
                    )
                }
                val ratingMeta = result.communityRating?.takeIf { it > 0.0 }?.let { avg ->
                    val src = result.communityRatingSource?.takeIf { it.isNotBlank() } ?: "Rating"
                    "$src ${String.format(Locale.US, "%.2f", avg)}"
                } ?: result.communityRatingSource?.takeIf { it.isNotBlank() }
                val meta = listOfNotNull(
                    result.releaseDate?.take(4)?.takeIf { it.isNotBlank() },
                    ratingMeta,
                    result.pageCount?.takeIf { it > 0 }?.let { "$it pp" },
                ).joinToString(" · ")
                if (meta.isNotEmpty()) {
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(Modifier.width(8.dp))

            if (existingBook != null) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(10.dp),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Filled.Check,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "In ${existingBook.shelf.displayName}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            } else {
                FilledTonalIconButton(onClick = onAdd) {
                    Icon(Icons.Filled.Add, contentDescription = "Add ${result.title}")
                }
            }
        }
    }
}

@Composable
private fun BookCard(
    book: BookEntity,
    libbyLibraries: List<ConfiguredLibbyLibrary>,
    isSelected: Boolean = false,
    followedAuthor: FollowedAuthorEntity?,
    authorBookCount: Int,
    onClick: () -> Unit,
    onQuickMoveShelf: (BookShelf) -> Unit,
    onToggleFollowAuthor: (String) -> Unit,
    onFilterByAuthor: (String) -> Unit,
) {
    var menuExpanded by remember { mutableStateOf(false) }
    val readCount = remember(book.completedDatesJson, book.finishedAtEpochMs) {
        CompletionHistoryHelper.effectiveDates(book.completedDatesJson, book.finishedAtEpochMs).size
    }

    ElevatedCard(
        colors = if (isSelected) {
            CardDefaults.elevatedCardColors(
                containerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.28f),
            )
        } else {
            CardDefaults.elevatedCardColors()
        },
        modifier = Modifier
            .fillMaxWidth()
            .then(
                if (isSelected) {
                    Modifier.border(1.5.dp, MaterialTheme.colorScheme.primary, RoundedCornerShape(16.dp))
                } else {
                    Modifier
                },
            )
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(modifier = Modifier.padding(12.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.Top,
            ) {
                Box(
                    modifier = Modifier
                        .width(60.dp)
                        .height(90.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (isSelected) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceVariant,
                        ),
                    contentAlignment = Alignment.Center,
                ) {
                    if (!book.coverUrl.isNullOrBlank()) {
                        AsyncImage(
                            model = book.coverUrl,
                            contentDescription = book.title,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Filled.Book,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Spacer(Modifier.width(12.dp))

                Column(modifier = Modifier.weight(1f)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Text(
                            text = book.title,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Box {
                            IconButton(
                                onClick = { menuExpanded = true },
                                modifier = Modifier.size(36.dp),
                            ) {
                                Icon(
                                    Icons.Filled.MoreVert,
                                    contentDescription = "Move shelf",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                            DropdownMenu(
                                expanded = menuExpanded,
                                onDismissRequest = { menuExpanded = false },
                            ) {
                                BookShelf.entries.forEach { shelf ->
                                    DropdownMenuItem(
                                        text = { Text("Move to ${shelf.displayName}") },
                                        onClick = {
                                            menuExpanded = false
                                            onQuickMoveShelf(shelf)
                                        },
                                    )
                                }
                                if (book.author.isNotBlank()) {
                                    HorizontalDivider()
                                    DropdownMenuItem(
                                        leadingIcon = {
                                            Icon(
                                                imageVector = if (followedAuthor != null) Icons.Filled.PersonRemove else Icons.Filled.PersonAdd,
                                                contentDescription = null,
                                            )
                                        },
                                        text = {
                                            Text(
                                                text = if (followedAuthor != null) "Unfollow ${book.author}" else "Follow ${book.author}",
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                        },
                                        onClick = {
                                            menuExpanded = false
                                            onToggleFollowAuthor(book.author)
                                        },
                                    )
                                }
                            }
                        }
                    }

                    if (book.author.isNotBlank()) {
                        AuthorNameWithMenu(
                            authorName = book.author,
                            followedAuthor = followedAuthor,
                            authorBookCount = authorBookCount,
                            textStyle = MaterialTheme.typography.bodyMedium,
                            onToggleFollowAuthor = onToggleFollowAuthor,
                            onFilterByAuthor = onFilterByAuthor,
                        )
                    }

                    if (!book.seriesName.isNullOrBlank()) {
                        val posLabel = book.seriesPosition?.let { pos ->
                            if (pos % 1.0 == 0.0) " #${pos.toInt()}" else " #$pos"
                        }.orEmpty()
                        Text(
                            text = "${book.seriesName}$posLabel",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }

                    Spacer(Modifier.height(6.dp))

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                    ) {
                        SmallBadge(
                            text = book.shelf.displayName,
                            container = MaterialTheme.colorScheme.primaryContainer,
                            content = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        if (readCount > 1) {
                            SmallBadge(
                                text = "${readCount}×",
                                container = MaterialTheme.colorScheme.tertiaryContainer,
                                content = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                        }
                        SmallBadge(
                            text = book.preferredFormat.displayName,
                            container = MaterialTheme.colorScheme.surfaceVariant,
                            content = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        book.personalRating?.let { rating ->
                            RatingBadge(label = "You ${formatRating(rating)}", accent = true)
                        }
                        book.communityRating?.let { avg ->
                            val src = book.communityRatingSource ?: "Avg"
                            RatingBadge(label = "$src ${String.format(Locale.US, "%.2f", avg)}", accent = false)
                        }
                    }

                    val availMap = remember(
                        book.libbyAvailabilityMapJson,
                        book.libbyPinesAvailabilityJson,
                        book.libbyFultonAvailabilityJson,
                    ) {
                        IndexRepository.resolveLibbyAvailabilityMap(book, libbyLibraries)
                    }
                    val libbyHint = if (availMap.isNotEmpty() && libbyLibraries.isNotEmpty()) {
                        libbyLibraries.mapNotNull { lib ->
                            val avail = availMap[lib.key.trim().lowercase(Locale.ROOT)] ?: return@mapNotNull null
                            val status = OverDriveClient.formatStatusSummary(avail)
                            status.takeIf { it != "Not in catalog" }?.let { "${lib.displayName}: $it" }
                        }.joinToString(" | ")
                    } else {
                        listOfNotNull(
                            book.libbyPinesStatus?.takeIf { it.isNotBlank() && it != "Not in catalog" }?.let { "PINES: $it" },
                            book.libbyFultonStatus?.takeIf { it.isNotBlank() && it != "Not in catalog" }?.let { "Fulton: $it" },
                        ).joinToString(" | ")
                    }
                    if (libbyHint.isNotEmpty()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = libbyHint,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
            if (book.shelf == BookShelf.READING && book.pageCount != null && book.pageCount > 0) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { ((book.currentPage ?: 0).toFloat() / book.pageCount.toFloat()).coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}

@Composable
private fun SmallBadge(
    text: String,
    container: androidx.compose.ui.graphics.Color,
    content: androidx.compose.ui.graphics.Color,
) {
    Surface(color = container, shape = RoundedCornerShape(8.dp)) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = content,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun RatingBadge(label: String, accent: Boolean) {
    val bg = if (accent) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.tertiaryContainer
    val fg = if (accent) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onTertiaryContainer
    Surface(color = bg, shape = RoundedCornerShape(8.dp)) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Icon(Icons.Filled.Star, contentDescription = null, tint = fg, modifier = Modifier.size(12.dp))
            Text(text = label, style = MaterialTheme.typography.labelSmall, color = fg, fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun EmptyBooksState(hasAnyBooks: Boolean, onOpenAdd: () -> Unit) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(32.dp),
        ) {
            Icon(Icons.Filled.Book, contentDescription = null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
            Text(
                text = if (hasAnyBooks) "No books match those filters." else "Your reading list is empty",
                style = MaterialTheme.typography.titleMedium,
            )
            if (!hasAnyBooks) {
                Text(
                    text = "Search Open Library / Google Books, add manually, or import your Goodreads CSV in Settings.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(onClick = onOpenAdd) {
                    Icon(Icons.Filled.Add, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Add Book")
                }
            }
        }
    }
}

private fun formatRating(value: Double): String =
    if (value % 1.0 == 0.0) value.toInt().toString() else String.format(Locale.US, "%.1f", value)
