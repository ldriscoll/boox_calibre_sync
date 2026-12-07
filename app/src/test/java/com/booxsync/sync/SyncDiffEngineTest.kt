package com.booxsync.sync

import com.booxsync.data.SyncSettings
import com.booxsync.model.BooxBook
import com.booxsync.model.CalibreColumnInfo
import com.booxsync.model.CalibreLibraryBook
import com.booxsync.model.MatchConfidence
import com.booxsync.model.ReadingStatus
import com.booxsync.model.SyncAction
import kotlinx.serialization.json.JsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncDiffEngineTest {

    private val defaultSettings = SyncSettings(
        serverUrl = "http://192.168.1.50:8080",
        progressColumn = "#progress",
        progressColumnDatatype = "int",
        readColumn = "#read",
        readColumnDatatype = "bool",
        lastReadColumn = "#last_read",
        onlySyncOpenedBooks = true,
        neverDowngradeReadStatus = true
    )

    @Test
    fun buildsChangesForInProgressBook() {
        val boox = BooxBook(
            id = "1",
            title = "Dune",
            authors = listOf("Frank Herbert"),
            filePath = "/storage/emulated/0/Books/Dune.epub",
            progressPercent = 67.4,
            readingStatus = ReadingStatus.READING,
            lastAccessMillis = 1733590200000L
        )
        val calibre = CalibreLibraryBook(
            bookId = 10,
            uuid = "uuid-dune",
            title = "Dune",
            authors = listOf("Frank Herbert"),
            customValues = mapOf(
                "#progress" to JsonPrimitive(20),
                "#read" to JsonPrimitive(false)
            )
        )
        val plan = SyncDiffEngine.buildPlanItem(
            boox,
            BookMatchResult(calibre, MatchConfidence.METADATA_CALIBRE_PATH),
            defaultSettings
        )
        assertEquals(SyncAction.UPDATE, plan.action)
        assertEquals(JsonPrimitive(67), plan.plannedChanges["#progress"])
        // #read was already false, so it should not be redundantly written
        assertTrue("#read" !in plan.plannedChanges)
        assertTrue("#last_read" in plan.plannedChanges)
    }

    @Test
    fun skipsAlreadyReadBookWhenNeverDowngradeEnabled() {
        val boox = BooxBook(
            id = "1",
            title = "Dune",
            authors = listOf("Frank Herbert"),
            filePath = "/storage/emulated/0/Books/Dune.epub",
            progressPercent = 12.0,
            readingStatus = ReadingStatus.READING
        )
        val calibre = CalibreLibraryBook(
            bookId = 10,
            uuid = "uuid-dune",
            title = "Dune",
            authors = listOf("Frank Herbert"),
            customValues = mapOf("#read" to JsonPrimitive(true))
        )
        val plan = SyncDiffEngine.buildPlanItem(
            boox,
            BookMatchResult(calibre, MatchConfidence.METADATA_CALIBRE_PATH),
            defaultSettings
        )
        assertEquals(SyncAction.SKIPPED_NO_DOWNGRADE, plan.action)
    }

    @Test
    fun skipsUnreadBookWhenOnlySyncOpenedEnabled() {
        val boox = BooxBook(
            id = "1",
            title = "Dune",
            authors = listOf("Frank Herbert"),
            filePath = "/storage/emulated/0/Books/Dune.epub",
            progressPercent = 0.0,
            readingStatus = ReadingStatus.UNREAD
        )
        val calibre = CalibreLibraryBook(
            bookId = 10,
            uuid = "uuid-dune",
            title = "Dune",
            authors = listOf("Frank Herbert")
        )
        val plan = SyncDiffEngine.buildPlanItem(
            boox,
            BookMatchResult(calibre, MatchConfidence.METADATA_CALIBRE_PATH),
            defaultSettings
        )
        assertEquals(SyncAction.SKIPPED_UNREAD, plan.action)
    }

    @Test
    fun marksUnchangedWhenCalibreMatches() {
        val boox = BooxBook(
            id = "1",
            title = "Dune",
            authors = listOf("Frank Herbert"),
            filePath = "/storage/emulated/0/Books/Dune.epub",
            progressPercent = 100.0,
            readingStatus = ReadingStatus.FINISHED,
            lastAccessMillis = null
        )
        val calibre = CalibreLibraryBook(
            bookId = 10,
            uuid = "uuid-dune",
            title = "Dune",
            authors = listOf("Frank Herbert"),
            customValues = mapOf(
                "#progress" to JsonPrimitive(100),
                "#read" to JsonPrimitive(true)
            )
        )
        val plan = SyncDiffEngine.buildPlanItem(
            boox,
            BookMatchResult(calibre, MatchConfidence.METADATA_CALIBRE_PATH),
            defaultSettings
        )
        assertEquals(SyncAction.UNCHANGED, plan.action)
    }

    @Test
    fun validatesMissingColumnsAndResolvesServerDatatypes() {
        val available = listOf(
            CalibreColumnInfo("#progress", "Progress", "float"),
            CalibreColumnInfo("#read", "Read", "bool")
        )
        val settingsWithMissing = defaultSettings.copy(lastReadColumn = "#last_read")
        var errorMsg: String? = null
        try {
            SyncOrchestrator.validateAndResolveColumns(settingsWithMissing, "Calibre_Library", available)
        } catch (e: IllegalStateException) {
            errorMsg = e.message
        }
        assertTrue(errorMsg != null && errorMsg.contains("#last_read"))

        val validSettings = defaultSettings.copy(lastReadColumn = "", progressColumnDatatype = "int")
        val resolved = SyncOrchestrator.validateAndResolveColumns(validSettings, "Calibre_Library", available)
        assertEquals("float", resolved.progressColumnDatatype)
    }
}
