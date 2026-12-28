package com.index.app

import android.app.Activity
import android.content.Intent
import com.index.app.data.preferences.UserSettings
import com.index.app.data.sync.CloudSyncLocalStore
import com.index.app.data.sync.CloudSyncManager
import com.index.app.data.sync.CloudSyncMergeResult
import com.index.app.data.sync.CloudSyncRemoteStore
import com.index.app.data.sync.CloudSyncSnapshot
import com.index.app.data.sync.CloudSyncWorkScheduler
import com.index.app.data.sync.DriveAuthProvider
import com.index.app.data.sync.DriveAuthResult
import com.index.app.data.sync.RemoteFetchResult
import com.index.app.data.sync.RemoteSnapshotFile
import com.index.app.data.sync.RemoteUploadResult
import com.index.app.data.sync.SyncBook
import com.index.app.data.sync.SyncFollowedAuthor
import com.index.app.data.sync.SyncOutcome
import com.index.app.data.sync.SyncReason
import com.index.app.data.sync.SyncWatchItem
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CloudSyncManagerTest {

    private class FakeLocalStore(
        var settings: UserSettings = UserSettings(
            cloudSyncEnabled = true,
            cloudSyncAccountEmail = "me@example.com",
        ),
        var snapshot: CloudSyncSnapshot = CloudSyncSnapshot(deviceId = "phone"),
    ) : CloudSyncLocalStore {
        var appliedCount = 0
        var onBuildSnapshot: (() -> Unit)? = null

        override suspend fun getSettings(): UserSettings = settings
        override suspend fun buildLocalSnapshot(): CloudSyncSnapshot {
            onBuildSnapshot?.invoke()
            return snapshot
        }
        override suspend fun applyMergedLocal(
            mergeResult: CloudSyncMergeResult,
            applyApiKeys: Boolean,
            tombstoneCutoffEpochMs: Long,
        ) {
            snapshot = mergeResult.mergedLocalSnapshot
            appliedCount++
        }

        override suspend fun setCloudSyncConnected(email: String, enabled: Boolean) {
            settings = settings.copy(cloudSyncAccountEmail = email, cloudSyncEnabled = enabled, cloudSyncNeedsReauth = false)
        }

        override suspend fun setCloudSyncEnabled(enabled: Boolean) {
            settings = settings.copy(cloudSyncEnabled = enabled)
        }

        override suspend fun setCloudSyncApiKeysEnabled(enabled: Boolean) {
            settings = settings.copy(cloudSyncApiKeysEnabled = enabled)
        }

        override suspend fun disconnectCloudSync() {
            settings = UserSettings()
        }

        override suspend fun markCloudSyncPendingPush(pending: Boolean) {
            settings = settings.copy(cloudSyncPendingPush = pending)
        }

        override suspend fun recordCloudSyncSuccess(
            timestampMillis: Long,
            remoteFileId: String?,
            headRevisionId: String?,
            summary: String?,
        ) {
            settings = settings.copy(
                cloudSyncLastSyncedAt = timestampMillis,
                cloudSyncPendingPush = false,
                cloudSyncNeedsReauth = false,
                cloudSyncLastError = null,
                cloudSyncRemoteFileId = remoteFileId ?: settings.cloudSyncRemoteFileId,
                cloudSyncLastHeadRevisionId = headRevisionId ?: settings.cloudSyncLastHeadRevisionId,
                cloudSyncLastSummary = summary ?: settings.cloudSyncLastSummary,
            )
        }

        override suspend fun recordCloudSyncError(message: String, needsReauth: Boolean) {
            settings = settings.copy(cloudSyncLastError = message, cloudSyncNeedsReauth = needsReauth)
        }
    }

    private class FakeAuthProvider(
        var result: DriveAuthResult = DriveAuthResult.Authorized("tok-1", "me@example.com"),
    ) : DriveAuthProvider {
        override suspend fun authorize(accountEmail: String?, activity: Activity?): DriveAuthResult = result
        override suspend fun handleConsentIntent(
            data: Intent?,
            fallbackEmail: String?,
            resultCode: Int,
            activity: Activity?,
        ): DriveAuthResult = result
        override suspend fun revokeAccess(accountEmail: String?): Result<Unit> = Result.success(Unit)
    }

    private class FakeRemoteStore : CloudSyncRemoteStore {
        var fetchQueue = ArrayDeque<RemoteFetchResult>()
        var uploadQueue = ArrayDeque<RemoteUploadResult>()
        var lastUploaded: CloudSyncSnapshot? = null
        var fetchCalls = 0
        var uploadCalls = 0
        var onUpload: ((CloudSyncSnapshot) -> Unit)? = null

        override suspend fun fetchSnapshot(accessToken: String, cachedFileId: String?): RemoteFetchResult {
            fetchCalls++
            return if (fetchQueue.isNotEmpty()) fetchQueue.removeFirst() else RemoteFetchResult.NotFound
        }

        override suspend fun uploadSnapshot(
            accessToken: String,
            snapshot: CloudSyncSnapshot,
            existingFileId: String?,
            expectedHeadRevisionId: String?,
        ): RemoteUploadResult {
            uploadCalls++
            lastUploaded = snapshot
            onUpload?.invoke(snapshot)
            return if (uploadQueue.isNotEmpty()) {
                uploadQueue.removeFirst()
            } else {
                RemoteUploadResult.Success(fileId = existingFileId ?: "file-1", headRevisionId = "rev-2")
            }
        }
    }

    private class FakeScheduler : CloudSyncWorkScheduler {
        var periodicEnabled: Boolean? = null
        var pendingEnqueuedCount = 0
        var pendingCancelledCount = 0

        override fun syncPeriodicSchedule(enabled: Boolean) {
            periodicEnabled = enabled
        }

        override fun enqueuePendingSync(delaySeconds: Long) {
            pendingEnqueuedCount++
        }

        override fun cancelPendingSync() {
            pendingCancelledCount++
        }
    }

    @Test
    fun offlineNetworkErrorMarksPendingPushAndEnqueuesRetry() = runTest {
        val local = FakeLocalStore()
        val remote = FakeRemoteStore().apply {
            fetchQueue.add(RemoteFetchResult.NetworkError("No connection"))
        }
        val scheduler = FakeScheduler()
        val manager = CloudSyncManager(local, FakeAuthProvider(), remote, scheduler, TestScope(testScheduler))

        val outcome = manager.syncNow(SyncReason.MANUAL)
        assertTrue(outcome is SyncOutcome.RetryableError)
        assertTrue(local.settings.cloudSyncPendingPush)
        assertFalse(local.settings.cloudSyncNeedsReauth)
        assertEquals(1, scheduler.pendingEnqueuedCount)
    }

    @Test
    fun retriesOnConflictByRefetchingAndMergingNewRemoteSnapshot() = runTest {
        val local = FakeLocalStore(
            snapshot = CloudSyncSnapshot(
                deviceId = "phone",
                books = listOf(SyncBook(syncId = "b-local", updatedAtEpochMs = 1000L, title = "Dune")),
            ),
        )
        val remote = FakeRemoteStore().apply {
            fetchQueue.add(
                RemoteFetchResult.Found(
                    RemoteSnapshotFile("file-1", "rev-1", null, CloudSyncSnapshot(deviceId = "gb")),
                ),
            )
            uploadQueue.add(RemoteUploadResult.Conflict("changed"))
            fetchQueue.add(
                RemoteFetchResult.Found(
                    RemoteSnapshotFile(
                        "file-1",
                        "rev-2",
                        null,
                        CloudSyncSnapshot(
                            deviceId = "gb",
                            books = listOf(SyncBook(syncId = "b-remote", updatedAtEpochMs = 2000L, title = "Piranesi")),
                        ),
                    ),
                ),
            )
            uploadQueue.add(RemoteUploadResult.Success("file-1", "rev-3"))
        }
        val scheduler = FakeScheduler()
        val manager = CloudSyncManager(local, FakeAuthProvider(), remote, scheduler, TestScope(testScheduler), clock = { 5000L })

        val outcome = manager.syncNow(SyncReason.MANUAL)
        assertTrue(outcome is SyncOutcome.Success)
        assertEquals(2, remote.fetchCalls)
        assertEquals(2, remote.uploadCalls)
        assertEquals(2, local.snapshot.books.size)
        assertEquals("rev-3", local.settings.cloudSyncLastHeadRevisionId)
        assertFalse(local.settings.cloudSyncPendingPush)
        assertEquals(1, scheduler.pendingCancelledCount)
    }

    @Test
    fun authErrorSetsNeedsReauthAndDoesNotRetryOfflineQueue() = runTest {
        val local = FakeLocalStore()
        val auth = FakeAuthProvider(DriveAuthResult.Error("Token revoked", needsReauth = true))
        val remote = FakeRemoteStore()
        val scheduler = FakeScheduler()
        val manager = CloudSyncManager(local, auth, remote, scheduler, TestScope(testScheduler))

        val outcome = manager.syncNow(SyncReason.MANUAL)
        assertTrue(outcome is SyncOutcome.NeedsReauth)
        assertTrue(local.settings.cloudSyncNeedsReauth)
        assertEquals(0, remote.fetchCalls)
        assertEquals(0, scheduler.pendingEnqueuedCount)
    }

    @Test
    fun foregroundThrottleSkipsRecentSyncUnlessPendingPushExists() = runTest {
        var now = 10_000_000L
        val local = FakeLocalStore(
            settings = UserSettings(
                cloudSyncEnabled = true,
                cloudSyncAccountEmail = "me@example.com",
                cloudSyncLastSyncedAt = now - 60_000L,
                cloudSyncPendingPush = false,
            ),
        )
        val remote = FakeRemoteStore()
        val scheduler = FakeScheduler()
        val manager = CloudSyncManager(local, FakeAuthProvider(), remote, scheduler, this, clock = { now })

        manager.onAppForeground()
        runCurrent()
        assertEquals(0, remote.fetchCalls)

        // Pending push bypasses foreground throttle
        local.settings = local.settings.copy(cloudSyncPendingPush = true)
        manager.onAppForeground()
        runCurrent()
        assertEquals(1, remote.fetchCalls)

        // After throttle window passes, foreground sync runs again
        now += CloudSyncManager.FOREGROUND_THROTTLE_MS + 1_000L
        manager.onAppForeground()
        runCurrent()
        assertEquals(2, remote.fetchCalls)
    }

    @Test
    fun localChangeDebouncesMultipleEditsIntoSinglePush() = runTest {
        val local = FakeLocalStore()
        val remote = FakeRemoteStore()
        val scheduler = FakeScheduler()
        val manager = CloudSyncManager(
            localStore = local,
            authProvider = FakeAuthProvider(),
            remoteStore = remote,
            scheduler = scheduler,
            appScope = this,
            debounceDelayMs = 5_000L,
        )

        manager.onLocalChange()
        advanceTimeBy(2_000L)
        manager.onLocalChange()
        advanceTimeBy(4_999L)
        runCurrent()
        assertEquals(0, remote.fetchCalls)

        advanceTimeBy(1L)
        runCurrent()
        assertEquals(1, remote.fetchCalls)
        assertEquals(2, scheduler.pendingEnqueuedCount)
    }

    @Test
    fun inFlightLocalEditDuringUploadRemergesWithoutClobberingLocalData() = runTest {
        val local = FakeLocalStore(
            snapshot = CloudSyncSnapshot(
                deviceId = "phone",
                books = listOf(SyncBook(syncId = "b-local-1", updatedAtEpochMs = 1000L, title = "Dune")),
            ),
        )
        val remote = FakeRemoteStore().apply {
            fetchQueue.add(
                RemoteFetchResult.Found(
                    RemoteSnapshotFile(
                        fileId = "file-1",
                        headRevisionId = "rev-1",
                        modifiedTime = null,
                        snapshot = CloudSyncSnapshot(
                            deviceId = "tablet",
                            books = listOf(SyncBook(syncId = "b-remote-1", updatedAtEpochMs = 2000L, title = "Piranesi")),
                        ),
                    ),
                ),
            )
            uploadQueue.add(RemoteUploadResult.Success("file-1", "rev-2"))
            uploadQueue.add(RemoteUploadResult.Success("file-1", "rev-3"))
        }
        val scheduler = FakeScheduler()
        val managerScope = TestScope(testScheduler)
        val manager = CloudSyncManager(local, FakeAuthProvider(), remote, scheduler, managerScope, clock = { 5000L })

        var triggered = false
        remote.onUpload = { uploadedSnapshot ->
            if (!triggered) {
                triggered = true
                local.snapshot = local.snapshot.copy(
                    books = local.snapshot.books + SyncBook(
                        syncId = "b-local-2",
                        updatedAtEpochMs = 3000L,
                        title = "Exhalation",
                    ),
                )
                manager.onLocalChange()
                remote.fetchQueue.add(
                    RemoteFetchResult.Found(
                        RemoteSnapshotFile(
                            fileId = "file-1",
                            headRevisionId = "rev-2",
                            modifiedTime = null,
                            snapshot = uploadedSnapshot,
                        ),
                    ),
                )
            }
        }

        val outcome = manager.syncNow(SyncReason.MANUAL)
        managerScope.cancel()
        assertTrue(outcome is SyncOutcome.Success)
        assertEquals(2, remote.fetchCalls)
        assertEquals(2, remote.uploadCalls)
        assertEquals(1, local.appliedCount)
        assertEquals(setOf("b-local-1", "b-local-2", "b-remote-1"), local.snapshot.books.map { it.syncId }.toSet())
        assertEquals(setOf("b-local-1", "b-local-2", "b-remote-1"), remote.lastUploaded!!.books.map { it.syncId }.toSet())
    }

    @Test
    fun repeatedInFlightEditsExhaustingRetriesPreserveLocalDataAndEnqueueRetry() = runTest {
        val local = FakeLocalStore(
            snapshot = CloudSyncSnapshot(
                deviceId = "phone",
                books = listOf(SyncBook(syncId = "b-local-1", updatedAtEpochMs = 1000L, title = "Dune")),
            ),
        )
        val remote = FakeRemoteStore().apply {
            repeat(CloudSyncManager.MAX_CONFLICT_RETRIES) { i ->
                fetchQueue.add(
                    RemoteFetchResult.Found(
                        RemoteSnapshotFile(
                            fileId = "file-1",
                            headRevisionId = "rev-${i + 1}",
                            modifiedTime = null,
                            snapshot = CloudSyncSnapshot(
                                deviceId = "tablet",
                                books = listOf(SyncBook(syncId = "b-remote-1", updatedAtEpochMs = 2000L, title = "Piranesi")),
                            ),
                        ),
                    ),
                )
            }
        }
        val scheduler = FakeScheduler()
        val managerScope = TestScope(testScheduler)
        val manager = CloudSyncManager(local, FakeAuthProvider(), remote, scheduler, managerScope, clock = { 5000L })

        var remainingEdits = CloudSyncManager.MAX_CONFLICT_RETRIES
        local.onBuildSnapshot = {
            if (remainingEdits > 0) {
                remainingEdits--
                manager.onLocalChange()
            }
        }

        val outcome = manager.syncNow(SyncReason.MANUAL)
        managerScope.cancel()
        assertTrue(outcome is SyncOutcome.RetryableError)
        assertEquals(0, local.appliedCount)
        assertTrue(local.settings.cloudSyncPendingPush)
        assertTrue(scheduler.pendingEnqueuedCount >= 1)
    }

    @Test
    fun recordsLastSyncSummaryWithActiveCountsExcludingTombstones() = runTest {
        val local = FakeLocalStore(
            snapshot = CloudSyncSnapshot(deviceId = "phone"),
        )
        val remote = FakeRemoteStore().apply {
            fetchQueue.add(
                RemoteFetchResult.Found(
                    RemoteSnapshotFile(
                        fileId = "file-1",
                        headRevisionId = "rev-1",
                        modifiedTime = null,
                        snapshot = CloudSyncSnapshot(
                            deviceId = "tablet",
                            books = listOf(
                                SyncBook(syncId = "b-active", updatedAtEpochMs = 2000L, title = "Piranesi"),
                                SyncBook(
                                    syncId = "b-deleted",
                                    updatedAtEpochMs = 4000L,
                                    deletedAtEpochMs = 4000L,
                                    title = "Removed Book",
                                ),
                            ),
                            watchItems = listOf(
                                SyncWatchItem(
                                    syncId = "w-1",
                                    updatedAtEpochMs = 2000L,
                                    mediaType = "MOVIE",
                                    title = "Dune: Part Two",
                                ),
                                SyncWatchItem(
                                    syncId = "w-2",
                                    updatedAtEpochMs = 2100L,
                                    mediaType = "TV",
                                    title = "Severance",
                                ),
                            ),
                            followedAuthors = listOf(
                                SyncFollowedAuthor(
                                    syncId = "a-1",
                                    updatedAtEpochMs = 2200L,
                                    name = "Ted Chiang",
                                ),
                            ),
                        ),
                    ),
                ),
            )
        }
        val scheduler = FakeScheduler()
        val manager = CloudSyncManager(local, FakeAuthProvider(), remote, scheduler, TestScope(testScheduler), clock = { 5000L })

        val outcome = manager.syncNow(SyncReason.MANUAL)
        assertTrue(outcome is SyncOutcome.Success)
        val success = outcome as SyncOutcome.Success
        assertEquals("Pulled from Drive · 1 book, 2 movies/TV, 1 author", local.settings.cloudSyncLastSummary)
        assertEquals("Pulled latest changes from Google Drive (1 book, 2 movies/TV, 1 author).", success.message)
    }
}
