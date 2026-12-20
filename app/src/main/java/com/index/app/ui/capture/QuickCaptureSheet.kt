package com.index.app.ui.capture

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.index.app.data.importer.ParsedSharePayload
import com.index.app.data.importer.ShareMediaHint
import com.index.app.data.local.BookEntity
import com.index.app.data.local.WatchItemEntity
import com.index.app.data.preferences.UserSettings
import com.index.app.data.repository.IndexRepository
import com.index.app.domain.model.BookSearchResult
import com.index.app.domain.model.BookShelf
import com.index.app.domain.model.MediaType
import com.index.app.domain.model.WatchSearchResult
import com.index.app.domain.model.WatchShelf
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickCaptureSheet(
    payload: ParsedSharePayload,
    repository: IndexRepository,
    settings: UserSettings,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))

    var mode by remember(payload) {
        mutableStateOf(
            when (payload.mediaHint) {
                ShareMediaHint.BOOK -> ShareMediaHint.BOOK
                ShareMediaHint.MOVIE_OR_TV -> ShareMediaHint.MOVIE_OR_TV
                ShareMediaHint.UNKNOWN -> ShareMediaHint.BOOK
            },
        )
    }
    var query by remember(payload) { mutableStateOf(payload.titleQuery) }
    var isLoading by remember { mutableStateOf(false) }
    var statusText by remember { mutableStateOf<String?>(null) }
    var bookResults by remember { mutableStateOf<List<BookSearchResult>>(emptyList()) }
    var watchResults by remember { mutableStateOf<List<WatchSearchResult>>(emptyList()) }

    suspend fun runResolve() {
        isLoading = true
        statusText = null
        bookResults = emptyList()
        watchResults = emptyList()

        if (payload.imdbId != null && settings.tmdbApiKey.isNotBlank()) {
            val found = repository.findByImdbId(settings.tmdbApiKey, payload.imdbId).getOrNull()
            if (found != null) {
                mode = ShareMediaHint.MOVIE_OR_TV
                watchResults = listOf(found)
                statusText = "Resolved IMDb ID ${payload.imdbId} via TMDB."
                isLoading = false
                return
            }
        }

        if (query.isNotBlank()) {
            if (mode == ShareMediaHint.BOOK) {
                repository.searchBooks(query, settings.hardcoverToken).fold(
                    onSuccess = { bookResults = it },
                    onFailure = { statusText = it.message },
                )
            } else if (settings.tmdbApiKey.isNotBlank()) {
                repository.searchWatchMulti(settings.tmdbApiKey, query).fold(
                    onSuccess = { watchResults = it },
                    onFailure = { statusText = it.message },
                )
            } else {
                statusText = "Add a TMDB API key in Settings for automatic movie/TV lookup."
            }
        }
        isLoading = false
    }

    LaunchedEffect(payload) {
        runResolve()
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Quick Capture from ${payload.source.displayName}", style = MaterialTheme.typography.titleLarge)

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = mode == ShareMediaHint.BOOK,
                    onClick = {
                        mode = ShareMediaHint.BOOK
                        scope.launch { runResolve() }
                    },
                    label = { Text("Book") },
                )
                FilterChip(
                    selected = mode == ShareMediaHint.MOVIE_OR_TV,
                    onClick = {
                        mode = ShareMediaHint.MOVIE_OR_TV
                        scope.launch { runResolve() }
                    },
                    label = { Text("Movie / TV") },
                )
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text("Title") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(onClick = { scope.launch { runResolve() } }, enabled = !isLoading) {
                    Text("Find")
                }
            }

            if (isLoading) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Resolving metadata…", style = MaterialTheme.typography.bodySmall)
                }
            }
            statusText?.let {
                Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            }

            if (mode == ShareMediaHint.BOOK) {
                LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp)) {
                    items(bookResults) { result ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    scope.launch {
                                        repository.saveBook(
                                            BookEntity(
                                                title = result.title,
                                                author = result.author,
                                                seriesName = result.seriesName,
                                                seriesPosition = result.seriesPosition,
                                                isbn13 = result.isbn13,
                                                coverUrl = result.coverUrl,
                                                pageCount = result.pageCount,
                                                releaseDate = result.releaseDate,
                                                shelf = BookShelf.UP_NEXT,
                                                communityRating = result.communityRating,
                                                communityRatingSource = result.communityRatingSource,
                                                hardcoverId = result.hardcoverId,
                                                hardcoverSlug = result.hardcoverSlug,
                                            ),
                                        )
                                        onDismiss()
                                    }
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (!result.coverUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = result.coverUrl,
                                    contentDescription = result.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.width(36.dp).height(54.dp).clip(RoundedCornerShape(6.dp)),
                                )
                                Spacer(Modifier.width(10.dp))
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(result.title, style = MaterialTheme.typography.titleSmall)
                                Text(result.author, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            Icon(Icons.Filled.Add, contentDescription = "Add")
                        }
                        HorizontalDivider()
                    }
                }
            } else {
                LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 260.dp)) {
                    items(watchResults) { result ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    scope.launch {
                                        repository.addWatchItemFromTmdb(
                                            result = result,
                                            tmdbApiKey = settings.tmdbApiKey,
                                            omdbApiKey = settings.omdbApiKey,
                                            shelf = WatchShelf.WATCHLIST,
                                        )
                                        onDismiss()
                                    }
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (!result.posterUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = result.posterUrl,
                                    contentDescription = result.title,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.width(36.dp).height(54.dp).clip(RoundedCornerShape(6.dp)),
                                )
                                Spacer(Modifier.width(10.dp))
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(result.title, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = listOfNotNull(result.mediaType.displayName, result.releaseYear?.toString()).joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Icon(Icons.Filled.Add, contentDescription = "Add")
                        }
                        HorizontalDivider()
                    }
                }
            }

            OutlinedButton(
                onClick = {
                    scope.launch {
                        if (mode == ShareMediaHint.BOOK) {
                            repository.saveBook(
                                BookEntity(
                                    title = query.ifBlank { payload.url ?: "Shared Book" },
                                    shelf = BookShelf.UP_NEXT,
                                    notes = payload.url,
                                ),
                            )
                        } else {
                            repository.saveWatchItem(
                                WatchItemEntity(
                                    mediaType = MediaType.MOVIE,
                                    imdbId = payload.imdbId,
                                    title = query.ifBlank { payload.url ?: "Shared Title" },
                                    shelf = WatchShelf.WATCHLIST,
                                    notes = payload.url,
                                ),
                            )
                        }
                        onDismiss()
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Save as Manual Entry")
            }
        }
    }
}
