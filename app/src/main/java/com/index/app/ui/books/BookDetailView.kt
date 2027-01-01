package com.index.app.ui.books

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.LocalLibrary
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material.icons.filled.PersonRemove
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Repeat
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.index.app.data.ai.GeminiAiRepository
import com.index.app.data.local.BookEntity
import com.index.app.ui.ai.BookCatchUpBriefCard
import com.index.app.data.local.FollowedAuthorEntity
import com.index.app.data.remote.LibbyLinks
import com.index.app.data.remote.OverDriveClient
import com.index.app.data.repository.IndexRepository
import com.index.app.domain.model.BookShelf
import com.index.app.domain.model.CompletionHistoryHelper
import com.index.app.domain.model.ConfiguredLibbyLibrary
import com.index.app.ui.watch.openExternalUrl
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun BookDetailView(
    book: BookEntity,
    libbyLibraries: List<ConfiguredLibbyLibrary>,
    isCheckingLibby: Boolean,
    isRefreshingMetadata: Boolean,
    isSidePane: Boolean,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onDelete: (BookEntity) -> Unit,
    onQuickMoveShelf: (BookShelf) -> Unit,
    onUpdatePage: (Int) -> Unit,
    onCheckLibby: () -> Unit,
    onRefreshMetadata: () -> Unit,
    followedAuthor: FollowedAuthorEntity? = null,
    authorBookCount: Int = 0,
    onToggleFollowAuthor: (String) -> Unit = {},
    onFilterByAuthor: (String) -> Unit = {},
    onLogReread: (Long) -> Unit = {},
    onStartReread: () -> Unit = {},
    onRemoveCompletedDate: (Int) -> Unit = {},
    aiRepository: GeminiAiRepository? = null,
    hasGeminiKey: Boolean = false,
) {
    val context = LocalContext.current
    var showDeleteConfirm by remember(book.id) { mutableStateOf(false) }
    var expandSynopsis by remember(book.id) { mutableStateOf(false) }
    var showLogRereadPicker by remember(book.id) { mutableStateOf(false) }

    val completedDates = remember(book.completedDatesJson, book.finishedAtEpochMs) {
        CompletionHistoryHelper.effectiveDates(book.completedDatesJson, book.finishedAtEpochMs)
    }

    val genres = remember(book.genresJson) { IndexRepository.decodeStringList(book.genresJson) }
    val tags = remember(book.tagsJson) { IndexRepository.decodeStringList(book.tagsJson) }
    val availabilityMap = remember(
        book.id,
        book.libbyAvailabilityMapJson,
        book.libbyPinesAvailabilityJson,
        book.libbyFultonAvailabilityJson,
    ) {
        IndexRepository.resolveLibbyAvailabilityMap(book, libbyLibraries)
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
                IconButton(onClick = onRefreshMetadata, enabled = !isRefreshingMetadata) {
                    if (isRefreshingMetadata) {
                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Filled.Refresh, contentDescription = "Refresh metadata")
                    }
                }
                IconButton(onClick = onEdit) {
                    Icon(Icons.Filled.Edit, contentDescription = "Edit book")
                }
                IconButton(onClick = { showDeleteConfirm = true }) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = "Delete book",
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }

        // Hero section
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.Top,
        ) {
            Box(
                modifier = Modifier
                    .width(104.dp)
                    .height(156.dp)
                    .clip(RoundedCornerShape(14.dp))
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
                        modifier = Modifier.size(36.dp),
                    )
                }
            }

            Spacer(Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = book.title,
                    style = MaterialTheme.typography.headlineSmall,
                )
                if (book.author.isNotBlank()) {
                    var authorMenuExpanded by remember(book.id, book.author) { mutableStateOf(false) }
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        Box {
                            Row(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { authorMenuExpanded = true }
                                    .padding(vertical = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(2.dp),
                            ) {
                                Text(
                                    text = book.author,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Icon(
                                    imageVector = Icons.Filled.ArrowDropDown,
                                    contentDescription = "Author options",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            DropdownMenu(
                                expanded = authorMenuExpanded,
                                onDismissRequest = { authorMenuExpanded = false },
                            ) {
                                Column(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                    verticalArrangement = Arrangement.spacedBy(2.dp),
                                ) {
                                    Text(
                                        text = book.author,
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
                                        authorMenuExpanded = false
                                        onToggleFollowAuthor(book.author)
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
                                        authorMenuExpanded = false
                                        onFilterByAuthor(book.author)
                                    },
                                )
                            }
                        }

                        val isFollowing = followedAuthor != null
                        val pillContainer = if (isFollowing) {
                            MaterialTheme.colorScheme.secondaryContainer
                        } else {
                            MaterialTheme.colorScheme.surfaceContainerHigh
                        }
                        val pillContent = if (isFollowing) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        }
                        Surface(
                            color = pillContainer,
                            border = if (isFollowing) null else BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onToggleFollowAuthor(book.author) },
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Icon(
                                    imageVector = if (isFollowing) Icons.Filled.Radar else Icons.Filled.PersonAdd,
                                    contentDescription = null,
                                    tint = pillContent,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = if (isFollowing) "Following" else "Follow",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = pillContent,
                                    fontWeight = if (isFollowing) FontWeight.SemiBold else FontWeight.Medium,
                                )
                            }
                        }
                    }
                }
                if (!book.seriesName.isNullOrBlank()) {
                    val pos = book.seriesPosition?.let { p ->
                        if (p % 1.0 == 0.0) " #${p.toInt()}" else " #$p"
                    }.orEmpty()
                    Text(
                        text = "${book.seriesName}$pos",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                val meta = listOfNotNull(
                    book.releaseDate?.take(4)?.takeIf { it.isNotBlank() },
                    book.pageCount?.takeIf { it > 0 }?.let { "$it pp" },
                    book.preferredFormat.displayName,
                ).joinToString(" · ")
                if (meta.isNotEmpty()) {
                    Text(
                        text = meta,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.height(2.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    book.personalRating?.let { rating ->
                        DetailRatingPill(
                            label = "You ${formatDetailRating(rating)}",
                            accent = true,
                        )
                    }
                    book.communityRating?.let { avg ->
                        val src = book.communityRatingSource ?: "Avg"
                        DetailRatingPill(
                            label = "$src ${String.format(Locale.US, "%.2f", avg)}",
                            accent = false,
                        )
                    }
                    if (completedDates.size > 1) {
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            shape = RoundedCornerShape(8.dp),
                        ) {
                            Text(
                                text = "Read ${completedDates.size}×",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                            )
                        }
                    }
                }
            }
        }

        // Genres & Custom Tags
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
            BookShelf.entries.forEach { option ->
                FilterChip(
                    selected = book.shelf == option,
                    onClick = { if (book.shelf != option) onQuickMoveShelf(option) },
                    label = { Text(option.displayName) },
                )
            }
        }

        // Reading Progress Card
        ElevatedCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val curPage = (book.currentPage ?: 0).coerceAtLeast(0)
                val totalPages = book.pageCount?.takeIf { it > 0 }
                val progressText = if (totalPages != null) {
                    val pct = ((curPage.toFloat() / totalPages.toFloat()) * 100f).toInt().coerceIn(0, 100)
                    "Page $curPage of $totalPages ($pct%)"
                } else {
                    "Page $curPage"
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("Reading Progress", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = progressText,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                if (totalPages != null) {
                    LinearProgressIndicator(
                        progress = { (curPage.toFloat() / totalPages.toFloat()).coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (book.shelf == BookShelf.FINISHED) {
                        Button(onClick = { showLogRereadPicker = true }) {
                            Icon(Icons.Filled.Repeat, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (completedDates.isEmpty()) "Log Finish Date" else "Log Reread")
                        }
                        OutlinedButton(onClick = onStartReread) {
                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Start Reread")
                        }
                    } else {
                        OutlinedButton(onClick = { onUpdatePage(curPage + 25) }) {
                            Text("+25 pages")
                        }
                        Button(onClick = { onQuickMoveShelf(BookShelf.FINISHED) }) {
                            Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Mark Finished")
                        }
                    }
                }
            }
        }

        // Synopsis
        if (!book.synopsis.isNullOrBlank()) {
            ElevatedCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Synopsis", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = book.synopsis,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = if (expandSynopsis) Int.MAX_VALUE else 5,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (book.synopsis.length > 260) {
                        TextButton(
                            onClick = { expandSynopsis = !expandSynopsis },
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                        ) {
                            Text(if (expandSynopsis) "Show less" else "Read more")
                        }
                    }
                }
            }
        }

        // Dynamic Libby Availability Card
        ElevatedCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Filled.LocalLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Libby Availability", style = MaterialTheme.typography.titleSmall)
                    }
                    TextButton(onClick = onCheckLibby, enabled = !isCheckingLibby) {
                        if (isCheckingLibby) {
                            CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(6.dp))
                        }
                        Text("Check Now")
                    }
                }
                if (libbyLibraries.isEmpty()) {
                    Text(
                        text = "Add OverDrive library keys in Settings to check Libby availability.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                } else {
                    libbyLibraries.forEach { lib ->
                        val cleanKey = lib.key.trim().lowercase(Locale.ROOT)
                        val avail = availabilityMap[cleanKey]
                        val fallbackStatus = when (cleanKey) {
                            "gadd" -> book.libbyPinesStatus
                            "afpls" -> book.libbyFultonStatus
                            else -> null
                        }
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = "${lib.displayName} — ${avail?.let { OverDriveClient.formatStatusSummary(it) } ?: fallbackStatus ?: "Not checked yet"}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                            if (avail != null && (avail.ebook != null || avail.audiobook != null)) {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    avail.ebook?.let { ebook ->
                                        AssistChip(
                                            onClick = { openExternalUrl(context, LibbyLinks.titleUrl(lib.key, ebook.overdriveId)) },
                                            label = { Text("Open eBook") },
                                            leadingIcon = {
                                                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(14.dp))
                                            },
                                        )
                                    }
                                    avail.audiobook?.let { audio ->
                                        AssistChip(
                                            onClick = { openExternalUrl(context, LibbyLinks.titleUrl(lib.key, audio.overdriveId)) },
                                            label = { Text("Open Audio") },
                                            leadingIcon = {
                                                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(14.dp))
                                            },
                                        )
                                    }
                                }
                            }
                        }
                    }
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
                    if (book.shelf == BookShelf.FINISHED || completedDates.isNotEmpty()) {
                        TextButton(
                            onClick = { showLogRereadPicker = true },
                            contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                        ) {
                            Text(if (completedDates.isEmpty()) "+ Add Date" else "+ Log Reread")
                        }
                    }
                }
                Text(
                    text = "Started: ${formatFriendlyEpochDate(book.startedAtEpochMs) ?: "Not set"}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (completedDates.isEmpty()) {
                    Text(
                        text = "Finished: Not set",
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
                                                text = "Reread",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                            )
                                        }
                                    } else if (completedDates.size > 1) {
                                        Text(
                                            text = "1st read",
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
                if (!book.hardcoverSlug.isNullOrBlank()) {
                    AssistChip(
                        onClick = { openExternalUrl(context, "https://hardcover.app/books/${book.hardcoverSlug}") },
                        label = { Text("Open on Hardcover") },
                        leadingIcon = {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(14.dp))
                        },
                    )
                }
                if (!book.notes.isNullOrBlank()) {
                    Text(
                        text = book.notes,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                } else {
                    Text(
                        text = "No notes yet. Tap Edit to add thoughts, tags, or dates.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }

        if (hasGeminiKey && aiRepository != null) {
            BookCatchUpBriefCard(
                book = book,
                aiRepository = aiRepository,
            )
        }

        Spacer(Modifier.height(16.dp))
    }

    if (showLogRereadPicker) {
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = toUtcPickerMillis(System.currentTimeMillis()),
        )
        DatePickerDialog(
            onDismissRequest = { showLogRereadPicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        val selectedMs = fromUtcPickerMillis(pickerState.selectedDateMillis)
                            ?: System.currentTimeMillis()
                        showLogRereadPicker = false
                        onLogReread(selectedMs)
                    },
                ) { Text("Log") }
            },
            dismissButton = {
                TextButton(onClick = { showLogRereadPicker = false }) { Text("Cancel") }
            },
        ) {
            DatePicker(state = pickerState)
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete book?") },
            text = { Text("Remove \"${book.title}\" from your library? You can undo right after deleting.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        onDelete(book)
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
private fun DetailRatingPill(
    label: String,
    accent: Boolean,
) {
    val bg = if (accent) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.tertiaryContainer
    val fg = if (accent) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onTertiaryContainer
    Surface(color = bg, shape = RoundedCornerShape(8.dp)) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Icon(Icons.Filled.Star, contentDescription = null, tint = fg, modifier = Modifier.size(13.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, color = fg, fontWeight = FontWeight.SemiBold)
        }
    }
}

internal fun formatEpochDate(epochMs: Long?): String? {
    if (epochMs == null || epochMs <= 0L) return null
    return runCatching {
        Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("yyyy-MM-dd"))
    }.getOrNull()
}

internal fun formatFriendlyEpochDate(epochMs: Long?): String? {
    if (epochMs == null || epochMs <= 0L) return null
    return runCatching {
        Instant.ofEpochMilli(epochMs).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("MMM d, yyyy"))
    }.getOrNull()
}

private fun formatDetailRating(value: Double): String =
    if (value % 1.0 == 0.0) value.toInt().toString() else String.format(Locale.US, "%.1f", value)
