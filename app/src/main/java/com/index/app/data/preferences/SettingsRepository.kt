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
import com.index.app.domain.model.StreamingCatalog
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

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
    val radarAlertsEnabled: Boolean = false,
    val lastRadarSyncAt: Long? = null,
    val lastLetterboxdSyncAt: Long? = null,
    val useDynamicColor: Boolean = true,
    val autoBackupEnabled: Boolean = false,
    val autoBackupUri: String? = null,
    val autoBackupDisplayName: String? = null,
    val autoBackupHour: Int = 10,
    val autoBackupMinute: Int = 0,
    val lastAutoBackupAt: Long? = null,
    val lastAutoBackupError: String? = null,
) {
    val hasAutoBackupTarget: Boolean
        get() = !autoBackupUri.isNullOrBlank()
}

class SettingsRepository(private val context: Context) {

    private object Keys {
        val TMDB_API_KEY = stringPreferencesKey("tmdb_api_key")
        val OMDB_API_KEY = stringPreferencesKey("omdb_api_key")
        val HARDCOVER_TOKEN = stringPreferencesKey("hardcover_token")
        val HARDCOVER_AUTO_SYNC = booleanPreferencesKey("hardcover_auto_sync")
        val LETTERBOXD_USERNAME = stringPreferencesKey("letterboxd_username")
        val STREAMING_PROVIDER_IDS = stringPreferencesKey("streaming_provider_ids")
        val LIBBY_PINES_KEY = stringPreferencesKey("libby_pines_key")
        val LIBBY_FULTON_KEY = stringPreferencesKey("libby_fulton_key")
        val RADAR_ALERTS_ENABLED = booleanPreferencesKey("radar_alerts_enabled")
        val LAST_RADAR_SYNC_AT = longPreferencesKey("last_radar_sync_at")
        val LAST_LETTERBOXD_SYNC_AT = longPreferencesKey("last_letterboxd_sync_at")
        val USE_DYNAMIC_COLOR = booleanPreferencesKey("use_dynamic_color")
        val AUTO_BACKUP_ENABLED = booleanPreferencesKey("auto_backup_enabled")
        val AUTO_BACKUP_URI = stringPreferencesKey("auto_backup_uri")
        val AUTO_BACKUP_DISPLAY_NAME = stringPreferencesKey("auto_backup_display_name")
        val AUTO_BACKUP_HOUR = intPreferencesKey("auto_backup_hour")
        val AUTO_BACKUP_MINUTE = intPreferencesKey("auto_backup_minute")
        val LAST_AUTO_BACKUP_AT = longPreferencesKey("last_auto_backup_at")
        val LAST_AUTO_BACKUP_ERROR = stringPreferencesKey("last_auto_backup_error")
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

        UserSettings(
            tmdbApiKey = prefs[Keys.TMDB_API_KEY] ?: "",
            omdbApiKey = prefs[Keys.OMDB_API_KEY] ?: "",
            hardcoverToken = stripBearerPrefix(prefs[Keys.HARDCOVER_TOKEN] ?: ""),
            hardcoverAutoSync = prefs[Keys.HARDCOVER_AUTO_SYNC] ?: false,
            letterboxdUsername = prefs[Keys.LETTERBOXD_USERNAME] ?: "",
            selectedStreamingProviderIds = parsedProviders,
            libbyPinesKey = prefs[Keys.LIBBY_PINES_KEY]?.ifBlank { "gadd" } ?: "gadd",
            libbyFultonKey = prefs[Keys.LIBBY_FULTON_KEY]?.ifBlank { "afpls" } ?: "afpls",
            radarAlertsEnabled = prefs[Keys.RADAR_ALERTS_ENABLED] ?: false,
            lastRadarSyncAt = prefs[Keys.LAST_RADAR_SYNC_AT],
            lastLetterboxdSyncAt = prefs[Keys.LAST_LETTERBOXD_SYNC_AT],
            useDynamicColor = prefs[Keys.USE_DYNAMIC_COLOR] ?: true,
            autoBackupEnabled = prefs[Keys.AUTO_BACKUP_ENABLED] ?: false,
            autoBackupUri = prefs[Keys.AUTO_BACKUP_URI],
            autoBackupDisplayName = prefs[Keys.AUTO_BACKUP_DISPLAY_NAME],
            autoBackupHour = (prefs[Keys.AUTO_BACKUP_HOUR] ?: 10).coerceIn(0, 23),
            autoBackupMinute = (prefs[Keys.AUTO_BACKUP_MINUTE] ?: 0).coerceIn(0, 59),
            lastAutoBackupAt = prefs[Keys.LAST_AUTO_BACKUP_AT],
            lastAutoBackupError = prefs[Keys.LAST_AUTO_BACKUP_ERROR],
        )
    }

    suspend fun getSnapshot(): UserSettings = settingsFlow.first()

    suspend fun setTmdbApiKey(key: String) {
        context.indexDataStore.edit { it[Keys.TMDB_API_KEY] = key.trim() }
    }

    suspend fun setOmdbApiKey(key: String) {
        context.indexDataStore.edit { it[Keys.OMDB_API_KEY] = key.trim() }
    }

    suspend fun setHardcoverToken(token: String) {
        context.indexDataStore.edit { it[Keys.HARDCOVER_TOKEN] = stripBearerPrefix(token) }
    }

    suspend fun setHardcoverAutoSync(enabled: Boolean) {
        context.indexDataStore.edit { it[Keys.HARDCOVER_AUTO_SYNC] = enabled }
    }

    suspend fun setLetterboxdUsername(username: String) {
        context.indexDataStore.edit { it[Keys.LETTERBOXD_USERNAME] = username.trim().removePrefix("@") }
    }

    suspend fun setSelectedStreamingProviderIds(ids: Set<Int>) {
        context.indexDataStore.edit {
            it[Keys.STREAMING_PROVIDER_IDS] = ids.sorted().joinToString(",")
        }
    }

    suspend fun setLibbyPinesKey(key: String) {
        context.indexDataStore.edit { it[Keys.LIBBY_PINES_KEY] = key.trim().ifBlank { "gadd" } }
    }

    suspend fun setLibbyFultonKey(key: String) {
        context.indexDataStore.edit { it[Keys.LIBBY_FULTON_KEY] = key.trim().ifBlank { "afpls" } }
    }

    suspend fun setRadarAlertsEnabled(enabled: Boolean) {
        context.indexDataStore.edit { it[Keys.RADAR_ALERTS_ENABLED] = enabled }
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

    companion object {
        fun stripBearerPrefix(raw: String): String {
            var value = raw.trim()
            while (value.startsWith("bearer ", ignoreCase = true)) {
                value = value.substring(7).trim()
            }
            return value
        }
    }
}
