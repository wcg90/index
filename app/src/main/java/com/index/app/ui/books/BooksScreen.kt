package com.index.app.ui.books

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.LocalLibrary
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.index.app.data.local.BookEntity
import com.index.app.data.remote.OverDriveClient
import com.index.app.data.repository.IndexRepository
import com.index.app.domain.model.BookFormat
import com.index.app.domain.model.BookSearchResult
import com.index.app.domain.model.BookShelf
import com.index.app.domain.model.ConfiguredLibbyLibrary
import com.index.app.domain.model.LibrarySearchMatcher
import kotlinx.coroutines.launch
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
    onOpenAdd: () -> Unit,
    onOpenAddManual: (title: String, shelf: BookShelf, format: BookFormat) -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var selectedBook by remember { mutableStateOf<BookEntity?>(null) }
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
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val snackbarHostState = remember { SnackbarHostState() }
    val trimmedQuery = state.searchQuery.trim()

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

    LaunchedEffect(state.statusMessage) {
        state.statusMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusMessage()
        }
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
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
                    .fillMaxWidth()
                    .focusRequester(searchFocusRequester)
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )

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

            // Sort, batch Libby check & Format filter chips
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
                BookFormat.entries.forEach { format ->
                    FilterChip(
                        selected = state.selectedFormat == format,
                        onClick = {
                            viewModel.selectFormat(if (state.selectedFormat == format) null else format)
                        },
                        label = { Text(format.displayName) },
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
                                Icon(
                                    Icons.Filled.ArrowDropDown,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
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
                                Icon(
                                    Icons.Filled.ArrowDropDown,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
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
                                        onClick = { selectedBook = book },
                                    )
                                }
                            }
                        } else {
                            items(state.filteredBooks, key = { it.id }) { book ->
                                BookCard(
                                    book = book,
                                    libbyLibraries = state.libbyLibraries,
                                    onClick = { selectedBook = book },
                                )
                            }
                        }
                    }
                }
            } else {
                val otherFilterMatches = if (state.filteredBooks.isEmpty() &&
                    (state.selectedShelf != null || state.selectedFormat != null)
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
                                        onClick = { selectedBook = book },
                                    )
                                }
                            } else {
                                items(state.filteredBooks, key = { it.id }) { book ->
                                    BookCard(
                                        book = book,
                                        libbyLibraries = state.libbyLibraries,
                                        onClick = { selectedBook = book },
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
                                            },
                                            contentPadding = PaddingValues(0.dp),
                                        ) {
                                            Text("Show $otherFilterMatches in other shelves")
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
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(18.dp),
                                        strokeWidth = 2.dp,
                                    )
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
                                    onAdd = { viewModel.addFromSearch(result, quickAddShelf, quickAddFormat) },
                                    onOpenExisting = { book -> selectedBook = book },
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

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }

    selectedBook?.let { book ->
        val latest = state.allBooks.firstOrNull { it.id == book.id } ?: book
        BookDetailSheet(
            book = latest,
            libbyLibraries = state.libbyLibraries,
            isCheckingLibby = state.checkingLibbyBookId == latest.id,
            onCheckLibby = { viewModel.checkLibby(latest) { selectedBook = it } },
            onDismiss = { selectedBook = null },
            onSave = { updated ->
                viewModel.saveBook(updated)
                selectedBook = null
            },
            onDelete = { toDelete ->
                viewModel.deleteBook(toDelete)
                selectedBook = null
            },
        )
    }
}

@Composable
private fun CompactBookRow(
    book: BookEntity,
    onClick: () -> Unit,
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
                    Text(
                        text = book.author,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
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
    onAdd: () -> Unit,
    onOpenExisting: (BookEntity) -> Unit,
) {
    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable {
                if (existingBook != null) {
                    onOpenExisting(existingBook)
                } else {
                    onAdd()
                }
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
                val ratingMeta = result.communityRating?.takeIf { it > 0.0 }?.let { avg ->
                    val src = result.communityRatingSource?.takeIf { it.isNotBlank() } ?: "Rating"
                    "$src ${String.format(Locale.US, "%.2f", avg)}"
                } ?: result.communityRatingSource?.takeIf { it.isNotBlank() }
                val meta = listOfNotNull(
                    result.author.takeIf { it.isNotBlank() },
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
    onClick: () -> Unit,
) {
    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(16.dp),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(
                modifier = Modifier
                    .width(60.dp)
                    .height(90.dp)
                    .clip(RoundedCornerShape(10.dp))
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
                    )
                }
            }

            Spacer(Modifier.width(12.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = book.title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                if (book.author.isNotBlank()) {
                    Text(
                        text = book.author,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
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

                Spacer(Modifier.height(8.dp))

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
                    SmallBadge(
                        text = book.preferredFormat.displayName,
                        container = MaterialTheme.colorScheme.surfaceVariant,
                        content = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    book.personalRating?.let { rating ->
                        RatingBadge(
                            label = "You ${formatRating(rating)}",
                            accent = true,
                        )
                    }
                    book.communityRating?.let { avg ->
                        val src = book.communityRatingSource ?: "Avg"
                        RatingBadge(
                            label = "$src ${String.format(Locale.US, "%.2f", avg)}",
                            accent = false,
                        )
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
    }
}

@Composable
private fun SmallBadge(
    text: String,
    container: androidx.compose.ui.graphics.Color,
    content: androidx.compose.ui.graphics.Color,
) {
    Surface(
        color = container,
        shape = RoundedCornerShape(8.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = content,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun RatingBadge(
    label: String,
    accent: Boolean,
) {
    val bg = if (accent) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.tertiaryContainer
    val fg = if (accent) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onTertiaryContainer
    Surface(
        color = bg,
        shape = RoundedCornerShape(8.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.Star,
                contentDescription = null,
                tint = fg,
                modifier = Modifier.size(12.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = fg,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

@Composable
private fun EmptyBooksState(
    hasAnyBooks: Boolean,
    onOpenAdd: () -> Unit,
) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(32.dp),
        ) {
            Icon(
                imageVector = Icons.Filled.Book,
                contentDescription = null,
                modifier = Modifier.size(48.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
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
