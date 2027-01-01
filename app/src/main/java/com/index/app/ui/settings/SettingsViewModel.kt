package com.index.app.ui.settings

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.IntentSender
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.index.app.IndexAppContainer
import com.index.app.data.ai.GeminiAiRepository
import com.index.app.data.ai.GeminiApiKeyStore
import com.index.app.data.ai.GeminiModelOption
import com.index.app.data.backup.DailyAutoBackupScheduler
import com.index.app.data.backup.SafBackupManager
import com.index.app.data.importer.GoodreadsCsvParser
import com.index.app.data.importer.LetterboxdImportParser
import com.index.app.data.importer.SafFileReader
import com.index.app.data.preferences.SettingsRepository
import com.index.app.data.preferences.UserSettings
import com.index.app.data.radar.RadarSyncScheduler
import com.index.app.data.repository.IndexRepository
import com.index.app.data.sync.CloudConnectResult
import com.index.app.data.sync.CloudSyncManager
import com.index.app.data.sync.SyncOutcome
import com.index.app.data.sync.SyncReason
import com.index.app.domain.model.ConfiguredLibbyLibrary
import com.index.app.domain.model.RadarFrequency
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class SettingsUiState(
    val settings: UserSettings = UserSettings(),
    val isBusy: Boolean = false,
    val busyLabel: String? = null,
    val isCloudSyncing: Boolean = false,
    val dialogTitle: String? = null,
    val dialogMessage: String? = null,
    val pendingDedupeMessage: String? = null,
    val pendingWatchDedupeMessage: String? = null,
    val hasGeminiApiKey: Boolean = false,
    val geminiKeyMessage: String? = null,
    val geminiKeyError: String? = null,
)

class SettingsViewModel(
    private val settingsRepository: SettingsRepository,
    private val repository: IndexRepository,
    private val safBackupManager: SafBackupManager,
    private val dailyAutoBackupScheduler: DailyAutoBackupScheduler,
    private val radarSyncScheduler: RadarSyncScheduler,
    private val cloudSyncManager: CloudSyncManager,
    private val geminiApiKeyStore: GeminiApiKeyStore? = null,
    private val aiRepository: GeminiAiRepository? = null,
) : ViewModel() {

    private val isBusy = MutableStateFlow(false)
    private val busyLabel = MutableStateFlow<String?>(null)
    private val dialogTitle = MutableStateFlow<String?>(null)
    private val dialogMessage = MutableStateFlow<String?>(null)
    private val pendingDedupeMessage = MutableStateFlow<String?>(null)
    private val pendingWatchDedupeMessage = MutableStateFlow<String?>(null)
    private val geminiKeyMessage = MutableStateFlow<String?>(null)
    private val geminiKeyError = MutableStateFlow<String?>(null)
    private val fallbackHasGeminiKey = MutableStateFlow(false)
    private val _pendingAuthConsentIntent = MutableStateFlow<IntentSender?>(null)
    val pendingAuthConsentIntent: StateFlow<IntentSender?> = _pendingAuthConsentIntent.asStateFlow()

    private val geminiStateFlow = combine(
        geminiApiKeyStore?.hasKeyFlow ?: fallbackHasGeminiKey,
        geminiKeyMessage,
        geminiKeyError,
    ) { hasKey, msg, err -> Triple(hasKey, msg, err) }

    val uiState: StateFlow<SettingsUiState> = combine(
        settingsRepository.settingsFlow,
        combine(isBusy, cloudSyncManager.isSyncing) { b, c -> b to c },
        busyLabel,
        combine(dialogTitle, dialogMessage) { t, m -> t to m },
        combine(
            combine(pendingDedupeMessage, pendingWatchDedupeMessage) { b, w -> b to w },
            geminiStateFlow,
        ) { dedupe, gemini -> dedupe to gemini },
    ) { settings, busyPair, label, dialog, tail ->
        val dedupePair = tail.first
        val gemini = tail.second
        SettingsUiState(
            settings = settings,
            isBusy = busyPair.first,
            isCloudSyncing = busyPair.second,
            busyLabel = label,
            dialogTitle = dialog.first,
            dialogMessage = dialog.second,
            pendingDedupeMessage = dedupePair.first,
            pendingWatchDedupeMessage = dedupePair.second,
            hasGeminiApiKey = gemini.first,
            geminiKeyMessage = gemini.second,
            geminiKeyError = gemini.third,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), SettingsUiState())

    fun dismissDialog() {
        dialogTitle.value = null
        dialogMessage.value = null
    }

    // --- Cloud Sync (Google Drive appDataFolder) ---

    fun connectCloudSync(activity: Activity? = null) {
        viewModelScope.launch {
            setBusy(true, "Connecting Google Drive…")
            when (val result = cloudSyncManager.connectInteractive(activity)) {
                is CloudConnectResult.NeedsConsent -> {
                    _pendingAuthConsentIntent.value = result.pendingIntent.intentSender
                }
                is CloudConnectResult.Connected -> {
                    showConnectOutcome(result.accountEmail, result.syncOutcome)
                }
                is CloudConnectResult.Error -> {
                    showDialog("Google Drive Connection Failed", result.message)
                }
            }
            setBusy(false, null)
        }
    }

    fun consumePendingAuthConsentIntent() {
        _pendingAuthConsentIntent.value = null
    }

    fun onCloudSyncConsentResult(data: Intent?, resultCode: Int, activity: Activity? = null) {
        viewModelScope.launch {
            setBusy(true, "Completing Google Drive sync…")
            when (val result = cloudSyncManager.completeInteractiveConnect(data, resultCode, activity)) {
                is CloudConnectResult.NeedsConsent -> {
                    _pendingAuthConsentIntent.value = result.pendingIntent.intentSender
                }
                is CloudConnectResult.Connected -> {
                    showConnectOutcome(result.accountEmail, result.syncOutcome)
                }
                is CloudConnectResult.Error -> {
                    showDialog("Google Drive Authorization Failed", result.message)
                }
            }
            setBusy(false, null)
        }
    }

    fun setCloudSyncEnabled(enabled: Boolean) {
        viewModelScope.launch {
            cloudSyncManager.setSyncEnabled(enabled)
        }
    }

    fun setCloudSyncApiKeysEnabled(enabled: Boolean) {
        viewModelScope.launch {
            cloudSyncManager.setSyncApiKeysEnabled(enabled)
        }
    }

    fun syncCloudNow() {
        viewModelScope.launch {
            setBusy(true, "Syncing with Google Drive…")
            when (val outcome = cloudSyncManager.syncNow(SyncReason.MANUAL)) {
                is SyncOutcome.Success -> showDialog("Cloud Sync Complete", outcome.message)
                is SyncOutcome.Skipped -> showDialog("Cloud Sync", outcome.reason)
                is SyncOutcome.NeedsReauth -> {
                    showDialog("Reconnect Required", outcome.message)
                }
                is SyncOutcome.RetryableError -> {
                    showDialog("Cloud Sync Failed", outcome.message)
                }
            }
            setBusy(false, null)
        }
    }

    fun disconnectCloudSync() {
        viewModelScope.launch {
            setBusy(true, "Disconnecting Google Drive…")
            cloudSyncManager.disconnect()
            setBusy(false, null)
            showDialog("Disconnected", "Google Drive sync disabled. Local data remains on this device.")
        }
    }

    private fun showConnectOutcome(email: String, outcome: SyncOutcome) {
        val detail = when (outcome) {
            is SyncOutcome.Success -> outcome.message
            is SyncOutcome.NeedsReauth -> outcome.message
            is SyncOutcome.RetryableError -> "Connected, but initial sync will retry: ${outcome.message}"
            is SyncOutcome.Skipped -> outcome.reason
        }
        showDialog("Google Drive Connected", "Account: $email\n$detail")
    }

    fun checkDuplicateBooks() {
        viewModelScope.launch {
            val preview = repository.previewDuplicateBooks()
            if (preview.duplicateRowCount == 0) {
                showDialog("No Duplicates Found", "Your Books library is already clean.")
            } else {
                pendingDedupeMessage.value =
                    "Found ${preview.duplicateRowCount} duplicate book entr" +
                        "${if (preview.duplicateRowCount == 1) "y" else "ies"} across " +
                        "${preview.groupCount} title${if (preview.groupCount == 1) "" else "s"}. " +
                        "Merge them now? Ratings, covers, ISBNs, Hardcover links, Libby status, and notes will be preserved."
            }
        }
    }

    fun cancelMergeDuplicateBooks() {
        pendingDedupeMessage.value = null
    }

    fun confirmMergeDuplicateBooks() {
        viewModelScope.launch {
            pendingDedupeMessage.value = null
            setBusy(true, "Merging duplicate books…")
            runCatching {
                repository.mergeDuplicateBooks()
            }.fold(
                onSuccess = { summary ->
                    val extra = if (summary.authorsNormalized > 0) {
                        " Normalized spacing on ${summary.authorsNormalized} author name(s)."
                    } else ""
                    showDialog(
                        "Books Merged",
                        "Merged ${summary.groupsMerged} title(s) and removed ${summary.rowsRemoved} duplicate row(s).$extra",
                    )
                },
                onFailure = { err ->
                    showDialog("Merge Failed", err.message ?: "Unknown error")
                },
            )
            setBusy(false, null)
        }
    }

    fun checkDuplicateWatchItems() {
        viewModelScope.launch {
            val preview = repository.previewDuplicateWatchItems()
            if (preview.duplicateRowCount == 0) {
                showDialog("No Duplicates Found", "Your Movies & TV library is already clean.")
            } else {
                pendingWatchDedupeMessage.value =
                    "Found ${preview.duplicateRowCount} duplicate entr" +
                        "${if (preview.duplicateRowCount == 1) "y" else "ies"} across " +
                        "${preview.groupCount} title${if (preview.groupCount == 1) "" else "s"}. " +
                        "Merge them now? Movies and TV are kept separate, and ratings, posters, episode progress, tags, and notes will be preserved."
            }
        }
    }

    fun cancelMergeDuplicateWatchItems() {
        pendingWatchDedupeMessage.value = null
    }

    fun confirmMergeDuplicateWatchItems() {
        viewModelScope.launch {
            pendingWatchDedupeMessage.value = null
            setBusy(true, "Merging duplicate movies & TV…")
            runCatching {
                repository.mergeDuplicateWatchItems()
            }.fold(
                onSuccess = { summary ->
                    showDialog(
                        "Movies & TV Merged",
                        "Merged ${summary.groupsMerged} title(s) and removed ${summary.rowsRemoved} duplicate row(s).",
                    )
                },
                onFailure = { err ->
                    showDialog("Merge Failed", err.message ?: "Unknown error")
                },
            )
            setBusy(false, null)
        }
    }

    fun saveApiKeys(tmdb: String, omdb: String, hardcover: String, letterboxdUsername: String) {
        viewModelScope.launch {
            settingsRepository.setTmdbApiKey(tmdb)
            settingsRepository.setOmdbApiKey(omdb)
            settingsRepository.setHardcoverToken(hardcover)
            settingsRepository.setLetterboxdUsername(letterboxdUsername)
            radarSyncScheduler.syncSchedule()
            showDialog("Saved", "API keys and Letterboxd username saved locally.")
        }
    }

    fun syncHardcoverNow() {
        viewModelScope.launch {
            setBusy(true, "Syncing with Hardcover…")
            val settings = settingsRepository.getSnapshot()
            repository.syncHardcoverTwoWay(settings.hardcoverToken).fold(
                onSuccess = { msg -> showDialog("Hardcover Sync", msg) },
                onFailure = { err -> showDialog("Hardcover Sync Failed", err.message ?: "Unknown error") },
            )
            setBusy(false, null)
        }
    }

    fun syncLetterboxdRssNow() {
        viewModelScope.launch {
            setBusy(true, "Syncing Letterboxd RSS…")
            val settings = settingsRepository.getSnapshot()
            if (settings.letterboxdUsername.isBlank()) {
                setBusy(false, null)
                showDialog("Username Required", "Save your Letterboxd username first.")
                return@launch
            }
            repository.syncLetterboxdRss(
                username = settings.letterboxdUsername,
                tmdbApiKey = settings.tmdbApiKey,
                omdbApiKey = settings.omdbApiKey,
            ).fold(
                onSuccess = { summary ->
                    settingsRepository.recordLetterboxdSyncTimestamp(System.currentTimeMillis())
                    showDialog(
                        "Letterboxd RSS Synced",
                        "Parsed ${summary.entriesParsed} films: ${summary.importedCount} added, " +
                            "${summary.updatedCount} updated, ${summary.unchangedCount} unchanged.",
                    )
                },
                onFailure = { err ->
                    showDialog("Letterboxd RSS Failed", err.message ?: "Unknown error")
                },
            )
            setBusy(false, null)
        }
    }

    fun setRadarAlertsEnabled(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setRadarAlertsEnabled(enabled)
            radarSyncScheduler.syncSchedule()
        }
    }

    fun setHardcoverAutoSync(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setHardcoverAutoSync(enabled)
            radarSyncScheduler.syncSchedule()
        }
    }

    fun setRadarFrequency(frequency: RadarFrequency) {
        viewModelScope.launch {
            settingsRepository.setRadarFrequency(frequency)
            radarSyncScheduler.syncSchedule()
        }
    }

    fun addLibbyLibrary(displayName: String, key: String) {
        viewModelScope.launch {
            val cleanKey = key.trim().lowercase()
            if (cleanKey.isEmpty()) return@launch
            val cleanName = displayName.trim().ifBlank { cleanKey.uppercase() }
            val current = settingsRepository.getSnapshot().libbyLibraries
            val updated = current.filterNot { it.key.equals(cleanKey, ignoreCase = true) } +
                ConfiguredLibbyLibrary(key = cleanKey, displayName = cleanName)
            settingsRepository.setLibbyLibraries(updated)
        }
    }

    fun removeLibbyLibrary(key: String) {
        viewModelScope.launch {
            val current = settingsRepository.getSnapshot().libbyLibraries
            settingsRepository.setLibbyLibraries(current.filterNot { it.key.equals(key, ignoreCase = true) })
        }
    }

    fun refreshMissingBookMetadata() {
        viewModelScope.launch {
            setBusy(true, "Refreshing missing book metadata…")
            val settings = settingsRepository.getSnapshot()
            repository.refreshMissingBookMetadata(
                hardcoverToken = settings.hardcoverToken,
                onProgress = { cur, total ->
                    busyLabel.value = "Refreshing books ($cur/$total)…"
                },
            ).fold(
                onSuccess = { summary ->
                    val msg = if (summary.checked == 0) {
                        "All books already have metadata."
                    } else {
                        "Updated ${summary.updated} of ${summary.checked} book(s)" +
                            if (summary.failed > 0) " (${summary.failed} failed)." else "."
                    }
                    showDialog("Book Metadata Refresh", msg)
                },
                onFailure = { err ->
                    showDialog("Book Metadata Refresh Failed", err.message ?: "Unknown error")
                },
            )
            setBusy(false, null)
        }
    }

    fun saveLibraryKeys(pinesKey: String, fultonKey: String) {
        viewModelScope.launch {
            settingsRepository.setLibbyPinesKey(pinesKey)
            settingsRepository.setLibbyFultonKey(fultonKey)
            showDialog("Saved", "OverDrive / Libby library keys updated.")
        }
    }

    fun toggleStreamingProvider(providerId: Int) {
        viewModelScope.launch {
            val current = settingsRepository.getSnapshot().selectedStreamingProviderIds
            val updated = if (providerId in current) current - providerId else current + providerId
            settingsRepository.setSelectedStreamingProviderIds(updated)
        }
    }

    fun setUseDynamicColor(enabled: Boolean) {
        viewModelScope.launch { settingsRepository.setUseDynamicColor(enabled) }
    }

    fun importGoodreadsCsv(context: Context, uri: Uri) {
        viewModelScope.launch {
            setBusy(true, "Importing Goodreads CSV…")
            runCatching {
                val csv = SafFileReader.readText(context, uri).getOrThrow()
                val parsed = GoodreadsCsvParser.parse(csv)
                repository.importBooks(parsed, "Goodreads")
            }.fold(
                onSuccess = { showDialog("Goodreads Import Complete", it.toDisplayMessage()) },
                onFailure = { showDialog("Goodreads Import Failed", it.message ?: "Unknown error") },
            )
            setBusy(false, null)
        }
    }

    fun importLetterboxd(context: Context, uri: Uri) {
        viewModelScope.launch {
            setBusy(true, "Reading Letterboxd export…")
            runCatching {
                val fileName = safBackupManager.resolveDisplayName(uri)
                val bytes = SafFileReader.readBytes(context, uri).getOrThrow()
                val films = if (
                    fileName.endsWith(".zip", ignoreCase = true) ||
                    LetterboxdImportParser.isZipBytes(bytes)
                ) {
                    LetterboxdImportParser.parseZip(bytes.inputStream())
                } else {
                    LetterboxdImportParser.parseCsv(String(bytes, Charsets.UTF_8), fileName)
                }

                val settings = settingsRepository.getSnapshot()
                repository.importLetterboxd(
                    films = films,
                    tmdbApiKey = settings.tmdbApiKey,
                    omdbApiKey = settings.omdbApiKey,
                    onProgress = { cur, total ->
                        busyLabel.value = if (settings.tmdbApiKey.isNotBlank()) {
                            "Matching Letterboxd films ($cur/$total)…"
                        } else {
                            "Importing Letterboxd films ($cur/$total)…"
                        }
                    },
                )
            }.fold(
                onSuccess = { showDialog("Letterboxd Import Complete", it.toDisplayMessage()) },
                onFailure = { showDialog("Letterboxd Import Failed", it.message ?: "Unknown error") },
            )
            setBusy(false, null)
        }
    }

    fun exportLetterboxdCsv(context: Context, uri: Uri) {
        viewModelScope.launch {
            setBusy(true, "Exporting Letterboxd CSV…")
            repository.exportLetterboxdCsvToUri(context, uri).fold(
                onSuccess = { count ->
                    showDialog("Letterboxd Export Complete", "Exported $count watched movies to CSV.")
                },
                onFailure = { err ->
                    showDialog("Export Failed", err.message ?: "Unknown error")
                },
            )
            setBusy(false, null)
        }
    }

    fun exportBackup(uri: Uri, includeApiKeys: Boolean = false) {
        viewModelScope.launch {
            setBusy(true, "Exporting backup JSON…")
            safBackupManager.exportToUri(uri, includeApiKeys = includeApiKeys).fold(
                onSuccess = { result ->
                    settingsRepository.recordAutoBackupSuccess(System.currentTimeMillis())
                    val keyNote = if (includeApiKeys) " (including API keys & tokens)" else " (API keys & tokens omitted)"
                    showDialog("Backup Exported", "Saved ${result.totalItems} items to backup JSON$keyNote.")
                },
                onFailure = { err ->
                    showDialog("Backup Failed", err.message ?: "Unknown error")
                },
            )
            setBusy(false, null)
        }
    }

    fun restoreBackup(uri: Uri) {
        viewModelScope.launch {
            setBusy(true, "Restoring backup JSON…")
            safBackupManager.restoreFromUri(uri).fold(
                onSuccess = { summary ->
                    showDialog(
                        "Restore Complete",
                        "Restored ${summary.restoredBooks} books, ${summary.restoredWatchItems} movies/TV, " +
                            "${summary.restoredAuthors} authors (${summary.skippedCount} skipped).",
                    )
                },
                onFailure = { err ->
                    showDialog("Restore Failed", err.message ?: "Unknown error")
                },
            )
            setBusy(false, null)
        }
    }

    fun selectAutoBackupFile(uri: Uri) {
        viewModelScope.launch {
            setBusy(true, "Setting up auto-backup…")
            val persisted = safBackupManager.persistSafUriPermission(uri)
            val name = safBackupManager.resolveDisplayName(uri)
            if (persisted) {
                settingsRepository.setAutoBackupTarget(uri.toString(), name, enable = true)
                dailyAutoBackupScheduler.syncSchedule()
                safBackupManager.exportToUri(uri).fold(
                    onSuccess = { result ->
                        settingsRepository.recordAutoBackupSuccess(System.currentTimeMillis())
                        showDialog(
                            "Auto-Backup Enabled",
                            "Backed up ${result.totalItems} items to $name now. Daily auto-backups are scheduled.",
                        )
                    },
                    onFailure = { err ->
                        val msg = err.message ?: "Unknown error"
                        settingsRepository.recordAutoBackupError(msg)
                        showDialog("Auto-Backup Enabled", "File saved, but initial write failed: $msg")
                    },
                )
            } else {
                showDialog("Permission Required", "Could not persist write access for $name.")
            }
            setBusy(false, null)
        }
    }

    fun runAutoBackupNow() {
        viewModelScope.launch {
            val settings = settingsRepository.getSnapshot()
            val uriString = settings.autoBackupUri
            if (uriString.isNullOrBlank()) {
                showDialog("No Backup File", "Choose an auto-backup file first.")
                return@launch
            }
            if (!safBackupManager.hasPersistedWritePermission(uriString)) {
                showDialog("Permission Expired", "Re-select your auto-backup file to restore write access.")
                return@launch
            }
            setBusy(true, "Backing up now…")
            val name = settings.autoBackupDisplayName ?: SafBackupManager.DEFAULT_AUTO_BACKUP_FILENAME
            safBackupManager.exportToUri(Uri.parse(uriString)).fold(
                onSuccess = { result ->
                    settingsRepository.recordAutoBackupSuccess(System.currentTimeMillis())
                    showDialog("Backup Complete", "Saved ${result.totalItems} items to $name.")
                },
                onFailure = { err ->
                    val msg = err.message ?: "Unknown error"
                    settingsRepository.recordAutoBackupError(msg)
                    showDialog("Backup Failed", msg)
                },
            )
            setBusy(false, null)
        }
    }

    fun refreshMissingWatchMetadata() {
        viewModelScope.launch {
            val settings = settingsRepository.getSnapshot()
            if (settings.tmdbApiKey.isBlank()) {
                showDialog("TMDB Key Required", "Save your TMDB API key first.")
                return@launch
            }
            setBusy(true, "Refreshing missing movie & TV metadata…")
            repository.refreshMissingWatchMetadata(
                mediaType = null,
                tmdbApiKey = settings.tmdbApiKey,
                omdbApiKey = settings.omdbApiKey,
                onProgress = { cur, total ->
                    busyLabel.value = "Refreshing metadata ($cur/$total)…"
                },
            ).fold(
                onSuccess = { summary ->
                    val msg = if (summary.checked == 0) {
                        "All movies & TV shows already have metadata."
                    } else {
                        "Updated ${summary.updated} of ${summary.checked} titles" +
                            if (summary.failed > 0) " (${summary.failed} failed)." else "."
                    }
                    showDialog("Metadata Refresh Complete", msg)
                },
                onFailure = { err ->
                    showDialog("Metadata Refresh Failed", err.message ?: "Unknown error")
                },
            )
            setBusy(false, null)
        }
    }

    fun checkLibbyForUpNext() {
        viewModelScope.launch {
            setBusy(true, "Checking Libby for Reading & Up Next…")
            val settings = settingsRepository.getSnapshot()
            val summary = repository.checkLibbyForActiveBooks(
                libraries = settings.libbyLibraries,
                force = false,
                onProgress = { cur, total ->
                    busyLabel.value = "Checking Libby ($cur/$total)…"
                },
            )
            val msg = if (summary.checked == 0) {
                "No Reading or Up Next books to check."
            } else {
                "Checked ${summary.checked} book(s): ${summary.highlighted} available now" +
                    if (summary.failed > 0) " (${summary.failed} failed)." else "."
            }
            showDialog("Libby Check Complete", msg)
            setBusy(false, null)
        }
    }

    fun toggleAutoBackup(enabled: Boolean) {
        viewModelScope.launch {
            settingsRepository.setAutoBackupEnabled(enabled)
            dailyAutoBackupScheduler.syncSchedule()
        }
    }

    fun saveGeminiApiKey(rawKey: String) {
        val store = geminiApiKeyStore ?: return
        val trimmed = rawKey.trim()
        if (trimmed.isEmpty()) {
            geminiKeyError.value = "Enter a valid Gemini API key."
            geminiKeyMessage.value = null
            return
        }
        val ok = store.saveKey(trimmed)
        if (ok) {
            geminiKeyError.value = null
            geminiKeyMessage.value = "Saved encrypted on this device."
        } else {
            geminiKeyMessage.value = null
            geminiKeyError.value = "Could not store key in Android Keystore."
        }
    }

    fun clearGeminiApiKey() {
        geminiApiKeyStore?.clearKey()
        geminiKeyError.value = null
        geminiKeyMessage.value = "Gemini API key removed."
    }

    fun setGeminiModel(model: GeminiModelOption) {
        viewModelScope.launch {
            settingsRepository.setGeminiModel(model)
        }
    }

    fun clearAiCache() {
        viewModelScope.launch {
            aiRepository?.clearAllCache()
            geminiKeyError.value = null
            geminiKeyMessage.value = "Local AI cache cleared."
        }
    }

    private fun setBusy(busy: Boolean, label: String?) {
        isBusy.value = busy
        busyLabel.value = label
    }

    private fun showDialog(title: String, message: String) {
        dialogTitle.value = title
        dialogMessage.value = message
    }

    companion object {
        fun factory(container: IndexAppContainer): ViewModelProvider.Factory =
            object : ViewModelProvider.Factory {
                @Suppress("UNCHECKED_CAST")
                override fun <T : ViewModel> create(modelClass: Class<T>): T = SettingsViewModel(
                    settingsRepository = container.settingsRepository,
                    repository = container.repository,
                    safBackupManager = container.safBackupManager,
                    dailyAutoBackupScheduler = container.dailyAutoBackupScheduler,
                    radarSyncScheduler = container.radarSyncScheduler,
                    cloudSyncManager = container.cloudSyncManager,
                    geminiApiKeyStore = container.geminiApiKeyStore,
                    aiRepository = container.aiRepository,
                ) as T
            }
    }
}
