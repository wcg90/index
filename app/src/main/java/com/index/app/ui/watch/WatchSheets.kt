package com.index.app.ui.watch

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.index.app.data.importer.LetterboxdLinks
import com.index.app.data.local.WatchItemEntity
import com.index.app.data.repository.IndexRepository
import com.index.app.domain.model.CompletionHistoryHelper
import com.index.app.domain.model.MediaType
import com.index.app.domain.model.WatchShelf
import com.index.app.ui.books.formatEpochDate
import com.index.app.ui.books.fromUtcPickerMillis
import com.index.app.ui.books.toUtcPickerMillis
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddWatchSheet(
    viewModel: WatchViewModel,
    mediaType: MediaType,
    hasTmdbKey: Boolean,
    initialQuery: String = "",
    startInManualTab: Boolean = false,
    initialShelf: WatchShelf = WatchShelf.WATCHLIST,
    onOpenPhotoCapture: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    var tabIndex by remember { mutableIntStateOf(if (startInManualTab || !hasTmdbKey) 1 else 0) }
    var searchQuery by remember { mutableStateOf(initialQuery) }
    var shelf by remember { mutableStateOf(initialShelf) }

    var title by remember { mutableStateOf(initialQuery) }
    var year by remember { mutableStateOf("") }
    var notes by remember { mutableStateOf("") }

    LaunchedEffect(initialQuery, startInManualTab, hasTmdbKey) {
        if (!startInManualTab && hasTmdbKey && initialQuery.isNotBlank()) {
            viewModel.searchRemote(initialQuery)
        }
    }

    ModalBottomSheet(
        onDismissRequest = {
            viewModel.clearRemoteSearch()
            onDismiss()
        },
        sheetState = sheetState,
        sheetMaxWidth = 640.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (mediaType == MediaType.MOVIE) "Add Movie" else "Add TV Show",
                    style = MaterialTheme.typography.titleLarge,
                )
                onOpenPhotoCapture?.let { openScan ->
                    TextButton(onClick = {
                        viewModel.clearRemoteSearch()
                        onDismiss()
                        openScan()
                    }) {
                        Icon(Icons.Filled.CameraAlt, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Scan Photo")
                    }
                }
            }
            Spacer(Modifier.height(8.dp))

            PrimaryTabRow(selectedTabIndex = tabIndex) {
                Tab(selected = tabIndex == 0, onClick = { tabIndex = 0 }, text = { Text("TMDB Search") })
                Tab(selected = tabIndex == 1, onClick = { tabIndex = 1 }, text = { Text("Manual") })
            }

            Spacer(Modifier.height(12.dp))

            Text("Shelf", style = MaterialTheme.typography.labelMedium)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                WatchShelf.entries.forEach { option ->
                    FilterChip(
                        selected = shelf == option,
                        onClick = { shelf = option },
                        label = { Text(option.displayName) },
                    )
                }
            }

            Spacer(Modifier.height(8.dp))

            if (tabIndex == 0) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = { Text("Search TMDB…") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                        keyboardActions = KeyboardActions(
                            onSearch = {
                                if (searchQuery.isNotBlank() && !state.isSearchingRemote) {
                                    viewModel.searchRemote(searchQuery)
                                }
                            },
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    Button(
                        onClick = { viewModel.searchRemote(searchQuery) },
                        enabled = searchQuery.isNotBlank() && !state.isSearchingRemote,
                    ) {
                        if (state.isSearchingRemote) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Filled.Search, contentDescription = "Search")
                        }
                    }
                }
                state.remoteError?.let { err ->
                    Text(
                        text = err,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(top = 6.dp),
                    )
                }
                Spacer(Modifier.height(8.dp))
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 340.dp),
                ) {
                    items(state.remoteResults) { result ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.addFromTmdb(result, shelf)
                                    viewModel.clearRemoteSearch()
                                    onDismiss()
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (!result.posterUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = result.posterUrl,
                                    contentDescription = result.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .width(40.dp)
                                        .height(60.dp)
                                        .clip(RoundedCornerShape(6.dp)),
                                )
                                Spacer(Modifier.width(12.dp))
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(result.title, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = listOfNotNull(
                                        result.releaseYear?.toString(),
                                        result.voteAverage?.let { "TMDB ${String.format(Locale.US, "%.1f", it)}" },
                                    ).joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Icon(Icons.Filled.Add, contentDescription = "Add")
                        }
                        HorizontalDivider()
                    }
                }
            } else {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Title *") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = year,
                        onValueChange = { year = it },
                        label = { Text("Release Year") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("Notes") },
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = {
                            viewModel.saveItem(
                                WatchItemEntity(
                                    mediaType = mediaType,
                                    title = title.trim(),
                                    releaseYear = year.toIntOrNull(),
                                    shelf = shelf,
                                    notes = notes.trim().takeIf { it.isNotEmpty() },
                                ),
                            )
                            onDismiss()
                        },
                        enabled = title.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Save")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WatchDetailSheet(
    item: WatchItemEntity,
    isRefreshing: Boolean,
    onDismiss: () -> Unit,
    onSave: (WatchItemEntity) -> Unit,
    onDelete: (WatchItemEntity) -> Unit,
    onRefreshMetadata: () -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    var title by remember(item.id) { mutableStateOf(item.title) }
    var year by remember(item.id) { mutableStateOf(item.releaseYear?.toString().orEmpty()) }
    var shelf by remember(item.id) { mutableStateOf(item.shelf) }
    val sliderState = remember(item.id) {
        SliderState((item.personalRating ?: 0.0).toFloat(), 9, 0f..5f)
    }
    var onGoogleTv by remember(item.id) { mutableStateOf(item.onGoogleTv) }
    var currentSeason by remember(item.id) { mutableStateOf(item.currentSeason?.toString().orEmpty()) }
    var currentEpisode by remember(item.id) { mutableStateOf(item.currentEpisode?.toString().orEmpty()) }
    var tagsText by remember(item.id) {
        mutableStateOf(IndexRepository.decodeStringList(item.tagsJson).joinToString(", "))
    }
    var overview by remember(item.id) { mutableStateOf(item.overview.orEmpty()) }
    var watchedAtEpochMs by remember(item.id) { mutableStateOf(item.watchedAtEpochMs) }
    var showWatchedPicker by remember(item.id) { mutableStateOf(false) }
    var showDeleteConfirm by remember(item.id) { mutableStateOf(false) }
    var notes by remember(item.id) { mutableStateOf(item.notes.orEmpty()) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        sheetMaxWidth = 640.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (item.mediaType == MediaType.MOVIE) "Edit Movie" else "Edit TV Show",
                    style = MaterialTheme.typography.titleLarge,
                )
                Row {
                    if (item.tmdbId != null) {
                        IconButton(onClick = onRefreshMetadata, enabled = !isRefreshing) {
                            if (isRefreshing) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                            } else {
                                Icon(Icons.Filled.Refresh, contentDescription = "Refresh TMDB/OMDb metadata")
                            }
                        }
                    }
                    IconButton(onClick = { showDeleteConfirm = true }) {
                        Icon(
                            imageVector = Icons.Filled.Delete,
                            contentDescription = "Delete",
                            tint = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.horizontalScroll(rememberScrollState()),
            ) {
                AssistChip(
                    onClick = {
                        openExternalUrl(context, IndexRepository.googleTvSearchUrl(item.title, item.releaseYear))
                    },
                    label = { Text("Google TV") },
                    leadingIcon = { Icon(Icons.Filled.Tv, contentDescription = null, modifier = Modifier.size(16.dp)) },
                )
                if (item.mediaType == MediaType.MOVIE) {
                    AssistChip(
                        onClick = {
                            openExternalUrl(context, LetterboxdLinks.movieUrl(item.tmdbId, item.title, item.releaseYear))
                        },
                        label = { Text("Letterboxd") },
                        leadingIcon = {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                    )
                }
            }

            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("Title") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = year,
                onValueChange = { year = it },
                label = { Text("Release Year") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Text("Shelf", style = MaterialTheme.typography.labelMedium)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                WatchShelf.entries.forEach { option ->
                    FilterChip(
                        selected = shelf == option,
                        onClick = { shelf = option },
                        label = { Text(option.displayName) },
                    )
                }
            }

            if (item.mediaType == MediaType.TV) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = currentSeason,
                        onValueChange = { currentSeason = it },
                        label = { Text("Season") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = currentEpisode,
                        onValueChange = { currentEpisode = it },
                        label = { Text("Episode") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            Column {
                val rating = (sliderState.value * 2f).roundToInt() / 2.0
                val ratingText = if (rating <= 0.0) "Unrated" else "${String.format(Locale.US, "%.1f", rating)} / 5.0"
                Text("Personal Rating: $ratingText", style = MaterialTheme.typography.labelMedium)
                Slider(
                    state = sliderState,
                    onValueChange = { sliderState.value = it },
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(checked = onGoogleTv, onCheckedChange = { onGoogleTv = it })
                Text("Saved on Google TV Watchlist", style = MaterialTheme.typography.bodyMedium)
            }

            OutlinedButton(
                onClick = { showWatchedPicker = true },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Watched Date: ${formatEpochDate(watchedAtEpochMs) ?: "Not set"}")
            }

            OutlinedTextField(
                value = tagsText,
                onValueChange = { tagsText = it },
                label = { Text("Tags (comma-separated)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = overview,
                onValueChange = { overview = it },
                label = { Text("Overview") },
                minLines = 2,
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                label = { Text("Notes / Review") },
                minLines = 3,
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                TextButton(onClick = onDismiss) { Text("Cancel") }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        val ratingVal = ((sliderState.value * 2f).roundToInt() / 2.0).takeIf { it > 0.0 }
                        val (updatedDatesJson, updatedWatchedAt) = if (watchedAtEpochMs != item.watchedAtEpochMs) {
                            CompletionHistoryHelper.updateLatestDate(
                                existingJson = item.completedDatesJson,
                                existingPrimaryDate = item.watchedAtEpochMs,
                                newLatestDateEpochMs = watchedAtEpochMs,
                            )
                        } else {
                            item.completedDatesJson to watchedAtEpochMs
                        }
                        onSave(
                            item.copy(
                                title = title.trim(),
                                releaseYear = year.toIntOrNull(),
                                shelf = shelf,
                                personalRating = ratingVal,
                                onGoogleTv = onGoogleTv,
                                currentSeason = currentSeason.toIntOrNull(),
                                currentEpisode = currentEpisode.toIntOrNull(),
                                watchedAtEpochMs = updatedWatchedAt,
                                completedDatesJson = updatedDatesJson,
                                overview = overview.trim().takeIf { it.isNotEmpty() },
                                tagsJson = IndexRepository.encodeStringList(tagsText.split(',')),
                                notes = notes.trim().takeIf { it.isNotEmpty() },
                            ),
                        )
                    },
                    enabled = title.isNotBlank(),
                ) {
                    Text("Save")
                }
            }
        }
    }

    if (showWatchedPicker) {
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = toUtcPickerMillis(watchedAtEpochMs))
        DatePickerDialog(
            onDismissRequest = { showWatchedPicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        watchedAtEpochMs = fromUtcPickerMillis(pickerState.selectedDateMillis)
                        showWatchedPicker = false
                    },
                ) { Text("Set") }
            },
            dismissButton = {
                Row {
                    TextButton(
                        onClick = {
                            watchedAtEpochMs = null
                            showWatchedPicker = false
                        },
                    ) { Text("Clear") }
                    TextButton(onClick = { showWatchedPicker = false }) { Text("Cancel") }
                }
            },
        ) {
            DatePicker(state = pickerState)
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete title?") },
            text = { Text("Remove \"${item.title}\" from your library? You can undo right after deleting.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        onDelete(item)
                    },
                ) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            },
        )
    }
}
