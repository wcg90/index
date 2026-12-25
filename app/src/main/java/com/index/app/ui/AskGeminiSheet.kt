package com.index.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.index.app.data.local.BookEntity
import com.index.app.data.local.WatchItemEntity
import com.index.app.data.preferences.UserSettings
import com.index.app.data.repository.IndexRepository

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AskGeminiSheet(
    repository: IndexRepository,
    settings: UserSettings = UserSettings(),
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    var books by remember { mutableStateOf<List<BookEntity>>(emptyList()) }
    var watchItems by remember { mutableStateOf<List<WatchItemEntity>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    var preset by remember { mutableStateOf(GeminiPromptPreset.ALL_AROUND) }
    var moodConstraint by remember { mutableStateOf("") }
    var copied by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        books = repository.getAllBooksSnapshot()
        watchItems = repository.getAllWatchItemsSnapshot()
        loaded = true
    }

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

    LaunchedEffect(preset, moodConstraint) {
        copied = false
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
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text("Ask Gemini", style = MaterialTheme.typography.titleLarge)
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

            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 220.dp),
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
                OutlinedButton(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("Index Gemini Prompt", prompt))
                        copied = true
                    },
                    enabled = loaded,
                ) {
                    Text(if (copied) "Copied!" else "Copy")
                }
                Spacer(Modifier.width(8.dp))
                Button(
                    onClick = {
                        AskGeminiExporter.launchShare(context, prompt)
                        onDismiss()
                    },
                    enabled = loaded,
                ) {
                    Text("Send to Gemini")
                }
            }
        }
    }
}
