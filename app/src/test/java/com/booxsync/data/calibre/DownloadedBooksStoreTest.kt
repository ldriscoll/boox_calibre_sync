package com.booxsync.data.calibre

import com.booxsync.model.CalibreLibraryBook
import com.booxsync.model.DownloadedBookRecord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class DownloadedBooksStoreTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun choosesPreferredFormatOrFallsBackInPriorityOrder() {
        assertEquals("EPUB", BookDownloader.chooseBestFormat(listOf("PDF", "EPUB", "MOBI"), "EPUB"))
        assertEquals("PDF", BookDownloader.chooseBestFormat(listOf("MOBI", "PDF"), "EPUB"))
        assertEquals("CBZ", BookDownloader.chooseBestFormat(listOf("CBZ"), "EPUB"))
    }

    @Test
    fun buildsSanitizedTargetPath() {
        val book = CalibreLibraryBook(
            bookId = 7,
            uuid = "uuid-7",
            title = "The Hobbit: Or There / Back Again?",
            authors = listOf("J.R.R. Tolkien")
        )
        val file = BookDownloader.buildTargetFile(
            storageRoot = tempFolder.root,
            downloadFolder = "Books/Calibre",
            book = book,
            format = "EPUB"
        )
        assertTrue(file.path.endsWith("Books/Calibre/J.R.R. Tolkien/The Hobbit Or There Back Again - J.R.R. Tolkien.epub"))
    }

    @Test
    fun persistsManifestAndConvertsToDeviceBooksForMatcher() {
        val manifest = File(tempFolder.root, "downloaded_books.json")
        val bookFile = File(tempFolder.root, "Books/Calibre/Frank Herbert/Dune.epub").apply {
            parentFile?.mkdirs()
            writeText("dummy")
        }

        val store = DownloadedBooksStore(manifest)
        store.recordDownload(
            DownloadedBookRecord(
                bookId = 42,
                uuid = "uuid-dune",
                libraryId = "Calibre_Library",
                title = "Dune",
                authors = listOf("Frank Herbert"),
                format = "EPUB",
                localPath = bookFile.absolutePath,
                downloadedAtMillis = 1733600000000L
            )
        )

        val reloaded = DownloadedBooksStore(manifest)
        val existing = reloaded.loadExisting()
        assertEquals(1, existing.size)
        assertEquals(42, existing[0].bookId)

        val deviceBooks = reloaded.loadAsCalibreDeviceBooks()
        assertEquals(1, deviceBooks.size)
        assertEquals(42, deviceBooks[0].applicationId)
        assertEquals("uuid-dune", deviceBooks[0].uuid)
    }
}
