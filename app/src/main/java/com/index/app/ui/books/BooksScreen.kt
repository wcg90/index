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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Book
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.index.app.data.local.BookEntity
import com.index.app.domain.model.BookFormat
import com.index.app.domain.model.BookShelf
import java.util.Locale

@Composable
fun BooksScreen(
    viewModel: BooksViewModel,
    onOpenAdd: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    var selectedBook by remember { mutableStateOf<BookEntity?>(null) }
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
                placeholder = { Text("Search title, author, or series…") },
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

            if (state.filteredBooks.isEmpty()) {
                EmptyBooksState(
                    hasAnyBooks = state.allBooks.isNotEmpty(),
                    onOpenAdd = onOpenAdd,
                )
            } else {
                LazyColumn(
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
                                BookCard(book = book, onClick = { selectedBook = book })
                            }
                        }
                    } else {
                        items(state.filteredBooks, key = { it.id }) { book ->
                            BookCard(book = book, onClick = { selectedBook = book })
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
            pinesKey = state.pinesKey,
            fultonKey = state.fultonKey,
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
private fun BookCard(
    book: BookEntity,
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

                val libbyHint = listOfNotNull(
                    book.libbyPinesStatus?.takeIf { it.isNotBlank() && it != "Not in catalog" }?.let { "PINES: $it" },
                    book.libbyFultonStatus?.takeIf { it.isNotBlank() && it != "Not in catalog" }?.let { "Fulton: $it" },
                ).joinToString(" | ")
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
