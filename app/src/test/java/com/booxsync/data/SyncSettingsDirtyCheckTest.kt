package com.booxsync.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncSettingsDirtyCheckTest {

    @Test
    fun ignoresWhitespaceAndColumnPrefixFormattingDifferences() {
        val saved = SyncSettings(
            serverUrl = "https://192.168.1.50:8080",
            username = "reader",
            progressColumn = "#progress",
            downloadFolder = "Books/Calibre",
            preferredFormat = "EPUB"
        )
        val equivalentDraft = saved.copy(
            serverUrl = "  https://192.168.1.50:8080  ",
            username = " reader ",
            progressColumn = "progress",
            downloadFolder = "/Books/Calibre/",
            preferredFormat = "epub",
            trustedCertSha256 = "AA:BB",
            lastSyncTimestampMillis = 123456L,
            lastSyncSource = SettingsRepository.SOURCE_BACKGROUND,
            lastBgRunTimestampMillis = 234567L,
            lastBgRunStatus = "Skipped (no local changes)",
            lastSyncedLocalFingerprint = "abcdef"
        )
        assertFalse(equivalentDraft.hasEditableChangesComparedTo(saved))
    }

    @Test
    fun detectsActualSettingEdits() {
        val saved = SyncSettings(serverUrl = "https://192.168.1.50:8080", showCoversInLibrary = true)
        assertTrue(saved.copy(showCoversInLibrary = false).hasEditableChangesComparedTo(saved))
        assertTrue(saved.copy(serverUrl = "https://192.168.1.51:8080").hasEditableChangesComparedTo(saved))
        assertTrue(saved.copy(backgroundSyncEnabled = true).hasEditableChangesComparedTo(saved))
        assertTrue(saved.copy(backgroundSyncOnlyWhenCharging = true).hasEditableChangesComparedTo(saved))
    }
}
