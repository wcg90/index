package com.index.app.data.radar

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.index.app.data.preferences.SettingsRepository
import java.util.concurrent.TimeUnit

class RadarSyncScheduler(
    context: Context,
    private val settingsRepository: SettingsRepository,
) {
    private val appContext = context.applicationContext

    companion object {
        const val WORK_NAME = "index_weekly_radar_sync"
    }

    fun scheduleWeekly() {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .setRequiresBatteryNotLow(true)
            .build()

        val request = PeriodicWorkRequestBuilder<RadarSyncWorker>(7, TimeUnit.DAYS)
            .setConstraints(constraints)
            .build()

        WorkManager.getInstance(appContext).enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.KEEP,
            request,
        )
    }

    fun cancel() {
        WorkManager.getInstance(appContext).cancelUniqueWork(WORK_NAME)
    }

    suspend fun syncSchedule() {
        val settings = settingsRepository.getSnapshot()
        if (settings.radarAlertsEnabled || settings.letterboxdUsername.isNotBlank()) {
            scheduleWeekly()
        } else {
            cancel()
        }
    }
}
