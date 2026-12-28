package com.index.app.ui.watch

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.AssistChip
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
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
import com.index.app.domain.model.CompletionHistoryHelper
import com.index.app.domain.model.MediaType
import com.index.app.domain.model.TvProgressHelper
import com.index.app.domain.model.WatchShelf
import java.util.Locale

fun openExternalUrl(context: Context, url: String) {
    runCatching {
        val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}

@Composable
fun WatchCard(
    item: WatchItemEntity,
    subscribedProviderIds: Set<Int>,
    isSelected: Boolean = false,
    onClick: () -> Unit,
    onToggleGoogleTv: () -> Unit,
    onIncrementEpisode: () -> Unit,
    onQuickMoveShelf: ((WatchShelf) -> Unit)? = null,
) {
    val context = LocalContext.current
    val providers = IndexRepository.decodeProviders(item.streamingProvidersJson)
    val matchingProviders = providers.filter { it.providerId in subscribedProviderIds }
    val displayProviders = if (matchingProviders.isNotEmpty()) matchingProviders else providers.take(2)
    var menuExpanded by remember { mutableStateOf(false) }

    val seasonCounts = remember(item.seasonEpisodeCountsJson) {
        IndexRepository.decodeIntMap(item.seasonEpisodeCountsJson)
    }
    val tvProgress = remember(item.currentSeason, item.currentEpisode, seasonCounts, item.shelf) {
        if (item.mediaType == MediaType.TV && item.shelf == WatchShelf.WATCHING) {
            TvProgressHelper.calculateProgress(item.currentSeason, item.currentEpisode, seasonCounts)
        } else null
    }
    val watchCount = remember(item.completedDatesJson, item.watchedAtEpochMs) {
        CompletionHistoryHelper.effectiveDates(item.completedDatesJson, item.watchedAtEpochMs).size
    }

    ElevatedCard(
        modifier = Modifier
            .fillMaxWidth()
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
                        .width(64.dp)
                        .height(96.dp)
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (isSelected) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceVariant,
                        ),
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
                            text = item.title,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        if (onQuickMoveShelf != null) {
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
                                    WatchShelf.entries.forEach { shelf ->
                                        DropdownMenuItem(
                                            text = { Text("Move to ${shelf.displayName}") },
                                            onClick = {
                                                menuExpanded = false
                                                onQuickMoveShelf(shelf)
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }

                    val metaLine = buildList {
                        item.releaseYear?.let { add(it.toString()) }
                        if (item.mediaType == MediaType.MOVIE) {
                            item.runtimeMinutes?.let { add("${it}m") }
                            if (item.inTheaters) add("In Theaters")
                        } else {
                            item.seasonCount?.let { add("$it S${if (it == 1) "" else "s"}") }
                            item.showStatus?.let { add(it) }
                        }
                    }.joinToString(" · ")
                    if (metaLine.isNotEmpty()) {
                        Text(
                            text = metaLine,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    Spacer(Modifier.height(6.dp))

                    // Ratings row: RT, IMDb, Metacritic, Personal
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                    ) {
                        WatchPill(
                            text = item.shelf.displayName,
                            bg = MaterialTheme.colorScheme.primaryContainer,
                            fg = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        if (watchCount > 1) {
                            WatchPill(
                                text = "${watchCount}×",
                                bg = MaterialTheme.colorScheme.tertiaryContainer,
                                fg = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                        }
                        item.rtScore?.let { rt ->
                            val isFresh = rt >= 60
                            WatchPill(
                                text = "RT $rt%",
                                bg = if (isFresh) Color(0xFFD7F2D9) else Color(0xFFFADBD8),
                                fg = if (isFresh) Color(0xFF145A22) else Color(0xFF78281F),
                            )
                        }
                        item.imdbScore?.let { imdb ->
                            WatchPill(
                                text = "IMDb ${String.format(Locale.US, "%.1f", imdb)}",
                                bg = Color(0xFFFFF0C2),
                                fg = Color(0xFF5A4300),
                            )
                        }
                        item.metacriticScore?.let { mc ->
                            WatchPill(
                                text = "MC $mc",
                                bg = MaterialTheme.colorScheme.tertiaryContainer,
                                fg = MaterialTheme.colorScheme.onTertiaryContainer,
                            )
                        }
                        item.personalRating?.let { pr ->
                            WatchPill(
                                text = "You ${formatWatchStar(pr)}",
                                bg = MaterialTheme.colorScheme.secondaryContainer,
                                fg = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                        }
                    }

                    if (displayProviders.isNotEmpty()) {
                        Spacer(Modifier.height(6.dp))
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                        ) {
                            displayProviders.forEach { provider ->
                                val isMine = provider.providerId in subscribedProviderIds
                                WatchPill(
                                    text = provider.providerName,
                                    bg = if (isMine) {
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                    } else {
                                        MaterialTheme.colorScheme.surfaceVariant
                                    },
                                    fg = if (isMine) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant
                                    },
                                )
                            }
                        }
                    }
                }
            }

            if (tvProgress != null) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { tvProgress.fraction.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            Spacer(Modifier.height(8.dp))

            // Quick action row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                AssistChip(
                    onClick = {
                        val url = IndexRepository.googleTvSearchUrl(item.title, item.releaseYear)
                        openExternalUrl(context, url)
                    },
                    label = { Text("Google TV") },
                    leadingIcon = {
                        Icon(Icons.Filled.Tv, contentDescription = null, modifier = Modifier.size(16.dp))
                    },
                )
                FilterChip(
                    selected = item.onGoogleTv,
                    onClick = onToggleGoogleTv,
                    label = { Text(if (item.onGoogleTv) "On Google TV" else "Mark Google TV") },
                    leadingIcon = if (item.onGoogleTv) {
                        { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp)) }
                    } else {
                        null
                    },
                )
                if (item.mediaType == MediaType.MOVIE) {
                    AssistChip(
                        onClick = {
                            val url = LetterboxdLinks.movieUrl(item.tmdbId, item.title, item.releaseYear)
                            openExternalUrl(context, url)
                        },
                        label = { Text("Letterboxd") },
                        leadingIcon = {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                    )
                } else {
                    val epLabel = if (item.currentSeason != null || item.currentEpisode != null) {
                        "S${item.currentSeason ?: 1} E${item.currentEpisode ?: 1} (+1)"
                    } else {
                        "+1 Ep"
                    }
                    AssistChip(
                        onClick = onIncrementEpisode,
                        label = { Text(epLabel) },
                        leadingIcon = {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun WatchPill(
    text: String,
    bg: Color,
    fg: Color,
) {
    Surface(
        color = bg,
        shape = RoundedCornerShape(8.dp),
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = fg,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
        )
    }
}

internal fun formatWatchStar(value: Double): String =
    if (value % 1.0 == 0.0) value.toInt().toString() else String.format(Locale.US, "%.1f", value)
