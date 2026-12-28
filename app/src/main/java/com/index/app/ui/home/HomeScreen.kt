package com.index.app.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.index.app.data.local.BookEntity
import com.index.app.data.local.WatchItemEntity
import com.index.app.data.repository.IndexRepository
import com.index.app.domain.model.ActivityEntry
import com.index.app.domain.model.ActivityKind
import com.index.app.domain.model.MediaType
import com.index.app.domain.model.TvProgressHelper
import com.index.app.ui.books.formatFriendlyEpochDate
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeScreen(
    viewModel: HomeViewModel,
    isWideLayout: Boolean,
    onOpenBook: (Long) -> Unit,
    onOpenWatch: (MediaType, Long) -> Unit,
    onOpenRadar: () -> Unit,
    onOpenTarget: (String, Long) -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var showGoalsDialog by rememberSaveable { mutableStateOf(false) }
    var showActivitySheet by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(state.statusMessage) {
        state.statusMessage?.let { msg ->
            snackbarHostState.showSnackbar(msg)
            viewModel.clearStatusMessage()
        }
    }

    Box(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 1280.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (isWideLayout) {
                item(key = "wide_top_row") {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            NowActiveCard(
                                readingBooks = state.currentlyReadingBooks,
                                watchingItems = state.currentlyWatchingItems,
                                onOpenBook = onOpenBook,
                                onOpenWatch = onOpenWatch,
                                onAdvanceBookPages = viewModel::advanceBookPages,
                                onMarkBookFinished = viewModel::markBookFinished,
                                onIncrementEpisode = viewModel::incrementEpisode,
                                onMarkWatchWatched = viewModel::markWatchWatched,
                            )
                        }
                        Column(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            GoalsAndInsightsCard(
                                state = state,
                                onEditGoals = { showGoalsDialog = true },
                            )
                        }
                    }
                }
            } else {
                item(key = "active_card") {
                    NowActiveCard(
                        readingBooks = state.currentlyReadingBooks,
                        watchingItems = state.currentlyWatchingItems,
                        onOpenBook = onOpenBook,
                        onOpenWatch = onOpenWatch,
                        onAdvanceBookPages = viewModel::advanceBookPages,
                        onMarkBookFinished = viewModel::markBookFinished,
                        onIncrementEpisode = viewModel::incrementEpisode,
                        onMarkWatchWatched = viewModel::markWatchWatched,
                    )
                }
                item(key = "goals_card") {
                    GoalsAndInsightsCard(
                        state = state,
                        onEditGoals = { showGoalsDialog = true },
                    )
                }
            }

            if (state.topAlerts.isNotEmpty()) {
                item(key = "radar_highlights") {
                    ElevatedCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Filled.Radar, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Spacer(Modifier.width(8.dp))
                                    Text(
                                        text = "Radar Highlights (${state.activeAlertCount})",
                                        style = MaterialTheme.typography.titleMedium,
                                    )
                                }
                                TextButton(onClick = onOpenRadar) { Text("View all") }
                            }
                            state.topAlerts.forEach { alert ->
                                val clickable = alert.targetKind != null && alert.targetItemId != null
                                Surface(
                                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable(enabled = true) {
                                            if (clickable) {
                                                onOpenTarget(alert.targetKind!!, alert.targetItemId!!)
                                            } else {
                                                onOpenRadar()
                                            }
                                        },
                                ) {
                                    Column(modifier = Modifier.padding(12.dp)) {
                                        Text(
                                            text = alert.title,
                                            style = MaterialTheme.typography.titleSmall,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = alert.message,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (state.upNextBooks.isNotEmpty() || state.upNextWatchItems.isNotEmpty()) {
                item(key = "up_next_picks") {
                    ElevatedCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Up Next Quick Picks", style = MaterialTheme.typography.titleMedium)
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                state.upNextBooks.forEach { book ->
                                    UpNextMiniCard(
                                        title = book.title,
                                        subtitle = book.author.ifBlank { "Book" },
                                        imageUrl = book.coverUrl,
                                        fallbackIcon = Icons.Filled.Book,
                                        onOpen = { onOpenBook(book.id) },
                                        onStart = { viewModel.startBook(book) },
                                    )
                                }
                                state.upNextWatchItems.forEach { item ->
                                    UpNextMiniCard(
                                        title = item.title,
                                        subtitle = item.mediaType.displayName,
                                        imageUrl = item.posterUrl,
                                        fallbackIcon = if (item.mediaType == MediaType.MOVIE) Icons.Filled.Movie else Icons.Filled.LiveTv,
                                        onOpen = { onOpenWatch(item.mediaType, item.id) },
                                        onStart = { viewModel.startWatch(item) },
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (state.recentActivity.isNotEmpty()) {
                item(key = "recent_activity") {
                    RecentActivityCard(
                        entries = state.recentActivity,
                        onViewAll = { showActivitySheet = true },
                        onOpenEntry = { entry ->
                            when (entry.kind) {
                                ActivityKind.BOOK -> onOpenBook(entry.itemId)
                                ActivityKind.MOVIE -> onOpenWatch(MediaType.MOVIE, entry.itemId)
                                ActivityKind.TV -> onOpenWatch(MediaType.TV, entry.itemId)
                            }
                        },
                    )
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.BottomCenter),
        )
    }

    if (showGoalsDialog) {
        EditGoalsDialog(
            bookGoal = state.yearlyBookGoal,
            movieGoal = state.yearlyMovieGoal,
            tvGoal = state.yearlyTvGoal,
            onDismiss = { showGoalsDialog = false },
            onSave = { b, m, t ->
                viewModel.saveYearlyGoals(b, m, t)
                showGoalsDialog = false
            },
        )
    }

    if (showActivitySheet) {
        ActivityTimelineSheet(
            entries = state.allActivity,
            onDismiss = { showActivitySheet = false },
            onOpenEntry = { entry ->
                showActivitySheet = false
                when (entry.kind) {
                    ActivityKind.BOOK -> onOpenBook(entry.itemId)
                    ActivityKind.MOVIE -> onOpenWatch(MediaType.MOVIE, entry.itemId)
                    ActivityKind.TV -> onOpenWatch(MediaType.TV, entry.itemId)
                }
            },
        )
    }
}

@Composable
private fun NowActiveCard(
    readingBooks: List<BookEntity>,
    watchingItems: List<WatchItemEntity>,
    onOpenBook: (Long) -> Unit,
    onOpenWatch: (MediaType, Long) -> Unit,
    onAdvanceBookPages: (BookEntity) -> Unit,
    onMarkBookFinished: (BookEntity) -> Unit,
    onIncrementEpisode: (WatchItemEntity) -> Unit,
    onMarkWatchWatched: (WatchItemEntity) -> Unit,
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Now Reading & Watching", style = MaterialTheme.typography.titleMedium)
            if (readingBooks.isEmpty() && watchingItems.isEmpty()) {
                Text(
                    text = "Nothing in progress right now. Move a book to Reading or a movie/show to Watching to see quick controls here.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            readingBooks.forEach { book ->
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenBook(book.id) },
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            MiniArt(book.coverUrl, book.title, Icons.Filled.Book)
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(book.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val cur = book.currentPage ?: 0
                                val total = book.pageCount
                                val label = if (total != null && total > 0) "Page $cur / $total" else "Page $cur"
                                Text(
                                    text = listOfNotNull(book.author.takeIf { it.isNotBlank() }, label).joinToString(" · "),
                                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        book.pageCount?.takeIf { it > 0 }?.let { total ->
                            LinearProgressIndicator(
                                progress = { ((book.currentPage ?: 0).toFloat() / total.toFloat()).coerceIn(0f, 1f) },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            AssistChip(onClick = { onAdvanceBookPages(book) }, label = { Text("+25p") })
                            AssistChip(
                                onClick = { onMarkBookFinished(book) },
                                leadingIcon = { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                label = { Text("Finish") },
                            )
                        }
                    }
                }
            }
            watchingItems.forEach { item ->
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onOpenWatch(item.mediaType, item.id) },
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        val icon = if (item.mediaType == MediaType.MOVIE) Icons.Filled.Movie else Icons.Filled.LiveTv
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            MiniArt(item.posterUrl, item.title, icon)
                            Spacer(Modifier.width(10.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(item.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                val sub = if (item.mediaType == MediaType.TV) {
                                    "S${item.currentSeason ?: 1} E${item.currentEpisode ?: 1}"
                                } else {
                                    listOfNotNull(item.releaseYear?.toString(), item.runtimeMinutes?.let { "${it}m" }).joinToString(" · ")
                                }
                                Text(
                                    text = sub.ifBlank { item.mediaType.displayName },
                                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        if (item.mediaType == MediaType.TV) {
                            val counts = remember(item.seasonEpisodeCountsJson) {
                                IndexRepository.decodeIntMap(item.seasonEpisodeCountsJson)
                            }
                            TvProgressHelper.calculateProgress(item.currentSeason, item.currentEpisode, counts)?.let { prog ->
                                LinearProgressIndicator(
                                    progress = { prog.fraction.coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (item.mediaType == MediaType.TV) {
                                AssistChip(
                                    onClick = { onIncrementEpisode(item) },
                                    leadingIcon = { Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                    label = { Text("+1 Ep") },
                                )
                            }
                            AssistChip(
                                onClick = { onMarkWatchWatched(item) },
                                leadingIcon = { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp)) },
                                label = { Text("Watched") },
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GoalsAndInsightsCard(
    state: HomeUiState,
    onEditGoals: () -> Unit,
) {
    val stats = state.stats
    ElevatedCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("${stats.year} Goals & Insights", style = MaterialTheme.typography.titleMedium)
                TextButton(onClick = onEditGoals) { Text("Edit Goals") }
            }

            // Library snapshot counts
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                StatTile("Books", stats.totalBooks.toString(), Modifier.weight(1f))
                StatTile("Movies", stats.totalMovies.toString(), Modifier.weight(1f))
                StatTile("TV", stats.totalTv.toString(), Modifier.weight(1f))
                StatTile(
                    "Avg",
                    stats.averagePersonalRating?.let { String.format(Locale.US, "%.1f", it) } ?: "—",
                    Modifier.weight(1f),
                )
            }

            GoalRow(
                label = "Books Finished",
                completed = stats.booksFinishedThisYear,
                goal = state.yearlyBookGoal,
                repeatCount = stats.bookRereadsThisYear,
                repeatSingular = "reread",
                repeatPlural = "rereads",
            )
            GoalRow(
                label = "Movies Watched",
                completed = stats.moviesWatchedThisYear,
                goal = state.yearlyMovieGoal,
                repeatCount = stats.movieRewatchesThisYear,
            )
            GoalRow(
                label = "TV Watched",
                completed = stats.tvWatchedThisYear,
                goal = state.yearlyTvGoal,
                repeatCount = stats.tvRewatchesThisYear,
            )

            if (stats.ratedCount > 0) {
                Text(
                    text = "Rating Distribution (${stats.ratedCount} rated)",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                val maxCount = (stats.ratingBuckets.values.maxOrNull() ?: 1).coerceAtLeast(1)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    (5 downTo 1).forEach { stars ->
                        val count = stats.ratingBuckets[stars] ?: 0
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = "$stars★",
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                modifier = Modifier.width(24.dp),
                            )
                            LinearProgressIndicator(
                                progress = { count.toFloat() / maxCount.toFloat() },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(8.dp)
                                    .clip(RoundedCornerShape(4.dp)),
                            )
                            Text(
                                text = count.toString(),
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                modifier = Modifier
                                    .width(34.dp)
                                    .padding(start = 6.dp),
                            )
                        }
                    }
                }
            }

            if (stats.topGenres.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    stats.topGenres.forEach { (genre, count) ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Text(
                                text = "$genre ($count)",
                                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(12.dp),
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier.padding(vertical = 8.dp, horizontal = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
            )
        }
    }
}

@Composable
private fun GoalRow(
    label: String,
    completed: Int,
    goal: Int,
    repeatCount: Int = 0,
    repeatSingular: String = "rewatch",
    repeatPlural: String = "rewatches",
) {
    val repeatSuffix = if (repeatCount > 0) {
        " · incl. $repeatCount ${if (repeatCount == 1) repeatSingular else repeatPlural}"
    } else {
        ""
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(label, style = MaterialTheme.typography.bodySmall)
            Text(
                text = (if (goal > 0) "$completed / $goal" else "$completed this year") + repeatSuffix,
                style = MaterialTheme.typography.labelSmall.copy(fontFeatureSettings = "tnum"),
                color = MaterialTheme.colorScheme.primary,
            )
        }
        if (goal > 0) {
            LinearProgressIndicator(
                progress = { (completed.toFloat() / goal.toFloat()).coerceIn(0f, 1f) },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp)),
            )
        }
    }
}

@Composable
private fun UpNextMiniCard(
    title: String,
    subtitle: String,
    imageUrl: String?,
    fallbackIcon: androidx.compose.ui.graphics.vector.ImageVector,
    onOpen: () -> Unit,
    onStart: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .width(142.dp)
            .clickable(onClick = onOpen),
    ) {
        Column(
            modifier = Modifier.padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(104.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant),
                contentAlignment = Alignment.Center,
            ) {
                if (!imageUrl.isNullOrBlank()) {
                    AsyncImage(
                        model = imageUrl,
                        contentDescription = title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Icon(fallbackIcon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text(title, style = MaterialTheme.typography.labelLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            FilledTonalButton(
                onClick = onStart,
                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Start", maxLines = 1)
            }
        }
    }
}

@Composable
private fun MiniArt(
    imageUrl: String?,
    contentDescription: String,
    fallbackIcon: androidx.compose.ui.graphics.vector.ImageVector,
) {
    Box(
        modifier = Modifier
            .width(36.dp)
            .height(54.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        if (!imageUrl.isNullOrBlank()) {
            AsyncImage(
                model = imageUrl,
                contentDescription = contentDescription,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Icon(fallbackIcon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
        }
    }
}

@Composable
private fun EditGoalsDialog(
    bookGoal: Int,
    movieGoal: Int,
    tvGoal: Int,
    onDismiss: () -> Unit,
    onSave: (books: Int, movies: Int, tv: Int) -> Unit,
) {
    var booksText by remember { mutableStateOf(if (bookGoal > 0) bookGoal.toString() else "") }
    var moviesText by remember { mutableStateOf(if (movieGoal > 0) movieGoal.toString() else "") }
    var tvText by remember { mutableStateOf(if (tvGoal > 0) tvGoal.toString() else "") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Yearly Goals") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Leave blank or 0 to hide a goal bar.", style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    value = booksText,
                    onValueChange = { booksText = it.filter(Char::isDigit) },
                    label = { Text("Books to finish") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = moviesText,
                    onValueChange = { moviesText = it.filter(Char::isDigit) },
                    label = { Text("Movies to watch") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = tvText,
                    onValueChange = { tvText = it.filter(Char::isDigit) },
                    label = { Text("TV shows to finish") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            OutlinedButton(
                onClick = {
                    onSave(
                        booksText.toIntOrNull() ?: 0,
                        moviesText.toIntOrNull() ?: 0,
                        tvText.toIntOrNull() ?: 0,
                    )
                },
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun RecentActivityCard(
    entries: List<ActivityEntry>,
    onViewAll: () -> Unit,
    onOpenEntry: (ActivityEntry) -> Unit,
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Filled.Repeat, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text("Recent Activity", style = MaterialTheme.typography.titleMedium)
                }
                TextButton(onClick = onViewAll) { Text("View all") }
            }
            entries.forEach { entry ->
                ActivityEntryRow(entry = entry, onClick = { onOpenEntry(entry) })
            }
        }
    }
}

@Composable
private fun ActivityEntryRow(
    entry: ActivityEntry,
    onClick: () -> Unit,
) {
    val fallbackIcon = when (entry.kind) {
        ActivityKind.BOOK -> Icons.Filled.Book
        ActivityKind.MOVIE -> Icons.Filled.Movie
        ActivityKind.TV -> Icons.Filled.LiveTv
    }
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            MiniArt(
                imageUrl = entry.artUrl,
                contentDescription = entry.title,
                fallbackIcon = fallbackIcon,
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = entry.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val dateLabel = formatFriendlyEpochDate(entry.completedAtEpochMs).orEmpty()
                val detail = listOfNotNull(
                    dateLabel.takeIf { it.isNotEmpty() },
                    entry.subtitle.takeIf { it.isNotBlank() },
                ).joinToString(" · ")
                Text(
                    text = detail,
                    style = MaterialTheme.typography.bodySmall.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (entry.isRepeat) {
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    shape = RoundedCornerShape(8.dp),
                ) {
                    Text(
                        text = "${entry.repeatLabel} ${entry.occurrenceIndex + 1}×",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 7.dp, vertical = 3.dp),
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ActivityTimelineSheet(
    entries: List<ActivityEntry>,
    onDismiss: () -> Unit,
    onOpenEntry: (ActivityEntry) -> Unit,
) {
    val sheetState = rememberBottomSheetState(
        SheetValue.Hidden,
        setOf(SheetValue.Hidden, SheetValue.Expanded),
    )
    var selectedKind by remember { mutableStateOf<ActivityKind?>(null) }
    var repeatsOnly by remember { mutableStateOf(false) }

    val filtered = remember(entries, selectedKind, repeatsOnly) {
        entries.filter { entry ->
            val kindOk = selectedKind == null || entry.kind == selectedKind
            val repeatOk = !repeatsOnly || entry.isRepeat
            kindOk && repeatOk
        }
    }
    val zoneId = remember { ZoneId.systemDefault() }
    val monthFormatter = remember { DateTimeFormatter.ofPattern("MMMM yyyy") }
    val grouped = remember(filtered, zoneId) {
        filtered.groupBy { entry ->
            Instant.ofEpochMilli(entry.completedAtEpochMs).atZone(zoneId).let { YearMonth.from(it) }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        sheetMaxWidth = 640.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Activity Timeline", style = MaterialTheme.typography.titleLarge)
                Text(
                    text = "${filtered.size} logged",
                    style = MaterialTheme.typography.labelMedium.copy(fontFeatureSettings = "tnum"),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = selectedKind == null,
                    onClick = { selectedKind = null },
                    label = { Text("All") },
                )
                ActivityKind.entries.forEach { kind ->
                    FilterChip(
                        selected = selectedKind == kind,
                        onClick = { selectedKind = if (selectedKind == kind) null else kind },
                        label = {
                            Text(
                                when (kind) {
                                    ActivityKind.BOOK -> "Books"
                                    ActivityKind.MOVIE -> "Movies"
                                    ActivityKind.TV -> "TV"
                                },
                            )
                        },
                    )
                }
                FilterChip(
                    selected = repeatsOnly,
                    onClick = { repeatsOnly = !repeatsOnly },
                    label = { Text("Repeats Only") },
                )
            }

            if (filtered.isEmpty()) {
                Text(
                    text = "No matching activity logged yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(vertical = 24.dp),
                )
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 480.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    contentPadding = PaddingValues(bottom = 12.dp),
                ) {
                    grouped.forEach { (yearMonth, monthEntries) ->
                        item(key = "month_$yearMonth") {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "${yearMonth.format(monthFormatter)} (${monthEntries.size})",
                                    style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.padding(top = 6.dp),
                                )
                                HorizontalDivider()
                            }
                        }
                        items(monthEntries, key = { it.key }) { entry ->
                            ActivityEntryRow(entry = entry, onClick = { onOpenEntry(entry) })
                        }
                    }
                }
            }
        }
    }
}
