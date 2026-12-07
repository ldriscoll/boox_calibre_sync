package com.booxsync.data.calibre

import org.junit.Assert.assertEquals
import org.junit.Test

class MetadataCalibreParserTest {

    @Test
    fun parsesCalibreDeviceMetadataJson() {
        val sample = """
            [
              {
                "application_id": 42,
                "uuid": "11111111-2222-3333-4444-555555555555",
                "lpath": "Books/Herbert, Frank/Dune - Frank Herbert.epub",
                "title": "Dune",
                "authors": ["Frank Herbert"],
                "identifiers": {"isbn": "9780441172719"}
              }
            ]
        """.trimIndent()

        val books = MetadataCalibreParser.parseJson(sample)
        assertEquals(1, books.size)
        assertEquals(42, books[0].applicationId)
        assertEquals("11111111-2222-3333-4444-555555555555", books[0].uuid)
        assertEquals("Dune", books[0].title)
        assertEquals(listOf("Frank Herbert"), books[0].authors)
        assertEquals("9780441172719", books[0].identifiers["isbn"])
    }

    @Test
    fun normalizesAndroidStoragePathsConsistently() {
        assertEquals(
            "books/herbert, frank/dune.epub",
            MetadataCalibreParser.normalizeRelativePath("/storage/emulated/0/Books/Herbert, Frank/Dune.epub")
        )
        assertEquals(
            "books/herbert, frank/dune.epub",
            MetadataCalibreParser.normalizeRelativePath("/sdcard/Books/Herbert, Frank/Dune.epub")
        )
        assertEquals(
            "books/herbert, frank/dune.epub",
            MetadataCalibreParser.normalizeRelativePath("Books\\Herbert, Frank\\Dune.epub")
        )
    }
}
