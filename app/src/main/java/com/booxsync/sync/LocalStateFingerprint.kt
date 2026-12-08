package com.booxsync.sync

import com.booxsync.data.SettingsRepository
import com.booxsync.data.SyncSettings
import com.booxsync.model.BooxBook
import java.security.MessageDigest
import java.util.Locale

/**
 * Computes a deterministic SHA-256 fingerprint of the local NeoReader reading state
 * plus the sync-affecting settings.
 *
 * Background sync compares this against the fingerprint saved after the last clean
 * sync so it can exit immediately with zero network traffic when nothing has changed.
 */
object LocalStateFingerprint {

    fun compute(books: List<BooxBook>, settings: SyncSettings): String {
        val digest = MessageDigest.getInstance("SHA-256")

        fun feed(line: String) {
            digest.update(line.toByteArray(Charsets.UTF_8))
            digest.update('\n'.code.toByte())
        }

        // Include sync-affecting settings so config edits invalidate the cache
        feed("v1")
        feed("server=${settings.serverUrl.trim()}")
        feed("library=${settings.libraryId.trim()}")
        feed("progressCol=${SettingsRepository.normalizeColumnName(settings.progressColumn)}")
        feed("readCol=${SettingsRepository.normalizeColumnName(settings.readColumn)}")
        feed("statusCol=${SettingsRepository.normalizeColumnName(settings.statusColumn)}")
        feed("lastReadCol=${SettingsRepository.normalizeColumnName(settings.lastReadColumn)}")
        feed("threshold=${settings.finishedThresholdPercent.coerceIn(50, 100)}")
        feed("onlyOpened=${settings.onlySyncOpenedBooks}")
        feed("neverDowngrade=${settings.neverDowngradeReadStatus}")
        feed("metaUri=${settings.metadataCalibreUri}")

        val sorted = books.sortedWith(
            compareBy<BooxBook> { it.filePath }
                .thenBy { it.id }
                .thenBy { it.title }
        )

        feed("count=${sorted.size}")
        for (book in sorted) {
            val pct = String.format(Locale.US, "%.2f", book.progressPercent)
            val authors = book.authors.joinToString(",")
            feed(
                "${book.filePath}|${book.id}|${book.uuid.orEmpty()}|${book.title}|$authors|" +
                    "$pct|${book.readingStatus.name}|${book.lastAccessMillis ?: 0L}"
            )
        }

        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
