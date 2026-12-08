package com.booxsync.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "boox_calibre_sync_settings")

data class SyncSettings(
    val serverUrl: String = "",
    val username: String = "",
    val password: String = "",
    val trustedCertSha256: String = "",
    val libraryId: String = "",
    val progressColumn: String = "#progress",
    val progressColumnDatatype: String = "int",
    val readColumn: String = "#read",
    val readColumnDatatype: String = "bool",
    val statusColumn: String = "",
    val statusColumnDatatype: String = "text",
    val lastReadColumn: String = "#last_read",
    val finishedThresholdPercent: Int = 98,
    val onlySyncOpenedBooks: Boolean = true,
    val neverDowngradeReadStatus: Boolean = true,
    val metadataCalibreUri: String = "",
    val backgroundSyncEnabled: Boolean = false,
    val backgroundSyncIntervalHours: Long = 6L,
    val backgroundSyncOnlyWhenCharging: Boolean = false,
    val downloadFolder: String = "Books/Calibre",
    val preferredFormat: String = "EPUB",
    val showCoversInLibrary: Boolean = true,
    val lastSyncTimestampMillis: Long = 0L,
    val lastSyncSummary: String = "",
    val lastSyncSource: String = "",
    val lastBgRunTimestampMillis: Long = 0L,
    val lastBgRunStatus: String = "",
    val lastSyncedLocalFingerprint: String = ""
) {
    val isServerConfigured: Boolean
        get() = serverUrl.isNotBlank()

    fun normalizedForComparison(): SyncSettings = copy(
        serverUrl = serverUrl.trim(),
        username = username.trim(),
        libraryId = libraryId.trim(),
        progressColumn = SettingsRepository.normalizeColumnName(progressColumn),
        progressColumnDatatype = progressColumnDatatype.ifBlank { "int" },
        readColumn = SettingsRepository.normalizeColumnName(readColumn),
        readColumnDatatype = readColumnDatatype.ifBlank { "bool" },
        statusColumn = SettingsRepository.normalizeColumnName(statusColumn),
        statusColumnDatatype = statusColumnDatatype.ifBlank { "text" },
        lastReadColumn = SettingsRepository.normalizeColumnName(lastReadColumn),
        finishedThresholdPercent = finishedThresholdPercent.coerceIn(50, 100),
        backgroundSyncIntervalHours = backgroundSyncIntervalHours.coerceIn(1L, 168L),
        downloadFolder = downloadFolder.trim().trim('/').ifBlank { "Books/Calibre" },
        preferredFormat = preferredFormat.trim().uppercase().ifBlank { "EPUB" },
        // Exclude metadata managed independently of the Settings Save button
        trustedCertSha256 = "",
        metadataCalibreUri = "",
        lastSyncTimestampMillis = 0L,
        lastSyncSummary = "",
        lastSyncSource = "",
        lastBgRunTimestampMillis = 0L,
        lastBgRunStatus = "",
        lastSyncedLocalFingerprint = ""
    )

    fun hasEditableChangesComparedTo(saved: SyncSettings): Boolean =
        normalizedForComparison() != saved.normalizedForComparison()
}

class SettingsRepository(
    private val context: Context,
    private val credentialCipher: CredentialCipher = CredentialCipher()
) {

    private object Keys {
        val SERVER_URL = stringPreferencesKey("server_url")
        val USERNAME = stringPreferencesKey("username")
        // Legacy plaintext key; migrated automatically and removed on save
        val LEGACY_PASSWORD = stringPreferencesKey("password")
        val PASSWORD_ENCRYPTED = stringPreferencesKey("password_encrypted")
        val TRUSTED_CERT_SHA256 = stringPreferencesKey("trusted_cert_sha256")
        val LIBRARY_ID = stringPreferencesKey("library_id")
        val PROGRESS_COLUMN = stringPreferencesKey("progress_column")
        val PROGRESS_COLUMN_DATATYPE = stringPreferencesKey("progress_column_datatype")
        val READ_COLUMN = stringPreferencesKey("read_column")
        val READ_COLUMN_DATATYPE = stringPreferencesKey("read_column_datatype")
        val STATUS_COLUMN = stringPreferencesKey("status_column")
        val STATUS_COLUMN_DATATYPE = stringPreferencesKey("status_column_datatype")
        val LAST_READ_COLUMN = stringPreferencesKey("last_read_column")
        val FINISHED_THRESHOLD = intPreferencesKey("finished_threshold")
        val ONLY_SYNC_OPENED = booleanPreferencesKey("only_sync_opened")
        val NEVER_DOWNGRADE_READ = booleanPreferencesKey("never_downgrade_read")
        val METADATA_CALIBRE_URI = stringPreferencesKey("metadata_calibre_uri")
        val BG_SYNC_ENABLED = booleanPreferencesKey("bg_sync_enabled")
        val BG_SYNC_INTERVAL_HOURS = longPreferencesKey("bg_sync_interval_hours")
        val BG_SYNC_ONLY_CHARGING = booleanPreferencesKey("bg_sync_only_charging")
        val DOWNLOAD_FOLDER = stringPreferencesKey("download_folder")
        val PREFERRED_FORMAT = stringPreferencesKey("preferred_format")
        val SHOW_COVERS = booleanPreferencesKey("show_covers")
        val LAST_SYNC_TS = longPreferencesKey("last_sync_ts")
        val LAST_SYNC_SUMMARY = stringPreferencesKey("last_sync_summary")
        val LAST_SYNC_SOURCE = stringPreferencesKey("last_sync_source")
        val LAST_BG_RUN_TS = longPreferencesKey("last_bg_run_ts")
        val LAST_BG_RUN_STATUS = stringPreferencesKey("last_bg_run_status")
        val LAST_SYNCED_FINGERPRINT = stringPreferencesKey("last_synced_fingerprint")
    }

    val settingsFlow: Flow<SyncSettings> = context.dataStore.data.map { prefs ->
        val encryptedPassword = prefs[Keys.PASSWORD_ENCRYPTED]
        val resolvedPassword = when {
            !encryptedPassword.isNullOrEmpty() -> credentialCipher.decrypt(encryptedPassword)
            else -> prefs[Keys.LEGACY_PASSWORD] ?: ""
        }
        SyncSettings(
            serverUrl = prefs[Keys.SERVER_URL] ?: "",
            username = prefs[Keys.USERNAME] ?: "",
            password = resolvedPassword,
            trustedCertSha256 = prefs[Keys.TRUSTED_CERT_SHA256] ?: "",
            libraryId = prefs[Keys.LIBRARY_ID] ?: "",
            progressColumn = prefs[Keys.PROGRESS_COLUMN] ?: "#progress",
            progressColumnDatatype = prefs[Keys.PROGRESS_COLUMN_DATATYPE] ?: "int",
            readColumn = prefs[Keys.READ_COLUMN] ?: "#read",
            readColumnDatatype = prefs[Keys.READ_COLUMN_DATATYPE] ?: "bool",
            statusColumn = prefs[Keys.STATUS_COLUMN] ?: "",
            statusColumnDatatype = prefs[Keys.STATUS_COLUMN_DATATYPE] ?: "text",
            lastReadColumn = prefs[Keys.LAST_READ_COLUMN] ?: "#last_read",
            finishedThresholdPercent = prefs[Keys.FINISHED_THRESHOLD] ?: 98,
            onlySyncOpenedBooks = prefs[Keys.ONLY_SYNC_OPENED] ?: true,
            neverDowngradeReadStatus = prefs[Keys.NEVER_DOWNGRADE_READ] ?: true,
            metadataCalibreUri = prefs[Keys.METADATA_CALIBRE_URI] ?: "",
            backgroundSyncEnabled = prefs[Keys.BG_SYNC_ENABLED] ?: false,
            backgroundSyncIntervalHours = prefs[Keys.BG_SYNC_INTERVAL_HOURS] ?: 6L,
            backgroundSyncOnlyWhenCharging = prefs[Keys.BG_SYNC_ONLY_CHARGING] ?: false,
            downloadFolder = prefs[Keys.DOWNLOAD_FOLDER] ?: "Books/Calibre",
            preferredFormat = prefs[Keys.PREFERRED_FORMAT] ?: "EPUB",
            showCoversInLibrary = prefs[Keys.SHOW_COVERS] ?: true,
            lastSyncTimestampMillis = prefs[Keys.LAST_SYNC_TS] ?: 0L,
            lastSyncSummary = prefs[Keys.LAST_SYNC_SUMMARY] ?: "",
            lastSyncSource = prefs[Keys.LAST_SYNC_SOURCE] ?: "",
            lastBgRunTimestampMillis = prefs[Keys.LAST_BG_RUN_TS] ?: 0L,
            lastBgRunStatus = prefs[Keys.LAST_BG_RUN_STATUS] ?: "",
            lastSyncedLocalFingerprint = prefs[Keys.LAST_SYNCED_FINGERPRINT] ?: ""
        )
    }

    suspend fun migrateLegacyPasswordIfNeeded() {
        context.dataStore.edit { prefs ->
            val legacy = prefs[Keys.LEGACY_PASSWORD]
            if (!legacy.isNullOrEmpty() && prefs[Keys.PASSWORD_ENCRYPTED].isNullOrEmpty()) {
                prefs[Keys.PASSWORD_ENCRYPTED] = credentialCipher.encrypt(legacy)
            }
            if (prefs.contains(Keys.LEGACY_PASSWORD)) {
                prefs.remove(Keys.LEGACY_PASSWORD)
            }
        }
    }

    suspend fun getSettings(): SyncSettings = settingsFlow.first()

    suspend fun updateSettings(transform: (SyncSettings) -> SyncSettings) {
        val current = getSettings()
        val updated = transform(current)
        context.dataStore.edit { prefs ->
            prefs[Keys.SERVER_URL] = updated.serverUrl.trim()
            prefs[Keys.USERNAME] = updated.username.trim()
            prefs[Keys.PASSWORD_ENCRYPTED] = credentialCipher.encrypt(updated.password)
            prefs.remove(Keys.LEGACY_PASSWORD)
            prefs[Keys.TRUSTED_CERT_SHA256] = com.booxsync.data.calibre.TlsPinning.normalizeFingerprint(updated.trustedCertSha256)
            prefs[Keys.LIBRARY_ID] = updated.libraryId.trim()
            prefs[Keys.PROGRESS_COLUMN] = normalizeColumnName(updated.progressColumn)
            prefs[Keys.PROGRESS_COLUMN_DATATYPE] = updated.progressColumnDatatype.ifBlank { "int" }
            prefs[Keys.READ_COLUMN] = normalizeColumnName(updated.readColumn)
            prefs[Keys.READ_COLUMN_DATATYPE] = updated.readColumnDatatype.ifBlank { "bool" }
            prefs[Keys.STATUS_COLUMN] = normalizeColumnName(updated.statusColumn)
            prefs[Keys.STATUS_COLUMN_DATATYPE] = updated.statusColumnDatatype.ifBlank { "text" }
            prefs[Keys.LAST_READ_COLUMN] = normalizeColumnName(updated.lastReadColumn)
            prefs[Keys.FINISHED_THRESHOLD] = updated.finishedThresholdPercent.coerceIn(50, 100)
            prefs[Keys.ONLY_SYNC_OPENED] = updated.onlySyncOpenedBooks
            prefs[Keys.NEVER_DOWNGRADE_READ] = updated.neverDowngradeReadStatus
            prefs[Keys.METADATA_CALIBRE_URI] = updated.metadataCalibreUri
            prefs[Keys.BG_SYNC_ENABLED] = updated.backgroundSyncEnabled
            prefs[Keys.BG_SYNC_INTERVAL_HOURS] = updated.backgroundSyncIntervalHours.coerceIn(1L, 168L)
            prefs[Keys.BG_SYNC_ONLY_CHARGING] = updated.backgroundSyncOnlyWhenCharging
            prefs[Keys.DOWNLOAD_FOLDER] = updated.downloadFolder.trim().trim('/').ifBlank { "Books/Calibre" }
            prefs[Keys.PREFERRED_FORMAT] = updated.preferredFormat.trim().uppercase().ifBlank { "EPUB" }
            prefs[Keys.SHOW_COVERS] = updated.showCoversInLibrary
            prefs[Keys.LAST_SYNC_TS] = updated.lastSyncTimestampMillis
            prefs[Keys.LAST_SYNC_SUMMARY] = updated.lastSyncSummary
            prefs[Keys.LAST_SYNC_SOURCE] = updated.lastSyncSource
            prefs[Keys.LAST_BG_RUN_TS] = updated.lastBgRunTimestampMillis
            prefs[Keys.LAST_BG_RUN_STATUS] = updated.lastBgRunStatus
            prefs[Keys.LAST_SYNCED_FINGERPRINT] = updated.lastSyncedLocalFingerprint
        }
    }

    suspend fun recordLastSync(
        timestampMillis: Long,
        summary: String,
        source: String = SOURCE_MANUAL,
        localFingerprint: String? = null
    ) {
        context.dataStore.edit { prefs ->
            prefs[Keys.LAST_SYNC_TS] = timestampMillis
            prefs[Keys.LAST_SYNC_SUMMARY] = summary
            prefs[Keys.LAST_SYNC_SOURCE] = source
            if (localFingerprint != null) {
                prefs[Keys.LAST_SYNCED_FINGERPRINT] = localFingerprint
            }
        }
    }

    suspend fun recordBackgroundRun(timestampMillis: Long, status: String) {
        context.dataStore.edit { prefs ->
            prefs[Keys.LAST_BG_RUN_TS] = timestampMillis
            prefs[Keys.LAST_BG_RUN_STATUS] = status
        }
    }

    companion object {
        const val SOURCE_MANUAL = "manual"
        const val SOURCE_BACKGROUND = "background"

        fun normalizeColumnName(raw: String): String {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return ""
            return if (trimmed.startsWith("#")) trimmed else "#$trimmed"
        }
    }
}
