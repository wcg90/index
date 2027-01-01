package com.index.app.ui.settings

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.input.TextObfuscationMode
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.text.input.setTextAndPlaceCursorAtEnd
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.clickable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.index.app.data.ai.GeminiModelOption
import com.index.app.data.backup.SafBackupManager
import com.index.app.data.radar.RadarNotificationHelper
import com.index.app.domain.model.RadarFrequency
import com.index.app.domain.model.StreamingCatalog
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    viewModel: SettingsViewModel,
    onOpenGoogleTvBulkImport: () -> Unit,
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val settings = state.settings
    val context = LocalContext.current
    val activity = remember(context) { context.findActivity() }

    val tmdbState = rememberTextFieldState(settings.tmdbApiKey)
    val omdbState = rememberTextFieldState(settings.omdbApiKey)
    val hardcoverState = rememberTextFieldState(settings.hardcoverToken)
    var showTmdb by rememberSaveable { mutableStateOf(false) }
    var showOmdb by rememberSaveable { mutableStateOf(false) }
    var showHardcover by rememberSaveable { mutableStateOf(false) }
    var letterboxdUsername by rememberSaveable { mutableStateOf(settings.letterboxdUsername) }
    var newLibName by rememberSaveable { mutableStateOf("") }
    var newLibKey by rememberSaveable { mutableStateOf("") }
    var showExportDialog by rememberSaveable { mutableStateOf(false) }
    var includeApiKeysInExport by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(settings.tmdbApiKey) {
        if (tmdbState.text.toString() != settings.tmdbApiKey) {
            tmdbState.setTextAndPlaceCursorAtEnd(settings.tmdbApiKey)
        }
    }
    LaunchedEffect(settings.omdbApiKey) {
        if (omdbState.text.toString() != settings.omdbApiKey) {
            omdbState.setTextAndPlaceCursorAtEnd(settings.omdbApiKey)
        }
    }
    LaunchedEffect(settings.hardcoverToken) {
        if (hardcoverState.text.toString() != settings.hardcoverToken) {
            hardcoverState.setTextAndPlaceCursorAtEnd(settings.hardcoverToken)
        }
    }
    LaunchedEffect(settings.letterboxdUsername) {
        letterboxdUsername = settings.letterboxdUsername
    }

    val pendingConsentIntent by viewModel.pendingAuthConsentIntent.collectAsStateWithLifecycle()
    val driveConsentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        viewModel.onCloudSyncConsentResult(result.data, result.resultCode, activity)
    }

    LaunchedEffect(pendingConsentIntent) {
        val intentSender = pendingConsentIntent ?: return@LaunchedEffect
        viewModel.consumePendingAuthConsentIntent()
        driveConsentLauncher.launch(IntentSenderRequest.Builder(intentSender).build())
    }

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { _ ->
        viewModel.setRadarAlertsEnabled(true)
    }

    val goodreadsPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.importGoodreadsCsv(context, it) }
    }
    val letterboxdPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        uri?.let { viewModel.importLetterboxd(context, it) }
    }
    val letterboxdExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri ->
        uri?.let { viewModel.exportLetterboxdCsv(context, it) }
    }
    val backupExportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        uri?.let { viewModel.exportBackup(it, includeApiKeys = includeApiKeysInExport) }
        includeApiKeysInExport = false
    }
    val backupRestoreLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        uri?.let { viewModel.restoreBackup(it) }
    }
    val autoBackupTargetLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        uri?.let { viewModel.selectAutoBackupFile(it) }
    }

    val busyCard: @Composable () -> Unit = {
        ElevatedCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text(state.busyLabel ?: "Working…", style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
        }
    }

    val cloudSyncCard: @Composable () -> Unit = {
        // Cloud Sync (Google Drive appDataFolder)
        SettingsCard(title = "Cloud Sync (Google Drive)") {
            val accountLabel = settings.cloudSyncAccountEmail ?: "Not connected"
            Text(
                text = if (settings.isCloudSyncConnected) {
                    "Signed in as $accountLabel"
                } else {
                    "Keep books, movies, TV shows, followed authors, and portable settings in sync across devices using private Google Drive app data."
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (settings.isCloudSyncConnected) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Automatic Two-Way Sync", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "Sync on open, after edits, and every 6 hours",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = settings.cloudSyncEnabled,
                        onCheckedChange = viewModel::setCloudSyncEnabled,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text("Sync API keys & tokens", style = MaterialTheme.typography.titleSmall)
                        Text(
                            text = "Opt-in: share TMDB, OMDb, and Hardcover keys via Drive app data",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Switch(
                        checked = settings.cloudSyncApiKeysEnabled,
                        onCheckedChange = viewModel::setCloudSyncApiKeysEnabled,
                    )
                }

                if (settings.cloudSyncNeedsReauth) {
                    Button(
                        onClick = { viewModel.connectCloudSync(activity) },
                        enabled = !state.isBusy && !state.isCloudSyncing,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Reconnect Google Drive")
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Button(
                        onClick = viewModel::syncCloudNow,
                        enabled = !state.isBusy && !state.isCloudSyncing,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(if (state.isCloudSyncing) "Syncing…" else "Sync Now")
                    }
                    OutlinedButton(
                        onClick = viewModel::disconnectCloudSync,
                        enabled = !state.isBusy && !state.isCloudSyncing,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Disconnect")
                    }
                }

                val lastSyncedFormatted = settings.cloudSyncLastSyncedAt?.let { ts ->
                    Instant.ofEpochMilli(ts)
                        .atZone(ZoneId.systemDefault())
                        .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
                }
                val statusText = when {
                    state.isCloudSyncing -> "Syncing with Google Drive…"
                    settings.cloudSyncPendingPush && lastSyncedFormatted != null ->
                        "Local changes waiting to upload · Last synced: $lastSyncedFormatted"
                    settings.cloudSyncPendingPush -> "Local changes waiting to upload"
                    lastSyncedFormatted != null -> "Last synced: $lastSyncedFormatted"
                    else -> "Not synced yet"
                }
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                settings.cloudSyncLastSummary?.takeIf { it.isNotBlank() }?.let { summary ->
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                settings.cloudSyncLastError?.let { err ->
                    Text(
                        text = err,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }
            } else {
                Button(
                    onClick = { viewModel.connectCloudSync(activity) },
                    enabled = !state.isBusy,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("Connect Google Drive")
                }
            }
        }
    }

    val apiKeysCard: @Composable () -> Unit = {
        // API Keys & Integrations
        SettingsCard(title = "API Keys & Accounts") {
            OutlinedSecureTextField(
                state = tmdbState,
                label = { Text("TMDB API Key or Bearer Token") },
                textObfuscationMode = if (showTmdb) TextObfuscationMode.Visible else TextObfuscationMode.Hidden,
                trailingIcon = {
                    IconButton(onClick = { showTmdb = !showTmdb }) {
                        Icon(
                            imageVector = if (showTmdb) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                            contentDescription = if (showTmdb) "Hide key" else "Show key",
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedSecureTextField(
                state = omdbState,
                label = { Text("OMDb API Key (RT / IMDb / Metacritic)") },
                textObfuscationMode = if (showOmdb) TextObfuscationMode.Visible else TextObfuscationMode.Hidden,
                trailingIcon = {
                    IconButton(onClick = { showOmdb = !showOmdb }) {
                        Icon(
                            imageVector = if (showOmdb) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                            contentDescription = if (showOmdb) "Hide key" else "Show key",
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedSecureTextField(
                state = hardcoverState,
                label = { Text("Hardcover Personal Access Token") },
                textObfuscationMode = if (showHardcover) TextObfuscationMode.Visible else TextObfuscationMode.Hidden,
                trailingIcon = {
                    IconButton(onClick = { showHardcover = !showHardcover }) {
                        Icon(
                            imageVector = if (showHardcover) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                            contentDescription = if (showHardcover) "Hide token" else "Show token",
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = letterboxdUsername,
                onValueChange = { letterboxdUsername = it },
                label = { Text("Letterboxd Username (Public RSS Sync)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            Button(
                onClick = {
                    viewModel.saveApiKeys(
                        tmdbState.text.toString(),
                        omdbState.text.toString(),
                        hardcoverState.text.toString(),
                        letterboxdUsername,
                    )
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Save Keys & Username")
            }
        }
    }

    val liveSyncCard: @Composable () -> Unit = {
        // Live Sync Controls
        SettingsCard(title = "Live Sync & Radar") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = viewModel::syncHardcoverNow,
                    enabled = settings.hardcoverToken.isNotBlank() && !state.isBusy,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Sync Hardcover")
                }
                OutlinedButton(
                    onClick = viewModel::syncLetterboxdRssNow,
                    enabled = settings.letterboxdUsername.isNotBlank() && !state.isBusy,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Sync Letterboxd")
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = viewModel::refreshMissingWatchMetadata,
                    enabled = settings.tmdbApiKey.isNotBlank() && !state.isBusy,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Backfill TMDB/OMDb")
                }
                OutlinedButton(
                    onClick = viewModel::refreshMissingBookMetadata,
                    enabled = !state.isBusy,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Backfill Books")
                }
            }
            OutlinedButton(
                onClick = viewModel::checkLibbyForUpNext,
                enabled = !state.isBusy && settings.libbyLibraries.isNotEmpty(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Check Libby (${settings.libbyLibraries.size} libraries)")
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Hardcover Auto-Sync", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = "Push book edits & sync two-way during Radar",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = settings.hardcoverAutoSync,
                    enabled = settings.hardcoverToken.isNotBlank(),
                    onCheckedChange = viewModel::setHardcoverAutoSync,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Radar Frequency", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    RadarFrequency.entries.forEach { freq ->
                        FilterChip(
                            selected = settings.radarFrequency == freq,
                            onClick = { viewModel.setRadarFrequency(freq) },
                            label = { Text(freq.displayName) },
                        )
                    }
                }
            }
            settings.lastLetterboxdSyncAt?.let { ts ->
                val formatted = Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
                Text(
                    text = "Last Letterboxd RSS sync: $formatted",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Radar Notifications", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = "Grouped summary for Libby, streaming drops, and releases",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Switch(
                    checked = settings.radarAlertsEnabled,
                    onCheckedChange = { enabled ->
                        if (enabled && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                            !RadarNotificationHelper.hasNotificationPermission(context)
                        ) {
                            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                        } else {
                            viewModel.setRadarAlertsEnabled(enabled)
                        }
                    },
                )
            }
        }
    }

    val streamingCard: @Composable () -> Unit = {
        // Streaming Services
        SettingsCard(title = "US Streaming Subscriptions") {
            Text(
                text = "Used to filter availability badges and the \"My Services\" chip.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                StreamingCatalog.canonicalProviders.forEach { provider ->
                    FilterChip(
                        selected = provider.providerId in settings.selectedStreamingProviderIds,
                        onClick = { viewModel.toggleStreamingProvider(provider.providerId) },
                        label = { Text(provider.providerName) },
                    )
                }
            }
        }
    }

    val libbyCard: @Composable () -> Unit = {
        // OverDrive / Libby libraries (dynamic)
        SettingsCard(title = "Libby / OverDrive Libraries") {
            Text(
                text = "Configure any OverDrive library keys (from libbyapp.com/library/<key>).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (settings.libbyLibraries.isEmpty()) {
                Text(
                    text = "No libraries configured yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                settings.libbyLibraries.forEach { lib ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(lib.displayName, style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = "Key: ${lib.key}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = { viewModel.removeLibbyLibrary(lib.key) }) {
                            Icon(
                                imageVector = Icons.Filled.Delete,
                                contentDescription = "Remove ${lib.displayName}",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = newLibName,
                    onValueChange = { newLibName = it },
                    label = { Text("Display Name") },
                    singleLine = true,
                    modifier = Modifier.weight(1.3f),
                )
                OutlinedTextField(
                    value = newLibKey,
                    onValueChange = { newLibKey = it },
                    label = { Text("Key") },
                    singleLine = true,
                    modifier = Modifier.weight(1f),
                )
            }
            Button(
                onClick = {
                    viewModel.addLibbyLibrary(newLibName, newLibKey)
                    newLibName = ""
                    newLibKey = ""
                },
                enabled = newLibKey.isNotBlank(),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text("Add Library")
            }
        }
    }

    val importExportCard: @Composable () -> Unit = {
        // Imports & Exports
        SettingsCard(title = "Import & Export") {
            OutlinedButton(
                onClick = { goodreadsPicker.launch(arrayOf("text/csv", "text/*", "*/*")) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Import Goodreads CSV")
            }
            OutlinedButton(
                onClick = { letterboxdPicker.launch(arrayOf("application/zip", "text/csv", "*/*")) },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Import Letterboxd ZIP / CSV (Movies)")
            }
            OutlinedButton(
                onClick = { letterboxdExportLauncher.launch("index-letterboxd-${LocalDate.now()}.csv") },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Export Movies to Letterboxd CSV")
            }
            OutlinedButton(
                onClick = onOpenGoogleTvBulkImport,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Import Watchlist / CSV (Google TV & Sofa)")
            }
            OutlinedButton(
                onClick = viewModel::checkDuplicateBooks,
                enabled = !state.isBusy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Merge Duplicate Books")
            }
            OutlinedButton(
                onClick = viewModel::checkDuplicateWatchItems,
                enabled = !state.isBusy,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("Merge Duplicate Movies & TV")
            }
        }
    }

    val safBackupCard: @Composable () -> Unit = {
        // SAF JSON Backup & Auto-Backup
        SettingsCard(title = "Rolling SAF JSON Backups") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        includeApiKeysInExport = false
                        showExportDialog = true
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Export JSON")
                }
                OutlinedButton(
                    onClick = { backupRestoreLauncher.launch(arrayOf("application/json", "*/*")) },
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Restore JSON")
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Daily Auto-Backup", style = MaterialTheme.typography.titleSmall)
                    val targetName = settings.autoBackupDisplayName ?: "Not configured"
                    Text(targetName, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(
                    checked = settings.autoBackupEnabled && settings.hasAutoBackupTarget,
                    onCheckedChange = { enabled ->
                        if (enabled && !settings.hasAutoBackupTarget) {
                            autoBackupTargetLauncher.launch(SafBackupManager.DEFAULT_AUTO_BACKUP_FILENAME)
                        } else {
                            viewModel.toggleAutoBackup(enabled)
                        }
                    },
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (settings.hasAutoBackupTarget) {
                    Button(
                        onClick = viewModel::runAutoBackupNow,
                        enabled = !state.isBusy,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Back Up Now")
                    }
                }
                OutlinedButton(
                    onClick = {
                        autoBackupTargetLauncher.launch(SafBackupManager.DEFAULT_AUTO_BACKUP_FILENAME)
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Text(if (settings.hasAutoBackupTarget) "Change File" else "Choose Auto-Backup File")
                }
            }

            settings.lastAutoBackupAt?.let { ts ->
                val formatted = Instant.ofEpochMilli(ts).atZone(ZoneId.systemDefault())
                    .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
                Text(
                    text = "Last backup: $formatted",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            settings.lastAutoBackupError?.let { err ->
                Text(
                    text = err,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
        if (showExportDialog) {
            AlertDialog(
                onDismissRequest = { showExportDialog = false },
                title = { Text("Export JSON Backup") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = "Choose what to include in the exported JSON file.",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(
                                checked = includeApiKeysInExport,
                                onCheckedChange = { includeApiKeysInExport = it },
                            )
                            Text(
                                text = "Include API keys & tokens (plaintext)",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                        if (includeApiKeysInExport) {
                            Text(
                                text = "Warning: TMDB, OMDb, and Hardcover keys will be saved unencrypted. Keep this file private.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            showExportDialog = false
                            backupExportLauncher.launch(SafBackupManager.defaultManualExportFilename())
                        },
                    ) {
                        Text("Choose File")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showExportDialog = false }) {
                        Text("Cancel")
                    }
                },
            )
        }
    }

    val appearanceCard: @Composable () -> Unit = {
        // Appearance
        SettingsCard(title = "Appearance") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text("Dynamic Color", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = "Use Material You wallpaper colors on Android 12+",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Spacer(Modifier.width(8.dp))
                Switch(
                    checked = settings.useDynamicColor,
                    onCheckedChange = viewModel::setUseDynamicColor,
                )
            }
        }
    }

    val geminiCard: @Composable () -> Unit = {
        GeminiApiKeySettingsCard(
            hasKey = state.hasGeminiApiKey,
            selectedModel = settings.geminiModel,
            message = state.geminiKeyMessage,
            error = state.geminiKeyError,
            onSave = viewModel::saveGeminiApiKey,
            onClear = viewModel::clearGeminiApiKey,
            onSelectModel = viewModel::setGeminiModel,
            onClearCache = viewModel::clearAiCache,
        )
    }

    val feedbackCard: @Composable () -> Unit = {
        SettingsCard(title = "Feedback & Support") {
            FeedbackSupportContent(showHeaderTitle = false)
        }
    }

    BoxWithConstraints(
        modifier = Modifier.fillMaxSize(),
        contentAlignment = Alignment.TopCenter,
    ) {
        val useTwoColumns = maxWidth >= 840.dp
        val maxContentWidth = if (useTwoColumns) 1120.dp else 720.dp

        Column(
            modifier = Modifier
                .widthIn(max = maxContentWidth)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            if (state.isBusy) {
                busyCard()
            }

            if (useTwoColumns) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.Top,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        cloudSyncCard()
                        geminiCard()
                        liveSyncCard()
                        apiKeysCard()
                        appearanceCard()
                    }
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        streamingCard()
                        libbyCard()
                        importExportCard()
                        safBackupCard()
                        feedbackCard()
                    }
                }
            } else {
                cloudSyncCard()
                geminiCard()
                apiKeysCard()
                liveSyncCard()
                streamingCard()
                libbyCard()
                importExportCard()
                safBackupCard()
                appearanceCard()
                feedbackCard()
            }
        }
    }

    if (state.pendingDedupeMessage != null) {
        AlertDialog(
            onDismissRequest = viewModel::cancelMergeDuplicateBooks,
            title = { Text("Merge Duplicate Books?") },
            text = { Text(state.pendingDedupeMessage!!) },
            confirmButton = {
                TextButton(onClick = viewModel::confirmMergeDuplicateBooks) {
                    Text("Merge")
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::cancelMergeDuplicateBooks) {
                    Text("Cancel")
                }
            },
        )
    }

    if (state.pendingWatchDedupeMessage != null) {
        AlertDialog(
            onDismissRequest = viewModel::cancelMergeDuplicateWatchItems,
            title = { Text("Merge Duplicate Movies & TV?") },
            text = { Text(state.pendingWatchDedupeMessage!!) },
            confirmButton = {
                TextButton(onClick = viewModel::confirmMergeDuplicateWatchItems) {
                    Text("Merge")
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::cancelMergeDuplicateWatchItems) {
                    Text("Cancel")
                }
            },
        )
    }

    if (state.dialogTitle != null && state.dialogMessage != null) {
        AlertDialog(
            onDismissRequest = viewModel::dismissDialog,
            title = { Text(state.dialogTitle!!) },
            text = { Text(state.dialogMessage!!) },
            confirmButton = {
                TextButton(onClick = viewModel::dismissDialog) {
                    Text("OK")
                }
            },
        )
    }
}

@Composable
private fun GeminiApiKeySettingsCard(
    hasKey: Boolean,
    selectedModel: GeminiModelOption,
    message: String?,
    error: String?,
    onSave: (String) -> Unit,
    onClear: () -> Unit,
    onSelectModel: (GeminiModelOption) -> Unit,
    onClearCache: () -> Unit,
) {
    val keyState = rememberTextFieldState("")
    var showKey by rememberSaveable { mutableStateOf(false) }
    var showModelDialog by rememberSaveable { mutableStateOf(false) }

    SettingsCard(title = "Gemini AI (Optional)") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "Powers in-app Ask Gemini, Decide Tonight, Photo Capture, and spoiler-free Catch-Up Briefs (store=false). Encrypted with Android Keystore on this device and never included in backups or Drive sync.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
            )
            if (hasKey) {
                Spacer(Modifier.width(8.dp))
                Icon(
                    imageVector = Icons.Filled.CheckCircle,
                    contentDescription = "Gemini API key configured",
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }

        OutlinedSecureTextField(
            state = keyState,
            label = { Text("Gemini API Key") },
            placeholder = { Text(if (hasKey) "Enter new key to replace" else "AIza…") },
            textObfuscationMode = if (showKey) TextObfuscationMode.Visible else TextObfuscationMode.RevealLastTyped,
            trailingIcon = {
                IconButton(onClick = { showKey = !showKey }) {
                    Icon(
                        imageVector = if (showKey) Icons.Filled.VisibilityOff else Icons.Filled.Visibility,
                        contentDescription = if (showKey) "Hide API key" else "Show API key",
                    )
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Button(
                onClick = {
                    val value = keyState.text.toString()
                    onSave(value)
                    if (value.isNotBlank()) keyState.setTextAndPlaceCursorAtEnd("")
                },
                enabled = keyState.text.isNotBlank(),
            ) {
                Text(if (hasKey) "Replace Key" else "Save Key")
            }
            if (hasKey) {
                OutlinedButton(onClick = onClear) {
                    Text("Clear")
                }
            }
        }

        message?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
        }
        error?.let {
            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { showModelDialog = true }
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text("Gemini Model", style = MaterialTheme.typography.titleSmall)
                Text(
                    text = "${selectedModel.label} · ${selectedModel.subtitle}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Icon(
                imageVector = Icons.Filled.ChevronRight,
                contentDescription = "Choose Gemini model",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
        ) {
            TextButton(onClick = onClearCache) {
                Text("Clear AI cache")
            }
        }
    }

    if (showModelDialog) {
        AlertDialog(
            onDismissRequest = { showModelDialog = false },
            title = { Text("Gemini Model") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    GeminiModelOption.entries.forEach { option ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    onSelectModel(option)
                                    showModelDialog = false
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            RadioButton(
                                selected = selectedModel == option,
                                onClick = {
                                    onSelectModel(option)
                                    showModelDialog = false
                                },
                            )
                            Spacer(Modifier.width(8.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(option.label, style = MaterialTheme.typography.bodyMedium)
                                Text(
                                    text = option.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showModelDialog = false }) {
                    Text("Close")
                }
            },
        )
    }
}

@Composable
private fun SettingsCard(
    title: String,
    content: @Composable () -> Unit,
) {
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            content()
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
