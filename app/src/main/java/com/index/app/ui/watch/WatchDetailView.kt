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
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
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
import com.index.app.data.ai.GeminiAiRepository
import com.index.app.data.importer.LetterboxdLinks
import com.index.app.ui.ai.TvCatchUpBriefCard
import com.index.app.data.local.WatchItemEntity
import com.index.app.data.repository.IndexRepository
import com.index.app.domain.model.CompletionHistoryHelper
import com.index.app.domain.model.MediaType
import com.index.app.domain.model.TvProgressHelper
import com.index.app.domain.model.WatchShelf
import com.index.app.ui.books.formatEpochDate
import com.index.app.ui.books.formatFriendlyEpochDate
import com.index.app.ui.books.fromUtcPickerMillis
import com.index.app.ui.books.toUtcPickerMillis
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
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
    onLogRewatch: (Long) -> Unit = {},
    onStartRewatch: () -> Unit = {},
    onRemoveCompletedDate: (Int) -> Unit = {},
    aiRepository: GeminiAiRepository? = null,
    hasGeminiKey: Boolean = false,
) {
    val context = LocalContext.current
    var showDeleteConfirm by remember(item.id) { mutableStateOf(false) }
    var expandOverview by remember(item.id) { mutableStateOf(false) }
    var showLogRewatchPicker by remember(item.id) { mutableStateOf(false) }

    val completedDates = remember(item.completedDatesJson, item.watchedAtEpochMs) {
        CompletionHistoryHelper.effectiveDates(item.completedDatesJson, item.watchedAtEpochMs)
    }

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
                    if (completedDates.size > 1) {
                        DetailBadge(
                            text = "Watched ${completedDates.size}×",
                            bg = MaterialTheme.colorScheme.primaryContainer,
                            fg = MaterialTheme.colorScheme.onPrimaryContainer,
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
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (item.shelf == WatchShelf.WATCHED) {
                            Button(onClick = { showLogRewatchPicker = true }) {
                                Icon(Icons.Filled.Repeat, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (completedDates.isEmpty()) "Log Watch Date" else "Log Rewatch")
                            }
                            OutlinedButton(onClick = onStartRewatch) {
                                Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Start Rewatch")
                            }
                        } else {
                            OutlinedButton(onClick = onIncrementEpisode) {
                                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("+1 Ep")
                            }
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
            if (item.shelf == WatchShelf.WATCHED) {
                AssistChip(
                    onClick = { showLogRewatchPicker = true },
                    label = { Text(if (completedDates.isEmpty()) "Log Watch Date" else "Log Rewatch") },
                    leadingIcon = { Icon(Icons.Filled.Repeat, contentDescription = null, modifier = Modifier.size(16.dp)) },
                )
            }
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
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Dates & Notes", style = MaterialTheme.typography.titleSmall)
                    if (item.shelf == WatchShelf.WATCHED || completedDates.isNotEmpty()) {
                        TextButton(
                            onClick = { showLogRewatchPicker = true },
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        ) {
                            Text(if (completedDates.isEmpty()) "+ Add Date" else "+ Log Rewatch")
                        }
                    }
                }
                if (completedDates.isEmpty()) {
                    Text(
                        text = "Watched: Not set",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        completedDates.withIndex().reversed().forEach { (idx, dateMs) ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Text(
                                        text = formatFriendlyEpochDate(dateMs) ?: formatEpochDate(dateMs).orEmpty(),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    if (idx > 0) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.tertiaryContainer,
                                            shape = RoundedCornerShape(6.dp),
                                        ) {
                                            Text(
                                                text = "Rewatch",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                            )
                                        }
                                    } else if (completedDates.size > 1) {
                                        Text(
                                            text = "1st watch",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                IconButton(
                                    onClick = { onRemoveCompletedDate(idx) },
                                    modifier = Modifier.size(28.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Filled.Close,
                                        contentDescription = "Remove date",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(16.dp),
                                    )
                                }
                            }
                        }
                    }
                }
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

        if (item.mediaType == MediaType.TV && hasGeminiKey && aiRepository != null) {
            TvCatchUpBriefCard(
                item = item,
                aiRepository = aiRepository,
            )
        }

        Spacer(Modifier.height(16.dp))
    }

    if (showLogRewatchPicker) {
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = toUtcPickerMillis(System.currentTimeMillis()),
        )
        DatePickerDialog(
            onDismissRequest = { showLogRewatchPicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        val selectedMs = fromUtcPickerMillis(pickerState.selectedDateMillis)
                            ?: System.currentTimeMillis()
                        showLogRewatchPicker = false
                        onLogRewatch(selectedMs)
                    },
                ) { Text("Log") }
            },
            dismissButton = {
                TextButton(onClick = { showLogRewatchPicker = false }) { Text("Cancel") }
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
