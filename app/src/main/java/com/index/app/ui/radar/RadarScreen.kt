package com.index.app.ui.radar

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.index.app.IndexAppContainer
import com.index.app.data.preferences.UserSettings
import com.index.app.data.radar.RadarNotificationHelper
import com.index.app.domain.model.RadarAlertType
import com.index.app.domain.model.RadarFrequency
import com.index.app.ui.books.BooksViewModel
import com.index.app.ui.watch.openExternalUrl
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun RadarScreen(
    container: IndexAppContainer,
    settings: UserSettings,
    onOpenTarget: (targetKind: String, targetItemId: Long) -> Unit = { _, _ -> },
    onOpenAuthorInBooks: (String) -> Unit = {},
) {
    val repository = container.repository
    val books by repository.observeBooks().collectAsStateWithLifecycle(initialValue = emptyList())
    val authors by repository.observeFollowedAuthors().collectAsStateWithLifecycle(initialValue = emptyList())
    val authorBookCounts = remember(books) {
        books
            .map { BooksViewModel.normalizeAuthorKey(it.author) }
            .filter { it.isNotEmpty() }
            .groupingBy { it }
            .eachCount()
    }
    val activeAlerts by repository.observeActiveRadarAlerts().collectAsStateWithLifecycle(initialValue = emptyList())
    val allAlerts by repository.observeAllRadarAlerts().collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    var authorName by rememberSaveable { mutableStateOf("") }
    var isSyncing by remember { mutableStateOf(false) }
    var lastStatus by rememberSaveable { mutableStateOf<String?>(null) }
    var selectedTypeName by rememberSaveable { mutableStateOf<String?>(null) }
    val selectedType = selectedTypeName?.let { name ->
        runCatching { RadarAlertType.valueOf(name) }.getOrNull()
    }
    var showDismissed by rememberSaveable { mutableStateOf(false) }

    val baseAlerts = if (showDismissed) allAlerts else activeAlerts
    val visibleAlerts = remember(baseAlerts, selectedType) {
        if (selectedType == null) baseAlerts else baseAlerts.filter { it.type == selectedType }
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ ->
        scope.launch {
            container.settingsRepository.setRadarAlertsEnabled(true)
            container.radarSyncScheduler.syncSchedule()
        }
    }

    val controlCard: @Composable () -> Unit = {
        ElevatedCard(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Filled.Radar,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("${settings.radarFrequency.displayName} Radar", style = MaterialTheme.typography.titleMedium)
                    }
                    Switch(
                        checked = settings.radarAlertsEnabled,
                        onCheckedChange = { enabled ->
                            if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                !RadarNotificationHelper.hasNotificationPermission(context)
                            ) {
                                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                            } else {
                                scope.launch {
                                    container.settingsRepository.setRadarAlertsEnabled(enabled)
                                    container.radarSyncScheduler.syncSchedule()
                                }
                            }
                        },
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RadarFrequency.entries.forEach { freq ->
                        FilterChip(
                            selected = settings.radarFrequency == freq,
                            onClick = {
                                scope.launch {
                                    container.settingsRepository.setRadarFrequency(freq)
                                    container.radarSyncScheduler.syncSchedule()
                                }
                            },
                            label = { Text(freq.displayName) },
                        )
                    }
                }

                val libSummary = if (settings.libbyLibraries.isEmpty()) {
                    "no Libby libraries"
                } else {
                    settings.libbyLibraries.joinToString(", ") { it.displayName }
                }
                Text(
                    text = "Checks Libby ($libSummary), " +
                        "watchlist streaming drops, upcoming releases" +
                        (if (settings.hardcoverAutoSync && settings.hardcoverToken.isNotBlank()) ", Hardcover" else "") +
                        ", and Letterboxd RSS" +
                        if (settings.letterboxdUsername.isNotBlank()) " (@${settings.letterboxdUsername})" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                settings.lastRadarSyncAt?.let { ts ->
                    val formatted = Instant.ofEpochMilli(ts)
                        .atZone(ZoneId.systemDefault())
                        .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
                    Text(
                        text = "Last checked: $formatted",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                lastStatus?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Button(
                        onClick = {
                            scope.launch {
                                isSyncing = true
                                lastStatus = "Running Radar checks…"
                                runCatching {
                                    container.radarSyncEngine.runFullSync(notifyIfEnabled = false)
                                }.fold(
                                    onSuccess = { res ->
                                        lastStatus = "Done: ${res.newAlerts} new alerts" +
                                            (if (res.hardcoverSynced) ", Hardcover synced" else "") +
                                            if (res.letterboxdImported > 0 || res.letterboxdUpdated > 0) {
                                                ", Letterboxd +${res.letterboxdImported}/${res.letterboxdUpdated} updated"
                                            } else ""
                                    },
                                    onFailure = { err ->
                                        lastStatus = "Radar check failed: ${err.message}"
                                    },
                                )
                                isSyncing = false
                            }
                        },
                        enabled = !isSyncing,
                    ) {
                        if (isSyncing) {
                            CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                            Spacer(Modifier.width(6.dp))
                        } else {
                            Icon(Icons.Filled.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                        }
                        Text("Refresh Radar Now")
                    }
                    if (activeAlerts.isNotEmpty()) {
                        TextButton(onClick = { scope.launch { repository.clearRadarAlerts() } }) {
                            Text("Clear All")
                        }
                    }
                }
            }
        }
    }

    val alertFiltersHeader: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Alerts (${visibleAlerts.size})", style = MaterialTheme.typography.titleMedium)
                FilterChip(
                    selected = showDismissed,
                    onClick = { showDismissed = !showDismissed },
                    label = { Text("Show Dismissed") },
                )
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = selectedType == null,
                    onClick = { selectedTypeName = null },
                    label = { Text("All") },
                )
                RadarAlertType.entries.forEach { type ->
                    FilterChip(
                        selected = selectedType == type,
                        onClick = { selectedTypeName = if (selectedType == type) null else type.name },
                        label = { Text(type.displayName) },
                    )
                }
            }
        }
    }

    val alertCard: @Composable (com.index.app.data.local.RadarAlertEntity) -> Unit = { alert ->
        val hasTarget = alert.targetKind != null && alert.targetItemId != null
        ElevatedCard(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(enabled = hasTarget) {
                    onOpenTarget(alert.targetKind!!, alert.targetItemId!!)
                },
            shape = RoundedCornerShape(14.dp),
        ) {
            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        color = if (alert.isDismissed) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.primaryContainer,
                        shape = RoundedCornerShape(8.dp),
                    ) {
                        Text(
                            text = if (alert.isDismissed) "${alert.type.displayName} (Dismissed)" else alert.type.displayName,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (alert.isDismissed) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                        )
                    }
                    if (!alert.isDismissed) {
                        IconButton(
                            onClick = { scope.launch { repository.dismissRadarAlert(alert.id) } },
                        ) {
                            Icon(Icons.Filled.Close, contentDescription = "Dismiss", modifier = Modifier.size(18.dp))
                        }
                    }
                }
                Text(alert.title, style = MaterialTheme.typography.titleSmall)
                Text(
                    text = alert.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (hasTarget) {
                        AssistChip(
                            onClick = { onOpenTarget(alert.targetKind!!, alert.targetItemId!!) },
                            label = { Text("View in Library") },
                        )
                    }
                    alert.actionUrl?.let { url ->
                        AssistChip(
                            onClick = { openExternalUrl(context, url) },
                            label = { Text("Open Link") },
                            leadingIcon = {
                                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(14.dp))
                            },
                        )
                    }
                }
            }
        }
    }

    val authorsHeader: @Composable () -> Unit = {
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                text = "Followed Authors (${authors.size})",
                style = MaterialTheme.typography.titleMedium,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = authorName,
                    onValueChange = { authorName = it },
                    placeholder = { Text("Add author to track…") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = {
                        val name = authorName.trim()
                        if (name.isNotEmpty()) {
                            scope.launch {
                                val authorId = repository.addFollowedAuthor(name)
                                if (authorId > 0L && settings.hardcoverToken.isNotBlank()) {
                                    repository.seedFollowedAuthorLatestReleaseIfConfigured(authorId, settings.hardcoverToken)
                                }
                            }
                            authorName = ""
                        }
                    },
                    enabled = authorName.isNotBlank(),
                ) {
                    Icon(Icons.Filled.Add, contentDescription = "Add Author")
                }
            }
        }
    }

    val authorCard: @Composable (com.index.app.data.local.FollowedAuthorEntity) -> Unit = { author ->
        val bookCount = authorBookCounts[BooksViewModel.normalizeAuthorKey(author.name)] ?: 0
        ElevatedCard(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onOpenAuthorInBooks(author.name) },
            shape = RoundedCornerShape(12.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(author.name, style = MaterialTheme.typography.bodyLarge)
                    if (bookCount > 0) {
                        Text(
                            text = "$bookCount ${if (bookCount == 1) "book" else "books"} in library",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    author.latestKnownBookTitle?.let { latest ->
                        val date = author.latestKnownReleaseDate?.let { " ($it)" }.orEmpty()
                        Text(
                            text = "Latest: $latest$date",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                IconButton(onClick = { scope.launch { repository.deleteFollowedAuthor(author) } }) {
                    Icon(
                        imageVector = Icons.Filled.Delete,
                        contentDescription = "Remove author",
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        val useTwoPanes = maxWidth >= 840.dp
        if (useTwoPanes) {
            Row(
                modifier = Modifier
                    .widthIn(max = 1200.dp)
                    .fillMaxSize()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                LazyColumn(
                    modifier = Modifier
                        .weight(1.45f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item(key = "radar_control") { controlCard() }
                    if (allAlerts.isNotEmpty()) {
                        item(key = "alert_filters") { alertFiltersHeader() }
                        items(visibleAlerts, key = { "alert_${it.id}" }) { alert ->
                            alertCard(alert)
                        }
                    } else {
                        item(key = "alerts_empty") {
                            Text(
                                text = "No Radar alerts yet. Run a refresh to check Libby, streaming drops, and upcoming releases.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                            )
                        }
                    }
                }

                LazyColumn(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item(key = "authors_header") { authorsHeader() }
                    if (authors.isEmpty()) {
                        item(key = "authors_empty") {
                            Text(
                                text = "Follow authors to get notified when new books appear on Hardcover.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 4.dp, vertical = 8.dp),
                            )
                        }
                    } else {
                        items(authors, key = { "author_${it.id}" }) { author ->
                            authorCard(author)
                        }
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .widthIn(max = 720.dp)
                    .fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                item(key = "radar_control") { controlCard() }
                if (allAlerts.isNotEmpty()) {
                    item(key = "alert_filters") { alertFiltersHeader() }
                    items(visibleAlerts, key = { "alert_${it.id}" }) { alert ->
                        alertCard(alert)
                    }
                }
                item(key = "authors_header") {
                    Spacer(Modifier.height(4.dp))
                    authorsHeader()
                }
                items(authors, key = { "author_${it.id}" }) { author ->
                    authorCard(author)
                }
            }
        }
    }
}
