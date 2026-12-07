package com.booxsync.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.booxsync.data.SettingsRepository
import com.booxsync.data.SyncSettings
import com.booxsync.data.onyx.OnyxMetadataReader
import com.booxsync.model.BooxBook
import com.booxsync.model.CalibreColumnInfo
import com.booxsync.model.DiagnosticsSnapshot
import com.booxsync.model.SyncReport
import com.booxsync.sync.ConnectionTestResult
import com.booxsync.sync.SyncOrchestrator
import com.booxsync.sync.SyncScheduler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class MainUiState(
    val isLoadingLocal: Boolean = false,
    val localBooks: List<BooxBook> = emptyList(),
    val localError: String? = null,
    val isSyncing: Boolean = false,
    val syncReport: SyncReport? = null,
    val syncError: String? = null,
    val isTestingConnection: Boolean = false,
    val connectionMessage: String? = null,
    val connectionSuccess: Boolean? = null,
    val discoveredLibraries: Map<String, String> = emptyMap(),
    val discoveredColumns: List<CalibreColumnInfo> = emptyList(),
    val diagnostics: DiagnosticsSnapshot? = null,
    val isLoadingDiagnostics: Boolean = false,
    val settingsSavedBanner: String? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val settingsRepository = SettingsRepository(appContext)
    private val orchestrator = SyncOrchestrator(appContext, settingsRepository)
    private val onyxReader = OnyxMetadataReader(appContext.contentResolver)

    val settings: StateFlow<SyncSettings> = settingsRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, SyncSettings())

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    init {
        refreshLocalBooks()
    }

    fun refreshLocalBooks() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingLocal = true, localError = null) }
            val currentSettings = settingsRepository.getSettings()
            val result = withContext(Dispatchers.IO) {
                onyxReader.readBooks(finishedThresholdPercent = currentSettings.finishedThresholdPercent)
            }
            result.fold(
                onSuccess = { books ->
                    _uiState.update {
                        it.copy(isLoadingLocal = false, localBooks = books, localError = null)
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(isLoadingLocal = false, localError = err.message ?: "Unable to read NeoReader data")
                    }
                }
            )
        }
    }

    fun runSync(dryRun: Boolean) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSyncing = true, syncError = null) }
            val result = orchestrator.runSync(dryRun = dryRun)
            result.fold(
                onSuccess = { report ->
                    _uiState.update {
                        it.copy(
                            isSyncing = false,
                            syncReport = report,
                            syncError = null,
                            localBooks = report.items.map { item -> item.booxBook }
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isSyncing = false,
                            syncError = err.message ?: "Sync failed"
                        )
                    }
                }
            )
        }
    }

    fun testConnection(draftSettings: SyncSettings) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(
                    isTestingConnection = true,
                    connectionMessage = null,
                    connectionSuccess = null
                )
            }
            val result: Result<ConnectionTestResult> = orchestrator.testConnection(draftSettings)
            result.fold(
                onSuccess = { res ->
                    _uiState.update {
                        it.copy(
                            isTestingConnection = false,
                            connectionSuccess = true,
                            connectionMessage = "Connected! Found ${res.libraryInfo.libraries.size} library(ies) and ${res.customColumns.size} custom column(s).",
                            discoveredLibraries = res.libraryInfo.libraries,
                            discoveredColumns = res.customColumns
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isTestingConnection = false,
                            connectionSuccess = false,
                            connectionMessage = err.message ?: "Connection failed"
                        )
                    }
                }
            )
        }
    }

    fun saveSettings(updated: SyncSettings) {
        viewModelScope.launch {
            settingsRepository.updateSettings {
                updated.copy(
                    lastSyncTimestampMillis = it.lastSyncTimestampMillis,
                    lastSyncSummary = it.lastSyncSummary
                )
            }
            SyncScheduler.applySchedule(
                context = appContext,
                enabled = updated.backgroundSyncEnabled,
                intervalHours = updated.backgroundSyncIntervalHours
            )
            _uiState.update { it.copy(settingsSavedBanner = "Settings saved.") }
            refreshLocalBooks()
        }
    }

    fun clearSettingsBanner() {
        _uiState.update { it.copy(settingsSavedBanner = null) }
    }

    fun onMetadataCalibrePicked(uri: Uri) {
        viewModelScope.launch {
            runCatching {
                appContext.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            settingsRepository.updateSettings { it.copy(metadataCalibreUri = uri.toString()) }
            _uiState.update { it.copy(settingsSavedBanner = "Linked metadata.calibre file.") }
        }
    }

    fun clearMetadataCalibreUri() {
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(metadataCalibreUri = "") }
            _uiState.update { it.copy(settingsSavedBanner = "Cleared custom metadata.calibre selection (auto-detect enabled).") }
        }
    }

    fun loadDiagnostics() {
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingDiagnostics = true) }
            val currentSettings = settingsRepository.getSettings()
            val snapshot = orchestrator.runDiagnostics(currentSettings)
            _uiState.update { it.copy(isLoadingDiagnostics = false, diagnostics = snapshot) }
        }
    }

    fun buildDiagnosticsText(snapshot: DiagnosticsSnapshot): String = buildString {
        appendLine("=== Boox Calibre Sync Diagnostics ===")
        appendLine("Provider URI: ${snapshot.providerUri}")
        appendLine("Reachable: ${snapshot.providerReachable}")
        if (snapshot.providerError != null) appendLine("Provider Error: ${snapshot.providerError}")
        appendLine("Total Rows: ${snapshot.totalRowCount}")
        appendLine("Columns (${snapshot.columns.size}): ${snapshot.columns.joinToString(", ")}")
        appendLine()
        appendLine("metadata.calibre Source: ${snapshot.metadataCalibreSource ?: "Not found"}")
        appendLine("metadata.calibre Books: ${snapshot.metadataCalibreCount}")
        if (snapshot.metadataCalibreError != null) appendLine("metadata.calibre Error: ${snapshot.metadataCalibreError}")
        appendLine()
        appendLine("Sample Rows (${snapshot.sampleRows.size}):")
        snapshot.sampleRows.forEachIndexed { idx, row ->
            appendLine("--- Row ${idx + 1} ---")
            row.forEach { (k, v) -> appendLine("  $k = $v") }
        }
    }
}
