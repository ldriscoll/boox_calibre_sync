package com.booxsync.model

import kotlinx.serialization.json.JsonElement

enum class ReadingStatus(val displayLabel: String) {
    UNREAD("Unread"),
    READING("Reading"),
    FINISHED("Finished")
}

data class BooxBook(
    val id: String,
    val idString: String? = null,
    val uuid: String? = null,
    val title: String,
    val authors: List<String>,
    val filePath: String,
    val progressPercent: Double,
    val currentPage: Int? = null,
    val totalPages: Int? = null,
    val readingStatus: ReadingStatus,
    val lastAccessMillis: Long? = null,
    val rawProgress: String? = null
)

data class CalibreDeviceBook(
    val applicationId: Int?,
    val uuid: String?,
    val lpath: String,
    val title: String,
    val authors: List<String>,
    val identifiers: Map<String, String> = emptyMap()
)

data class CalibreColumnInfo(
    val lookupName: String,
    val displayName: String,
    val datatype: String,
    val enumValues: List<String> = emptyList()
)

data class CalibreLibraryInfo(
    val defaultLibraryId: String,
    val libraries: Map<String, String>
)

data class CalibreLibraryBook(
    val bookId: Int,
    val uuid: String?,
    val title: String,
    val authors: List<String>,
    val customValues: Map<String, JsonElement?> = emptyMap(),
    val formats: List<String> = emptyList(),
    val series: String? = null,
    val seriesIndex: Double? = null,
    val tags: List<String> = emptyList(),
    val timestamp: String? = null
)

enum class BookSortOption(
    val label: String,
    val calibreField: String,
    val sortOrder: String
) {
    RECENT("Recent", "timestamp", "desc"),
    TITLE("Title", "title", "asc"),
    AUTHOR("Author", "authors", "asc"),
    SERIES("Series", "series", "asc")
}

data class CalibreSearchPage(
    val libraryId: String,
    val books: List<CalibreLibraryBook>,
    val totalCount: Int,
    val offset: Int
)

data class DownloadedBookRecord(
    val bookId: Int,
    val uuid: String?,
    val libraryId: String,
    val title: String,
    val authors: List<String>,
    val format: String,
    val localPath: String,
    val downloadedAtMillis: Long
)

enum class MatchConfidence(val label: String) {
    METADATA_CALIBRE_PATH("Exact (metadata.calibre)"),
    UUID("Exact (UUID)"),
    TITLE_AND_AUTHOR("Title & Author"),
    TITLE_ONLY("Title Only"),
    UNMATCHED("Unmatched")
}

enum class SyncAction(val label: String) {
    UPDATE("Update"),
    UNCHANGED("Up to date"),
    SKIPPED_UNREAD("Skipped (Unread)"),
    SKIPPED_NO_DOWNGRADE("Skipped (Already Read)"),
    UNMATCHED("Unmatched"),
    ERROR("Error")
}

data class SyncPlanItem(
    val booxBook: BooxBook,
    val matchedCalibreBook: CalibreLibraryBook?,
    val matchConfidence: MatchConfidence,
    val plannedChanges: Map<String, JsonElement>,
    val action: SyncAction,
    val detail: String = ""
)

data class SyncReport(
    val timestampMillis: Long,
    val dryRun: Boolean,
    val items: List<SyncPlanItem>,
    val updatedCount: Int,
    val unchangedCount: Int,
    val skippedCount: Int,
    val unmatchedCount: Int,
    val errorCount: Int,
    val errors: List<String> = emptyList(),
    val metadataCalibreSource: String? = null,
    val metadataCalibreCount: Int = 0,
    val skippedNoLocalChanges: Boolean = false
)

data class BackgroundSyncWorkStatus(
    val stateLabel: String = "Not scheduled",
    val isScheduled: Boolean = false,
    val isRunning: Boolean = false,
    val nextScheduleTimeMillis: Long? = null,
    val runAttemptCount: Int = 0
)

data class DiagnosticsSnapshot(
    val providerUri: String,
    val providerReachable: Boolean,
    val providerError: String? = null,
    val columns: List<String> = emptyList(),
    val totalRowCount: Int = 0,
    val sampleRows: List<Map<String, String>> = emptyList(),
    val metadataCalibreSource: String? = null,
    val metadataCalibreCount: Int = 0,
    val metadataCalibreError: String? = null
)
