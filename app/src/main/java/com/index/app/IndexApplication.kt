package com.index.app

import android.app.Application
import android.content.Context
import com.index.app.data.ai.GeminiAiRepository
import com.index.app.data.ai.GeminiApiKeyStore
import com.index.app.data.backup.DailyAutoBackupScheduler
import com.index.app.data.backup.SafBackupManager
import com.index.app.data.local.IndexDatabase
import com.index.app.data.preferences.SettingsRepository
import com.index.app.data.radar.RadarSyncEngine
import com.index.app.data.radar.RadarSyncScheduler
import com.index.app.data.repository.IndexRepository
import com.index.app.feedback.LocalCrashReporter
import com.index.app.data.sync.CloudSyncManager
import com.index.app.data.sync.GoogleDriveAppDataClient
import com.index.app.data.sync.IndexCloudSyncLocalStore
import com.index.app.data.sync.PlayServicesDriveAuthClient
import com.index.app.data.sync.WorkManagerCloudSyncScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class IndexAppContainer(context: Context, val appScope: CoroutineScope) {
    val database: IndexDatabase = IndexDatabase.build(context)
    val settingsRepository: SettingsRepository = SettingsRepository(context)
    val repository: IndexRepository = IndexRepository(database = database)
    val geminiApiKeyStore: GeminiApiKeyStore = GeminiApiKeyStore(context)
    val aiRepository: GeminiAiRepository = GeminiAiRepository(
        context = context,
        aiCacheDao = database.aiCacheDao(),
        apiKeyStore = geminiApiKeyStore,
        settingsRepository = settingsRepository,
        indexRepository = repository,
    )
    val cloudSyncScheduler: WorkManagerCloudSyncScheduler = WorkManagerCloudSyncScheduler(context)
    val cloudSyncManager: CloudSyncManager = CloudSyncManager(
        localStore = IndexCloudSyncLocalStore(
            repository = repository,
            settingsRepository = settingsRepository,
        ),
        authProvider = PlayServicesDriveAuthClient(context),
        remoteStore = GoogleDriveAppDataClient(),
        scheduler = cloudSyncScheduler,
        appScope = appScope,
    )
    val safBackupManager: SafBackupManager = SafBackupManager(
        context = context,
        repository = repository,
        settingsRepository = settingsRepository,
    )
    val dailyAutoBackupScheduler: DailyAutoBackupScheduler = DailyAutoBackupScheduler(
        context = context,
        settingsRepository = settingsRepository,
        safBackupManager = safBackupManager,
    )
    val radarSyncEngine: RadarSyncEngine = RadarSyncEngine(
        context = context,
        repository = repository,
        settingsRepository = settingsRepository,
    )
    val radarSyncScheduler: RadarSyncScheduler = RadarSyncScheduler(
        context = context,
        settingsRepository = settingsRepository,
    )

    init {
        repository.onLocalDataChanged = { cloudSyncManager.onLocalChange() }
        settingsRepository.onPortableSettingsChanged = { cloudSyncManager.onLocalChange() }
    }
}

class IndexApplication : Application() {

    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    lateinit var container: IndexAppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        LocalCrashReporter.install(this)
        container = IndexAppContainer(this, appScope)
        appScope.launch {
            container.settingsRepository.migratePlaintextSecretsIfNeeded()
            container.dailyAutoBackupScheduler.syncSchedule()
            container.radarSyncScheduler.syncSchedule()
            container.cloudSyncManager.syncPeriodicSchedule()
        }
    }
}
