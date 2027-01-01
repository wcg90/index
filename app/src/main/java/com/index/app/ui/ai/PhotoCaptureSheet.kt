package com.index.app.ui.ai

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import coil.compose.AsyncImage
import com.index.app.data.ai.AiMediaKind
import com.index.app.data.ai.AiResult
import com.index.app.data.ai.GeminiAiRepository
import com.index.app.data.ai.ImagePayloadEncoder
import com.index.app.data.ai.ResolvedAiMediaItem
import com.index.app.data.local.BookEntity
import com.index.app.data.local.WatchItemEntity
import com.index.app.data.preferences.UserSettings
import com.index.app.data.repository.IndexRepository
import com.index.app.domain.model.BookFormat
import com.index.app.domain.model.BookShelf
import com.index.app.domain.model.MediaType
import com.index.app.domain.model.WatchShelf
import com.index.app.ui.MediaThumbnail
import kotlinx.coroutines.launch
import java.io.File

private data class PhotoReviewEntry(
    val resolved: ResolvedAiMediaItem,
    val selected: Boolean,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhotoCaptureSheet(
    aiRepository: GeminiAiRepository,
    repository: IndexRepository,
    settings: UserSettings,
    hasGeminiKey: Boolean,
    initialImageUri: Uri? = null,
    onOpenSettings: () -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))

    var selectedUri by remember { mutableStateOf(initialImageUri) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    var isWorking by remember { mutableStateOf(false) }
    var progressLabel by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var importSummary by remember { mutableStateOf<String?>(null) }
    var entries by remember { mutableStateOf<List<PhotoReviewEntry>>(emptyList()) }
    var bookShelf by remember { mutableStateOf(BookShelf.UP_NEXT) }
    var watchShelf by remember { mutableStateOf(WatchShelf.WATCHLIST) }

    fun processImage(uri: Uri) {
        selectedUri = uri
        importSummary = null
        errorMessage = null
        entries = emptyList()
        scope.launch {
            isWorking = true
            progressLabel = "Compressing image…"
            val encoded = ImagePayloadEncoder.encodeUri(context, uri).getOrElse { err ->
                errorMessage = err.message ?: "Unable to read selected photo."
                isWorking = false
                progressLabel = null
                return@launch
            }
            progressLabel = "Scanning photo with Gemini…"
            val extracted = when (val res = aiRepository.extractTitlesFromImage(encoded)) {
                is AiResult.Error -> {
                    errorMessage = res.message
                    isWorking = false
                    progressLabel = null
                    return@launch
                }
                is AiResult.Success -> res.data
            }
            progressLabel = "Resolving ${extracted.size} title(s)…"
            val resolved = aiRepository.resolveMediaItems(
                items = extracted.map { Triple(it.title, it.creator, it.mediaKind) },
                yearHints = extracted.map { it.year },
            )
            entries = resolved.map { item ->
                PhotoReviewEntry(
                    resolved = item,
                    selected = !item.alreadyInLibrary,
                )
            }
            isWorking = false
            progressLabel = null
        }
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) processImage(uri)
    }

    val cameraLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.TakePicture(),
    ) { success ->
        val uri = pendingCameraUri
        if (success && uri != null) {
            processImage(uri)
        }
    }

    fun launchCamera() {
        runCatching {
            val dir = File(context.cacheDir, "photo_capture").apply { mkdirs() }
            val file = File(dir, "capture_${System.currentTimeMillis()}.jpg")
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            pendingCameraUri = uri
            cameraLauncher.launch(uri)
        }.onFailure { err ->
            errorMessage = err.message ?: "Unable to open camera."
        }
    }

    LaunchedEffect(initialImageUri, hasGeminiKey) {
        if (initialImageUri != null && hasGeminiKey && entries.isEmpty() && !isWorking) {
            processImage(initialImageUri)
        }
    }

    val hasBooks = entries.any { it.resolved.mediaKind == AiMediaKind.BOOK }
    val hasWatch = entries.any { it.resolved.mediaKind != AiMediaKind.BOOK }
    val selectedCount = entries.count { it.selected }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        sheetMaxWidth = 680.dp,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Scan Photo (AI)", style = MaterialTheme.typography.titleLarge)
            Text(
                text = "Snap a bookshelf, bookstore table, or streaming screenshot to batch-add titles into Index.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (!hasGeminiKey) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Photo Capture requires a Gemini API key stored in Settings.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                        Button(onClick = {
                            onDismiss()
                            onOpenSettings()
                        }) {
                            Text("Open Settings")
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = ::launchCamera,
                        enabled = !isWorking,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Filled.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (selectedUri == null) "Take Photo" else "Retake")
                    }
                    OutlinedButton(
                        onClick = {
                            photoPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        },
                        enabled = !isWorking,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Filled.PhotoLibrary, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Pick Photo")
                    }
                }

                selectedUri?.let { uri ->
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        AsyncImage(
                            model = uri,
                            contentDescription = "Scanned photo",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(64.dp)
                                .clip(RoundedCornerShape(10.dp)),
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            if (isWorking) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                    Text(
                                        text = progressLabel ?: "Working…",
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                }
                            } else if (entries.isNotEmpty()) {
                                Text(
                                    text = "Found ${entries.size} title${if (entries.size == 1) "" else "s"}",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    text = "Duplicates are unchecked by default.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                errorMessage?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                importSummary?.let { summary ->
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(
                            text = summary,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(12.dp),
                        )
                    }
                }

                if (entries.isNotEmpty()) {
                    if (hasBooks) {
                        Text("Book target shelf", style = MaterialTheme.typography.labelMedium)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            listOf(
                                BookShelf.UP_NEXT,
                                BookShelf.BACKLOG,
                                BookShelf.READING,
                                BookShelf.FINISHED,
                            ).forEach { option ->
                                FilterChip(
                                    selected = bookShelf == option,
                                    onClick = { bookShelf = option },
                                    label = { Text(option.displayName) },
                                )
                            }
                        }
                    }
                    if (hasWatch) {
                        Text("Movie / TV target shelf", style = MaterialTheme.typography.labelMedium)
                        Row(
                            modifier = Modifier.horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            WatchShelf.entries.forEach { option ->
                                FilterChip(
                                    selected = watchShelf == option,
                                    onClick = { watchShelf = option },
                                    label = { Text(option.displayName) },
                                )
                            }
                        }
                    }

                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 300.dp),
                    ) {
                        itemsIndexed(entries) { idx, entry ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Checkbox(
                                    checked = entry.selected,
                                    onCheckedChange = { checked ->
                                        entries = entries.toMutableList().also {
                                            it[idx] = entry.copy(selected = checked)
                                        }
                                    },
                                )
                                MediaThumbnail(
                                    imageUrl = entry.resolved.coverOrPosterUrl,
                                    kind = entry.resolved.mediaKind,
                                    modifier = Modifier.size(width = 40.dp, height = 60.dp),
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = entry.resolved.title,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.Medium,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val meta = listOfNotNull(
                                        entry.resolved.mediaKind.displayName,
                                        entry.resolved.subtitle.takeIf { it.isNotBlank() },
                                    ).joinToString(" · ")
                                    Text(
                                        text = meta,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    if (entry.resolved.alreadyInLibrary) {
                                        Text(
                                            text = "Already in Index",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                    }
                                }
                            }
                            HorizontalDivider()
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        TextButton(onClick = onDismiss) {
                            Text("Close")
                        }
                        Button(
                            onClick = {
                                scope.launch {
                                    isWorking = true
                                    progressLabel = "Importing $selectedCount item(s)…"
                                    val selected = entries.filter { it.selected }.map { it.resolved }
                                    val booksToImport = selected
                                        .filter { it.mediaKind == AiMediaKind.BOOK }
                                        .map { item ->
                                            val m = item.bookMatch
                                            if (m != null) {
                                                BookEntity(
                                                    title = m.title,
                                                    author = m.author,
                                                    seriesName = m.seriesName,
                                                    seriesPosition = m.seriesPosition,
                                                    isbn13 = m.isbn13,
                                                    coverUrl = m.coverUrl,
                                                    pageCount = m.pageCount,
                                                    releaseDate = m.releaseDate,
                                                    shelf = bookShelf,
                                                    preferredFormat = BookFormat.KINDLE,
                                                    communityRating = m.communityRating,
                                                    communityRatingSource = m.communityRatingSource,
                                                    hardcoverId = m.hardcoverId,
                                                    hardcoverSlug = m.hardcoverSlug,
                                                    synopsis = m.synopsis,
                                                    genresJson = IndexRepository.encodeStringList(m.genres),
                                                )
                                            } else {
                                                BookEntity(
                                                    title = item.title,
                                                    author = item.creatorOrYear,
                                                    shelf = bookShelf,
                                                    preferredFormat = BookFormat.KINDLE,
                                                )
                                            }
                                        }
                                    var bookImported = 0
                                    var bookDupes = 0
                                    if (booksToImport.isNotEmpty()) {
                                        val s = repository.importBooks(booksToImport, "Photo Capture")
                                        bookImported = s.importedCount
                                        bookDupes = s.duplicateCount
                                    }

                                    var watchImported = 0
                                    var watchDupes = 0
                                    selected.filter { it.mediaKind != AiMediaKind.BOOK }.forEach { item ->
                                        val mediaType = item.mediaKind.toWatchMediaTypeOrNull() ?: MediaType.MOVIE
                                        val m = item.watchMatch
                                        if (m != null && settings.tmdbApiKey.isNotBlank()) {
                                            repository.addWatchItemFromTmdbWithStatus(
                                                result = m,
                                                tmdbApiKey = settings.tmdbApiKey,
                                                omdbApiKey = settings.omdbApiKey,
                                                shelf = watchShelf,
                                            ).onSuccess { (_, isNew) ->
                                                if (isNew) watchImported++ else watchDupes++
                                            }
                                        } else {
                                            repository.saveWatchItem(
                                                WatchItemEntity(
                                                    mediaType = mediaType,
                                                    title = item.title,
                                                    releaseYear = item.creatorOrYear.toIntOrNull(),
                                                    shelf = watchShelf,
                                                ),
                                            )
                                            watchImported++
                                        }
                                    }

                                    val totalImported = bookImported + watchImported
                                    val totalDupes = bookDupes + watchDupes
                                    importSummary = "Imported $totalImported item${if (totalImported == 1) "" else "s"}" +
                                        if (totalDupes > 0) " ($totalDupes already in Index)." else "."
                                    isWorking = false
                                    progressLabel = null
                                }
                            },
                            enabled = !isWorking && selectedCount > 0,
                        ) {
                            Text("Import $selectedCount Selected")
                        }
                    }
                }
            }
        }
    }
}
