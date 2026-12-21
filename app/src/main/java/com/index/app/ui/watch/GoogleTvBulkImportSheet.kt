package com.index.app.ui.watch

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.UploadFile
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.index.app.data.importer.BulkTitleParser
import com.index.app.data.importer.ParsedBulkTitle
import com.index.app.data.importer.SafFileReader
import com.index.app.data.local.WatchItemEntity
import com.index.app.data.preferences.UserSettings
import com.index.app.data.repository.IndexRepository
import com.index.app.domain.model.MediaType
import com.index.app.domain.model.WatchSearchResult
import com.index.app.domain.model.WatchShelf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private data class ResolvedBulkEntry(
    val source: ParsedBulkTitle,
    val match: WatchSearchResult? = null,
    val selected: Boolean = true,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GoogleTvBulkImportSheet(
    repository: IndexRepository,
    settings: UserSettings,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))

    var rawInput by remember { mutableStateOf("") }
    var resolvedEntries by remember { mutableStateOf<List<ResolvedBulkEntry>>(emptyList()) }
    var isWorking by remember { mutableStateOf(false) }
    var progressLabel by remember { mutableStateOf<String?>(null) }
    var resultMessage by remember { mutableStateOf<String?>(null) }
    var importSummaryText by remember { mutableStateOf<String?>(null) }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                isWorking = true
                progressLabel = "Reading selected file…"
                resultMessage = null
                SafFileReader.readText(context, uri).fold(
                    onSuccess = { text ->
                        if (text.isNotBlank()) {
                            rawInput = text
                            val count = BulkTitleParser.parseAuto(text).size
                            resultMessage = "Loaded file ($count titles detected)."
                        } else {
                            resultMessage = "Selected file is empty."
                        }
                    },
                    onFailure = { err ->
                        resultMessage = err.message ?: "Unable to read selected file."
                    },
                )
                progressLabel = null
                isWorking = false
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Import Movies & TV (CSV / Google TV)", style = MaterialTheme.typography.titleLarge)
            Text(
                text = "Paste titles (one per line) or pick a Google Takeout JSON, Google TV / Sofa CSV (title,year,media_type,source,tmdb_id,status), or custom CSV.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (importSummaryText != null) {
                Text(
                    text = importSummaryText!!,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    Button(onClick = onDismiss) { Text("Done") }
                }
            } else if (resolvedEntries.isEmpty()) {
                OutlinedButton(
                    onClick = {
                        filePicker.launch(
                            arrayOf(
                                "application/json",
                                "text/csv",
                                SafFileReader.XLSX_MIME,
                                "text/*",
                                "*/*",
                            ),
                        )
                    },
                ) {
                    Icon(Icons.Filled.UploadFile, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text("Pick Takeout JSON / CSV")
                }

                OutlinedTextField(
                    value = rawInput,
                    onValueChange = { rawInput = it },
                    placeholder = { Text("Dune: Part Two (2024)\nSeverance (TV)\nArrival (2016)") },
                    minLines = 5,
                    maxLines = 8,
                    modifier = Modifier.fillMaxWidth(),
                )

                progressLabel?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
                resultMessage?.let {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(onClick = onDismiss) { Text("Close") }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        enabled = rawInput.isNotBlank() && !isWorking,
                        onClick = {
                            scope.launch {
                                isWorking = true
                                resultMessage = null
                                val parsed = BulkTitleParser.parseAuto(rawInput)
                                if (parsed.isEmpty()) {
                                    resultMessage = "No titles detected."
                                    isWorking = false
                                    return@launch
                                }
                                val hasKey = settings.tmdbApiKey.isNotBlank()
                                val out = mutableListOf<ResolvedBulkEntry>()
                                parsed.forEachIndexed { idx, entry ->
                                    progressLabel = if (hasKey) {
                                        "Resolving ${idx + 1}/${parsed.size} on TMDB…"
                                    } else {
                                        "Preparing ${idx + 1}/${parsed.size}…"
                                    }
                                    val match = if (entry.tmdbId != null) {
                                        WatchSearchResult(
                                            tmdbId = entry.tmdbId,
                                            mediaType = entry.mediaTypeHint ?: MediaType.MOVIE,
                                            title = entry.title,
                                            releaseYear = entry.year,
                                        )
                                    } else if (hasKey) {
                                        val results = if (entry.mediaTypeHint != null) {
                                            repository.searchWatchMedia(
                                                settings.tmdbApiKey,
                                                entry.mediaTypeHint,
                                                entry.title,
                                                entry.year,
                                            ).getOrNull().orEmpty()
                                        } else {
                                            repository.searchWatchMulti(
                                                settings.tmdbApiKey,
                                                entry.title,
                                            ).getOrNull().orEmpty()
                                        }
                                        results.firstOrNull {
                                            entry.year == null || it.releaseYear == entry.year
                                        } ?: results.firstOrNull()
                                    } else {
                                        null
                                    }
                                    out.add(ResolvedBulkEntry(source = entry, match = match, selected = true))
                                }
                                resolvedEntries = out
                                progressLabel = null
                                isWorking = false
                            }
                        },
                    ) {
                        if (isWorking) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(6.dp))
                        }
                        Text(if (settings.tmdbApiKey.isNotBlank()) "Resolve on TMDB" else "Preview List")
                    }
                }
            } else {
                Text(
                    text = "Review ${resolvedEntries.size} parsed titles:",
                    style = MaterialTheme.typography.titleSmall,
                )
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 300.dp),
                ) {
                    itemsIndexed(resolvedEntries) { idx, entry ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = entry.selected,
                                onCheckedChange = { checked ->
                                    resolvedEntries = resolvedEntries.toMutableList().also {
                                        it[idx] = entry.copy(selected = checked)
                                    }
                                },
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                val title = entry.match?.title ?: entry.source.title
                                val year = entry.match?.releaseYear ?: entry.source.releaseYearOrNull()
                                val type = entry.match?.mediaType ?: entry.source.mediaTypeHint ?: MediaType.MOVIE
                                Text(
                                    text = if (year != null) "$title ($year)" else title,
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                                Text(
                                    text = buildString {
                                        append(type.displayName)
                                        append(" · ")
                                        append(entry.source.shelf.displayName)
                                        if (entry.source.tmdbId != null) {
                                            append(" · TMDB #${entry.source.tmdbId}")
                                        } else {
                                            append(if (entry.match != null) " · TMDB matched" else " · manual entry")
                                        }
                                        if (entry.source.onGoogleTv) append(" · Google TV")
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        HorizontalDivider()
                    }
                }

                progressLabel?.let { Text(it, style = MaterialTheme.typography.bodySmall) }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    TextButton(
                        onClick = { resolvedEntries = emptyList() },
                        enabled = !isWorking,
                    ) { Text("Back") }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        enabled = resolvedEntries.any { it.selected } && !isWorking,
                        onClick = {
                            scope.launch {
                                isWorking = true
                                val chosen = resolvedEntries.filter { it.selected }
                                var imported = 0
                                var duplicates = 0
                                var failed = 0
                                chosen.forEachIndexed { idx, entry ->
                                    progressLabel = "Importing ${idx + 1}/${chosen.size}…"
                                    val match = entry.match
                                    if (match != null) {
                                        repository.addWatchItemFromTmdbWithStatus(
                                            result = match,
                                            tmdbApiKey = settings.tmdbApiKey,
                                            omdbApiKey = settings.omdbApiKey,
                                            shelf = entry.source.shelf,
                                            onGoogleTv = entry.source.onGoogleTv,
                                        ).fold(
                                            onSuccess = { (_, inserted) ->
                                                if (inserted) imported++ else duplicates++
                                            },
                                            onFailure = { failed++ },
                                        )
                                    } else {
                                        val summary = repository.importWatchItems(
                                            listOf(
                                                WatchItemEntity(
                                                    mediaType = entry.source.mediaTypeHint ?: MediaType.MOVIE,
                                                    title = entry.source.title,
                                                    releaseYear = entry.source.year,
                                                    shelf = entry.source.shelf,
                                                    onGoogleTv = entry.source.onGoogleTv,
                                                ),
                                            ),
                                            sourceName = "Bulk Import",
                                        )
                                        imported += summary.importedCount
                                        duplicates += summary.duplicateCount
                                    }
                                }
                                isWorking = false
                                progressLabel = null
                                importSummaryText = buildString {
                                    append("Import complete: $imported added")
                                    if (duplicates > 0) append(", $duplicates skipped as duplicates")
                                    if (failed > 0) append(", $failed failed")
                                    append(".")
                                }
                            }
                        },
                    ) {
                        Text("Import (${resolvedEntries.count { it.selected }})")
                    }
                }
            }
        }
    }
}

private fun ParsedBulkTitle.releaseYearOrNull(): Int? = year
