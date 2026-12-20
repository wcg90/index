package com.index.app.data.radar

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.index.app.IndexApplication

class RadarSyncWorker(
    appContext: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(appContext, workerParams) {

    override suspend fun doWork(): Result {
        val container = (applicationContext as IndexApplication).container
        return runCatching {
            container.radarSyncEngine.runFullSync(notifyIfEnabled = true)
            Result.success()
        }.getOrElse {
            Result.retry()
        }
    }
}
