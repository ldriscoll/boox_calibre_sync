package com.booxsync.ui

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Environment
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.booxsync.data.SettingsRepository
import com.booxsync.data.SyncSettings
import com.booxsync.data.calibre.BookDownloader
import com.booxsync.data.calibre.CalibreApiClient
import com.booxsync.data.calibre.DownloadedBooksStore
import com.booxsync.data.calibre.MetadataCalibreParser
import com.booxsync.data.calibre.ServerCertificateInfo
import com.booxsync.data.calibre.TlsPinning
import com.booxsync.data.onyx.OnyxMetadataReader
import com.booxsync.model.BackgroundSyncWorkStatus
import com.booxsync.model.BookSortOption
import com.booxsync.model.BooxBook
import com.booxsync.model.CalibreColumnInfo
import com.booxsync.model.CalibreLibraryBook
import com.booxsync.model.DiagnosticsSnapshot
import com.booxsync.model.DownloadedBookRecord
import com.booxsync.model.SyncReport
import com.booxsync.sync.BookMatcher
import com.booxsync.sync.ConnectionTestResult
import com.booxsync.sync.MissingCalibreColumnsException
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
import java.io.File

data class LibraryUiState(
    val activeLibraryId: String = "",
    val books: List<CalibreLibraryBook> = emptyList(),
    val totalCount: Int = 0,
    val query: String = "",
    val sort: BookSortOption = BookSortOption.RECENT,
    val unreadOnly: Boolean = false,
    val isLoading: Boolean = false,
    val isLoadingMore: Boolean = false,
    val error: String? = null,
    val notice: String? = null,
    val downloadingProgress: Map<Int, Float> = emptyMap(),
    val downloadedByBookId: Map<Int, DownloadedBookRecord> = emptyMap(),
    val coverBitmaps: Map<Int, Bitmap> = emptyMap(),
    val hasLoadedOnce: Boolean = false
) {
    val canLoadMore: Boolean
        get() = books.size < totalCount && !isLoading && !isLoadingMore
}

data class MainUiState(
    val isLoadingLocal: Boolean = false,
    val localBooks: List<BooxBook> = emptyList(),
    val localError: String? = null,
    val isSyncing: Boolean = false,
    val syncReport: SyncReport? = null,
    val syncError: String? = null,
    val missingColumnsAlert: MissingCalibreColumnsException? = null,
    val isTestingConnection: Boolean = false,
    val connectionMessage: String? = null,
    val connectionSuccess: Boolean? = null,
    val discoveredLibraries: Map<String, String> = emptyMap(),
    val discoveredColumns: List<CalibreColumnInfo> = emptyList(),
    val diagnostics: DiagnosticsSnapshot? = null,
    val isLoadingDiagnostics: Boolean = false,
    val settingsSavedBanner: String? = null,
    val pendingCertificatePrompt: ServerCertificateInfo? = null,
    val library: LibraryUiState = LibraryUiState()
)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val appContext = application.applicationContext
    private val settingsRepository = SettingsRepository(appContext)
    private val orchestrator = SyncOrchestrator(appContext, settingsRepository)
    private val onyxReader = OnyxMetadataReader(appContext.contentResolver)
    private val downloadedStore = DownloadedBooksStore(appContext)

    private val coverInFlight = mutableSetOf<Int>()
    private val coverMissing = mutableSetOf<Int>()
    private var cachedApiClientKey: String = ""
    private var cachedApiClient: CalibreApiClient? = null
    private var pendingCertDraftSettings: SyncSettings? = null

    val settings: StateFlow<SyncSettings> = settingsRepository.settingsFlow
        .stateIn(viewModelScope, SharingStarted.Eagerly, SyncSettings())

    val backgroundSyncStatus: StateFlow<BackgroundSyncWorkStatus> = SyncScheduler.observeWorkStatus(appContext)
        .stateIn(viewModelScope, SharingStarted.Eagerly, BackgroundSyncWorkStatus())

    private val _uiState = MutableStateFlow(MainUiState())
    val uiState: StateFlow<MainUiState> = _uiState.asStateFlow()

    init {
        viewModelScope.launch(Dispatchers.IO) {
            settingsRepository.migrateLegacyPasswordIfNeeded()
        }
        refreshLocalBooks()
        refreshDownloadedRecords()
    }

    private fun getOrCreateClient(s: SyncSettings): CalibreApiClient {
        val key = "${s.serverUrl}|${s.username}|${s.password}|${s.trustedCertSha256}"
        val existing = cachedApiClient
        if (existing != null && cachedApiClientKey == key) return existing
        val created = CalibreApiClient(
            rawServerUrl = s.serverUrl,
            username = s.username,
            password = s.password,
            trustedCertSha256 = s.trustedCertSha256
        )
        cachedApiClient = created
        cachedApiClientKey = key
        return created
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
                    if (_uiState.value.library.books.isNotEmpty()) {
                        refreshDownloadedRecords()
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

    fun refreshDownloadedRecords() {
        viewModelScope.launch(Dispatchers.IO) {
            val libState = _uiState.value.library
            val currentSettings = settingsRepository.getSettings()
            val resolved = computeOnDeviceMap(
                calibreBooks = libState.books,
                libraryId = libState.activeLibraryId,
                settings = currentSettings
            )
            _uiState.update { state ->
                state.copy(library = state.library.copy(downloadedByBookId = resolved))
            }
        }
    }

    private fun computeOnDeviceMap(
        calibreBooks: List<CalibreLibraryBook>,
        libraryId: String,
        settings: SyncSettings
    ): Map<Int, DownloadedBookRecord> {
        val appDownloads = downloadedStore.loadExisting()
        val booxBooks = onyxReader.readBooks(settings.finishedThresholdPercent)
            .getOrElse { _uiState.value.localBooks }
        val metaLoad = MetadataCalibreParser.loadFromDevice(
            context = appContext,
            customUriString = settings.metadataCalibreUri.ifBlank { null }
        )
        val storageRoot = runCatching { Environment.getExternalStorageDirectory() }.getOrNull()
        val canCheckFiles = BookDownloader.hasStorageWriteAccess()

        val extraSearchDirs = buildList {
            metaLoad.sourceDescription
                ?.takeIf { it.startsWith("/") }
                ?.let { File(it).parentFile }
                ?.let { add(it) }
            val folder = settings.downloadFolder.trim().trim('/')
            if (storageRoot != null && folder.isNotEmpty()) {
                add(File(storageRoot, folder))
            }
        }

        return BookMatcher.resolveOnDeviceBooks(
            calibreBooks = calibreBooks,
            libraryId = libraryId,
            appDownloads = appDownloads,
            booxBooks = booxBooks,
            usbDeviceBooks = metaLoad.books,
            resolveUsbFilePath = { lpath ->
                storageRoot?.let { root ->
                    BookMatcher.resolveStorageFileForLpath(root, lpath, extraSearchDirs)
                }
            },
            fileExists = { path ->
                if (canCheckFiles) File(path).exists() else true
            },
            resolveExistingDownloadPath = { book ->
                if (storageRoot == null || !canCheckFiles) {
                    null
                } else {
                    val orderedFormats = buildList {
                        BookDownloader.chooseBestFormat(book.formats, settings.preferredFormat)?.let { add(it) }
                        addAll(book.formats.map { it.trim().uppercase() })
                    }.filter { it.isNotEmpty() }.distinct()
                    orderedFormats.firstNotNullOfOrNull { fmt ->
                        val target = BookDownloader.buildTargetFile(
                            storageRoot = storageRoot,
                            downloadFolder = settings.downloadFolder,
                            book = book,
                            format = fmt
                        )
                        if (target.exists() && target.isFile) fmt to target.absolutePath else null
                    }
                }
            }
        )
    }

    fun loadLibrary(
        query: String = _uiState.value.library.query,
        sort: BookSortOption = _uiState.value.library.sort,
        unreadOnly: Boolean = _uiState.value.library.unreadOnly
    ) {
        viewModelScope.launch {
            val currentSettings = settingsRepository.getSettings()
            if (!currentSettings.isServerConfigured) {
                _uiState.update {
                    it.copy(
                        library = it.library.copy(
                            query = query,
                            sort = sort,
                            unreadOnly = unreadOnly,
                            error = "Configure your Calibre Content Server in Settings first."
                        )
                    )
                }
                return@launch
            }

            _uiState.update {
                it.copy(
                    library = it.library.copy(
                        query = query,
                        sort = sort,
                        unreadOnly = unreadOnly,
                        isLoading = true,
                        error = null,
                        notice = null
                    )
                )
            }

            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val client = getOrCreateClient(currentSettings)
                    val libraryId = resolveLibraryId(client, currentSettings)
                    val effectiveQuery = buildEffectiveQuery(query, unreadOnly, currentSettings)
                    val page = client.searchBooks(
                        libraryId = libraryId,
                        query = effectiveQuery,
                        sort = sort,
                        offset = 0,
                        limit = LIBRARY_PAGE_SIZE
                    )
                    val onDevice = computeOnDeviceMap(page.books, page.libraryId, currentSettings)
                    page to onDevice
                }
            }

            result.fold(
                onSuccess = { (page, onDevice) ->
                    _uiState.update { state ->
                        state.copy(
                            library = state.library.copy(
                                activeLibraryId = page.libraryId,
                                books = page.books,
                                totalCount = page.totalCount,
                                downloadedByBookId = onDevice,
                                isLoading = false,
                                error = null,
                                hasLoadedOnce = true
                            )
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update { state ->
                        state.copy(
                            library = state.library.copy(
                                isLoading = false,
                                error = err.message ?: "Failed to load Calibre library",
                                hasLoadedOnce = true
                            )
                        )
                    }
                }
            )
        }
    }

    fun loadMoreLibrary() {
        val lib = _uiState.value.library
        if (!lib.canLoadMore) return

        viewModelScope.launch {
            val currentSettings = settingsRepository.getSettings()
            if (!currentSettings.isServerConfigured) return@launch

            _uiState.update { it.copy(library = it.library.copy(isLoadingMore = true, error = null)) }

            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val client = getOrCreateClient(currentSettings)
                    val libraryId = lib.activeLibraryId.ifBlank { resolveLibraryId(client, currentSettings) }
                    val effectiveQuery = buildEffectiveQuery(lib.query, lib.unreadOnly, currentSettings)
                    val page = client.searchBooks(
                        libraryId = libraryId,
                        query = effectiveQuery,
                        sort = lib.sort,
                        offset = lib.books.size,
                        limit = LIBRARY_PAGE_SIZE
                    )
                    val merged = (lib.books + page.books).distinctBy { it.bookId }
                    val onDevice = computeOnDeviceMap(merged, page.libraryId, currentSettings)
                    Triple(page, merged, onDevice)
                }
            }

            result.fold(
                onSuccess = { (page, merged, onDevice) ->
                    _uiState.update { state ->
                        state.copy(
                            library = state.library.copy(
                                activeLibraryId = page.libraryId,
                                books = merged,
                                totalCount = page.totalCount,
                                downloadedByBookId = onDevice,
                                isLoadingMore = false,
                                error = null
                            )
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update { state ->
                        state.copy(
                            library = state.library.copy(
                                isLoadingMore = false,
                                error = err.message ?: "Failed to load more books"
                            )
                        )
                    }
                }
            )
        }
    }

    fun loadCoverIfNeeded(bookId: Int) {
        val libState = _uiState.value.library
        if (libState.coverBitmaps.containsKey(bookId)) return
        if (bookId in coverInFlight || bookId in coverMissing) return
        val libraryId = libState.activeLibraryId.ifBlank { return }

        coverInFlight += bookId
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val currentSettings = settingsRepository.getSettings()
                if (!currentSettings.showCoversInLibrary || !currentSettings.isServerConfigured) return@launch
                val client = getOrCreateClient(currentSettings)
                val bytes = client.fetchCoverThumbnail(libraryId = libraryId, bookId = bookId)
                if (bytes == null) {
                    coverMissing += bookId
                    return@launch
                }
                val bitmap = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                if (bitmap == null) {
                    coverMissing += bookId
                    return@launch
                }
                _uiState.update { state ->
                    val currentMap = state.library.coverBitmaps
                    // Cap in-memory thumbnail cache to keep RAM lean on e-reader
                    val trimmed = if (currentMap.size >= MAX_COVER_CACHE_SIZE) {
                        currentMap.entries.drop(30).associate { it.key to it.value }
                    } else {
                        currentMap
                    }
                    state.copy(
                        library = state.library.copy(
                            coverBitmaps = trimmed + (bookId to bitmap)
                        )
                    )
                }
            } finally {
                coverInFlight -= bookId
            }
        }
    }

    fun downloadBook(book: CalibreLibraryBook, requestedFormat: String? = null) {
        val lib = _uiState.value.library
        if (lib.downloadingProgress.containsKey(book.bookId)) return

        viewModelScope.launch {
            val currentSettings = settingsRepository.getSettings()
            val format = requestedFormat
                ?: BookDownloader.chooseBestFormat(book.formats, currentSettings.preferredFormat)

            if (format.isNullOrBlank()) {
                _uiState.update {
                    it.copy(
                        library = it.library.copy(
                            error = "'${book.title}' has no downloadable ebook formats in Calibre."
                        )
                    )
                }
                return@launch
            }

            _uiState.update { state ->
                state.copy(
                    library = state.library.copy(
                        error = null,
                        notice = null,
                        downloadingProgress = state.library.downloadingProgress + (book.bookId to 0f)
                    )
                )
            }

            val client = getOrCreateClient(currentSettings)
            val libraryId = withContext(Dispatchers.IO) {
                lib.activeLibraryId.ifBlank { resolveLibraryId(client, currentSettings) }
            }

            val result = BookDownloader.downloadBook(
                context = appContext,
                client = client,
                store = downloadedStore,
                settings = currentSettings,
                libraryId = libraryId,
                book = book,
                format = format,
                onProgress = { progress ->
                    _uiState.update { state ->
                        state.copy(
                            library = state.library.copy(
                                downloadingProgress = state.library.downloadingProgress + (book.bookId to progress)
                            )
                        )
                    }
                }
            )

            result.fold(
                onSuccess = { record ->
                    _uiState.update { state ->
                        state.copy(
                            library = state.library.copy(
                                downloadingProgress = state.library.downloadingProgress - book.bookId,
                                downloadedByBookId = state.library.downloadedByBookId + (book.bookId to record),
                                notice = "Downloaded '${book.title}' (${record.format}) to /${currentSettings.downloadFolder}"
                            )
                        )
                    }
                    refreshLocalBooks()
                },
                onFailure = { err ->
                    _uiState.update { state ->
                        state.copy(
                            library = state.library.copy(
                                downloadingProgress = state.library.downloadingProgress - book.bookId,
                                error = err.message ?: "Download failed for '${book.title}'"
                            )
                        )
                    }
                }
            )
        }
    }

    fun openDownloadedBook(record: DownloadedBookRecord) {
        val result = BookDownloader.openBookInReader(appContext, record.localPath)
        result.onFailure { err ->
            _uiState.update { state ->
                state.copy(library = state.library.copy(error = err.message ?: "Unable to open book"))
            }
            refreshDownloadedRecords()
        }
    }

    fun dismissLibraryMessage() {
        _uiState.update { it.copy(library = it.library.copy(error = null, notice = null)) }
    }

    private suspend fun resolveLibraryId(client: CalibreApiClient, settings: SyncSettings): String {
        if (settings.libraryId.isNotBlank()) return settings.libraryId
        return client.getLibraryInfo().defaultLibraryId
    }

    private fun buildEffectiveQuery(
        rawQuery: String,
        unreadOnly: Boolean,
        settings: SyncSettings
    ): String {
        val parts = mutableListOf<String>()
        if (rawQuery.isNotBlank()) parts += rawQuery.trim()
        if (unreadOnly) {
            val readCol = SettingsRepository.normalizeColumnName(settings.readColumn)
            if (readCol.isNotEmpty()) {
                when (settings.readColumnDatatype.lowercase()) {
                    "bool" -> parts += "not $readCol:true"
                    "text", "enumeration" -> parts += "not $readCol:\"=Read\""
                    else -> parts += "not $readCol:true"
                }
            }
        }
        return parts.joinToString(" and ")
    }

    fun runSync(dryRun: Boolean) {
        viewModelScope.launch {
            _uiState.update { it.copy(isSyncing = true, syncError = null, missingColumnsAlert = null) }
            val result = orchestrator.runSync(dryRun = dryRun)
            result.fold(
                onSuccess = { report ->
                    _uiState.update {
                        it.copy(
                            isSyncing = false,
                            syncReport = report,
                            syncError = null,
                            missingColumnsAlert = null,
                            localBooks = report.items.map { item -> item.booxBook }
                        )
                    }
                    if (_uiState.value.library.books.isNotEmpty()) {
                        refreshDownloadedRecords()
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isSyncing = false,
                            syncError = err.message ?: "Sync failed",
                            missingColumnsAlert = err as? MissingCalibreColumnsException
                        )
                    }
                }
            )
        }
    }

    fun dismissMissingColumnsAlert() {
        _uiState.update { it.copy(missingColumnsAlert = null) }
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
                    val isHttps = CalibreApiClient.normalizeServerUrl(draftSettings.serverUrl)
                        .startsWith("https://", ignoreCase = true)
                    if (isHttps && isTlsTrustFailure(err)) {
                        val certInfo = withContext(Dispatchers.IO) {
                            runCatching { TlsPinning.inspectServerCertificate(draftSettings.serverUrl) }.getOrNull()
                        }
                        if (certInfo != null) {
                            pendingCertDraftSettings = draftSettings
                            _uiState.update {
                                it.copy(
                                    isTestingConnection = false,
                                    connectionSuccess = false,
                                    connectionMessage = "Untrusted HTTPS certificate. Review and trust it to continue.",
                                    pendingCertificatePrompt = certInfo
                                )
                            }
                            return@fold
                        }
                    }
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

    fun inspectServerCertificate(draftSettings: SyncSettings) {
        viewModelScope.launch {
            _uiState.update {
                it.copy(isTestingConnection = true, connectionMessage = null, connectionSuccess = null)
            }
            val result = withContext(Dispatchers.IO) {
                runCatching { TlsPinning.inspectServerCertificate(draftSettings.serverUrl) }
            }
            result.fold(
                onSuccess = { certInfo ->
                    pendingCertDraftSettings = draftSettings
                    _uiState.update {
                        it.copy(
                            isTestingConnection = false,
                            pendingCertificatePrompt = certInfo
                        )
                    }
                },
                onFailure = { err ->
                    _uiState.update {
                        it.copy(
                            isTestingConnection = false,
                            connectionSuccess = false,
                            connectionMessage = err.message ?: "Unable to read server certificate"
                        )
                    }
                }
            )
        }
    }

    fun trustPendingCertificate() {
        val cert = _uiState.value.pendingCertificatePrompt ?: return
        val draft = (pendingCertDraftSettings ?: settings.value).copy(
            trustedCertSha256 = cert.sha256Fingerprint
        )
        pendingCertDraftSettings = null
        viewModelScope.launch {
            settingsRepository.updateSettings {
                it.copy(trustedCertSha256 = cert.sha256Fingerprint)
            }
            cachedApiClient = null
            _uiState.update {
                it.copy(
                    pendingCertificatePrompt = null,
                    settingsSavedBanner = "Pinned HTTPS certificate (${cert.sha256Fingerprint.take(23)}…)."
                )
            }
            testConnection(draft)
        }
    }

    fun dismissCertificatePrompt() {
        pendingCertDraftSettings = null
        _uiState.update { it.copy(pendingCertificatePrompt = null) }
    }

    fun clearTrustedCertificate() {
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(trustedCertSha256 = "") }
            cachedApiClient = null
            _uiState.update {
                it.copy(settingsSavedBanner = "Cleared pinned HTTPS certificate.")
            }
        }
    }

    private fun isTlsTrustFailure(error: Throwable): Boolean {
        var cur: Throwable? = error
        while (cur != null) {
            if (cur is javax.net.ssl.SSLHandshakeException ||
                cur is javax.net.ssl.SSLPeerUnverifiedException ||
                cur is java.security.cert.CertificateException ||
                cur is java.security.cert.CertPathValidatorException
            ) {
                return true
            }
            cur = cur.cause
        }
        return false
    }

    fun saveSettings(updated: SyncSettings) {
        viewModelScope.launch {
            settingsRepository.updateSettings {
                updated.copy(
                    lastSyncTimestampMillis = it.lastSyncTimestampMillis,
                    lastSyncSummary = it.lastSyncSummary,
                    lastSyncSource = it.lastSyncSource,
                    lastBgRunTimestampMillis = it.lastBgRunTimestampMillis,
                    lastBgRunStatus = it.lastBgRunStatus,
                    lastSyncedLocalFingerprint = it.lastSyncedLocalFingerprint
                )
            }
            SyncScheduler.applySchedule(
                context = appContext,
                enabled = updated.backgroundSyncEnabled && updated.isServerConfigured,
                intervalHours = updated.backgroundSyncIntervalHours,
                onlyWhenCharging = updated.backgroundSyncOnlyWhenCharging
            )
            // Reset cover cache if server or library changed
            coverInFlight.clear()
            coverMissing.clear()
            _uiState.update {
                it.copy(
                    settingsSavedBanner = "Settings saved.",
                    library = it.library.copy(
                        coverBitmaps = emptyMap(),
                        hasLoadedOnce = false
                    )
                )
            }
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
            if (_uiState.value.library.books.isNotEmpty()) {
                refreshDownloadedRecords()
            }
        }
    }

    fun clearMetadataCalibreUri() {
        viewModelScope.launch {
            settingsRepository.updateSettings { it.copy(metadataCalibreUri = "") }
            _uiState.update { it.copy(settingsSavedBanner = "Cleared custom metadata.calibre selection (auto-detect enabled).") }
            if (_uiState.value.library.books.isNotEmpty()) {
                refreshDownloadedRecords()
            }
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
        val currentSettings = settings.value
        val bgStatus = backgroundSyncStatus.value
        val batteryUnrestricted = SyncScheduler.isIgnoringBatteryOptimizations(appContext)
        val notifGranted = SyncScheduler.hasNotificationPermission(appContext)
        val df = java.text.DateFormat.getDateTimeInstance(
            java.text.DateFormat.SHORT,
            java.text.DateFormat.SHORT
        )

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
        appendLine("Wi-Fi Downloaded Books Tracked: ${_uiState.value.library.downloadedByBookId.size}")
        appendLine()
        appendLine("--- Background Sync ---")
        appendLine("Enabled: ${currentSettings.backgroundSyncEnabled} (every ${currentSettings.backgroundSyncIntervalHours}h, chargingOnly=${currentSettings.backgroundSyncOnlyWhenCharging})")
        appendLine("WorkManager State: ${bgStatus.stateLabel} (attempts=${bgStatus.runAttemptCount})")
        bgStatus.nextScheduleTimeMillis?.let { nextMs ->
            appendLine("Next Scheduled Window: ${df.format(java.util.Date(nextMs))}")
        }
        appendLine("Battery Optimization: ${if (batteryUnrestricted) "Unrestricted" else "Restricted"}")
        appendLine("Notifications Permission: ${if (notifGranted) "Granted" else "Denied"}")
        if (currentSettings.lastSyncTimestampMillis > 0L) {
            val src = currentSettings.lastSyncSource.ifBlank { "unknown" }
            appendLine("Last Full Sync ($src): ${df.format(java.util.Date(currentSettings.lastSyncTimestampMillis))} — ${currentSettings.lastSyncSummary}")
        }
        if (currentSettings.lastBgRunTimestampMillis > 0L) {
            appendLine("Last Background Check: ${df.format(java.util.Date(currentSettings.lastBgRunTimestampMillis))} — ${currentSettings.lastBgRunStatus}")
        }
        appendLine()
        appendLine("Sample Rows (${snapshot.sampleRows.size}):")
        snapshot.sampleRows.forEachIndexed { idx, row ->
            appendLine("--- Row ${idx + 1} ---")
            row.forEach { (k, v) -> appendLine("  $k = $v") }
        }
    }

    companion object {
        private const val LIBRARY_PAGE_SIZE = 30
        private const val MAX_COVER_CACHE_SIZE = 150
    }
}
