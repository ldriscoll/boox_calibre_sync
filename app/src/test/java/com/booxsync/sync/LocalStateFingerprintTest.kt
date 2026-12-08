package com.booxsync.sync

import com.booxsync.data.SyncSettings
import com.booxsync.model.BooxBook
import com.booxsync.model.ReadingStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

class LocalStateFingerprintTest {

    private val baseSettings = SyncSettings(
        serverUrl = "https://192.168.1.50:8080",
        libraryId = "Calibre_Library",
        progressColumn = "#progress",
        readColumn = "#read",
        lastReadColumn = "#last_read"
    )

    private val bookA = BooxBook(
        id = "1",
        title = "Dune",
        authors = listOf("Frank Herbert"),
        filePath = "/storage/emulated/0/Books/Dune.epub",
        progressPercent = 42.5,
        readingStatus = ReadingStatus.READING,
        lastAccessMillis = 1_700_000_000_000L
    )

    private val bookB = BooxBook(
        id = "2",
        title = "Foundation",
        authors = listOf("Isaac Asimov"),
        filePath = "/storage/emulated/0/Books/Foundation.epub",
        progressPercent = 100.0,
        readingStatus = ReadingStatus.FINISHED,
        lastAccessMillis = 1_700_000_100_000L
    )

    @Test
    fun isDeterministicRegardlessOfBookListOrder() {
        val fp1 = LocalStateFingerprint.compute(listOf(bookA, bookB), baseSettings)
        val fp2 = LocalStateFingerprint.compute(listOf(bookB, bookA), baseSettings)
        assertEquals(fp1, fp2)
    }

    @Test
    fun changesWhenBookProgressOrStatusChanges() {
        val fpBefore = LocalStateFingerprint.compute(listOf(bookA, bookB), baseSettings)
        val fpAfterProgress = LocalStateFingerprint.compute(
            listOf(bookA.copy(progressPercent = 43.0), bookB),
            baseSettings
        )
        val fpAfterStatus = LocalStateFingerprint.compute(
            listOf(bookA.copy(readingStatus = ReadingStatus.FINISHED), bookB),
            baseSettings
        )
        assertNotEquals(fpBefore, fpAfterProgress)
        assertNotEquals(fpBefore, fpAfterStatus)
    }

    @Test
    fun changesWhenSyncAffectingSettingsChange() {
        val fpBase = LocalStateFingerprint.compute(listOf(bookA), baseSettings)
        val fpNewCol = LocalStateFingerprint.compute(
            listOf(bookA),
            baseSettings.copy(progressColumn = "#percentread")
        )
        val fpNewServer = LocalStateFingerprint.compute(
            listOf(bookA),
            baseSettings.copy(serverUrl = "https://192.168.1.99:8080")
        )
        assertNotEquals(fpBase, fpNewCol)
        assertNotEquals(fpBase, fpNewServer)
    }

    @Test
    fun ignoresNonSyncMetadataChanges() {
        val fpBase = LocalStateFingerprint.compute(listOf(bookA), baseSettings)
        val fpWithMeta = LocalStateFingerprint.compute(
            listOf(bookA),
            baseSettings.copy(
                backgroundSyncOnlyWhenCharging = true,
                lastBgRunTimestampMillis = 999_999L,
                lastBgRunStatus = "Skipped (no local changes)",
                lastSyncSummary = "Updated 1"
            )
        )
        assertEquals(fpBase, fpWithMeta)
    }
}
