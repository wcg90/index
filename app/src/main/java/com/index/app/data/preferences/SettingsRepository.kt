package com.index.app.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.index.app.data.ai.GeminiModelOption
import com.index.app.data.backup.BackupPreferences
import com.index.app.data.remote.HttpClientFactory
import com.index.app.data.sync.SyncPreferences
import com.index.app.data.sync.TimestampedValue
import com.index.app.domain.model.ConfiguredLibbyLibrary
import com.index.app.domain.model.RadarFrequency
import com.index.app.domain.model.StreamingCatalog
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import java.util.Locale
import java.util.UUID

private val Context.indexDataStore: DataStore<Preferences> by preferencesDataStore(name = "index_settings")

data class UserSettings(
    val tmdbApiKey: String = "",
    val omdbApiKey: String = "",
    val hardcoverToken: String = "",
    val hardcoverAutoSync: Boolean = false,
    val letterboxdUsername: String = "",
    val selectedStreamingProviderIds: Set<Int> = StreamingCatalog.defaultSelectedIds,
    val libbyPinesKey: String = "gadd",
    val libbyFultonKey: String = "afpls",
    val libbyLibraries: List<ConfiguredLibbyLibrary> = ConfiguredLibbyLibrary.DEFAULT_LIBRARIES,
    val radarFrequency: RadarFrequency = RadarFrequency.DAILY,
    val radarAlertsEnabled: Boolean = false,
    val lastRadarSyncAt: Long? = null,
    val lastLetterboxdSyncAt: Long? = null,
    val useDynamicColor: Boolean = true,
    val useGridView: Boolean = false,
    val yearlyBookGoal: Int = 0,
    val yearlyMovieGoal: Int = 0,
    val yearlyTvGoal: Int = 0,
    val autoBackupEnabled: Boolean = false,
    val autoBackupUri: String? = null,
    val autoBackupDisplayName: String? = null,
    val autoBackupHour: Int = 10,
    val autoBackupMinute: Int = 0,
    val lastAutoBackupAt: Long? = null,
    val lastAutoBackupError: String? = null,
    val cloudSyncEnabled: Boolean = false,
    val cloudSyncAccountEmail: String? = null,
    val cloudSyncApiKeysEnabled: Boolean = false,
    val cloudSyncLastSyncedAt: Long? = null,
    val cloudSyncLastError: String? = null,
    val cloudSyncNeedsReauth: Boolean = false,
    val cloudSyncRemoteFileId: String? = null,
    val cloudSyncLastHeadRevisionId: String? = null,
    val cloudSyncPendingPush: Boolean = false,
    val cloudSyncLastSummary: String? = null,
    val geminiModel: GeminiModelOption = GeminiModelOption.FLASH_LITE_3_5,
) {
    val hasAutoBackupTarget: Boolean
        get() = !autoBackupUri.isNullOrBlank()

    val isCloudSyncConnected: Boolean
        get() = !cloudSyncAccountEmail.isNullOrBlank()
}

class SettingsRepository(
    private val context: Context,
    private val secretCipher: SecretCipher = AndroidKeystoreSecretCipher(),
) {

    var onPortableSettingsChanged: (() -> Unit)? = null

    private fun notifyPortableSettingsChanged() {
        onPortableSettingsChanged?.invoke()
    }

    private object Keys {
        val TMDB_API_KEY = stringPreferencesKey("tmdb_api_key")
        val OMDB_API_KEY = stringPreferencesKey("omdb_api_key")
        val HARDCOVER_TOKEN = stringPreferencesKey("hardcover_token")
        val HARDCOVER_AUTO_SYNC = booleanPreferencesKey("hardcover_auto_sync")
        val LETTERBOXD_USERNAME = stringPreferencesKey("letterboxd_username")
        val STREAMING_PROVIDER_IDS = stringPreferencesKey("streaming_provider_ids")
        val LIBBY_PINES_KEY = stringPreferencesKey("libby_pines_key")
        val LIBBY_FULTON_KEY = stringPreferencesKey("libby_fulton_key")
        val LIBBY_LIBRARIES_JSON = stringPreferencesKey("libby_libraries_json")
        val RADAR_FREQUENCY = stringPreferencesKey("radar_frequency")
        val RADAR_ALERTS_ENABLED = booleanPreferencesKey("radar_alerts_enabled")
        val LAST_RADAR_SYNC_AT = longPreferencesKey("last_radar_sync_at")
        val LAST_LETTERBOXD_SYNC_AT = longPreferencesKey("last_letterboxd_sync_at")
        val USE_DYNAMIC_COLOR = booleanPreferencesKey("use_dynamic_color")
        val USE_GRID_VIEW = booleanPreferencesKey("use_grid_view")
        val YEARLY_BOOK_GOAL = intPreferencesKey("yearly_book_goal")
        val YEARLY_MOVIE_GOAL = intPreferencesKey("yearly_movie_goal")
        val YEARLY_TV_GOAL = intPreferencesKey("yearly_tv_goal")
        val AUTO_BACKUP_ENABLED = booleanPreferencesKey("auto_backup_enabled")
        val AUTO_BACKUP_URI = stringPreferencesKey("auto_backup_uri")
        val AUTO_BACKUP_DISPLAY_NAME = stringPreferencesKey("auto_backup_display_name")
        val AUTO_BACKUP_HOUR = intPreferencesKey("auto_backup_hour")
        val AUTO_BACKUP_MINUTE = intPreferencesKey("auto_backup_minute")
        val LAST_AUTO_BACKUP_AT = longPreferencesKey("last_auto_backup_at")
        val LAST_AUTO_BACKUP_ERROR = stringPreferencesKey("last_auto_backup_error")
        val CLOUD_SYNC_ENABLED = booleanPreferencesKey("cloud_sync_enabled")
        val CLOUD_SYNC_ACCOUNT_EMAIL = stringPreferencesKey("cloud_sync_account_email")
        val CLOUD_SYNC_API_KEYS_ENABLED = booleanPreferencesKey("cloud_sync_api_keys_enabled")
        val CLOUD_SYNC_LAST_SYNCED_AT = longPreferencesKey("cloud_sync_last_synced_at")
        val CLOUD_SYNC_LAST_ERROR = stringPreferencesKey("cloud_sync_last_error")
        val CLOUD_SYNC_NEEDS_REAUTH = booleanPreferencesKey("cloud_sync_needs_reauth")
        val CLOUD_SYNC_REMOTE_FILE_ID = stringPreferencesKey("cloud_sync_remote_file_id")
        val CLOUD_SYNC_LAST_HEAD_REVISION_ID = stringPreferencesKey("cloud_sync_last_head_revision_id")
        val CLOUD_SYNC_PENDING_PUSH = booleanPreferencesKey("cloud_sync_pending_push")
        val CLOUD_SYNC_LAST_SUMMARY = stringPreferencesKey("cloud_sync_last_summary")
        val CLOUD_SYNC_DEVICE_ID = stringPreferencesKey("cloud_sync_device_id")
        val PORTABLE_PREF_TIMESTAMPS_JSON = stringPreferencesKey("portable_pref_timestamps_json")
        val GEMINI_MODEL = stringPreferencesKey("gemini_model")
    }

    private object SyncPrefKeys {
        const val STREAMING_PROVIDERS = "selected_streaming_provider_ids"
        const val LIBBY_LIBRARIES = "libby_libraries"
        const val YEARLY_BOOK_GOAL = "yearly_book_goal"
        const val YEARLY_MOVIE_GOAL = "yearly_movie_goal"
        const val YEARLY_TV_GOAL = "yearly_tv_goal"
        const val RADAR_FREQUENCY = "radar_frequency"
        const val LETTERBOXD_USERNAME = "letterboxd_username"
        const val HARDCOVER_AUTO_SYNC = "hardcover_auto_sync"
        const val TMDB_API_KEY = "tmdb_api_key"
        const val OMDB_API_KEY = "omdb_api_key"
        const val HARDCOVER_TOKEN = "hardcover_token"
    }

    val settingsFlow: Flow<UserSettings> = context.indexDataStore.data.map { prefs ->
        val rawProviders = prefs[Keys.STREAMING_PROVIDER_IDS]
        val parsedProviders = if (rawProviders == null) {
            StreamingCatalog.defaultSelectedIds
        } else if (rawProviders.isBlank()) {
            emptySet()
        } else {
            rawProviders.split(',').mapNotNull { it.trim().toIntOrNull() }.toSet()
        }

        val legacyPines = prefs[Keys.LIBBY_PINES_KEY]?.ifBlank { "gadd" } ?: "gadd"
        val legacyFulton = prefs[Keys.LIBBY_FULTON_KEY]?.ifBlank { "afpls" } ?: "afpls"
        val rawLibrariesJson = prefs[Keys.LIBBY_LIBRARIES_JSON]
        val parsedLibraries = if (rawLibrariesJson.isNullOrBlank()) {
            listOf(
                ConfiguredLibbyLibrary(key = legacyPines, displayName = "PINES (GADD)"),
                ConfiguredLibbyLibrary(key = legacyFulton, displayName = "Fulton County"),
            )
        } else {
            decodeLibbyLibraries(rawLibrariesJson)
        }

        val radarFreq = prefs[Keys.RADAR_FREQUENCY]?.let {
            runCatching { RadarFrequency.valueOf(it) }.getOrNull()
        } ?: RadarFrequency.DAILY

        UserSettings(
            tmdbApiKey = decryptSecret(prefs[Keys.TMDB_API_KEY]),
            omdbApiKey = decryptSecret(prefs[Keys.OMDB_API_KEY]),
            hardcoverToken = stripBearerPrefix(decryptSecret(prefs[Keys.HARDCOVER_TOKEN])),
            hardcoverAutoSync = prefs[Keys.HARDCOVER_AUTO_SYNC] ?: false,
            letterboxdUsername = prefs[Keys.LETTERBOXD_USERNAME] ?: "",
            selectedStreamingProviderIds = parsedProviders,
            libbyPinesKey = parsedLibraries.firstOrNull { it.key.equals(legacyPines, ignoreCase = true) }?.key
                ?: parsedLibraries.firstOrNull()?.key
                ?: legacyPines,
            libbyFultonKey = parsedLibraries.firstOrNull { it.key.equals(legacyFulton, ignoreCase = true) }?.key
                ?: parsedLibraries.getOrNull(1)?.key
                ?: legacyFulton,
            libbyLibraries = parsedLibraries,
            radarFrequency = radarFreq,
            radarAlertsEnabled = prefs[Keys.RADAR_ALERTS_ENABLED] ?: false,
            lastRadarSyncAt = prefs[Keys.LAST_RADAR_SYNC_AT],
            lastLetterboxdSyncAt = prefs[Keys.LAST_LETTERBOXD_SYNC_AT],
            useDynamicColor = prefs[Keys.USE_DYNAMIC_COLOR] ?: true,
            useGridView = prefs[Keys.USE_GRID_VIEW] ?: false,
            yearlyBookGoal = (prefs[Keys.YEARLY_BOOK_GOAL] ?: 0).coerceAtLeast(0),
            yearlyMovieGoal = (prefs[Keys.YEARLY_MOVIE_GOAL] ?: 0).coerceAtLeast(0),
            yearlyTvGoal = (prefs[Keys.YEARLY_TV_GOAL] ?: 0).coerceAtLeast(0),
            autoBackupEnabled = prefs[Keys.AUTO_BACKUP_ENABLED] ?: false,
            autoBackupUri = prefs[Keys.AUTO_BACKUP_URI],
            autoBackupDisplayName = prefs[Keys.AUTO_BACKUP_DISPLAY_NAME],
            autoBackupHour = (prefs[Keys.AUTO_BACKUP_HOUR] ?: 10).coerceIn(0, 23),
            autoBackupMinute = (prefs[Keys.AUTO_BACKUP_MINUTE] ?: 0).coerceIn(0, 59),
            lastAutoBackupAt = prefs[Keys.LAST_AUTO_BACKUP_AT],
            lastAutoBackupError = prefs[Keys.LAST_AUTO_BACKUP_ERROR],
            cloudSyncEnabled = prefs[Keys.CLOUD_SYNC_ENABLED] ?: false,
            cloudSyncAccountEmail = prefs[Keys.CLOUD_SYNC_ACCOUNT_EMAIL],
            cloudSyncApiKeysEnabled = prefs[Keys.CLOUD_SYNC_API_KEYS_ENABLED] ?: false,
            cloudSyncLastSyncedAt = prefs[Keys.CLOUD_SYNC_LAST_SYNCED_AT],
            cloudSyncLastError = prefs[Keys.CLOUD_SYNC_LAST_ERROR],
            cloudSyncNeedsReauth = prefs[Keys.CLOUD_SYNC_NEEDS_REAUTH] ?: false,
            cloudSyncRemoteFileId = prefs[Keys.CLOUD_SYNC_REMOTE_FILE_ID],
            cloudSyncLastHeadRevisionId = prefs[Keys.CLOUD_SYNC_LAST_HEAD_REVISION_ID],
            cloudSyncPendingPush = prefs[Keys.CLOUD_SYNC_PENDING_PUSH] ?: false,
            cloudSyncLastSummary = prefs[Keys.CLOUD_SYNC_LAST_SUMMARY],
            geminiModel = GeminiModelOption.fromModelId(prefs[Keys.GEMINI_MODEL])
                ?: GeminiModelOption.FLASH_LITE_3_5,
        )
    }

    suspend fun getSnapshot(): UserSettings = settingsFlow.first()

    suspend fun migratePlaintextSecretsIfNeeded() {
        context.indexDataStore.edit { prefs ->
            listOf(
                Keys.TMDB_API_KEY,
                Keys.OMDB_API_KEY,
                Keys.HARDCOVER_TOKEN,
            ).forEach { key ->
                val raw = prefs[key]
                if (!raw.isNullOrBlank() && !secretCipher.isEncrypted(raw)) {
                    val clean = if (key == Keys.HARDCOVER_TOKEN) stripBearerPrefix(raw) else raw.trim()
                    prefs[key] = secretCipher.encrypt(clean)
                }
            }
        }
    }

    suspend fun setTmdbApiKey(key: String) {
        val clean = key.trim()
        val now = System.currentTimeMillis()
        var notify = false
        context.indexDataStore.edit { prefs ->
            prefs[Keys.TMDB_API_KEY] = if (clean.isEmpty()) "" else secretCipher.encrypt(clean)
            stampPref(prefs, SyncPrefKeys.TMDB_API_KEY, now)
            notify = prefs[Keys.CLOUD_SYNC_API_KEYS_ENABLED] ?: false
        }
        if (notify) notifyPortableSettingsChanged()
    }

    suspend fun setOmdbApiKey(key: String) {
        val clean = key.trim()
        val now = System.currentTimeMillis()
        var notify = false
        context.indexDataStore.edit { prefs ->
            prefs[Keys.OMDB_API_KEY] = if (clean.isEmpty()) "" else secretCipher.encrypt(clean)
            stampPref(prefs, SyncPrefKeys.OMDB_API_KEY, now)
            notify = prefs[Keys.CLOUD_SYNC_API_KEYS_ENABLED] ?: false
        }
        if (notify) notifyPortableSettingsChanged()
    }

    suspend fun setHardcoverToken(token: String) {
        val clean = stripBearerPrefix(token)
        val now = System.currentTimeMillis()
        var notify = false
        context.indexDataStore.edit { prefs ->
            prefs[Keys.HARDCOVER_TOKEN] = if (clean.isEmpty()) "" else secretCipher.encrypt(clean)
            stampPref(prefs, SyncPrefKeys.HARDCOVER_TOKEN, now)
            notify = prefs[Keys.CLOUD_SYNC_API_KEYS_ENABLED] ?: false
        }
        if (notify) notifyPortableSettingsChanged()
    }

    /**
     * Device-local Gemini model selection. Intentionally excluded from Google Drive Cloud Sync
     * and SAF backups alongside the device-local API key.
     */
    suspend fun setGeminiModel(model: GeminiModelOption) {
        context.indexDataStore.edit { prefs ->
            prefs[Keys.GEMINI_MODEL] = model.modelId
        }
    }

    suspend fun setHardcoverAutoSync(enabled: Boolean) {
        val now = System.currentTimeMillis()
        context.indexDataStore.edit {
            it[Keys.HARDCOVER_AUTO_SYNC] = enabled
            stampPref(it, SyncPrefKeys.HARDCOVER_AUTO_SYNC, now)
        }
        notifyPortableSettingsChanged()
    }

    suspend fun setLetterboxdUsername(username: String) {
        val now = System.currentTimeMillis()
        context.indexDataStore.edit {
            it[Keys.LETTERBOXD_USERNAME] = username.trim().removePrefix("@")
            stampPref(it, SyncPrefKeys.LETTERBOXD_USERNAME, now)
        }
        notifyPortableSettingsChanged()
    }

    suspend fun setSelectedStreamingProviderIds(ids: Set<Int>) {
        val now = System.currentTimeMillis()
        context.indexDataStore.edit {
            it[Keys.STREAMING_PROVIDER_IDS] = ids.sorted().joinToString(",")
            stampPref(it, SyncPrefKeys.STREAMING_PROVIDERS, now)
        }
        notifyPortableSettingsChanged()
    }

    suspend fun setLibbyPinesKey(key: String) {
        val clean = key.trim().ifBlank { "gadd" }
        val now = System.currentTimeMillis()
        context.indexDataStore.edit { prefs ->
            prefs[Keys.LIBBY_PINES_KEY] = clean
            val existing = prefs[Keys.LIBBY_LIBRARIES_JSON]?.let(::decodeLibbyLibraries)
                ?: ConfiguredLibbyLibrary.DEFAULT_LIBRARIES
            if (existing.isNotEmpty()) {
                val updated = existing.toMutableList()
                updated[0] = updated[0].copy(key = clean.lowercase(Locale.ROOT))
                prefs[Keys.LIBBY_LIBRARIES_JSON] = encodeLibbyLibraries(updated)
            }
            stampPref(prefs, SyncPrefKeys.LIBBY_LIBRARIES, now)
        }
        notifyPortableSettingsChanged()
    }

    suspend fun setLibbyFultonKey(key: String) {
        val clean = key.trim().ifBlank { "afpls" }
        val now = System.currentTimeMillis()
        context.indexDataStore.edit { prefs ->
            prefs[Keys.LIBBY_FULTON_KEY] = clean
            val existing = prefs[Keys.LIBBY_LIBRARIES_JSON]?.let(::decodeLibbyLibraries)
                ?: ConfiguredLibbyLibrary.DEFAULT_LIBRARIES
            if (existing.size >= 2) {
                val updated = existing.toMutableList()
                updated[1] = updated[1].copy(key = clean.lowercase(Locale.ROOT))
                prefs[Keys.LIBBY_LIBRARIES_JSON] = encodeLibbyLibraries(updated)
            }
            stampPref(prefs, SyncPrefKeys.LIBBY_LIBRARIES, now)
        }
        notifyPortableSettingsChanged()
    }

    suspend fun setLibbyLibraries(libraries: List<ConfiguredLibbyLibrary>) {
        val sanitized = libraries
            .map {
                ConfiguredLibbyLibrary(
                    key = it.key.trim().lowercase(Locale.ROOT),
                    displayName = it.displayName.trim().ifBlank { it.key.trim() },
                )
            }
            .filter { it.key.isNotEmpty() }
            .distinctBy { it.key }
        val now = System.currentTimeMillis()
        context.indexDataStore.edit { prefs ->
            prefs[Keys.LIBBY_LIBRARIES_JSON] = encodeLibbyLibraries(sanitized)
            sanitized.getOrNull(0)?.let { prefs[Keys.LIBBY_PINES_KEY] = it.key }
            sanitized.getOrNull(1)?.let { prefs[Keys.LIBBY_FULTON_KEY] = it.key }
            stampPref(prefs, SyncPrefKeys.LIBBY_LIBRARIES, now)
        }
        notifyPortableSettingsChanged()
    }

    suspend fun setRadarFrequency(frequency: RadarFrequency) {
        val now = System.currentTimeMillis()
        context.indexDataStore.edit {
            it[Keys.RADAR_FREQUENCY] = frequency.name
            stampPref(it, SyncPrefKeys.RADAR_FREQUENCY, now)
        }
        notifyPortableSettingsChanged()
    }

    suspend fun setRadarAlertsEnabled(enabled: Boolean) {
        context.indexDataStore.edit { it[Keys.RADAR_ALERTS_ENABLED] = enabled }
    }

    suspend fun setYearlyGoals(books: Int, movies: Int, tv: Int) {
        val now = System.currentTimeMillis()
        context.indexDataStore.edit { prefs ->
            prefs[Keys.YEARLY_BOOK_GOAL] = books.coerceAtLeast(0)
            prefs[Keys.YEARLY_MOVIE_GOAL] = movies.coerceAtLeast(0)
            prefs[Keys.YEARLY_TV_GOAL] = tv.coerceAtLeast(0)
            stampPref(prefs, SyncPrefKeys.YEARLY_BOOK_GOAL, now)
            stampPref(prefs, SyncPrefKeys.YEARLY_MOVIE_GOAL, now)
            stampPref(prefs, SyncPrefKeys.YEARLY_TV_GOAL, now)
        }
        notifyPortableSettingsChanged()
    }

    suspend fun applyRestoredPreferences(prefs: BackupPreferences) {
        val now = System.currentTimeMillis()
        context.indexDataStore.edit { store ->
            store[Keys.STREAMING_PROVIDER_IDS] = prefs.selectedStreamingProviderIds.sorted().joinToString(",")
            stampPref(store, SyncPrefKeys.STREAMING_PROVIDERS, now)
            val sanitizedLibs = prefs.libbyLibraries
                .map {
                    ConfiguredLibbyLibrary(
                        key = it.key.trim().lowercase(Locale.ROOT),
                        displayName = it.displayName.trim().ifBlank { it.key.trim() },
                    )
                }
                .filter { it.key.isNotEmpty() }
                .distinctBy { it.key }
            if (sanitizedLibs.isNotEmpty()) {
                store[Keys.LIBBY_LIBRARIES_JSON] = encodeLibbyLibraries(sanitizedLibs)
                sanitizedLibs.getOrNull(0)?.let { store[Keys.LIBBY_PINES_KEY] = it.key }
                sanitizedLibs.getOrNull(1)?.let { store[Keys.LIBBY_FULTON_KEY] = it.key }
                stampPref(store, SyncPrefKeys.LIBBY_LIBRARIES, now)
            }
            prefs.radarFrequency?.let { freqName ->
                runCatching { RadarFrequency.valueOf(freqName) }.getOrNull()?.let {
                    store[Keys.RADAR_FREQUENCY] = it.name
                    stampPref(store, SyncPrefKeys.RADAR_FREQUENCY, now)
                }
            }
            store[Keys.YEARLY_BOOK_GOAL] = prefs.yearlyBookGoal.coerceAtLeast(0)
            store[Keys.YEARLY_MOVIE_GOAL] = prefs.yearlyMovieGoal.coerceAtLeast(0)
            store[Keys.YEARLY_TV_GOAL] = prefs.yearlyTvGoal.coerceAtLeast(0)
            stampPref(store, SyncPrefKeys.YEARLY_BOOK_GOAL, now)
            stampPref(store, SyncPrefKeys.YEARLY_MOVIE_GOAL, now)
            stampPref(store, SyncPrefKeys.YEARLY_TV_GOAL, now)
            store[Keys.USE_DYNAMIC_COLOR] = prefs.useDynamicColor
            prefs.useGridView?.let { store[Keys.USE_GRID_VIEW] = it }
            prefs.tmdbApiKey?.trim()?.takeIf { it.isNotEmpty() }?.let {
                store[Keys.TMDB_API_KEY] = secretCipher.encrypt(it)
                stampPref(store, SyncPrefKeys.TMDB_API_KEY, now)
            }
            prefs.omdbApiKey?.trim()?.takeIf { it.isNotEmpty() }?.let {
                store[Keys.OMDB_API_KEY] = secretCipher.encrypt(it)
                stampPref(store, SyncPrefKeys.OMDB_API_KEY, now)
            }
            prefs.hardcoverToken?.let(::stripBearerPrefix)?.takeIf { it.isNotEmpty() }?.let {
                store[Keys.HARDCOVER_TOKEN] = secretCipher.encrypt(it)
                stampPref(store, SyncPrefKeys.HARDCOVER_TOKEN, now)
            }
            prefs.hardcoverAutoSync?.let {
                store[Keys.HARDCOVER_AUTO_SYNC] = it
                stampPref(store, SyncPrefKeys.HARDCOVER_AUTO_SYNC, now)
            }
            prefs.letterboxdUsername?.trim()?.removePrefix("@")?.takeIf { it.isNotEmpty() }?.let {
                store[Keys.LETTERBOXD_USERNAME] = it
                stampPref(store, SyncPrefKeys.LETTERBOXD_USERNAME, now)
            }
            prefs.radarAlertsEnabled?.let { store[Keys.RADAR_ALERTS_ENABLED] = it }
        }
        notifyPortableSettingsChanged()
    }

    suspend fun recordRadarSyncTimestamp(timestampMillis: Long) {
        context.indexDataStore.edit { it[Keys.LAST_RADAR_SYNC_AT] = timestampMillis }
    }

    suspend fun recordLetterboxdSyncTimestamp(timestampMillis: Long) {
        context.indexDataStore.edit { it[Keys.LAST_LETTERBOXD_SYNC_AT] = timestampMillis }
    }

    suspend fun setUseDynamicColor(enabled: Boolean) {
        context.indexDataStore.edit { it[Keys.USE_DYNAMIC_COLOR] = enabled }
    }

    suspend fun setUseGridView(enabled: Boolean) {
        context.indexDataStore.edit { it[Keys.USE_GRID_VIEW] = enabled }
    }

    suspend fun setAutoBackupEnabled(enabled: Boolean) {
        context.indexDataStore.edit { it[Keys.AUTO_BACKUP_ENABLED] = enabled }
    }

    suspend fun setAutoBackupTarget(uri: String, displayName: String, enable: Boolean = true) {
        context.indexDataStore.edit { prefs ->
            prefs[Keys.AUTO_BACKUP_URI] = uri
            prefs[Keys.AUTO_BACKUP_DISPLAY_NAME] = displayName
            if (enable) prefs[Keys.AUTO_BACKUP_ENABLED] = true
            prefs.remove(Keys.LAST_AUTO_BACKUP_ERROR)
        }
    }

    suspend fun clearAutoBackupTarget() {
        context.indexDataStore.edit { prefs ->
            prefs[Keys.AUTO_BACKUP_ENABLED] = false
            prefs.remove(Keys.AUTO_BACKUP_URI)
            prefs.remove(Keys.AUTO_BACKUP_DISPLAY_NAME)
            prefs.remove(Keys.LAST_AUTO_BACKUP_ERROR)
        }
    }

    suspend fun setAutoBackupTime(hour: Int, minute: Int) {
        context.indexDataStore.edit { prefs ->
            prefs[Keys.AUTO_BACKUP_HOUR] = hour.coerceIn(0, 23)
            prefs[Keys.AUTO_BACKUP_MINUTE] = minute.coerceIn(0, 59)
        }
    }

    suspend fun recordAutoBackupSuccess(timestampMillis: Long) {
        context.indexDataStore.edit { prefs ->
            prefs[Keys.LAST_AUTO_BACKUP_AT] = timestampMillis
            prefs.remove(Keys.LAST_AUTO_BACKUP_ERROR)
        }
    }

    suspend fun recordAutoBackupError(message: String) {
        context.indexDataStore.edit { prefs ->
            prefs[Keys.LAST_AUTO_BACKUP_ERROR] = message
        }
    }

    // --- Cloud Sync state & portable preferences ---

    suspend fun getOrCreateDeviceId(): String {
        val current = context.indexDataStore.data.first()[Keys.CLOUD_SYNC_DEVICE_ID]
        if (!current.isNullOrBlank()) return current
        val generated = UUID.randomUUID().toString()
        context.indexDataStore.edit { prefs ->
            if (prefs[Keys.CLOUD_SYNC_DEVICE_ID].isNullOrBlank()) {
                prefs[Keys.CLOUD_SYNC_DEVICE_ID] = generated
            }
        }
        return context.indexDataStore.data.first()[Keys.CLOUD_SYNC_DEVICE_ID] ?: generated
    }

    suspend fun getPortableSyncPreferences(): SyncPreferences {
        val rawPrefs = context.indexDataStore.data.first()
        val settings = getSnapshot()
        val timestamps = decodeTimestamps(rawPrefs[Keys.PORTABLE_PREF_TIMESTAMPS_JSON])

        return SyncPreferences(
            selectedStreamingProviderIds = TimestampedValue(
                value = settings.selectedStreamingProviderIds.sorted(),
                updatedAtEpochMs = timestamps[SyncPrefKeys.STREAMING_PROVIDERS] ?: 0L,
            ),
            libbyLibraries = TimestampedValue(
                value = settings.libbyLibraries,
                updatedAtEpochMs = timestamps[SyncPrefKeys.LIBBY_LIBRARIES] ?: 0L,
            ),
            yearlyBookGoal = TimestampedValue(
                value = settings.yearlyBookGoal,
                updatedAtEpochMs = timestamps[SyncPrefKeys.YEARLY_BOOK_GOAL] ?: 0L,
            ),
            yearlyMovieGoal = TimestampedValue(
                value = settings.yearlyMovieGoal,
                updatedAtEpochMs = timestamps[SyncPrefKeys.YEARLY_MOVIE_GOAL] ?: 0L,
            ),
            yearlyTvGoal = TimestampedValue(
                value = settings.yearlyTvGoal,
                updatedAtEpochMs = timestamps[SyncPrefKeys.YEARLY_TV_GOAL] ?: 0L,
            ),
            radarFrequency = TimestampedValue(
                value = settings.radarFrequency.name,
                updatedAtEpochMs = timestamps[SyncPrefKeys.RADAR_FREQUENCY] ?: 0L,
            ),
            letterboxdUsername = TimestampedValue(
                value = settings.letterboxdUsername,
                updatedAtEpochMs = timestamps[SyncPrefKeys.LETTERBOXD_USERNAME] ?: 0L,
            ),
            hardcoverAutoSync = TimestampedValue(
                value = settings.hardcoverAutoSync,
                updatedAtEpochMs = timestamps[SyncPrefKeys.HARDCOVER_AUTO_SYNC] ?: 0L,
            ),
            tmdbApiKey = TimestampedValue(
                value = settings.tmdbApiKey,
                updatedAtEpochMs = timestamps[SyncPrefKeys.TMDB_API_KEY] ?: 0L,
            ),
            omdbApiKey = TimestampedValue(
                value = settings.omdbApiKey,
                updatedAtEpochMs = timestamps[SyncPrefKeys.OMDB_API_KEY] ?: 0L,
            ),
            hardcoverToken = TimestampedValue(
                value = settings.hardcoverToken,
                updatedAtEpochMs = timestamps[SyncPrefKeys.HARDCOVER_TOKEN] ?: 0L,
            ),
        )
    }

    suspend fun applySyncedPortablePreferences(
        merged: SyncPreferences,
        applyApiKeys: Boolean,
    ) {
        context.indexDataStore.edit { store ->
            val timestamps = decodeTimestamps(store[Keys.PORTABLE_PREF_TIMESTAMPS_JSON]).toMutableMap()

            merged.selectedStreamingProviderIds?.let { tv ->
                store[Keys.STREAMING_PROVIDER_IDS] = tv.value.sorted().distinct().joinToString(",")
                timestamps[SyncPrefKeys.STREAMING_PROVIDERS] = tv.updatedAtEpochMs
            }
            merged.libbyLibraries?.let { tv ->
                val sanitizedLibs = tv.value
                    .map {
                        ConfiguredLibbyLibrary(
                            key = it.key.trim().lowercase(Locale.ROOT),
                            displayName = it.displayName.trim().ifBlank { it.key.trim() },
                        )
                    }
                    .filter { it.key.isNotEmpty() }
                    .distinctBy { it.key }
                store[Keys.LIBBY_LIBRARIES_JSON] = encodeLibbyLibraries(sanitizedLibs)
                sanitizedLibs.getOrNull(0)?.let { store[Keys.LIBBY_PINES_KEY] = it.key }
                sanitizedLibs.getOrNull(1)?.let { store[Keys.LIBBY_FULTON_KEY] = it.key }
                timestamps[SyncPrefKeys.LIBBY_LIBRARIES] = tv.updatedAtEpochMs
            }
            merged.yearlyBookGoal?.let { tv ->
                store[Keys.YEARLY_BOOK_GOAL] = tv.value.coerceAtLeast(0)
                timestamps[SyncPrefKeys.YEARLY_BOOK_GOAL] = tv.updatedAtEpochMs
            }
            merged.yearlyMovieGoal?.let { tv ->
                store[Keys.YEARLY_MOVIE_GOAL] = tv.value.coerceAtLeast(0)
                timestamps[SyncPrefKeys.YEARLY_MOVIE_GOAL] = tv.updatedAtEpochMs
            }
            merged.yearlyTvGoal?.let { tv ->
                store[Keys.YEARLY_TV_GOAL] = tv.value.coerceAtLeast(0)
                timestamps[SyncPrefKeys.YEARLY_TV_GOAL] = tv.updatedAtEpochMs
            }
            merged.radarFrequency?.let { tv ->
                runCatching { RadarFrequency.valueOf(tv.value) }.getOrNull()?.let {
                    store[Keys.RADAR_FREQUENCY] = it.name
                    timestamps[SyncPrefKeys.RADAR_FREQUENCY] = tv.updatedAtEpochMs
                }
            }
            merged.letterboxdUsername?.let { tv ->
                store[Keys.LETTERBOXD_USERNAME] = tv.value.trim().removePrefix("@")
                timestamps[SyncPrefKeys.LETTERBOXD_USERNAME] = tv.updatedAtEpochMs
            }
            merged.hardcoverAutoSync?.let { tv ->
                store[Keys.HARDCOVER_AUTO_SYNC] = tv.value
                timestamps[SyncPrefKeys.HARDCOVER_AUTO_SYNC] = tv.updatedAtEpochMs
            }

            if (applyApiKeys) {
                merged.tmdbApiKey?.let { tv ->
                    val clean = tv.value.trim()
                    store[Keys.TMDB_API_KEY] = if (clean.isEmpty()) "" else secretCipher.encrypt(clean)
                    timestamps[SyncPrefKeys.TMDB_API_KEY] = tv.updatedAtEpochMs
                }
                merged.omdbApiKey?.let { tv ->
                    val clean = tv.value.trim()
                    store[Keys.OMDB_API_KEY] = if (clean.isEmpty()) "" else secretCipher.encrypt(clean)
                    timestamps[SyncPrefKeys.OMDB_API_KEY] = tv.updatedAtEpochMs
                }
                merged.hardcoverToken?.let { tv ->
                    val clean = stripBearerPrefix(tv.value)
                    store[Keys.HARDCOVER_TOKEN] = if (clean.isEmpty()) "" else secretCipher.encrypt(clean)
                    timestamps[SyncPrefKeys.HARDCOVER_TOKEN] = tv.updatedAtEpochMs
                }
            }

            store[Keys.PORTABLE_PREF_TIMESTAMPS_JSON] = HttpClientFactory.json.encodeToString(timestamps)
        }
    }

    suspend fun setCloudSyncConnected(email: String, enabled: Boolean) {
        context.indexDataStore.edit { prefs ->
            prefs[Keys.CLOUD_SYNC_ACCOUNT_EMAIL] = email
            prefs[Keys.CLOUD_SYNC_ENABLED] = enabled
            prefs[Keys.CLOUD_SYNC_NEEDS_REAUTH] = false
            prefs.remove(Keys.CLOUD_SYNC_LAST_ERROR)
        }
    }

    suspend fun setCloudSyncEnabled(enabled: Boolean) {
        context.indexDataStore.edit { prefs ->
            prefs[Keys.CLOUD_SYNC_ENABLED] = enabled
            if (!enabled) prefs.remove(Keys.CLOUD_SYNC_LAST_ERROR)
        }
    }

    suspend fun setCloudSyncApiKeysEnabled(enabled: Boolean) {
        context.indexDataStore.edit { prefs ->
            prefs[Keys.CLOUD_SYNC_API_KEYS_ENABLED] = enabled
        }
    }

    suspend fun disconnectCloudSync() {
        context.indexDataStore.edit { prefs ->
            prefs[Keys.CLOUD_SYNC_ENABLED] = false
            prefs.remove(Keys.CLOUD_SYNC_ACCOUNT_EMAIL)
            prefs.remove(Keys.CLOUD_SYNC_LAST_SYNCED_AT)
            prefs.remove(Keys.CLOUD_SYNC_LAST_ERROR)
            prefs[Keys.CLOUD_SYNC_NEEDS_REAUTH] = false
            prefs.remove(Keys.CLOUD_SYNC_REMOTE_FILE_ID)
            prefs.remove(Keys.CLOUD_SYNC_LAST_HEAD_REVISION_ID)
            prefs.remove(Keys.CLOUD_SYNC_LAST_SUMMARY)
            prefs[Keys.CLOUD_SYNC_PENDING_PUSH] = false
        }
    }

    suspend fun markCloudSyncPendingPush(pending: Boolean) {
        context.indexDataStore.edit { prefs ->
            prefs[Keys.CLOUD_SYNC_PENDING_PUSH] = pending
        }
    }

    suspend fun recordCloudSyncSuccess(
        timestampMillis: Long,
        remoteFileId: String?,
        headRevisionId: String?,
        summary: String? = null,
    ) {
        context.indexDataStore.edit { prefs ->
            prefs[Keys.CLOUD_SYNC_LAST_SYNCED_AT] = timestampMillis
            prefs[Keys.CLOUD_SYNC_PENDING_PUSH] = false
            prefs[Keys.CLOUD_SYNC_NEEDS_REAUTH] = false
            prefs.remove(Keys.CLOUD_SYNC_LAST_ERROR)
            if (!remoteFileId.isNullOrBlank()) prefs[Keys.CLOUD_SYNC_REMOTE_FILE_ID] = remoteFileId
            if (!headRevisionId.isNullOrBlank()) prefs[Keys.CLOUD_SYNC_LAST_HEAD_REVISION_ID] = headRevisionId
            if (!summary.isNullOrBlank()) prefs[Keys.CLOUD_SYNC_LAST_SUMMARY] = summary
        }
    }

    suspend fun recordCloudSyncError(message: String, needsReauth: Boolean = false) {
        context.indexDataStore.edit { prefs ->
            prefs[Keys.CLOUD_SYNC_LAST_ERROR] = message
            prefs[Keys.CLOUD_SYNC_NEEDS_REAUTH] = needsReauth
        }
    }

    private fun stampPref(
        prefs: androidx.datastore.preferences.core.MutablePreferences,
        key: String,
        timestampMillis: Long,
    ) {
        val map = decodeTimestamps(prefs[Keys.PORTABLE_PREF_TIMESTAMPS_JSON]).toMutableMap()
        map[key] = timestampMillis
        prefs[Keys.PORTABLE_PREF_TIMESTAMPS_JSON] = HttpClientFactory.json.encodeToString(map)
    }

    private fun decodeTimestamps(rawJson: String?): Map<String, Long> {
        if (rawJson.isNullOrBlank()) return emptyMap()
        return runCatching {
            HttpClientFactory.json.decodeFromString<Map<String, Long>>(rawJson)
        }.getOrDefault(emptyMap())
    }

    private fun decryptSecret(stored: String?): String =
        if (stored.isNullOrEmpty()) "" else secretCipher.decrypt(stored)

    companion object {
        fun stripBearerPrefix(raw: String): String {
            var value = raw.trim()
            while (value.startsWith("bearer ", ignoreCase = true)) {
                value = value.substring(7).trim()
            }
            return value
        }

        fun encodeLibbyLibraries(libraries: List<ConfiguredLibbyLibrary>): String =
            HttpClientFactory.json.encodeToString(libraries)

        fun decodeLibbyLibraries(rawJson: String?): List<ConfiguredLibbyLibrary> {
            if (rawJson.isNullOrBlank()) return ConfiguredLibbyLibrary.DEFAULT_LIBRARIES
            return runCatching {
                HttpClientFactory.json.decodeFromString<List<ConfiguredLibbyLibrary>>(rawJson)
            }.getOrDefault(ConfiguredLibbyLibrary.DEFAULT_LIBRARIES)
        }
    }
}
