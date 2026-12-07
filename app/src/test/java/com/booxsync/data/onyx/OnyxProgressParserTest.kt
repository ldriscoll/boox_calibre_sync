package com.booxsync.data.onyx

import com.booxsync.model.ReadingStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class OnyxProgressParserTest {

    @Test
    fun parsesJsonPageProgress() {
        val parsed = OnyxProgressParser.parseProgress("""{"current":50,"total":200}""")
        assertEquals(25.0, parsed.percent, 0.01)
        assertEquals(50, parsed.currentPage)
        assertEquals(200, parsed.totalPages)
    }

    @Test
    fun parsesSlashProgress() {
        val parsed = OnyxProgressParser.parseProgress("120/240")
        assertEquals(50.0, parsed.percent, 0.01)
        assertEquals(120, parsed.currentPage)
        assertEquals(240, parsed.totalPages)
    }

    @Test
    fun parsesPercentAndRatioAndPermillage() {
        assertEquals(64.5, OnyxProgressParser.parseProgress("64.5%").percent, 0.01)
        assertEquals(42.0, OnyxProgressParser.parseProgress("0.42").percent, 0.01)
        assertEquals(73.5, OnyxProgressParser.parseProgress("735").percent, 0.01)
    }

    @Test
    fun resolvesReadingStatusCorrectly() {
        val (finishedStatus, finishedPct) = OnyxProgressParser.resolveReadingStatus("2", 95.0, 98)
        assertEquals(ReadingStatus.FINISHED, finishedStatus)
        assertEquals(100.0, finishedPct, 0.01)

        val (thresholdFinished, thresholdPct) = OnyxProgressParser.resolveReadingStatus("1", 98.5, 98)
        assertEquals(ReadingStatus.FINISHED, thresholdFinished)
        assertEquals(98.5, thresholdPct, 0.01)

        val (readingStatus, readingPct) = OnyxProgressParser.resolveReadingStatus("1", 34.0, 98)
        assertEquals(ReadingStatus.READING, readingStatus)
        assertEquals(34.0, readingPct, 0.01)

        val (unreadStatus, unreadPct) = OnyxProgressParser.resolveReadingStatus("0", 0.0, 98)
        assertEquals(ReadingStatus.UNREAD, unreadStatus)
        assertEquals(0.0, unreadPct, 0.01)
    }

    @Test
    fun parsesAuthorsFromJsonOrPlainString() {
        assertEquals(listOf("Frank Herbert"), OnyxProgressParser.parseAuthors("""["Frank Herbert"]"""))
        assertEquals(listOf("Terry Pratchett", "Neil Gaiman"), OnyxProgressParser.parseAuthors("Terry Pratchett; Neil Gaiman"))
        assertEquals(emptyList<String>(), OnyxProgressParser.parseAuthors("null"))
    }

    @Test
    fun normalizesEpochSecondsAndMillis() {
        assertEquals(1700000000000L, OnyxProgressParser.normalizeEpochMillis("1700000000"))
        assertEquals(1700000000123L, OnyxProgressParser.normalizeEpochMillis("1700000000123"))
        assertNull(OnyxProgressParser.normalizeEpochMillis("0"))
    }
}
