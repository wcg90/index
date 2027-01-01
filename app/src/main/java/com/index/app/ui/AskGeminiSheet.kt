package com.index.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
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
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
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
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.index.app.data.ai.AiMediaFilter
import com.index.app.data.ai.AiMediaKind
import com.index.app.data.ai.AiResult
import com.index.app.data.ai.DecideTonightFilters
import com.index.app.data.ai.DecideTonightPick
import com.index.app.data.ai.DecideTonightResponse
import com.index.app.data.ai.DiscoverRecommendationsResponse
import com.index.app.data.ai.DiscoverRecommendation
import com.index.app.data.ai.GeminiAiRepository
import com.index.app.data.ai.GeminiModelOption
import com.index.app.data.ai.IndexAiPromptBuilder
import com.index.app.data.ai.ResolvedAiMediaItem
import com.index.app.data.ai.TasteProfileResponse
import com.index.app.data.local.BookEntity
import com.index.app.data.local.WatchItemEntity
import com.index.app.data.preferences.UserSettings
import com.index.app.data.repository.IndexRepository
import com.index.app.domain.model.BookShelf
import com.index.app.domain.model.MediaType
import com.index.app.domain.model.RadarAlertTargetKind
import com.index.app.domain.model.WatchShelf
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun AskGeminiSheet(
    repository: IndexRepository,
    aiRepository: GeminiAiRepository,
    settings: UserSettings = UserSettings(),
    hasGeminiKey: Boolean = false,
    onOpenSettings: () -> Unit = {},
    onOpenTarget: (String, Long) -> Unit = { _, _ -> },
    onOpenSearchAddBook: (String) -> Unit = {},
    onOpenSearchAddWatch: (MediaType, String) -> Unit = { _, _ -> },
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))

    var modeTab by remember { mutableIntStateOf(0) } // 0 = Discover, 1 = Decide Tonight
    var books by remember { mutableStateOf<List<BookEntity>>(emptyList()) }
    var watchItems by remember { mutableStateOf<List<WatchItemEntity>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }

    // Discover state
    var preset by remember { mutableStateOf(GeminiPromptPreset.ALL_AROUND) }
    var moodConstraint by remember { mutableStateOf("") }
    var copied by remember { mutableStateOf(false) }
    var showRawPromptFallback by remember { mutableStateOf(false) }
    var isGeneratingDiscover by remember { mutableStateOf(false) }
    var discoverError by remember { mutableStateOf<String?>(null) }
    var isResolving by remember { mutableStateOf(false) }
    val resolvedMap = remember { mutableStateMapOf<String, ResolvedAiMediaItem>() }
    val addedItemIds = remember { mutableStateMapOf<String, Long>() }
    val addingKeys = remember { mutableStateMapOf<String, Boolean>() }

    // Decide Tonight state
    var decideFilters by remember { mutableStateOf(DecideTonightFilters()) }
    var isGeneratingDecide by remember { mutableStateOf(false) }
    var decideError by remember { mutableStateOf<String?>(null) }
    val startedCandidateIds = remember { mutableStateMapOf<String, Boolean>() }

    LaunchedEffect(Unit) {
        books = repository.getAllBooksSnapshot()
        watchItems = repository.getAllWatchItemsSnapshot()
        loaded = true
    }

    val cachedDiscover by remember(preset) {
        if (preset == GeminiPromptPreset.TASTE_PROFILE) {
            kotlinx.coroutines.flow.flowOf(null)
        } else {
            aiRepository.observeDiscoverCache(preset)
        }
    }.collectAsStateWithLifecycle(initialValue = null)

    val cachedTasteProfile by remember {
        aiRepository.observeTasteProfileCache()
    }.collectAsStateWithLifecycle(initialValue = null)

    val cachedDecide by remember {
        aiRepository.observeDecideTonightCache()
    }.collectAsStateWithLifecycle(initialValue = null)

    val prompt = remember(loaded, books, watchItems, preset, moodConstraint, settings.selectedStreamingProviderIds) {
        if (!loaded) {
            "Building prompt from your Index…"
        } else {
            AskGeminiExporter.buildPrompt(
                books = books,
                watchItems = watchItems,
                preset = preset,
                subscribedProviderIds = settings.selectedStreamingProviderIds,
                moodConstraint = moodConstraint,
            )
        }
    }

    val decideCandidates = remember(loaded, books, watchItems, settings.selectedStreamingProviderIds, decideFilters) {
        if (!loaded) {
            emptyList()
        } else {
            IndexAiPromptBuilder.filterBacklogCandidates(
                books = books,
                watchItems = watchItems,
                subscribedProviderIds = settings.selectedStreamingProviderIds,
                filters = decideFilters,
            )
        }
    }

    val decidePromptFallback = remember(decideCandidates, books, watchItems, settings.selectedStreamingProviderIds, decideFilters) {
        if (decideCandidates.isEmpty()) {
            "No backlog items match your current filters."
        } else {
            IndexAiPromptBuilder.buildDecideTonightPrompt(
                candidates = decideCandidates,
                tasteBooks = books,
                tasteWatchItems = watchItems,
                subscribedProviderIds = settings.selectedStreamingProviderIds,
                filters = decideFilters,
            )
        }
    }

    LaunchedEffect(preset, moodConstraint) {
        copied = false
        discoverError = null
    }

    // Resolve newly loaded picks automatically when a cached or fresh response appears
    val currentPicksToResolve = remember(preset, cachedDiscover, cachedTasteProfile) {
        if (preset == GeminiPromptPreset.TASTE_PROFILE) {
            cachedTasteProfile?.wildcardPicks.orEmpty()
        } else {
            cachedDiscover?.picks.orEmpty()
        }
    }

    LaunchedEffect(currentPicksToResolve, hasGeminiKey) {
        if (!hasGeminiKey || currentPicksToResolve.isEmpty()) return@LaunchedEffect
        val unresolved = currentPicksToResolve.filter { pick ->
            !resolvedMap.containsKey(pickCacheKey(pick))
        }
        if (unresolved.isEmpty()) return@LaunchedEffect
        isResolving = true
        val resolved = aiRepository.resolveMediaItems(
            unresolved.map { Triple(it.title, it.creatorOrYear, it.mediaKind) },
        )
        unresolved.forEachIndexed { idx, pick ->
            resolvedMap[pickCacheKey(pick)] = resolved[idx]
        }
        isResolving = false
    }

    fun runDiscover(forceRefresh: Boolean) {
        scope.launch {
            isGeneratingDiscover = true
            discoverError = null
            showRawPromptFallback = false
            if (preset == GeminiPromptPreset.TASTE_PROFILE) {
                when (val res = aiRepository.generateTasteProfile(moodConstraint, forceRefresh)) {
                    is AiResult.Error -> discoverError = res.message
                    is AiResult.Success -> Unit
                }
            } else {
                when (val res = aiRepository.generateDiscover(preset, moodConstraint, forceRefresh)) {
                    is AiResult.Error -> discoverError = res.message
                    is AiResult.Success -> Unit
                }
            }
            isGeneratingDiscover = false
        }
    }

    fun runDecideTonight() {
        scope.launch {
            isGeneratingDecide = true
            decideError = null
            when (val res = aiRepository.generateDecideTonight(decideFilters)) {
                is AiResult.Error -> decideError = res.message
                is AiResult.Success -> Unit
            }
            isGeneratingDecide = false
        }
    }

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
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        imageVector = Icons.Filled.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Ask Gemini", style = MaterialTheme.typography.titleLarge)
                }
                if (hasGeminiKey) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Text(
                            text = GeminiModelOption.badgeLabel(settings.geminiModel.modelId),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }

            PrimaryTabRow(selectedTabIndex = modeTab) {
                Tab(
                    selected = modeTab == 0,
                    onClick = { modeTab = 0 },
                    text = { Text("Discover") },
                )
                Tab(
                    selected = modeTab == 1,
                    onClick = { modeTab = 1 },
                    text = { Text("Decide Tonight") },
                )
            }

            if (!hasGeminiKey) {
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Add a Gemini API key in Settings to run recommendations & Decide Tonight in-app.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        TextButton(onClick = {
                            onDismiss()
                            onOpenSettings()
                        }) {
                            Text("Settings")
                        }
                    }
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (modeTab == 0) {
                    Text(
                        text = preset.description,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        GeminiPromptPreset.entries.forEach { option ->
                            FilterChip(
                                selected = preset == option,
                                onClick = { preset = option },
                                label = { Text(option.displayName) },
                            )
                        }
                    }

                    OutlinedTextField(
                        value = moodConstraint,
                        onValueChange = { moodConstraint = it },
                        label = { Text("Mood or constraint (optional)") },
                        placeholder = { Text("e.g., cozy sci-fi, 90s thriller, under 300 pages") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    if (hasGeminiKey) {
                        val hasCached = if (preset == GeminiPromptPreset.TASTE_PROFILE) {
                            cachedTasteProfile != null
                        } else {
                            cachedDiscover != null
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Button(
                                onClick = { runDiscover(forceRefresh = hasCached) },
                                enabled = loaded && !isGeneratingDiscover,
                                modifier = Modifier.weight(1f),
                            ) {
                                if (isGeneratingDiscover) {
                                    CircularProgressIndicator(
                                        modifier = Modifier.size(16.dp),
                                        strokeWidth = 2.dp,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text("Thinking…")
                                } else {
                                    Icon(
                                        imageVector = if (hasCached) Icons.Filled.Refresh else Icons.Filled.AutoAwesome,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (hasCached) "Refresh Picks" else "Ask Gemini")
                                }
                            }
                            OutlinedButton(
                                onClick = { showRawPromptFallback = !showRawPromptFallback },
                            ) {
                                Text(if (showRawPromptFallback) "Hide Prompt" else "Share App")
                            }
                        }

                        discoverError?.let { err ->
                            Text(
                                text = err,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }

                        if (isResolving) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(14.dp), strokeWidth = 2.dp)
                                Text(
                                    text = "Matching covers & streaming metadata…",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }

                        if (showRawPromptFallback) {
                            PromptShareFallbackBox(
                                prompt = prompt,
                                copied = copied,
                                enabled = loaded,
                                onCopy = {
                                    copyToClipboard(context, "Index Gemini Prompt", prompt)
                                    copied = true
                                },
                                onSendToApp = {
                                    AskGeminiExporter.launchShare(context, prompt)
                                    onDismiss()
                                },
                            )
                        }

                        if (preset == GeminiPromptPreset.TASTE_PROFILE) {
                            cachedTasteProfile?.let { profile ->
                                TasteProfileCard(
                                    profile = profile,
                                    resolvedMap = resolvedMap,
                                    addedItemIds = addedItemIds,
                                    addingKeys = addingKeys,
                                    onQuickAdd = { pick, resolved ->
                                        val key = pickCacheKey(pick)
                                        scope.launch {
                                            addingKeys[key] = true
                                            val result = if (resolved != null) {
                                                aiRepository.quickAddResolvedItem(resolved)
                                            } else {
                                                aiRepository.quickAddResolvedItem(
                                                    ResolvedAiMediaItem(pick.title, pick.creatorOrYear, pick.mediaKind),
                                                )
                                            }
                                            result.onSuccess { id -> addedItemIds[key] = id }
                                            addingKeys[key] = false
                                        }
                                    },
                                    onOpenSearchAdd = { pick ->
                                        onDismiss()
                                        if (pick.mediaKind == AiMediaKind.BOOK) {
                                            onOpenSearchAddBook(pick.title)
                                        } else {
                                            onOpenSearchAddWatch(
                                                pick.mediaKind.toWatchMediaTypeOrNull() ?: MediaType.MOVIE,
                                                pick.title,
                                            )
                                        }
                                    },
                                    onOpenExisting = { kind, id ->
                                        onDismiss()
                                        onOpenTarget(kind.toTargetKind(), id)
                                    },
                                )
                            }
                        } else {
                            cachedDiscover?.let { disc ->
                                DiscoverResultsList(
                                    response = disc,
                                    resolvedMap = resolvedMap,
                                    addedItemIds = addedItemIds,
                                    addingKeys = addingKeys,
                                    onQuickAdd = { pick, resolved ->
                                        val key = pickCacheKey(pick)
                                        scope.launch {
                                            addingKeys[key] = true
                                            val result = if (resolved != null) {
                                                aiRepository.quickAddResolvedItem(resolved)
                                            } else {
                                                aiRepository.quickAddResolvedItem(
                                                    ResolvedAiMediaItem(pick.title, pick.creatorOrYear, pick.mediaKind),
                                                )
                                            }
                                            result.onSuccess { id -> addedItemIds[key] = id }
                                            addingKeys[key] = false
                                        }
                                    },
                                    onOpenSearchAdd = { pick ->
                                        onDismiss()
                                        if (pick.mediaKind == AiMediaKind.BOOK) {
                                            onOpenSearchAddBook(pick.title)
                                        } else {
                                            onOpenSearchAddWatch(
                                                pick.mediaKind.toWatchMediaTypeOrNull() ?: MediaType.MOVIE,
                                                pick.title,
                                            )
                                        }
                                    },
                                    onOpenExisting = { kind, id ->
                                        onDismiss()
                                        onOpenTarget(kind.toTargetKind(), id)
                                    },
                                )
                            }
                        }
                    } else {
                        PromptShareFallbackBox(
                            prompt = prompt,
                            copied = copied,
                            enabled = loaded,
                            onCopy = {
                                copyToClipboard(context, "Index Gemini Prompt", prompt)
                                copied = true
                            },
                            onSendToApp = {
                                AskGeminiExporter.launchShare(context, prompt)
                                onDismiss()
                            },
                        )
                    }
                } else {
                    // Decide Tonight tab
                    Text(
                        text = "Pick strictly from your own Up Next, Reading, Watching, and Watchlist shelves.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        AiMediaFilter.entries.forEach { filter ->
                            FilterChip(
                                selected = decideFilters.mediaFilter == filter,
                                onClick = {
                                    decideFilters = decideFilters.copy(mediaFilter = filter)
                                    decideError = null
                                },
                                label = { Text(filter.displayName) },
                            )
                        }
                    }

                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        if (decideFilters.mediaFilter != AiMediaFilter.BOOK) {
                            FilterChip(
                                selected = decideFilters.myServicesOnly,
                                onClick = {
                                    decideFilters = decideFilters.copy(myServicesOnly = !decideFilters.myServicesOnly)
                                },
                                label = { Text("My Services") },
                            )
                        }
                        if (decideFilters.mediaFilter == AiMediaFilter.ANY || decideFilters.mediaFilter == AiMediaFilter.BOOK) {
                            FilterChip(
                                selected = decideFilters.libbyAvailableOnly,
                                onClick = {
                                    decideFilters = decideFilters.copy(libbyAvailableOnly = !decideFilters.libbyAvailableOnly)
                                },
                                label = { Text("Libby Available") },
                            )
                        }
                        FilterChip(
                            selected = decideFilters.underTwoHoursOnly,
                            onClick = {
                                decideFilters = decideFilters.copy(underTwoHoursOnly = !decideFilters.underTwoHoursOnly)
                            },
                            label = {
                                Text(if (decideFilters.mediaFilter == AiMediaFilter.BOOK) "Short (≤200p)" else "Under 2h")
                            },
                        )
                    }

                    Text(
                        text = "${decideCandidates.size} backlog title${if (decideCandidates.size == 1) "" else "s"} match your filters",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    OutlinedTextField(
                        value = decideFilters.moodConstraint,
                        onValueChange = { decideFilters = decideFilters.copy(moodConstraint = it) },
                        label = { Text("What are you in the mood for?") },
                        placeholder = { Text("e.g., tense thriller, comfort rewatch, fast page-turner") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    if (hasGeminiKey) {
                        Button(
                            onClick = { runDecideTonight() },
                            enabled = loaded && decideCandidates.isNotEmpty() && !isGeneratingDecide,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            if (isGeneratingDecide) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                                Spacer(Modifier.width(8.dp))
                                Text("Picking from your backlog…")
                            } else {
                                Icon(Icons.Filled.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(if (cachedDecide != null) "Pick Again" else "Pick for Me")
                            }
                        }

                        decideError?.let { err ->
                            Text(
                                text = err,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }

                        cachedDecide?.let { decide ->
                            DecideTonightResultsList(
                                response = decide,
                                booksById = remember(books) { books.associateBy { it.id } },
                                watchById = remember(watchItems) { watchItems.associateBy { it.id } },
                                startedCandidateIds = startedCandidateIds,
                                onOpenItem = { kind, id ->
                                    onDismiss()
                                    onOpenTarget(kind.toTargetKind(), id)
                                },
                                onStartItem = { candidateId, book, watch ->
                                    scope.launch {
                                        if (book != null) {
                                            aiRepository.startReadingBook(book)
                                            startedCandidateIds[candidateId] = true
                                        } else if (watch != null) {
                                            aiRepository.startWatchingItem(watch)
                                            startedCandidateIds[candidateId] = true
                                        }
                                    }
                                },
                            )
                        }
                    } else {
                        PromptShareFallbackBox(
                            prompt = decidePromptFallback,
                            copied = copied,
                            enabled = loaded && decideCandidates.isNotEmpty(),
                            onCopy = {
                                copyToClipboard(context, "Index Decide Tonight Prompt", decidePromptFallback)
                                copied = true
                            },
                            onSendToApp = {
                                AskGeminiExporter.launchShare(context, decidePromptFallback)
                                onDismiss()
                            },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PromptShareFallbackBox(
    prompt: String,
    copied: Boolean,
    enabled: Boolean,
    onCopy: () -> Unit,
    onSendToApp: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
            shape = RoundedCornerShape(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 200.dp),
        ) {
            Text(
                text = prompt,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(12.dp),
            )
        }
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
            OutlinedButton(onClick = onCopy, enabled = enabled) {
                Text(if (copied) "Copied!" else "Copy")
            }
            Spacer(Modifier.width(8.dp))
            Button(onClick = onSendToApp, enabled = enabled) {
                Text("Send to Gemini")
            }
        }
    }
}

@Composable
private fun DiscoverResultsList(
    response: DiscoverRecommendationsResponse,
    resolvedMap: Map<String, ResolvedAiMediaItem>,
    addedItemIds: Map<String, Long>,
    addingKeys: Map<String, Boolean>,
    onQuickAdd: (DiscoverRecommendation, ResolvedAiMediaItem?) -> Unit,
    onOpenSearchAdd: (DiscoverRecommendation) -> Unit,
    onOpenExisting: (AiMediaKind, Long) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = response.headline,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        response.picks.forEach { pick ->
            val key = pickCacheKey(pick)
            RecommendationCard(
                pick = pick,
                resolved = resolvedMap[key],
                addedId = addedItemIds[key],
                isAdding = addingKeys[key] == true,
                onQuickAdd = { onQuickAdd(pick, resolvedMap[key]) },
                onOpenSearchAdd = { onOpenSearchAdd(pick) },
                onOpenExisting = { id -> onOpenExisting(pick.mediaKind, id) },
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TasteProfileCard(
    profile: TasteProfileResponse,
    resolvedMap: Map<String, ResolvedAiMediaItem>,
    addedItemIds: Map<String, Long>,
    addingKeys: Map<String, Boolean>,
    onQuickAdd: (DiscoverRecommendation, ResolvedAiMediaItem?) -> Unit,
    onOpenSearchAdd: (DiscoverRecommendation) -> Unit,
    onOpenExisting: (AiMediaKind, Long) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        ElevatedCard(shape = RoundedCornerShape(14.dp), modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = profile.headline,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = profile.summary,
                    style = MaterialTheme.typography.bodySmall,
                )
                if (profile.recurringThemes.isNotEmpty()) {
                    Text("Recurring Themes", style = MaterialTheme.typography.labelMedium)
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        profile.recurringThemes.forEach { theme ->
                            Surface(
                                color = MaterialTheme.colorScheme.secondaryContainer,
                                shape = RoundedCornerShape(999.dp),
                            ) {
                                Text(
                                    text = theme,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }
                if (profile.favoriteCreatorsAndGenres.isNotEmpty()) {
                    Text("Favorites", style = MaterialTheme.typography.labelMedium)
                    Text(
                        text = profile.favoriteCreatorsAndGenres.joinToString(" · "),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (profile.blindSpots.isNotEmpty()) {
                    Text("Blind Spots Worth Exploring", style = MaterialTheme.typography.labelMedium)
                    profile.blindSpots.forEach { spot ->
                        Text("• $spot", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }

        if (profile.wildcardPicks.isNotEmpty()) {
            Text("Wildcard Picks", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            profile.wildcardPicks.forEach { pick ->
                val key = pickCacheKey(pick)
                RecommendationCard(
                    pick = pick,
                    resolved = resolvedMap[key],
                    addedId = addedItemIds[key],
                    isAdding = addingKeys[key] == true,
                    onQuickAdd = { onQuickAdd(pick, resolvedMap[key]) },
                    onOpenSearchAdd = { onOpenSearchAdd(pick) },
                    onOpenExisting = { id -> onOpenExisting(pick.mediaKind, id) },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RecommendationCard(
    pick: DiscoverRecommendation,
    resolved: ResolvedAiMediaItem?,
    addedId: Long?,
    isAdding: Boolean,
    onQuickAdd: () -> Unit,
    onOpenSearchAdd: () -> Unit,
    onOpenExisting: (Long) -> Unit,
) {
    val hasMetadataMatch = resolved?.bookMatch != null || resolved?.watchMatch != null
    val displayTitle = resolved?.title ?: pick.title
    val displaySubtitle = resolved?.subtitle?.takeIf { it.isNotBlank() } ?: pick.creatorOrYear

    ElevatedCard(
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                MediaThumbnail(
                    imageUrl = resolved?.coverOrPosterUrl,
                    kind = pick.mediaKind,
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.tertiaryContainer,
                            shape = RoundedCornerShape(6.dp),
                        ) {
                            Text(
                                text = pick.mediaKind.displayName,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            )
                        }
                        resolved?.hintBadge?.let { badge ->
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = RoundedCornerShape(6.dp),
                            ) {
                                Text(
                                    text = badge,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                )
                            }
                        }
                    }
                    Text(
                        text = displayTitle,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (displaySubtitle.isNotBlank()) {
                        Text(
                            text = displaySubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = pick.whyItFits,
                        style = MaterialTheme.typography.bodySmall,
                    )
                    pick.libbyHint?.let { hint ->
                        Text(
                            text = hint,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            if (pick.vibeTags.isNotEmpty()) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    pick.vibeTags.forEach { tag ->
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(999.dp),
                        ) {
                            Text(
                                text = tag,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                            )
                        }
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                when {
                    addedId != null -> {
                        OutlinedButton(onClick = { onOpenExisting(addedId) }) {
                            Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Added · Open")
                        }
                    }
                    resolved?.alreadyInLibrary == true && resolved.existingItemId != null -> {
                        OutlinedButton(onClick = { onOpenExisting(resolved.existingItemId) }) {
                            Text("Already in Index")
                        }
                    }
                    hasMetadataMatch -> {
                        Button(onClick = onQuickAdd, enabled = !isAdding) {
                            if (isAdding) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(14.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                                Spacer(Modifier.width(6.dp))
                            } else {
                                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                            }
                            Text(if (pick.mediaKind == AiMediaKind.BOOK) "Up Next" else "Watchlist")
                        }
                    }
                    else -> {
                        OutlinedButton(onClick = onOpenSearchAdd) {
                            Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Search & Add")
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DecideTonightResultsList(
    response: DecideTonightResponse,
    booksById: Map<Long, BookEntity>,
    watchById: Map<Long, WatchItemEntity>,
    startedCandidateIds: Map<String, Boolean>,
    onOpenItem: (AiMediaKind, Long) -> Unit,
    onStartItem: (String, BookEntity?, WatchItemEntity?) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            text = response.headline,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
        )
        response.picks.forEachIndexed { idx, pick ->
            val rawId = pick.candidateId.substringAfter(':').toLongOrNull()
            val book = if (pick.candidateId.startsWith("book:") && rawId != null) booksById[rawId] else null
            val watch = if (pick.candidateId.startsWith("watch:") && rawId != null) watchById[rawId] else null
            val entityId = book?.id ?: watch?.id
            val isAlreadyStarted = startedCandidateIds[pick.candidateId] == true ||
                book?.shelf == BookShelf.READING ||
                watch?.shelf == WatchShelf.WATCHING

            ElevatedCard(
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(enabled = entityId != null) {
                        if (entityId != null) onOpenItem(pick.mediaKind, entityId)
                    },
            ) {
                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        MediaThumbnail(
                            imageUrl = book?.coverUrl ?: watch?.posterUrl,
                            kind = pick.mediaKind,
                        )
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Surface(
                                    color = MaterialTheme.colorScheme.primaryContainer,
                                    shape = RoundedCornerShape(6.dp),
                                ) {
                                    Text(
                                        text = "#${idx + 1} · ${pick.fitTag}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    )
                                }
                                Text(
                                    text = pick.mediaKind.displayName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Text(
                                text = book?.title ?: watch?.title ?: pick.title,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = pick.whyNow,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }

                    if (entityId != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            OutlinedButton(onClick = { onOpenItem(pick.mediaKind, entityId) }) {
                                Text("Open")
                            }
                            Spacer(Modifier.width(8.dp))
                            if (isAlreadyStarted) {
                                OutlinedButton(onClick = { onOpenItem(pick.mediaKind, entityId) }) {
                                    Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (book != null) "Reading" else "Watching")
                                }
                            } else {
                                Button(onClick = { onStartItem(pick.candidateId, book, watch) }) {
                                    Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(if (book != null) "Start Reading" else "Start Watching")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun MediaThumbnail(
    imageUrl: String?,
    kind: AiMediaKind,
    modifier: Modifier = Modifier,
) {
    if (!imageUrl.isNullOrBlank()) {
        AsyncImage(
            model = imageUrl,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = modifier
                .size(width = 52.dp, height = 78.dp)
                .clip(RoundedCornerShape(8.dp)),
        )
    } else {
        Box(
            modifier = modifier
                .size(width = 52.dp, height = 78.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = when (kind) {
                    AiMediaKind.BOOK -> Icons.Filled.Book
                    AiMediaKind.MOVIE -> Icons.Filled.Movie
                    AiMediaKind.TV -> Icons.Filled.LiveTv
                },
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

private fun AiMediaKind.toTargetKind(): String = when (this) {
    AiMediaKind.BOOK -> RadarAlertTargetKind.BOOK
    AiMediaKind.MOVIE -> RadarAlertTargetKind.MOVIE
    AiMediaKind.TV -> RadarAlertTargetKind.TV
}

private fun pickCacheKey(pick: DiscoverRecommendation): String =
    "${pick.mediaKind.name}:${pick.title.lowercase()}:${pick.creatorOrYear.lowercase()}"

private fun copyToClipboard(context: Context, label: String, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText(label, text))
}
