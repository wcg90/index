package com.index.app.ui.watch

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.index.app.data.local.WatchItemEntity
import com.index.app.data.preferences.UserSettings
import com.index.app.domain.model.MediaType
import com.index.app.domain.model.StreamingCatalog
import com.index.app.domain.model.WatchShelf

@Composable
fun WatchScreen(
    viewModel: WatchViewModel,
    mediaType: MediaType,
    settings: UserSettings,
    onOpenAdd: () -> Unit,
    onOpenBulkImport: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var selectedItem by remember { mutableStateOf<WatchItemEntity?>(null) }
    var sortMenuExpanded by remember { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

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
                    Text(if (mediaType == MediaType.MOVIE) "Search movies…" else "Search TV shows…")
                },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                trailingIcon = {
                    if (state.searchQuery.isNotEmpty()) {
                        IconButton(onClick = { viewModel.updateSearchQuery("") }) {
                            Icon(Icons.Filled.Close, contentDescription = "Clear search")
                        }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp),
            )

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
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }

    selectedItem?.let { item ->
        WatchDetailSheet(
            item = item,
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
            onRefreshMetadata = { viewModel.refreshMetadata(item) },
        )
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
