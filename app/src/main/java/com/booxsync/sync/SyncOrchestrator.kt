package com.booxsync.sync

import android.content.Context
import com.booxsync.data.SettingsRepository
import com.booxsync.data.SyncSettings
import com.booxsync.data.calibre.CalibreApiClient
import com.booxsync.data.calibre.DownloadedBooksStore
import com.booxsync.data.calibre.MetadataCalibreParser
import com.booxsync.data.onyx.OnyxMetadataReader
import com.booxsync.model.CalibreColumnInfo
import com.booxsync.model.CalibreLibraryInfo
import com.booxsync.model.DiagnosticsSnapshot
import com.booxsync.model.SyncAction
import com.booxsync.model.SyncPlanItem
import com.booxsync.model.SyncReport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

class SyncAlreadyRunningException : IllegalStateException("A sync is already in progress.")

class MissingCalibreColumnsException(
    val libraryId: String,
    val missingColumns: List<String>,
    val availableColumns: List<CalibreColumnInfo>
) : IllegalStateException(buildMessage(libraryId, missingColumns, availableColumns)) {
    companion object {
        private fun buildMessage(
            libraryId: String,
            missingColumns: List<String>,
            availableColumns: List<CalibreColumnInfo>
        ): String {
            val availableStr = if (availableColumns.isEmpty()) {
                "(none yet)"
            } else {
                availableColumns.joinToString(", ") { "${it.lookupName} (${it.datatype})" }
            }
            return "Calibre custom column(s) not configured in '$libraryId': ${missingColumns.joinToString(", ")}.\n" +
                "Available in Calibre: $availableStr.\n\n" +
                "Create them in Calibre (Preferences → Add your own columns, then restart Calibre), " +
                "or update/clear them in Settings."
        }
    }
}

data class ConnectionTestResult(
    val libraryInfo: CalibreLibraryInfo,
    val selectedLibraryId: String,
    val customColumns: List<CalibreColumnInfo>
)

/**
 * Orchestrates reading NeoReader metadata, loading `metadata.calibre`, fetching
 * Calibre Content Server catalog, matching books, and pushing custom column updates.
 */
class SyncOrchestrator(
    private val context: Context,
    private val settingsRepository: SettingsRepository
) {
    private val onyxReader = OnyxMetadataReader(context.contentResolver)

    suspend fun testConnection(settings: SyncSettings): Result<ConnectionTestResult> =
        withContext(Dispatchers.IO) {
            runCatching {
                require(settings.serverUrl.isNotBlank()) { "Please enter your Calibre Content Server URL first." }
                val client = CalibreApiClient(
                    rawServerUrl = settings.serverUrl,
                    username = settings.username,
                    password = settings.password,
                    trustedCertSha256 = settings.trustedCertSha256
                )
                val info = client.getLibraryInfo()
                val targetLibraryId = settings.libraryId.takeIf { it.isNotBlank() && info.libraries.containsKey(it) }
                    ?: info.defaultLibraryId
                val customColumns = client.getCustomColumns(targetLibraryId)
                ConnectionTestResult(
                    libraryInfo = info,
                    selectedLibraryId = targetLibraryId,
                    customColumns = customColumns
                )
            }
        }

    suspend fun runDiagnostics(settings: SyncSettings): DiagnosticsSnapshot =
        withContext(Dispatchers.IO) {
            val base = onyxReader.inspectProvider(maxSampleRows = 5)
            val metaLoad = MetadataCalibreParser.loadFromDevice(
                context = context,
                customUriString = settings.metadataCalibreUri.ifBlank { null }
            )
            base.copy(
                metadataCalibreSource = metaLoad.sourceDescription,
                metadataCalibreCount = metaLoad.books.size,
                metadataCalibreError = metaLoad.error
            )
        }

    suspend fun runSync(
        dryRun: Boolean = false,
        source: String = SettingsRepository.SOURCE_MANUAL,
        skipIfLocalUnchanged: Boolean = false
    ): Result<SyncReport> =
        withContext(Dispatchers.IO) {
            if (source == SettingsRepository.SOURCE_BACKGROUND) {
                if (!syncMutex.tryLock()) {
                    return@withContext Result.failure(SyncAlreadyRunningException())
                }
                try {
                    runSyncLocked(dryRun = dryRun, source = source, skipIfLocalUnchanged = skipIfLocalUnchanged)
                } finally {
                    syncMutex.unlock()
                }
            } else {
                syncMutex.withLock {
                    runSyncLocked(dryRun = dryRun, source = source, skipIfLocalUnchanged = skipIfLocalUnchanged)
                }
            }
        }

    private suspend fun runSyncLocked(
        dryRun: Boolean,
        source: String,
        skipIfLocalUnchanged: Boolean
    ): Result<SyncReport> = runCatching {
        val settings = settingsRepository.getSettings()
        require(settings.isServerConfigured) {
            "Calibre Content Server URL is not configured. Open Settings to configure it."
        }

        // 1. Read NeoReader books from Onyx ContentProvider (local only, zero network)
        val booxBooks = onyxReader
            .readBooks(finishedThresholdPercent = settings.finishedThresholdPercent)
            .getOrThrow()

        val localFingerprint = LocalStateFingerprint.compute(booxBooks, settings)
        if (!dryRun &&
            skipIfLocalUnchanged &&
            settings.lastSyncedLocalFingerprint.isNotBlank() &&
            localFingerprint == settings.lastSyncedLocalFingerprint
        ) {
            return@runCatching SyncReport(
                timestampMillis = System.currentTimeMillis(),
                dryRun = false,
                items = emptyList(),
                updatedCount = 0,
                unchangedCount = booxBooks.size,
                skippedCount = 0,
                unmatchedCount = 0,
                errorCount = 0,
                skippedNoLocalChanges = true
            )
        }

        // 2. Load optional metadata.calibre (USB) + local downloaded books manifest (Wi-Fi)
        val metaLoad = MetadataCalibreParser.loadFromDevice(
            context = context,
            customUriString = settings.metadataCalibreUri.ifBlank { null }
        )
        val downloadedDeviceBooks = DownloadedBooksStore(context).loadAsCalibreDeviceBooks()
        val combinedDeviceBooks = (downloadedDeviceBooks + metaLoad.books)
            .distinctBy { MetadataCalibreParser.normalizeRelativePath(it.lpath) }

        // 3. Connect to Calibre Content Server and load library catalog
        val client = CalibreApiClient(
            rawServerUrl = settings.serverUrl,
            username = settings.username,
            password = settings.password,
            trustedCertSha256 = settings.trustedCertSha256
        )
        val libInfo = client.getLibraryInfo()
        val libraryId = settings.libraryId.ifBlank { libInfo.defaultLibraryId }

        // 3b. Verify configured custom columns exist in Calibre and resolve their exact datatypes
        val availableColumns = client.getCustomColumns(libraryId)
        val effectiveSettings = validateAndResolveColumns(
            settings = settings,
            libraryId = libraryId,
            availableColumns = availableColumns
        )

        val calibreBooks = client.fetchAllBooks(libraryId)

        // 4. Match & compute diffs
        val matcher = BookMatcher(
            calibreLibraryBooks = calibreBooks,
            deviceBooks = combinedDeviceBooks
        )

        val finalItems = mutableListOf<SyncPlanItem>()
        val errors = mutableListOf<String>()

        for (booxBook in booxBooks) {
            val matchResult = matcher.match(booxBook)
            val planItem = SyncDiffEngine.buildPlanItem(booxBook, matchResult, effectiveSettings)

            if (!dryRun && planItem.action == SyncAction.UPDATE && planItem.matchedCalibreBook != null) {
                val updateResult = runCatching {
                    client.updateBookFields(
                        libraryId = libraryId,
                        bookId = planItem.matchedCalibreBook.bookId,
                        changes = planItem.plannedChanges
                    )
                }
                if (updateResult.isSuccess) {
                    finalItems += planItem
                } else {
                    val errMsg = updateResult.exceptionOrNull()?.message ?: "Unknown error"
                    errors += "${booxBook.title}: $errMsg"
                    finalItems += planItem.copy(
                        action = SyncAction.ERROR,
                        detail = errMsg
                    )
                }
            } else {
                finalItems += planItem
            }
        }

        val now = System.currentTimeMillis()
        val updated = finalItems.count { it.action == SyncAction.UPDATE }
        val unchanged = finalItems.count { it.action == SyncAction.UNCHANGED }
        val skipped = finalItems.count {
            it.action == SyncAction.SKIPPED_UNREAD || it.action == SyncAction.SKIPPED_NO_DOWNGRADE
        }
        val unmatched = finalItems.count { it.action == SyncAction.UNMATCHED }
        val errorCount = finalItems.count { it.action == SyncAction.ERROR }

        val report = SyncReport(
            timestampMillis = now,
            dryRun = dryRun,
            items = finalItems,
            updatedCount = updated,
            unchangedCount = unchanged,
            skippedCount = skipped,
            unmatchedCount = unmatched,
            errorCount = errorCount,
            errors = errors,
            metadataCalibreSource = metaLoad.sourceDescription,
            metadataCalibreCount = metaLoad.books.size
        )

        if (!dryRun) {
            val summary = buildString {
                append("Updated $updated")
                append(", unchanged $unchanged")
                if (unmatched > 0) append(", unmatched $unmatched")
                if (errorCount > 0) append(", errors $errorCount")
            }
            settingsRepository.recordLastSync(
                timestampMillis = now,
                summary = summary,
                source = source,
                localFingerprint = if (errorCount == 0) localFingerprint else null
            )
        }

        report
    }

    companion object {
        private val syncMutex = Mutex()
        internal fun validateAndResolveColumns(
            settings: SyncSettings,
            libraryId: String,
            availableColumns: List<CalibreColumnInfo>
        ): SyncSettings {
            val byLookup = availableColumns.associateBy { it.lookupName.lowercase() }

            val configured = listOf(
                SettingsRepository.normalizeColumnName(settings.progressColumn),
                SettingsRepository.normalizeColumnName(settings.readColumn),
                SettingsRepository.normalizeColumnName(settings.statusColumn),
                SettingsRepository.normalizeColumnName(settings.lastReadColumn)
            ).filter { it.isNotEmpty() }

            require(configured.isNotEmpty()) {
                "No Calibre custom columns are configured. Set at least one column (e.g. #progress or #read) in Settings."
            }

            val missing = configured.filter { it.lowercase() !in byLookup }
            if (missing.isNotEmpty()) {
                throw MissingCalibreColumnsException(
                    libraryId = libraryId,
                    missingColumns = missing,
                    availableColumns = availableColumns
                )
            }

            val progressMeta = byLookup[SettingsRepository.normalizeColumnName(settings.progressColumn).lowercase()]
            val readMeta = byLookup[SettingsRepository.normalizeColumnName(settings.readColumn).lowercase()]
            val statusMeta = byLookup[SettingsRepository.normalizeColumnName(settings.statusColumn).lowercase()]

            return settings.copy(
                progressColumnDatatype = progressMeta?.datatype ?: settings.progressColumnDatatype,
                readColumnDatatype = readMeta?.datatype ?: settings.readColumnDatatype,
                statusColumnDatatype = statusMeta?.datatype ?: settings.statusColumnDatatype
            )
        }
    }
}
