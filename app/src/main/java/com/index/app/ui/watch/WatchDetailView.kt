package com.index.app.ui.watch

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.index.app.data.importer.LetterboxdLinks
import com.index.app.data.local.WatchItemEntity
import com.index.app.data.repository.IndexRepository
import com.index.app.domain.model.MediaType
import com.index.app.domain.model.TvProgressHelper
import com.index.app.domain.model.WatchShelf
import com.index.app.ui.books.formatEpochDate
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WatchDetailView(
    item: WatchItemEntity,
    subscribedProviderIds: Set<Int>,
    isRefreshing: Boolean,
    isSidePane: Boolean,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onDelete: (WatchItemEntity) -> Unit,
    onQuickMoveShelf: (WatchShelf) -> Unit,
    onToggleGoogleTv: () -> Unit,
    onIncrementEpisode: () -> Unit,
    onRefreshMetadata: () -> Unit,
) {
    val context = LocalContext.current
    var showDeleteConfirm by remember(item.id) { mutableStateOf(false) }
    var expandOverview by remember(item.id) { mutableStateOf(false) }

    val providers = remember(item.streamingProvidersJson) { IndexRepository.decodeProviders(item.streamingProvidersJson) }
    val genres = remember(item.genresJson) { IndexRepository.decodeStringList(item.genresJson) }
    val tags = remember(item.tagsJson) { IndexRepository.decodeStringList(item.tagsJson) }
    val seasonCounts = remember(item.seasonEpisodeCountsJson) { IndexRepository.decodeIntMap(item.seasonEpisodeCountsJson) }
    val tvProgress = remember(item.currentSeason, item.currentEpisode, seasonCounts) {
        if (item.mediaType == MediaType.TV) {
            TvProgressHelper.calculateProgress(item.currentSeason, item.currentEpisode, seasonCounts)
        } else null
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        // Action header
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = if (isSidePane) Icons.Filled.Close else Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = if (isSidePane) "Close detail" else "Back",
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (item.tmdbId != null) {
                    IconButton(onClick = onRefreshMetadata, enabled = !isRefreshing) {
                        if (isRefreshing) {
                            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                        } else {
                            Icon(Icons.Filled.Refresh, contentDescription = "Refresh TMDB/OMDb")
                        }
                    }
                }
                IconButton(onClick = onEdit) {
                    Icon(Icons.Filled.Edit, contentDescription = "Edit")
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

        // Hero section
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Top) {
            Box(
                modifier = Modifier
                    .width(104.dp)
                    .height(156.dp)
                    .clip(RoundedCornerShape(14.dp))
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
                        modifier = Modifier.size(36.dp),
                    )
                }
            }

            Spacer(Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(text = item.title, style = MaterialTheme.typography.headlineSmall)
                val meta = buildList {
                    item.releaseYear?.let { add(it.toString()) }
                    if (item.mediaType == MediaType.MOVIE) {
                        item.runtimeMinutes?.let { add("${it}m") }
                        if (item.inTheaters) add("In Theaters")
                    } else {
                        item.seasonCount?.let { add("$it Season${if (it == 1) "" else "s"}") }
                        item.showStatus?.let { add(it) }
                    }
                }.joinToString(" · ")
                if (meta.isNotEmpty()) {
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (!item.directorOrCreator.isNullOrBlank()) {
                    val role = if (item.mediaType == MediaType.MOVIE) "Directed by" else "Created by"
                    Text(
                        text = "$role ${item.directorOrCreator}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Spacer(Modifier.height(2.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    item.rtScore?.let { rt ->
                        val isFresh = rt >= 60
                        DetailBadge(
                            text = "RT $rt%",
                            bg = if (isFresh) Color(0xFFD7F2D9) else Color(0xFFFADBD8),
                            fg = if (isFresh) Color(0xFF145A22) else Color(0xFF78281F),
                        )
                    }
                    item.imdbScore?.let { imdb ->
                        DetailBadge(
                            text = "IMDb ${String.format(Locale.US, "%.1f", imdb)}",
                            bg = Color(0xFFFFF0C2),
                            fg = Color(0xFF5A4300),
                        )
                    }
                    item.metacriticScore?.let { mc ->
                        DetailBadge(
                            text = "MC $mc",
                            bg = MaterialTheme.colorScheme.tertiaryContainer,
                            fg = MaterialTheme.colorScheme.onTertiaryContainer,
                        )
                    }
                    item.personalRating?.let { pr ->
                        DetailBadge(
                            text = "You ${formatWatchStar(pr)}",
                            bg = MaterialTheme.colorScheme.secondaryContainer,
                            fg = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
            }
        }

        // Genres & Tags
        if (genres.isNotEmpty() || tags.isNotEmpty()) {
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                genres.forEach { genre ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Text(
                            text = genre,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
                tags.forEach { tag ->
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Text(
                            text = "#$tag",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }

        // Quick Shelf Switcher
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            WatchShelf.entries.forEach { option ->
                FilterChip(
                    selected = item.shelf == option,
                    onClick = { if (item.shelf != option) onQuickMoveShelf(option) },
                    label = { Text(option.displayName) },
                )
            }
        }

        // TV Episode Progress Card
        if (item.mediaType == MediaType.TV) {
            ElevatedCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    val label = if (item.currentSeason != null || item.currentEpisode != null) {
                        "Season ${item.currentSeason ?: 1} · Episode ${item.currentEpisode ?: 1}"
                    } else {
                        "Not started yet"
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Episode Progress", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = tvProgress?.let { "${it.watchedEpisodes}/${it.totalEpisodes} ep" } ?: label,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    tvProgress?.let { prog ->
                        LinearProgressIndicator(
                            progress = { prog.fraction.coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth(),
                        )
                    }
                    Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = onIncrementEpisode) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("+1 Ep")
                        }
                        if (item.shelf != WatchShelf.WATCHED) {
                            Button(onClick = { onQuickMoveShelf(WatchShelf.WATCHED) }) {
                                Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Mark Watched")
                            }
                        }
                    }
                }
            }
        }

        // Quick Action Chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item.trailerUrl?.takeIf { it.isNotBlank() }?.let { url ->
                AssistChip(
                    onClick = { openExternalUrl(context, url) },
                    label = { Text("Watch Trailer") },
                    leadingIcon = { Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp)) },
                )
            }
            AssistChip(
                onClick = { openExternalUrl(context, IndexRepository.googleTvSearchUrl(item.title, item.releaseYear)) },
                label = { Text("Google TV") },
                leadingIcon = { Icon(Icons.Filled.Tv, contentDescription = null, modifier = Modifier.size(16.dp)) },
            )
            FilterChip(
                selected = item.onGoogleTv,
                onClick = onToggleGoogleTv,
                label = { Text(if (item.onGoogleTv) "On Google TV" else "Mark Google TV") },
                leadingIcon = if (item.onGoogleTv) {
                    { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                } else null,
            )
            if (item.mediaType == MediaType.MOVIE) {
                AssistChip(
                    onClick = { openExternalUrl(context, LetterboxdLinks.movieUrl(item.tmdbId, item.title, item.releaseYear)) },
                    label = { Text("Letterboxd") },
                    leadingIcon = {
                        Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                )
            }
        }

        // Overview
        if (!item.overview.isNullOrBlank()) {
            ElevatedCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Overview", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = item.overview,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = if (expandOverview) Int.MAX_VALUE else 5,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (item.overview.length > 260) {
                        TextButton(
                            onClick = { expandOverview = !expandOverview },
                            contentPadding = PaddingValues(0.dp),
                        ) {
                            Text(if (expandOverview) "Show less" else "Read more")
                        }
                    }
                }
            }
        }

        // Streaming Availability Card
        ElevatedCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Where to Stream (US)", style = MaterialTheme.typography.titleSmall)
                if (providers.isEmpty()) {
                    Text(
                        text = "No flatrate US streaming providers cached yet. Tap refresh to check TMDB.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        providers.sortedByDescending { it.providerId in subscribedProviderIds }.forEach { provider ->
                            val isMine = provider.providerId in subscribedProviderIds
                            DetailBadge(
                                text = if (isMine) "✓ ${provider.providerName}" else provider.providerName,
                                bg = if (isMine) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
                                fg = if (isMine) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                item.nextReleaseDate?.takeIf { it.isNotBlank() }?.let { nextDate ->
                    Text(
                        text = "Next release: $nextDate",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }

        // Dates & Notes
        ElevatedCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("Dates & Notes", style = MaterialTheme.typography.titleSmall)
                Text(
                    text = "Watched: ${formatEpochDate(item.watchedAtEpochMs) ?: "Not set"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (!item.notes.isNullOrBlank()) {
                    Text(text = item.notes, style = MaterialTheme.typography.bodyMedium)
                } else {
                    Text(
                        text = "No notes yet. Tap Edit to add thoughts, tags, or watched date.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        Spacer(Modifier.height(16.dp))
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
                ) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun DetailBadge(
    text: String,
    bg: Color,
    fg: Color,
) {
    Surface(color = bg, shape = RoundedCornerShape(8.dp)) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        )
    }
}
