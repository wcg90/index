package com.index.app.ui.ai

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.index.app.data.ai.AiResult
import com.index.app.data.ai.CatchUpBoundaryHelper
import com.index.app.data.ai.GeminiAiRepository
import com.index.app.data.ai.GeminiModelOption
import com.index.app.data.local.BookEntity
import com.index.app.data.local.WatchItemEntity
import kotlinx.coroutines.launch

@Composable
fun BookCatchUpBriefCard(
    book: BookEntity,
    aiRepository: GeminiAiRepository,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val itemKey = remember(book.id) { GeminiAiRepository.bookItemKey(book.id) }
    val cachedBrief by remember(itemKey) {
        aiRepository.observeLatestCatchUp(itemKey)
    }.collectAsStateWithLifecycle(initialValue = null)

    var customOverride by remember(book.id) { mutableStateOf("") }
    var showOverride by remember(book.id) { mutableStateOf(false) }
    var isLoading by remember(book.id) { mutableStateOf(false) }
    var errorMessage by remember(book.id) { mutableStateOf<String?>(null) }

    val activeBoundary = remember(book, customOverride) {
        CatchUpBoundaryHelper.forBook(book, customOverride)
    }

    CatchUpBriefCardContent(
        boundaryLabel = activeBoundary.label,
        cachedBrief = cachedBrief,
        currentSignature = activeBoundary.signature,
        customOverride = customOverride,
        showOverride = showOverride,
        overridePlaceholder = "e.g., up to Chapter 12, or Part 1 only",
        isLoading = isLoading,
        errorMessage = errorMessage,
        onToggleOverride = { showOverride = !showOverride },
        onOverrideChange = { customOverride = it },
        onGenerate = { forceRefresh ->
            scope.launch {
                isLoading = true
                errorMessage = null
                when (val res = aiRepository.generateBookCatchUp(book, customOverride, forceRefresh)) {
                    is AiResult.Error -> errorMessage = res.message
                    is AiResult.Success -> Unit
                }
                isLoading = false
            }
        },
        modifier = modifier,
    )
}

@Composable
fun TvCatchUpBriefCard(
    item: WatchItemEntity,
    aiRepository: GeminiAiRepository,
    modifier: Modifier = Modifier,
) {
    val scope = rememberCoroutineScope()
    val itemKey = remember(item.id) { GeminiAiRepository.tvItemKey(item.id) }
    val cachedBrief by remember(itemKey) {
        aiRepository.observeLatestCatchUp(itemKey)
    }.collectAsStateWithLifecycle(initialValue = null)

    var customOverride by remember(item.id) { mutableStateOf("") }
    var showOverride by remember(item.id) { mutableStateOf(false) }
    var isLoading by remember(item.id) { mutableStateOf(false) }
    var errorMessage by remember(item.id) { mutableStateOf<String?>(null) }

    val activeBoundary = remember(item, customOverride) {
        CatchUpBoundaryHelper.forTvShow(item, customOverride)
    }

    CatchUpBriefCardContent(
        boundaryLabel = activeBoundary.label,
        cachedBrief = cachedBrief,
        currentSignature = activeBoundary.signature,
        customOverride = customOverride,
        showOverride = showOverride,
        overridePlaceholder = "e.g., through Season 2 finale",
        isLoading = isLoading,
        errorMessage = errorMessage,
        onToggleOverride = { showOverride = !showOverride },
        onOverrideChange = { customOverride = it },
        onGenerate = { forceRefresh ->
            scope.launch {
                isLoading = true
                errorMessage = null
                when (val res = aiRepository.generateTvCatchUp(item, customOverride, forceRefresh)) {
                    is AiResult.Error -> errorMessage = res.message
                    is AiResult.Success -> Unit
                }
                isLoading = false
            }
        },
        modifier = modifier,
    )
}

@Composable
private fun CatchUpBriefCardContent(
    boundaryLabel: String,
    cachedBrief: com.index.app.data.ai.CatchUpBrief?,
    currentSignature: String,
    customOverride: String,
    showOverride: Boolean,
    overridePlaceholder: String,
    isLoading: Boolean,
    errorMessage: String?,
    onToggleOverride: () -> Unit,
    onOverrideChange: (String) -> Unit,
    onGenerate: (forceRefresh: Boolean) -> Unit,
    modifier: Modifier = Modifier,
) {
    val progressDrifted = cachedBrief != null &&
        cachedBrief.boundarySignature.isNotBlank() &&
        cachedBrief.boundarySignature != currentSignature

    ElevatedCard(
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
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
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = "Previously On…",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                    )
                }
                if (cachedBrief != null) {
                    Surface(
                        color = MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(999.dp),
                    ) {
                        Text(
                            text = GeminiModelOption.badgeLabel(cachedBrief.model),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Filled.Shield,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.size(14.dp),
                )
                Text(
                    text = boundaryLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.secondary,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = onToggleOverride) {
                    Text(if (showOverride) "Hide" else "Adjust")
                }
            }

            AnimatedVisibility(visible = showOverride) {
                OutlinedTextField(
                    value = customOverride,
                    onValueChange = onOverrideChange,
                    label = { Text("Custom spoiler boundary (optional)") },
                    placeholder = { Text(overridePlaceholder) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }

            if (progressDrifted) {
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = "Boundary changed since cached recap — tap Refresh to update.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    )
                }
            }

            Button(
                onClick = { onGenerate(cachedBrief != null) },
                enabled = !isLoading,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (isLoading) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(Modifier.width(8.dp))
                    Text("Generating recap…")
                } else {
                    Icon(
                        imageVector = if (cachedBrief != null) Icons.Filled.Refresh else Icons.Filled.AutoAwesome,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(if (cachedBrief != null) "Refresh Catch-Up" else "Catch Me Up")
                }
            }

            errorMessage?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            cachedBrief?.let { brief ->
                Text(
                    text = brief.recapSummary,
                    style = MaterialTheme.typography.bodySmall,
                )

                if (brief.keyCharacters.isNotEmpty()) {
                    Text(
                        text = "Key Characters",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        brief.keyCharacters.forEach { ch ->
                            Text(
                                text = "• ${ch.name}: ${ch.reminder}",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }

                if (brief.openThreads.isNotEmpty()) {
                    Text(
                        text = "Open Threads",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        brief.openThreads.forEach { thread ->
                            Text(
                                text = "• $thread",
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                    }
                }

                if (brief.spoilerGuardNote.isNotBlank()) {
                    Text(
                        text = brief.spoilerGuardNote,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}
