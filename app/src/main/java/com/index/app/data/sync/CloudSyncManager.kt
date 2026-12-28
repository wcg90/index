package com.index.app.data.sync

import android.app.Activity
import android.app.PendingIntent
import android.content.Intent
import com.index.app.data.preferences.SettingsRepository
import com.index.app.data.preferences.UserSettings
import com.index.app.data.repository.IndexRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.concurrent.atomic.AtomicLong

enum class SyncReason {
    MANUAL,
    FOREGROUND,
    DEBOUNCED_EDIT,
    BACKGROUND,
    INITIAL_CONNECT,
    SETTINGS_CHANGE,
}

sealed class SyncOutcome {
    data class Success(
        val localChanged: Boolean,
        val remoteChanged: Boolean,
        val message: String,
    ) : SyncOutcome()

    data class Skipped(val reason: String) : SyncOutcome()
    data class NeedsReauth(val message: String) : SyncOutcome()
    data class RetryableError(val message: String) : SyncOutcome()
}

sealed class CloudConnectResult {
    data class Connected(
        val accountEmail: String,
        val syncOutcome: SyncOutcome,
    ) : CloudConnectResult()

    data class NeedsConsent(val pendingIntent: PendingIntent) : CloudConnectResult()
    data class Error(val message: String) : CloudConnectResult()
}

interface CloudSyncLocalStore {
    suspend fun getSettings(): UserSettings
    suspend fun buildLocalSnapshot(): CloudSyncSnapshot
    suspend fun applyMergedLocal(
        mergeResult: CloudSyncMergeResult,
        applyApiKeys: Boolean,
        tombstoneCutoffEpochMs: Long,
    )
    suspend fun setCloudSyncConnected(email: String, enabled: Boolean)
    suspend fun setCloudSyncEnabled(enabled: Boolean)
    suspend fun setCloudSyncApiKeysEnabled(enabled: Boolean)
    suspend fun disconnectCloudSync()
    suspend fun markCloudSyncPendingPush(pending: Boolean)
    suspend fun recordCloudSyncSuccess(
        timestampMillis: Long,
        remoteFileId: String?,
        headRevisionId: String?,
        summary: String? = null,
    )
    suspend fun recordCloudSyncError(message: String, needsReauth: Boolean)
}

class IndexCloudSyncLocalStore(
    private val repository: IndexRepository,
    private val settingsRepository: SettingsRepository,
) : CloudSyncLocalStore {

    override suspend fun getSettings(): UserSettings = settingsRepository.getSnapshot()

    override suspend fun buildLocalSnapshot(): CloudSyncSnapshot {
        val deviceId = settingsRepository.getOrCreateDeviceId()
        val books = repository.getSyncBooksIncludingDeleted().map { it.toSyncBook() }
        val watchItems = repository.getSyncWatchItemsIncludingDeleted().map { it.toSyncWatchItem() }
        val authors = repository.getSyncAuthorsIncludingDeleted().map { it.toSyncAuthor() }
        val prefs = settingsRepository.getPortableSyncPreferences()
        return CloudSyncSnapshot(
            schemaVersion = CloudSyncSnapshot.CURRENT_SCHEMA_VERSION,
            app = "Index",
            deviceId = deviceId,
            updatedAtEpochMs = System.currentTimeMillis(),
            books = books,
            watchItems = watchItems,
            followedAuthors = authors,
            preferences = prefs,
        )
    }

    override suspend fun applyMergedLocal(
        mergeResult: CloudSyncMergeResult,
        applyApiKeys: Boolean,
        tombstoneCutoffEpochMs: Long,
    ) {
        val snapshot = mergeResult.mergedLocalSnapshot
        repository.applyMergedSyncState(
            books = snapshot.books.map { it.toEntity() },
            watchItems = snapshot.watchItems.mapNotNull { it.toEntityOrNull() },
            authors = snapshot.followedAuthors.map { it.toEntity() },
            replacedBookSyncIds = mergeResult.replacedBookSyncIds,
            replacedWatchSyncIds = mergeResult.replacedWatchSyncIds,
            replacedAuthorSyncIds = mergeResult.replacedAuthorSyncIds,
            tombstoneCutoffEpochMs = tombstoneCutoffEpochMs,
        )
        settingsRepository.applySyncedPortablePreferences(
            merged = snapshot.preferences,
            applyApiKeys = applyApiKeys,
        )
    }

    override suspend fun setCloudSyncConnected(email: String, enabled: Boolean) =
        settingsRepository.setCloudSyncConnected(email, enabled)

    override suspend fun setCloudSyncEnabled(enabled: Boolean) =
        settingsRepository.setCloudSyncEnabled(enabled)

    override suspend fun setCloudSyncApiKeysEnabled(enabled: Boolean) =
        settingsRepository.setCloudSyncApiKeysEnabled(enabled)

    override suspend fun disconnectCloudSync() = settingsRepository.disconnectCloudSync()

    override suspend fun markCloudSyncPendingPush(pending: Boolean) =
        settingsRepository.markCloudSyncPendingPush(pending)

    override suspend fun recordCloudSyncSuccess(
        timestampMillis: Long,
        remoteFileId: String?,
        headRevisionId: String?,
        summary: String?,
    ) = settingsRepository.recordCloudSyncSuccess(timestampMillis, remoteFileId, headRevisionId, summary)

    override suspend fun recordCloudSyncError(message: String, needsReauth: Boolean) =
        settingsRepository.recordCloudSyncError(message, needsReauth)
}

class CloudSyncManager(
    private val localStore: CloudSyncLocalStore,
    private val authProvider: DriveAuthProvider,
    private val remoteStore: CloudSyncRemoteStore,
    private val scheduler: CloudSyncWorkScheduler,
    private val appScope: CoroutineScope,
    private val clock: () -> Long = System::currentTimeMillis,
    private val debounceDelayMs: Long = EDIT_DEBOUNCE_MS,
) {
    private val syncMutex = Mutex()
    private val localEditVersion = AtomicLong(0L)
    private var debounceJob: Job? = null

    private val _isSyncing = MutableStateFlow(false)
    val isSyncing: StateFlow<Boolean> = _isSyncing.asStateFlow()

    suspend fun syncPeriodicSchedule() {
        val settings = localStore.getSettings()
        scheduler.syncPeriodicSchedule(settings.cloudSyncEnabled && settings.isCloudSyncConnected)
    }

    suspend fun connectInteractive(activity: Activity? = null): CloudConnectResult {
        val existingEmail = localStore.getSettings().cloudSyncAccountEmail
        return when (val auth = authProvider.authorize(existingEmail, activity)) {
            is DriveAuthResult.NeedsConsent -> CloudConnectResult.NeedsConsent(auth.pendingIntent)
            is DriveAuthResult.Error -> CloudConnectResult.Error(auth.message)
            is DriveAuthResult.Authorized -> finalizeConnection(auth.accessToken, auth.accountEmail ?: existingEmail)
        }
    }

    suspend fun completeInteractiveConnect(
        intentData: Intent?,
        resultCode: Int = Activity.RESULT_OK,
        activity: Activity? = null,
    ): CloudConnectResult {
        val fallbackEmail = localStore.getSettings().cloudSyncAccountEmail
        return when (val auth = authProvider.handleConsentIntent(intentData, fallbackEmail, resultCode, activity)) {
            is DriveAuthResult.NeedsConsent -> CloudConnectResult.NeedsConsent(auth.pendingIntent)
            is DriveAuthResult.Error -> CloudConnectResult.Error(auth.message)
            is DriveAuthResult.Authorized -> finalizeConnection(auth.accessToken, auth.accountEmail ?: fallbackEmail)
        }
    }

    private suspend fun finalizeConnection(accessToken: String, email: String?): CloudConnectResult {
        val displayEmail = email?.takeIf { it.isNotBlank() } ?: "Google Account"
        localStore.setCloudSyncConnected(displayEmail, enabled = true)
        scheduler.syncPeriodicSchedule(enabled = true)
        val outcome = syncNow(SyncReason.INITIAL_CONNECT, preAuthorizedToken = accessToken)
        return CloudConnectResult.Connected(displayEmail, outcome)
    }

    suspend fun disconnect() {
        debounceJob?.cancel()
        debounceJob = null
        val email = localStore.getSettings().cloudSyncAccountEmail
        scheduler.syncPeriodicSchedule(enabled = false)
        scheduler.cancelPendingSync()
        authProvider.revokeAccess(email)
        localStore.disconnectCloudSync()
    }

    suspend fun setSyncEnabled(enabled: Boolean) {
        localStore.setCloudSyncEnabled(enabled)
        val settings = localStore.getSettings()
        scheduler.syncPeriodicSchedule(enabled && settings.isCloudSyncConnected)
        if (!enabled) {
            debounceJob?.cancel()
            debounceJob = null
            scheduler.cancelPendingSync()
        } else if (settings.isCloudSyncConnected) {
            appScope.launch { syncNow(SyncReason.SETTINGS_CHANGE) }
        }
    }

    suspend fun setSyncApiKeysEnabled(enabled: Boolean) {
        localStore.setCloudSyncApiKeysEnabled(enabled)
        val settings = localStore.getSettings()
        if (enabled && settings.cloudSyncEnabled && settings.isCloudSyncConnected) {
            appScope.launch { syncNow(SyncReason.SETTINGS_CHANGE) }
        }
    }

    fun onAppForeground() {
        appScope.launch {
            val settings = localStore.getSettings()
            if (!settings.cloudSyncEnabled || !settings.isCloudSyncConnected) return@launch
            val now = clock()
            val elapsed = now - (settings.cloudSyncLastSyncedAt ?: 0L)
            if (settings.cloudSyncPendingPush || elapsed >= FOREGROUND_THROTTLE_MS) {
                syncNow(SyncReason.FOREGROUND)
            }
        }
    }

    fun onLocalChange() {
        localEditVersion.incrementAndGet()
        appScope.launch {
            val settings = localStore.getSettings()
            if (!settings.cloudSyncEnabled || !settings.isCloudSyncConnected) return@launch
            localStore.markCloudSyncPendingPush(true)
            scheduler.enqueuePendingSync()
            debounceJob?.cancel()
            debounceJob = appScope.launch {
                delay(debounceDelayMs)
                syncNow(SyncReason.DEBOUNCED_EDIT)
            }
        }
    }

    suspend fun syncNow(
        reason: SyncReason,
        preAuthorizedToken: String? = null,
    ): SyncOutcome = syncMutex.withLock {
        val settings = localStore.getSettings()
        if (!settings.isCloudSyncConnected) {
            return@withLock SyncOutcome.Skipped("Google Drive is not connected.")
        }
        val allowWhenDisabled = reason == SyncReason.MANUAL || reason == SyncReason.INITIAL_CONNECT
        if (!settings.cloudSyncEnabled && !allowWhenDisabled) {
            return@withLock SyncOutcome.Skipped("Cloud sync is paused.")
        }

        _isSyncing.value = true
        try {
            val accessToken = preAuthorizedToken ?: when (val auth = authProvider.authorize(settings.cloudSyncAccountEmail)) {
                is DriveAuthResult.Authorized -> auth.accessToken
                is DriveAuthResult.NeedsConsent -> {
                    val msg = "Reconnect Google Drive to resume sync."
                    localStore.recordCloudSyncError(msg, needsReauth = true)
                    return@withLock SyncOutcome.NeedsReauth(msg)
                }
                is DriveAuthResult.Error -> {
                    localStore.recordCloudSyncError(auth.message, needsReauth = auth.needsReauth)
                    return@withLock if (auth.needsReauth) {
                        SyncOutcome.NeedsReauth(auth.message)
                    } else {
                        SyncOutcome.RetryableError(auth.message)
                    }
                }
            }

            var cachedFileId = settings.cloudSyncRemoteFileId
            var attempts = 0
            var everUploaded = false
            while (attempts < MAX_CONFLICT_RETRIES) {
                attempts++
                val now = clock()

                val remoteFile = when (val fetch = remoteStore.fetchSnapshot(accessToken, cachedFileId)) {
                    is RemoteFetchResult.Found -> {
                        cachedFileId = fetch.file.fileId
                        fetch.file
                    }
                    RemoteFetchResult.NotFound -> {
                        cachedFileId = null
                        null
                    }
                    is RemoteFetchResult.AuthError -> {
                        localStore.recordCloudSyncError(fetch.message, needsReauth = true)
                        return@withLock SyncOutcome.NeedsReauth(fetch.message)
                    }
                    is RemoteFetchResult.NetworkError -> {
                        localStore.markCloudSyncPendingPush(true)
                        localStore.recordCloudSyncError(fetch.message, needsReauth = false)
                        scheduler.enqueuePendingSync()
                        return@withLock SyncOutcome.RetryableError(fetch.message)
                    }
                }

                val editVersionBeforeSnapshot = localEditVersion.get()
                val localSnapshot = localStore.buildLocalSnapshot()
                val mergeResult = CloudSyncMergeEngine.merge(
                    local = localSnapshot,
                    remote = remoteFile?.snapshot,
                    syncApiKeys = settings.cloudSyncApiKeysEnabled,
                    nowEpochMs = now,
                )

                var finalFileId = remoteFile?.fileId
                var finalHeadRev = remoteFile?.headRevisionId

                if (mergeResult.remoteChanged || remoteFile == null) {
                    when (
                        val upload = remoteStore.uploadSnapshot(
                            accessToken = accessToken,
                            snapshot = mergeResult.mergedRemoteSnapshot,
                            existingFileId = remoteFile?.fileId,
                            expectedHeadRevisionId = remoteFile?.headRevisionId,
                        )
                    ) {
                        is RemoteUploadResult.Success -> {
                            finalFileId = upload.fileId
                            finalHeadRev = upload.headRevisionId
                            cachedFileId = upload.fileId
                            everUploaded = true
                        }
                        is RemoteUploadResult.Conflict -> {
                            // Another device wrote concurrently; re-fetch and re-merge.
                            continue
                        }
                        is RemoteUploadResult.AuthError -> {
                            localStore.recordCloudSyncError(upload.message, needsReauth = true)
                            return@withLock SyncOutcome.NeedsReauth(upload.message)
                        }
                        is RemoteUploadResult.NetworkError -> {
                            localStore.markCloudSyncPendingPush(true)
                            localStore.recordCloudSyncError(upload.message, needsReauth = false)
                            scheduler.enqueuePendingSync()
                            return@withLock SyncOutcome.RetryableError(upload.message)
                        }
                    }
                }

                val editedBeforeApply = localEditVersion.get() != editVersionBeforeSnapshot
                if (editedBeforeApply && mergeResult.localChanged) {
                    if (attempts < MAX_CONFLICT_RETRIES) {
                        continue
                    }
                    val deferMsg = "Local changes occurred during sync; retrying shortly."
                    localStore.markCloudSyncPendingPush(true)
                    localStore.recordCloudSyncError(deferMsg, needsReauth = false)
                    scheduler.enqueuePendingSync()
                    return@withLock SyncOutcome.RetryableError(deferMsg)
                }

                if (mergeResult.localChanged) {
                    localStore.applyMergedLocal(
                        mergeResult = mergeResult,
                        applyApiKeys = settings.cloudSyncApiKeysEnabled,
                        tombstoneCutoffEpochMs = now - CloudSyncMergeEngine.TOMBSTONE_RETENTION_MS,
                    )
                }

                val editedDuringSync = localEditVersion.get() != editVersionBeforeSnapshot
                val finalRemoteChanged = everUploaded || mergeResult.remoteChanged
                val activeBooks = mergeResult.mergedRemoteSnapshot.books.count { it.deletedAtEpochMs == null }
                val activeWatchItems = mergeResult.mergedRemoteSnapshot.watchItems.count { it.deletedAtEpochMs == null }
                val activeAuthors = mergeResult.mergedRemoteSnapshot.followedAuthors.count { it.deletedAtEpochMs == null }
                val summary = formatSyncSummary(
                    localChanged = mergeResult.localChanged,
                    remoteChanged = finalRemoteChanged,
                    activeBooks = activeBooks,
                    activeWatchItems = activeWatchItems,
                    activeAuthors = activeAuthors,
                )
                localStore.recordCloudSyncSuccess(
                    timestampMillis = now,
                    remoteFileId = finalFileId,
                    headRevisionId = finalHeadRev,
                    summary = summary,
                )
                if (editedDuringSync) {
                    localStore.markCloudSyncPendingPush(true)
                    scheduler.enqueuePendingSync()
                } else {
                    scheduler.cancelPendingSync()
                }

                val countsText = formatSyncedCounts(activeBooks, activeWatchItems, activeAuthors)
                val baseMsg = when {
                    mergeResult.localChanged && finalRemoteChanged -> "Synced changes both ways"
                    mergeResult.localChanged -> "Pulled latest changes from Google Drive"
                    finalRemoteChanged -> "Uploaded local changes to Google Drive"
                    else -> "Already up to date"
                }
                val msg = "$baseMsg ($countsText)."
                return@withLock SyncOutcome.Success(
                    localChanged = mergeResult.localChanged,
                    remoteChanged = finalRemoteChanged,
                    message = msg,
                )
            }

            val conflictMsg = "Sync conflict persisted after $MAX_CONFLICT_RETRIES retries. Will retry shortly."
            localStore.markCloudSyncPendingPush(true)
            localStore.recordCloudSyncError(conflictMsg, needsReauth = false)
            scheduler.enqueuePendingSync()
            SyncOutcome.RetryableError(conflictMsg)
        } finally {
            _isSyncing.value = false
        }
    }

    companion object {
        const val FOREGROUND_THROTTLE_MS = 5L * 60L * 1000L
        const val EDIT_DEBOUNCE_MS = 5_000L
        const val MAX_CONFLICT_RETRIES = 3

        internal fun formatSyncedCounts(
            activeBooks: Int,
            activeWatchItems: Int,
            activeAuthors: Int,
        ): String {
            val bookLabel = if (activeBooks == 1) "book" else "books"
            val authorLabel = if (activeAuthors == 1) "author" else "authors"
            return "$activeBooks $bookLabel, $activeWatchItems movies/TV, $activeAuthors $authorLabel"
        }

        internal fun formatSyncSummary(
            localChanged: Boolean,
            remoteChanged: Boolean,
            activeBooks: Int,
            activeWatchItems: Int,
            activeAuthors: Int,
        ): String {
            val direction = when {
                localChanged && remoteChanged -> "Synced both ways"
                localChanged -> "Pulled from Drive"
                remoteChanged -> "Uploaded to Drive"
                else -> "Up to date"
            }
            return "$direction · ${formatSyncedCounts(activeBooks, activeWatchItems, activeAuthors)}"
        }
    }
}
