package com.booxsync.sync

import com.booxsync.model.BooxBook
import com.booxsync.model.CalibreDeviceBook
import com.booxsync.model.CalibreLibraryBook
import com.booxsync.model.DownloadedBookRecord
import com.booxsync.model.MatchConfidence
import com.booxsync.model.ReadingStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class BookMatcherTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private val libraryBooks = listOf(
        CalibreLibraryBook(
            bookId = 10,
            uuid = "uuid-dune",
            title = "Dune",
            authors = listOf("Frank Herbert")
        ),
        CalibreLibraryBook(
            bookId = 20,
            uuid = "uuid-hobbit",
            title = "The Hobbit: Or There and Back Again",
            authors = listOf("J. R. R. Tolkien")
        ),
        CalibreLibraryBook(
            bookId = 30,
            uuid = "uuid-foundation",
            title = "Foundation",
            authors = listOf("Isaac Asimov")
        )
    )

    private val deviceBooks = listOf(
        CalibreDeviceBook(
            applicationId = 10,
            uuid = "uuid-dune",
            lpath = "Frank Herbert/Dune.epub",
            title = "Dune",
            authors = listOf("Frank Herbert")
        )
    )

    @Test
    fun matchesViaMetadataCalibrePathWithSuffix() {
        val matcher = BookMatcher(libraryBooks, deviceBooks)
        val boox = BooxBook(
            id = "1",
            title = "Dune (Boox)",
            authors = emptyList(),
            filePath = "/storage/emulated/0/Books/Frank Herbert/Dune.epub",
            progressPercent = 45.0,
            readingStatus = ReadingStatus.READING
        )
        val match = matcher.match(boox)
        assertEquals(MatchConfidence.METADATA_CALIBRE_PATH, match.confidence)
        assertEquals(10, match.calibreBook?.bookId)
    }

    @Test
    fun matchesViaNormalizedTitleAndAuthorWhenMetadataCalibreMissing() {
        val matcher = BookMatcher(libraryBooks, emptyList())
        val boox = BooxBook(
            id = "2",
            title = "Hobbit",
            authors = listOf("Tolkien, J.R.R."),
            filePath = "/storage/emulated/0/Books/hobbit.epub",
            progressPercent = 100.0,
            readingStatus = ReadingStatus.FINISHED
        )
        val match = matcher.match(boox)
        assertEquals(MatchConfidence.TITLE_AND_AUTHOR, match.confidence)
        assertEquals(20, match.calibreBook?.bookId)
    }

    @Test
    fun returnsUnmatchedForUnknownBook() {
        val matcher = BookMatcher(libraryBooks, deviceBooks)
        val boox = BooxBook(
            id = "3",
            title = "Completely Different Book",
            authors = listOf("Unknown Author"),
            filePath = "/storage/emulated/0/Books/other.epub",
            progressPercent = 10.0,
            readingStatus = ReadingStatus.READING
        )
        val match = matcher.match(boox)
        assertEquals(MatchConfidence.UNMATCHED, match.confidence)
        assertNull(match.calibreBook)
    }

    @Test
    fun resolvesOnDeviceBooksFromNeoReaderAndUsbMetadata() {
        val neoReaderBook = BooxBook(
            id = "2",
            title = "The Hobbit",
            authors = listOf("J.R.R. Tolkien"),
            filePath = "/storage/emulated/0/Books/The Hobbit.epub",
            progressPercent = 40.0,
            readingStatus = ReadingStatus.READING
        )

        val resolved = BookMatcher.resolveOnDeviceBooks(
            calibreBooks = libraryBooks,
            libraryId = "Calibre_Library",
            appDownloads = emptyList(),
            booxBooks = listOf(neoReaderBook),
            usbDeviceBooks = deviceBooks,
            resolveUsbFilePath = { lpath ->
                if (lpath == "Frank Herbert/Dune.epub") "/storage/emulated/0/Books/Frank Herbert/Dune.epub" else null
            }
        )

        // Dune matched via USB metadata.calibre even though unopened in NeoReader
        assertEquals("/storage/emulated/0/Books/Frank Herbert/Dune.epub", resolved[10]?.localPath)
        // Hobbit matched via NeoReader Title + Author
        assertEquals("/storage/emulated/0/Books/The Hobbit.epub", resolved[20]?.localPath)
        // Foundation is not on the Boox
        assertNull(resolved[30])
    }

    @Test
    fun doesNotFalseMatchDifferentAuthorWithSameTitle() {
        val matcher = BookMatcher(libraryBooks, emptyList())
        val differentAuthorsFoundation = BooxBook(
            id = "99",
            title = "Foundation",
            authors = listOf("Peter Ackroyd"),
            filePath = "/storage/emulated/0/Books/Foundation - Peter Ackroyd.epub",
            progressPercent = 15.0,
            readingStatus = ReadingStatus.READING
        )
        val match = matcher.match(differentAuthorsFoundation)
        assertEquals(MatchConfidence.UNMATCHED, match.confidence)
        assertNull(match.calibreBook)
    }

    @Test
    fun skipsStaleNeoReaderBooksWhenFileMissingAndDetectsExistingDownloadOnDisk() {
        val staleHobbit = BooxBook(
            id = "2",
            title = "The Hobbit",
            authors = listOf("J.R.R. Tolkien"),
            filePath = "/storage/emulated/0/Books/Deleted Hobbit.epub",
            progressPercent = 40.0,
            readingStatus = ReadingStatus.READING
        )

        val resolved = BookMatcher.resolveOnDeviceBooks(
            calibreBooks = libraryBooks,
            libraryId = "Calibre_Library",
            appDownloads = emptyList(),
            booxBooks = listOf(staleHobbit),
            usbDeviceBooks = emptyList(),
            fileExists = { path -> path != staleHobbit.filePath },
            resolveExistingDownloadPath = { book ->
                if (book.bookId == 30) {
                    "EPUB" to "/storage/emulated/0/Books/Calibre/Isaac Asimov/Foundation - Isaac Asimov.epub"
                } else {
                    null
                }
            }
        )

        // Deleted NeoReader file should not be marked as on-device
        assertNull(resolved[20])
        // File already present in download folder is detected even without manifest or NeoReader entry
        assertEquals(
            "/storage/emulated/0/Books/Calibre/Isaac Asimov/Foundation - Isaac Asimov.epub",
            resolved[30]?.localPath
        )
        assertEquals("EPUB", resolved[30]?.format)
    }

    @Test
    fun scopesAppDownloadsByLibraryIdWithUuidFallback() {
        val otherLibDownload = DownloadedBookRecord(
            bookId = 10, // collides with Dune's ID in Calibre_Library, but different book/library
            uuid = "uuid-other-book",
            libraryId = "Other_Library",
            title = "Other Book",
            authors = listOf("Other Author"),
            format = "EPUB",
            localPath = "/storage/emulated/0/Books/Calibre/Other.epub",
            downloadedAtMillis = 100L
        )
        val sameUuidOtherLib = DownloadedBookRecord(
            bookId = 999,
            uuid = "uuid-foundation",
            libraryId = "Other_Library",
            title = "Foundation",
            authors = listOf("Isaac Asimov"),
            format = "EPUB",
            localPath = "/storage/emulated/0/Books/Calibre/Foundation.epub",
            downloadedAtMillis = 200L
        )

        val resolved = BookMatcher.resolveOnDeviceBooks(
            calibreBooks = libraryBooks,
            libraryId = "Calibre_Library",
            appDownloads = listOf(otherLibDownload, sameUuidOtherLib),
            booxBooks = emptyList(),
            usbDeviceBooks = emptyList()
        )

        assertNull(resolved[10])
        assertEquals("/storage/emulated/0/Books/Calibre/Foundation.epub", resolved[30]?.localPath)
    }

    @Test
    fun resolveStorageFileForLpathChecksExtraSearchDirs() {
        val root = tempFolder.newFolder("sdcard")
        val calibreDir = File(root, "Books/Calibre").apply { mkdirs() }
        val bookFile = File(calibreDir, "Frank Herbert/Dune.epub").apply {
            parentFile?.mkdirs()
            writeText("dummy")
        }

        val found = BookMatcher.resolveStorageFileForLpath(
            storageRoot = root,
            lpath = "Frank Herbert/Dune.epub",
            extraSearchDirs = listOf(calibreDir)
        )

        assertEquals(bookFile.absolutePath, found)
    }
}
