package com.index.app.ui.watch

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
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.UploadFile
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
import com.index.app.data.local.WatchItemEntity
import com.index.app.data.preferences.UserSettings
import com.index.app.domain.model.LibrarySearchMatcher
import com.index.app.domain.model.MediaType
import com.index.app.domain.model.StreamingCatalog
import com.index.app.domain.model.WatchSearchResult
import com.index.app.domain.model.WatchShelf
import kotlinx.coroutines.launch
import java.util.Locale

private enum class WatchSearchScope(val label: String) {
    ALL("All"),
    LIBRARY("My List"),
    CATALOG("Add New"),
}

@Composable
fun WatchScreen(
    viewModel: WatchViewModel,
    mediaType: MediaType,
    settings: UserSettings,
    searchFocusRequester: FocusRequester = remember { FocusRequester() },
    focusSearchTrigger: Int = 0,
    onOpenAdd: () -> Unit,
    onOpenAddManual: (title: String, shelf: WatchShelf) -> Unit,
    onOpenBulkImport: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var selectedItem by remember { mutableStateOf<WatchItemEntity?>(null) }
    var sortMenuExpanded by remember { mutableStateOf(false) }
    var shelfMenuExpanded by remember { mutableStateOf(false) }
    var searchScope by remember { mutableStateOf(WatchSearchScope.ALL) }
    var expandAllLocalMatches by remember { mutableStateOf(false) }
    var quickAddShelf by remember(state.selectedShelf) {
        mutableStateOf(state.selectedShelf ?: WatchShelf.WATCHLIST)
    }
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val snackbarHostState = remember { SnackbarHostState() }
    val trimmedQuery = state.searchQuery.trim()
    val pluralLabel = if (mediaType == MediaType.MOVIE) "movies" else "TV shows"
    val addSectionTitle = if (mediaType == MediaType.MOVIE) "Add New Movies" else "Add New TV Shows"

    LaunchedEffect(focusSearchTrigger) {
        if (focusSearchTrigger > 0) {
            runCatching { searchFocusRequester.requestFocus() }
            keyboardController?.show()
        }
    }

    LaunchedEffect(trimmedQuery) {
        expandAllLocalMatches = false
        if (trimmedQuery.isEmpty()) {
            searchScope = WatchSearchScope.ALL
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
                placeholder = {
                    Text(if (mediaType == MediaType.MOVIE) "Search or add movies…" else "Search or add TV shows…")
                },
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
            // Shelf filters
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = state.selectedShelf == null,
                    onClick = { viewModel.selectShelf(null) },
                    label = { Text("All (${state.allItems.size})") },
                )
                WatchShelf.entries.forEach { shelf ->
                    val count = state.allItems.count { it.shelf == shelf }
                    FilterChip(
                        selected = state.selectedShelf == shelf,
                        onClick = {
                            viewModel.selectShelf(if (state.selectedShelf == shelf) null else shelf)
                        },
                        label = { Text("${shelf.displayName} ($count)") },
                    )
                }
            }

            // Sort, Refresh Missing, Streaming provider & quick filters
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
                        WatchSort.entries.forEach { option ->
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
                if (settings.tmdbApiKey.isNotBlank() && state.allItems.isNotEmpty()) {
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
                FilterChip(
                    selected = state.specialFilter == WatchSpecialFilter.MY_SERVICES,
                    onClick = {
                        viewModel.selectSpecialFilter(
                            if (state.specialFilter == WatchSpecialFilter.MY_SERVICES) {
                                WatchSpecialFilter.ALL
                            } else {
                                WatchSpecialFilter.MY_SERVICES
                            },
                        )
                    },
                    label = { Text("My Services") },
                )
                if (mediaType == MediaType.MOVIE) {
                    FilterChip(
                        selected = state.specialFilter == WatchSpecialFilter.IN_THEATERS,
                        onClick = {
                            viewModel.selectSpecialFilter(
                                if (state.specialFilter == WatchSpecialFilter.IN_THEATERS) {
                                    WatchSpecialFilter.ALL
                                } else {
                                    WatchSpecialFilter.IN_THEATERS
                                },
                            )
                        },
                        label = { Text("In Theaters") },
                    )
                }
                FilterChip(
                    selected = state.specialFilter == WatchSpecialFilter.ON_GOOGLE_TV,
                    onClick = {
                        viewModel.selectSpecialFilter(
                            if (state.specialFilter == WatchSpecialFilter.ON_GOOGLE_TV) {
                                WatchSpecialFilter.ALL
                            } else {
                                WatchSpecialFilter.ON_GOOGLE_TV
                            },
                        )
                    },
                    label = { Text("On Google TV") },
                )
                StreamingCatalog.canonicalProviders
                    .filter { it.providerId in settings.selectedStreamingProviderIds }
                    .forEach { provider ->
                        FilterChip(
                            selected = state.selectedProviderId == provider.providerId,
                            onClick = {
                                viewModel.selectProvider(
                                    if (state.selectedProviderId == provider.providerId) null else provider.providerId,
                                )
                            },
                            label = { Text(provider.providerName) },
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
                        selected = searchScope == WatchSearchScope.ALL,
                        onClick = { searchScope = WatchSearchScope.ALL },
                        label = { Text("All") },
                    )
                    FilterChip(
                        selected = searchScope == WatchSearchScope.LIBRARY,
                        onClick = { searchScope = WatchSearchScope.LIBRARY },
                        label = { Text("My List (${state.filteredItems.size})") },
                    )
                    FilterChip(
                        selected = searchScope == WatchSearchScope.CATALOG,
                        onClick = { searchScope = WatchSearchScope.CATALOG },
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
                            WatchShelf.entries.forEach { option ->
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
                    AssistChip(
                        onClick = { onOpenAddManual(trimmedQuery, quickAddShelf) },
                        leadingIcon = {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                        label = { Text("Manual") },
                    )
                }
            }

            if (trimmedQuery.isEmpty()) {
                if (state.filteredItems.isEmpty()) {
                    EmptyWatchState(
                        mediaType = mediaType,
                        hasAnyItems = state.allItems.isNotEmpty(),
                        hasTmdbKey = settings.tmdbApiKey.isNotBlank(),
                        onOpenAdd = onOpenAdd,
                        onOpenBulkImport = onOpenBulkImport,
                        onOpenSettings = onOpenSettings,
                    )
                } else {
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        items(state.filteredItems, key = { it.id }) { item ->
                            WatchCard(
                                item = item,
                                subscribedProviderIds = settings.selectedStreamingProviderIds,
                                onClick = { selectedItem = item },
                                onToggleGoogleTv = { viewModel.toggleGoogleTv(item) },
                                onIncrementEpisode = { viewModel.incrementEpisode(item) },
                            )
                        }
                    }
                }
            } else {
                val otherFilterMatches = if (state.filteredItems.isEmpty() &&
                    (state.selectedShelf != null ||
                        state.specialFilter != WatchSpecialFilter.ALL ||
                        state.selectedProviderId != null)
                ) {
                    state.allItems.count { LibrarySearchMatcher.matchesWatchQuery(it, trimmedQuery) }
                } else {
                    0
                }
                val visibleLocalItems = if (searchScope == WatchSearchScope.ALL && !expandAllLocalMatches) {
                    state.filteredItems.take(2)
                } else {
                    state.filteredItems
                }

                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (searchScope != WatchSearchScope.CATALOG) {
                        if (state.filteredItems.isNotEmpty()) {
                            item(key = "local_search_header") {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = "In Your Library (${state.filteredItems.size})",
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    if (searchScope == WatchSearchScope.ALL && state.filteredItems.size > 2) {
                                        TextButton(
                                            onClick = { expandAllLocalMatches = !expandAllLocalMatches },
                                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                                        ) {
                                            Text(
                                                if (expandAllLocalMatches) "Show fewer"
                                                else "Show all (${state.filteredItems.size})",
                                            )
                                        }
                                    }
                                }
                            }

                            if (searchScope == WatchSearchScope.ALL) {
                                items(visibleLocalItems, key = { "compact_${it.id}" }) { item ->
                                    CompactWatchRow(
                                        item = item,
                                        onClick = { selectedItem = item },
                                    )
                                }
                            } else {
                                items(state.filteredItems, key = { it.id }) { item ->
                                    WatchCard(
                                        item = item,
                                        subscribedProviderIds = settings.selectedStreamingProviderIds,
                                        onClick = { selectedItem = item },
                                        onToggleGoogleTv = { viewModel.toggleGoogleTv(item) },
                                        onIncrementEpisode = { viewModel.incrementEpisode(item) },
                                    )
                                }
                            }
                        } else if (searchScope == WatchSearchScope.LIBRARY) {
                            item(key = "no_local_matches") {
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = "No $pluralLabel in your library match \"$trimmedQuery\".",
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    if (otherFilterMatches > 0) {
                                        TextButton(
                                            onClick = {
                                                viewModel.selectShelf(null)
                                                viewModel.selectSpecialFilter(WatchSpecialFilter.ALL)
                                                viewModel.selectProvider(null)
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

                    if (searchScope != WatchSearchScope.LIBRARY) {
                        item(key = "add_new_header") {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (searchScope == WatchSearchScope.ALL && state.filteredItems.isNotEmpty()) {
                                    HorizontalDivider(modifier = Modifier.padding(vertical = 2.dp))
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Text(
                                        text = addSectionTitle,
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

                        if (settings.tmdbApiKey.isBlank()) {
                            item(key = "missing_tmdb_key") {
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(horizontal = 12.dp, vertical = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = "Add a TMDB API key in Settings to search and add $pluralLabel online.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.weight(1f),
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        TextButton(onClick = onOpenSettings) {
                                            Text("Open Settings")
                                        }
                                    }
                                }
                            }
                        } else if (trimmedQuery.length < 2 &&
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
                                        text = "Type at least 2 characters to search TMDB.",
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
                                        text = "Searching TMDB for \"$trimmedQuery\"…",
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
                                key = { idx, r -> "remote_watch_${idx}_${r.tmdbId}" },
                            ) { _, result ->
                                val existingItem = LibrarySearchMatcher.findMatchingWatchItem(result, state.allItems)
                                RemoteWatchResultCard(
                                    result = result,
                                    existingItem = existingItem,
                                    isAdding = result.tmdbId in state.addingTmdbIds,
                                    onAdd = { viewModel.addFromTmdb(result, quickAddShelf) },
                                    onOpenExisting = { item -> selectedItem = item },
                                )
                            }
                            if (!state.isSearchingInlineRemote &&
                                state.inlineRemoteError == null &&
                                state.inlineSearchedQuery == trimmedQuery &&
                                state.inlineRemoteResults.isEmpty()
                            ) {
                                item(key = "no_remote_matches") {
                                    Text(
                                        text = "No TMDB matches found for \"$trimmedQuery\".",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                }
                            }
                        }

                        item(key = "manual_add_watch") {
                            OutlinedButton(
                                onClick = { onOpenAddManual(trimmedQuery, quickAddShelf) },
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

    selectedItem?.let { item ->
        val latest = state.allItems.firstOrNull { it.id == item.id } ?: item
        WatchDetailSheet(
            item = latest,
            isRefreshing = state.isRefreshingMetadata,
            onDismiss = { selectedItem = null },
            onSave = { updated ->
                viewModel.saveItem(updated)
                selectedItem = null
            },
            onDelete = { toDelete ->
                viewModel.deleteItem(toDelete)
                selectedItem = null
            },
            onRefreshMetadata = { viewModel.refreshMetadata(latest) },
        )
    }
}

@Composable
private fun CompactWatchRow(
    item: WatchItemEntity,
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
                if (!item.posterUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = item.posterUrl,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        imageVector = if (item.mediaType == MediaType.MOVIE) Icons.Filled.Movie else Icons.Filled.LiveTv,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                item.releaseYear?.let { year ->
                    Text(
                        text = year.toString(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                shape = RoundedCornerShape(8.dp),
            ) {
                Text(
                    text = item.shelf.displayName,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                )
            }
        }
    }
}

@Composable
private fun RemoteWatchResultCard(
    result: WatchSearchResult,
    existingItem: WatchItemEntity?,
    isAdding: Boolean,
    onAdd: () -> Unit,
    onOpenExisting: (WatchItemEntity) -> Unit,
) {
    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = !isAdding) {
                if (existingItem != null) {
                    onOpenExisting(existingItem)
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
                if (!result.posterUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = result.posterUrl,
                        contentDescription = result.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(
                        imageVector = if (result.mediaType == MediaType.MOVIE) {
                            Icons.Filled.Movie
                        } else {
                            Icons.Filled.LiveTv
                        },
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
                val meta = listOfNotNull(
                    result.releaseYear?.toString(),
                    result.voteAverage?.takeIf { it > 0.0 }?.let { "TMDB ${String.format(Locale.US, "%.1f", it)}" },
                ).joinToString(" · ")
                if (meta.isNotEmpty()) {
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Spacer(Modifier.width(8.dp))

            if (existingItem != null) {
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
                            text = "In ${existingItem.shelf.displayName}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                }
            } else if (isAdding) {
                Box(
                    modifier = Modifier.size(40.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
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
private fun EmptyWatchState(
    mediaType: MediaType,
    hasAnyItems: Boolean,
    hasTmdbKey: Boolean,
    onOpenAdd: () -> Unit,
    onOpenBulkImport: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val label = if (mediaType == MediaType.MOVIE) "movies" else "TV shows"
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(32.dp),
        ) {
            Icon(
                imageVector = if (mediaType == MediaType.MOVIE) Icons.Filled.Movie else Icons.Filled.LiveTv,
                contentDescription = null,
                modifier = Modifier.size(48.dp),
                tint = MaterialTheme.colorScheme.primary,
            )
            Text(
                text = if (hasAnyItems) "No $label match those filters." else "No $label tracked yet",
                style = MaterialTheme.typography.titleMedium,
            )
            if (!hasAnyItems) {
                Text(
                    text = if (hasTmdbKey) {
                        "Search TMDB, bulk import from Google TV" +
                            if (mediaType == MediaType.MOVIE) ", or import Letterboxd in Settings." else "."
                    } else {
                        "Add a TMDB API key in Settings for posters, streaming availability, and ratings — or add titles manually."
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = onOpenAdd) {
                        Icon(Icons.Filled.Add, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Add")
                    }
                    OutlinedButton(onClick = onOpenBulkImport) {
                        Icon(Icons.Filled.UploadFile, contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text("Bulk Import")
                    }
                }
                if (!hasTmdbKey) {
                    OutlinedButton(onClick = onOpenSettings) {
                        Text("Configure API Keys")
                    }
                }
            }
        }
    }
}
