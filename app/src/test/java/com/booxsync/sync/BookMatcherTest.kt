package com.booxsync.sync

import com.booxsync.model.BooxBook
import com.booxsync.model.CalibreDeviceBook
import com.booxsync.model.CalibreLibraryBook
import com.booxsync.model.MatchConfidence
import com.booxsync.model.ReadingStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BookMatcherTest {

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
}
