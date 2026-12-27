package com.index.app.data.sync

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.index.app.IndexApplication

class CloudSyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? IndexApplication ?: return Result.failure()
        return when (app.container.cloudSyncManager.syncNow(SyncReason.BACKGROUND)) {
            is SyncOutcome.Success,
            is SyncOutcome.Skipped,
            is SyncOutcome.NeedsReauth,
            -> Result.success()
            is SyncOutcome.RetryableError -> {
                if (runAttemptCount < MAX_RETRY_ATTEMPTS) Result.retry() else Result.success()
            }
        }
    }

    private companion object {
        const val MAX_RETRY_ATTEMPTS = 4
    }
}
