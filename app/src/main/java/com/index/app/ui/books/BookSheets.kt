package com.index.app.ui.books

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
import androidx.compose.material.icons.filled.LocalLibrary
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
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
import androidx.compose.material3.Surface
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
import com.index.app.data.local.BookEntity
import com.index.app.data.remote.LibbyLinks
import com.index.app.data.remote.OverDriveClient
import com.index.app.data.repository.IndexRepository
import com.index.app.domain.model.BookFormat
import com.index.app.domain.model.BookShelf
import com.index.app.domain.model.CompletionHistoryHelper
import com.index.app.domain.model.ConfiguredLibbyLibrary
import com.index.app.domain.model.LibraryAvailability
import com.index.app.ui.watch.openExternalUrl
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AddBookSheet(
    viewModel: BooksViewModel,
    initialQuery: String = "",
    startInManualTab: Boolean = false,
    initialShelf: BookShelf = BookShelf.UP_NEXT,
    initialFormat: BookFormat = BookFormat.KINDLE,
    onOpenPhotoCapture: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    var tabIndex by remember { mutableIntStateOf(if (startInManualTab) 1 else 0) }
    var searchQuery by remember { mutableStateOf(initialQuery) }
    var shelf by remember { mutableStateOf(initialShelf) }
    var format by remember { mutableStateOf(initialFormat) }

    var title by remember { mutableStateOf(initialQuery) }
    var author by remember { mutableStateOf("") }
    var seriesName by remember { mutableStateOf("") }
    var seriesPos by remember { mutableStateOf("") }
    var isbn13 by remember { mutableStateOf("") }
    var pages by remember { mutableStateOf("") }

    LaunchedEffect(initialQuery, startInManualTab) {
        if (!startInManualTab && initialQuery.isNotBlank()) {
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
                Text("Add Book", style = MaterialTheme.typography.titleLarge)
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
                Tab(selected = tabIndex == 0, onClick = { tabIndex = 0 }, text = { Text("Search") })
                Tab(selected = tabIndex == 1, onClick = { tabIndex = 1 }, text = { Text("Manual") })
            }

            Spacer(Modifier.height(12.dp))

            Text("Shelf", style = MaterialTheme.typography.labelMedium)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BookShelf.entries.forEach { option ->
                    FilterChip(
                        selected = shelf == option,
                        onClick = { shelf = option },
                        label = { Text(option.displayName) },
                    )
                }
            }

            Text("Preferred Format", style = MaterialTheme.typography.labelMedium)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BookFormat.entries.forEach { option ->
                    FilterChip(
                        selected = format == option,
                        onClick = { format = option },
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
                        placeholder = { Text("Title, author, or ISBN…") },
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
                        .heightIn(max = 320.dp),
                ) {
                    items(state.remoteResults) { result ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    viewModel.addFromSearch(result, shelf, format)
                                    viewModel.clearRemoteSearch()
                                    onDismiss()
                                }
                                .padding(vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (!result.coverUrl.isNullOrBlank()) {
                                AsyncImage(
                                    model = result.coverUrl,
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
                                        result.author.takeIf { it.isNotBlank() },
                                        result.releaseDate?.take(4),
                                        result.communityRatingSource,
                                        result.pageCount?.let { "$it pp" },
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
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = title,
                        onValueChange = { title = it },
                        label = { Text("Title *") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = author,
                        onValueChange = { author = it },
                        label = { Text("Author") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = seriesName,
                            onValueChange = { seriesName = it },
                            label = { Text("Series") },
                            singleLine = true,
                            modifier = Modifier.weight(2f),
                        )
                        OutlinedTextField(
                            value = seriesPos,
                            onValueChange = { seriesPos = it },
                            label = { Text("#") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedTextField(
                            value = isbn13,
                            onValueChange = { isbn13 = it },
                            label = { Text("ISBN-13") },
                            singleLine = true,
                            modifier = Modifier.weight(2f),
                        )
                        OutlinedTextField(
                            value = pages,
                            onValueChange = { pages = it },
                            label = { Text("Pages") },
                            singleLine = true,
                            modifier = Modifier.weight(1f),
                        )
                    }
                    Button(
                        onClick = {
                            viewModel.saveBook(
                                BookEntity(
                                    title = title.trim(),
                                    author = author.trim(),
                                    seriesName = seriesName.trim().takeIf { it.isNotEmpty() },
                                    seriesPosition = seriesPos.toDoubleOrNull(),
                                    isbn13 = isbn13.trim().takeIf { it.isNotEmpty() },
                                    pageCount = pages.toIntOrNull(),
                                    shelf = shelf,
                                    preferredFormat = format,
                                ),
                            )
                            onDismiss()
                        },
                        enabled = title.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Save Book")
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookDetailSheet(
    book: BookEntity,
    libbyLibraries: List<ConfiguredLibbyLibrary>,
    isCheckingLibby: Boolean,
    onCheckLibby: () -> Unit,
    onDismiss: () -> Unit,
    onSave: (BookEntity) -> Unit,
    onDelete: (BookEntity) -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    var title by remember(book.id) { mutableStateOf(book.title) }
    var author by remember(book.id) { mutableStateOf(book.author) }
    var seriesName by remember(book.id) { mutableStateOf(book.seriesName.orEmpty()) }
    var seriesPos by remember(book.id) { mutableStateOf(book.seriesPosition?.toString().orEmpty()) }
    var isbn13 by remember(book.id) { mutableStateOf(book.isbn13.orEmpty()) }
    var pages by remember(book.id) { mutableStateOf(book.pageCount?.toString().orEmpty()) }
    var currentPage by remember(book.id) { mutableStateOf(book.currentPage?.toString().orEmpty()) }
    var shelf by remember(book.id) { mutableStateOf(book.shelf) }
    var format by remember(book.id) { mutableStateOf(book.preferredFormat) }
    val sliderState = remember(book.id) {
        SliderState((book.personalRating ?: 0.0).toFloat(), 9, 0f..5f)
    }
    var tagsText by remember(book.id) {
        mutableStateOf(IndexRepository.decodeStringList(book.tagsJson).joinToString(", "))
    }
    var synopsis by remember(book.id) { mutableStateOf(book.synopsis.orEmpty()) }
    var startedAtEpochMs by remember(book.id) { mutableStateOf(book.startedAtEpochMs) }
    var finishedAtEpochMs by remember(book.id) { mutableStateOf(book.finishedAtEpochMs) }
    var showStartedPicker by remember(book.id) { mutableStateOf(false) }
    var showFinishedPicker by remember(book.id) { mutableStateOf(false) }
    var showDeleteConfirm by remember(book.id) { mutableStateOf(false) }
    var notes by remember(book.id) { mutableStateOf(book.notes.orEmpty()) }

    val availabilityMap = remember(
        book.id,
        book.libbyAvailabilityMapJson,
        book.libbyPinesAvailabilityJson,
        book.libbyFultonAvailabilityJson,
    ) {
        IndexRepository.resolveLibbyAvailabilityMap(book, libbyLibraries)
    }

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
                Text("Edit Book", style = MaterialTheme.typography.titleLarge)
                IconButton(onClick = { showDeleteConfirm = true }) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = "Delete",
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            }

            // Libby / OverDrive Availability card
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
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
                            Text("Check Libby")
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
                            LibbyLibraryRow(
                                label = "${lib.displayName} (${lib.key})",
                                statusText = avail?.let { OverDriveClient.formatStatusSummary(it) } ?: fallbackStatus,
                                availability = avail,
                                libraryKey = lib.key,
                                onOpenUrl = { openExternalUrl(context, it) },
                            )
                        }
                    }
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
                value = author,
                onValueChange = { author = it },
                label = { Text("Author") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            Text("Shelf", style = MaterialTheme.typography.labelMedium)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BookShelf.entries.forEach { option ->
                    FilterChip(
                        selected = shelf == option,
                        onClick = { shelf = option },
                        label = { Text(option.displayName) },
                    )
                }
            }

            Text("Preferred Format", style = MaterialTheme.typography.labelMedium)
            Row(
                modifier = Modifier.horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                BookFormat.entries.forEach { option ->
                    FilterChip(
                        selected = format == option,
                        onClick = { format = option },
                        label = { Text(option.displayName) },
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

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = seriesName,
                    onValueChange = { seriesName = it },
                    label = { Text("Series") },
                    singleLine = true,
                    modifier = Modifier.weight(2f),
                )
                OutlinedTextField(
                    value = seriesPos,
                    onValueChange = { seriesPos = it },
                    label = { Text("#") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = isbn13,
                    onValueChange = { isbn13 = it },
                    label = { Text("ISBN-13") },
                    singleLine = true,
                    modifier = Modifier.weight(2f),
                )
                OutlinedTextField(
                    value = pages,
                    onValueChange = { pages = it },
                    label = { Text("Pages") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = currentPage,
                    onValueChange = { currentPage = it },
                    label = { Text("Current Page") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                    value = tagsText,
                    onValueChange = { tagsText = it },
                    label = { Text("Tags (comma)") },
                    singleLine = true,
                    modifier = Modifier.weight(2f),
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = { showStartedPicker = true },
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Started: ${formatEpochDate(startedAtEpochMs) ?: "Set"}")
                }
                OutlinedButton(
                    onClick = { showFinishedPicker = true },
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Finished: ${formatEpochDate(finishedAtEpochMs) ?: "Set"}")
                }
            }

            OutlinedTextField(
                value = synopsis,
                onValueChange = { synopsis = it },
                label = { Text("Synopsis") },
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
                        val (updatedDatesJson, updatedFinishedAt) = if (finishedAtEpochMs != book.finishedAtEpochMs) {
                            CompletionHistoryHelper.updateLatestDate(
                                existingJson = book.completedDatesJson,
                                existingPrimaryDate = book.finishedAtEpochMs,
                                newLatestDateEpochMs = finishedAtEpochMs,
                            )
                        } else {
                            book.completedDatesJson to finishedAtEpochMs
                        }
                        onSave(
                            book.copy(
                                title = title.trim(),
                                author = author.trim(),
                                seriesName = seriesName.trim().takeIf { it.isNotEmpty() },
                                seriesPosition = seriesPos.toDoubleOrNull(),
                                isbn13 = isbn13.trim().takeIf { it.isNotEmpty() },
                                pageCount = pages.toIntOrNull(),
                                currentPage = currentPage.toIntOrNull(),
                                shelf = shelf,
                                preferredFormat = format,
                                personalRating = ratingVal,
                                startedAtEpochMs = startedAtEpochMs,
                                finishedAtEpochMs = updatedFinishedAt,
                                completedDatesJson = updatedDatesJson,
                                synopsis = synopsis.trim().takeIf { it.isNotEmpty() },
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

    if (showStartedPicker) {
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = toUtcPickerMillis(startedAtEpochMs))
        DatePickerDialog(
            onDismissRequest = { showStartedPicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        startedAtEpochMs = fromUtcPickerMillis(pickerState.selectedDateMillis)
                        showStartedPicker = false
                    },
                ) { Text("Set") }
            },
            dismissButton = {
                Row {
                    TextButton(
                        onClick = {
                            startedAtEpochMs = null
                            showStartedPicker = false
                        },
                    ) { Text("Clear") }
                    TextButton(onClick = { showStartedPicker = false }) { Text("Cancel") }
                }
            },
        ) {
            DatePicker(state = pickerState)
        }
    }

    if (showFinishedPicker) {
        val pickerState = rememberDatePickerState(initialSelectedDateMillis = toUtcPickerMillis(finishedAtEpochMs))
        DatePickerDialog(
            onDismissRequest = { showFinishedPicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        finishedAtEpochMs = fromUtcPickerMillis(pickerState.selectedDateMillis)
                        showFinishedPicker = false
                    },
                ) { Text("Set") }
            },
            dismissButton = {
                Row {
                    TextButton(
                        onClick = {
                            finishedAtEpochMs = null
                            showFinishedPicker = false
                        },
                    ) { Text("Clear") }
                    TextButton(onClick = { showFinishedPicker = false }) { Text("Cancel") }
                }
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
                ) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            },
        )
    }
}

internal fun toUtcPickerMillis(localEpochMs: Long?): Long? {
    if (localEpochMs == null || localEpochMs <= 0L) return null
    val localDate = Instant.ofEpochMilli(localEpochMs).atZone(ZoneId.systemDefault()).toLocalDate()
    return localDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
}

internal fun fromUtcPickerMillis(utcMillis: Long?): Long? {
    if (utcMillis == null) return null
    val localDate = Instant.ofEpochMilli(utcMillis).atZone(ZoneOffset.UTC).toLocalDate()
    return localDate.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
}

@Composable
private fun LibbyLibraryRow(
    label: String,
    statusText: String?,
    availability: LibraryAvailability?,
    libraryKey: String,
    onOpenUrl: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(
            text = "$label — ${statusText ?: "Not checked yet"}",
            style = MaterialTheme.typography.bodySmall,
        )
        if (availability != null && (availability.ebook != null || availability.audiobook != null)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                availability.ebook?.let { ebook ->
                    AssistChip(
                        onClick = { onOpenUrl(LibbyLinks.titleUrl(libraryKey, ebook.overdriveId)) },
                        label = { Text("Open eBook") },
                        leadingIcon = {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(14.dp))
                        },
                    )
                }
                availability.audiobook?.let { audio ->
                    AssistChip(
                        onClick = { onOpenUrl(LibbyLinks.titleUrl(libraryKey, audio.overdriveId)) },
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
