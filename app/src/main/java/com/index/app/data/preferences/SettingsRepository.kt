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
import com.index.app.data.backup.BackupPreferences
import com.index.app.data.remote.HttpClientFactory
import com.index.app.domain.model.ConfiguredLibbyLibrary
import com.index.app.domain.model.RadarFrequency
import com.index.app.domain.model.StreamingCatalog
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import java.util.Locale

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
) {
    val hasAutoBackupTarget: Boolean
        get() = !autoBackupUri.isNullOrBlank()
}

class SettingsRepository(
    private val context: Context,
    private val secretCipher: SecretCipher = AndroidKeystoreSecretCipher(),
) {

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
        context.indexDataStore.edit {
            it[Keys.TMDB_API_KEY] = if (clean.isEmpty()) "" else secretCipher.encrypt(clean)
        }
    }

    suspend fun setOmdbApiKey(key: String) {
        val clean = key.trim()
        context.indexDataStore.edit {
            it[Keys.OMDB_API_KEY] = if (clean.isEmpty()) "" else secretCipher.encrypt(clean)
        }
    }

    suspend fun setHardcoverToken(token: String) {
        val clean = stripBearerPrefix(token)
        context.indexDataStore.edit {
            it[Keys.HARDCOVER_TOKEN] = if (clean.isEmpty()) "" else secretCipher.encrypt(clean)
        }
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
        val clean = key.trim().ifBlank { "gadd" }
        context.indexDataStore.edit { prefs ->
            prefs[Keys.LIBBY_PINES_KEY] = clean
            val existing = prefs[Keys.LIBBY_LIBRARIES_JSON]?.let(::decodeLibbyLibraries)
                ?: ConfiguredLibbyLibrary.DEFAULT_LIBRARIES
            if (existing.isNotEmpty()) {
                val updated = existing.toMutableList()
                updated[0] = updated[0].copy(key = clean.lowercase(Locale.ROOT))
                prefs[Keys.LIBBY_LIBRARIES_JSON] = encodeLibbyLibraries(updated)
            }
        }
    }

    suspend fun setLibbyFultonKey(key: String) {
        val clean = key.trim().ifBlank { "afpls" }
        context.indexDataStore.edit { prefs ->
            prefs[Keys.LIBBY_FULTON_KEY] = clean
            val existing = prefs[Keys.LIBBY_LIBRARIES_JSON]?.let(::decodeLibbyLibraries)
                ?: ConfiguredLibbyLibrary.DEFAULT_LIBRARIES
            if (existing.size >= 2) {
                val updated = existing.toMutableList()
                updated[1] = updated[1].copy(key = clean.lowercase(Locale.ROOT))
                prefs[Keys.LIBBY_LIBRARIES_JSON] = encodeLibbyLibraries(updated)
            }
        }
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
        context.indexDataStore.edit { prefs ->
            prefs[Keys.LIBBY_LIBRARIES_JSON] = encodeLibbyLibraries(sanitized)
            sanitized.getOrNull(0)?.let { prefs[Keys.LIBBY_PINES_KEY] = it.key }
            sanitized.getOrNull(1)?.let { prefs[Keys.LIBBY_FULTON_KEY] = it.key }
        }
    }

    suspend fun setRadarFrequency(frequency: RadarFrequency) {
        context.indexDataStore.edit { it[Keys.RADAR_FREQUENCY] = frequency.name }
    }

    suspend fun setRadarAlertsEnabled(enabled: Boolean) {
        context.indexDataStore.edit { it[Keys.RADAR_ALERTS_ENABLED] = enabled }
    }

    suspend fun setYearlyGoals(books: Int, movies: Int, tv: Int) {
        context.indexDataStore.edit { prefs ->
            prefs[Keys.YEARLY_BOOK_GOAL] = books.coerceAtLeast(0)
            prefs[Keys.YEARLY_MOVIE_GOAL] = movies.coerceAtLeast(0)
            prefs[Keys.YEARLY_TV_GOAL] = tv.coerceAtLeast(0)
        }
    }

    suspend fun applyRestoredPreferences(prefs: BackupPreferences) {
        context.indexDataStore.edit { store ->
            store[Keys.STREAMING_PROVIDER_IDS] = prefs.selectedStreamingProviderIds.sorted().joinToString(",")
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
            }
            prefs.radarFrequency?.let { freqName ->
                runCatching { RadarFrequency.valueOf(freqName) }.getOrNull()?.let {
                    store[Keys.RADAR_FREQUENCY] = it.name
                }
            }
            store[Keys.YEARLY_BOOK_GOAL] = prefs.yearlyBookGoal.coerceAtLeast(0)
            store[Keys.YEARLY_MOVIE_GOAL] = prefs.yearlyMovieGoal.coerceAtLeast(0)
            store[Keys.YEARLY_TV_GOAL] = prefs.yearlyTvGoal.coerceAtLeast(0)
            store[Keys.USE_DYNAMIC_COLOR] = prefs.useDynamicColor
            prefs.useGridView?.let { store[Keys.USE_GRID_VIEW] = it }
            prefs.tmdbApiKey?.trim()?.takeIf { it.isNotEmpty() }?.let {
                store[Keys.TMDB_API_KEY] = secretCipher.encrypt(it)
            }
            prefs.omdbApiKey?.trim()?.takeIf { it.isNotEmpty() }?.let {
                store[Keys.OMDB_API_KEY] = secretCipher.encrypt(it)
            }
            prefs.hardcoverToken?.let(::stripBearerPrefix)?.takeIf { it.isNotEmpty() }?.let {
                store[Keys.HARDCOVER_TOKEN] = secretCipher.encrypt(it)
            }
            prefs.hardcoverAutoSync?.let { store[Keys.HARDCOVER_AUTO_SYNC] = it }
            prefs.letterboxdUsername?.trim()?.removePrefix("@")?.takeIf { it.isNotEmpty() }?.let {
                store[Keys.LETTERBOXD_USERNAME] = it
            }
            prefs.radarAlertsEnabled?.let { store[Keys.RADAR_ALERTS_ENABLED] = it }
        }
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
