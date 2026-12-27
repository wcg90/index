package com.index.app.data.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import java.util.concurrent.TimeUnit

interface CloudSyncWorkScheduler {
    fun syncPeriodicSchedule(enabled: Boolean)
    fun enqueuePendingSync(delaySeconds: Long = DEFAULT_PENDING_DELAY_SECONDS)
    fun cancelPendingSync()

    companion object {
        const val DEFAULT_PENDING_DELAY_SECONDS = 10L
    }
}

class WorkManagerCloudSyncScheduler(
    context: Context,
) : CloudSyncWorkScheduler {
    private val appContext = context.applicationContext

    override fun syncPeriodicSchedule(enabled: Boolean) {
        val workManager = WorkManager.getInstance(appContext)
        if (!enabled) {
            workManager.cancelUniqueWork(PERIODIC_WORK_NAME)
            return
        }
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = PeriodicWorkRequestBuilder<CloudSyncWorker>(
            PERIODIC_INTERVAL_HOURS,
            TimeUnit.HOURS,
        )
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .build()

        workManager.enqueueUniquePeriodicWork(
            PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
    }

    override fun enqueuePendingSync(delaySeconds: Long) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()

        val request = OneTimeWorkRequestBuilder<CloudSyncWorker>()
            .setConstraints(constraints)
            .setInitialDelay(delaySeconds.coerceAtLeast(0L), TimeUnit.SECONDS)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .build()

        WorkManager.getInstance(appContext).enqueueUniqueWork(
            PENDING_WORK_NAME,
            ExistingWorkPolicy.REPLACE,
            request,
        )
    }

    override fun cancelPendingSync() {
        WorkManager.getInstance(appContext).cancelUniqueWork(PENDING_WORK_NAME)
    }

    companion object {
        const val PERIODIC_WORK_NAME = "index_cloud_sync_periodic"
        const val PENDING_WORK_NAME = "index_cloud_sync_pending"
        const val PERIODIC_INTERVAL_HOURS = 6L
    }
}
