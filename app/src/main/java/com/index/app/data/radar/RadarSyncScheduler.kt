package com.index.app.data.radar

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.index.app.data.preferences.SettingsRepository
import com.index.app.domain.model.RadarFrequency
import java.util.concurrent.TimeUnit

class RadarSyncScheduler(
    context: Context,
    private val settingsRepository: SettingsRepository,
) {
    private val appContext = context.applicationContext

    companion object {
        const val WORK_NAME = "index_weekly_radar_sync"
    }

    fun schedule(frequency: RadarFrequency = RadarFrequency.DAILY) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .setRequiresBatteryNotLow(true)
            .build()

        val request = PeriodicWorkRequestBuilder<RadarSyncWorker>(
            frequency.intervalHours,
            TimeUnit.HOURS,
        )
            .setConstraints(constraints)
            .build()

        WorkManager.getInstance(appContext).enqueueUniquePeriodicWork(
            WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
    }

    fun scheduleWeekly() = schedule(RadarFrequency.WEEKLY)

    fun cancel() {
        WorkManager.getInstance(appContext).cancelUniqueWork(WORK_NAME)
    }

    suspend fun syncSchedule() {
        val settings = settingsRepository.getSnapshot()
        val shouldRun = settings.radarAlertsEnabled ||
            settings.letterboxdUsername.isNotBlank() ||
            (settings.hardcoverAutoSync && settings.hardcoverToken.isNotBlank())
        if (shouldRun) {
            schedule(settings.radarFrequency)
        } else {
            cancel()
        }
    }
}
