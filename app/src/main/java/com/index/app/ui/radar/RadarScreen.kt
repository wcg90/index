package com.index.app.ui.radar

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.index.app.IndexAppContainer
import com.index.app.data.preferences.UserSettings
import com.index.app.data.radar.RadarNotificationHelper
import com.index.app.ui.watch.openExternalUrl
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
fun RadarScreen(
    container: IndexAppContainer,
    settings: UserSettings,
) {
    val repository = container.repository
    val authors by repository.observeFollowedAuthors().collectAsStateWithLifecycle(initialValue = emptyList())
    val alerts by repository.observeActiveRadarAlerts().collectAsStateWithLifecycle(initialValue = emptyList())
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    var authorName by remember { mutableStateOf("") }
    var isSyncing by remember { mutableStateOf(false) }
    var lastStatus by remember { mutableStateOf<String?>(null) }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ ->
        scope.launch {
            container.settingsRepository.setRadarAlertsEnabled(true)
            container.radarSyncScheduler.syncSchedule()
        }
    }

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        item {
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
                        if (alerts.isNotEmpty()) {
                            TextButton(onClick = { scope.launch { repository.clearRadarAlerts() } }) {
                                Text("Clear All")
                            }
                        }
                    }
                }
            }
        }

        if (alerts.isNotEmpty()) {
            item {
                Text("Alerts (${alerts.size})", style = MaterialTheme.typography.titleMedium)
            }
            items(alerts, key = { "alert_${it.id}" }) { alert ->
                ElevatedCard(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Surface(
                                color = MaterialTheme.colorScheme.primaryContainer,
                                shape = RoundedCornerShape(8.dp),
                            ) {
                                Text(
                                    text = alert.type.displayName,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                )
                            }
                            IconButton(
                                onClick = { scope.launch { repository.dismissRadarAlert(alert.id) } },
                                modifier = Modifier.size(28.dp),
                            ) {
                                Icon(Icons.Filled.Close, contentDescription = "Dismiss", modifier = Modifier.size(16.dp))
                            }
                        }
                        Text(alert.title, style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = alert.message,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        alert.actionUrl?.let { url ->
                            AssistChip(
                                onClick = { openExternalUrl(context, url) },
                                label = { Text("Open") },
                                leadingIcon = {
                                    Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(14.dp))
                                },
                            )
                        }
                    }
                }
            }
        }

        item {
            Spacer(Modifier.height(4.dp))
            Text(
                text = "Followed Authors (${authors.size})",
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(6.dp))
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
                            scope.launch { repository.addFollowedAuthor(name) }
                            authorName = ""
                        }
                    },
                    enabled = authorName.isNotBlank(),
                ) {
                    Icon(Icons.Filled.Add, contentDescription = "Add Author")
                }
            }
        }

        items(authors, key = { "author_${it.id}" }) { author ->
            ElevatedCard(
                modifier = Modifier.fillMaxWidth(),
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
    }
}
