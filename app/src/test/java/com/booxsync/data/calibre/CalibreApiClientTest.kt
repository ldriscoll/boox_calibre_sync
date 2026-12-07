package com.booxsync.data.calibre

import com.booxsync.model.BookSortOption
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.After
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class CalibreApiClientTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun buildsValidRfcDigestAuthorizationHeader() {
        val header = HttpDigestAuthenticator.buildDigestHeader(
            challengeHeader = """Digest realm="calibre", nonce="dcd98b7102dd2f0e8b11d0f600bfb0c093", qop="auth", algorithm=MD5""",
            method = "GET",
            uri = "/ajax/library-info",
            username = "reader",
            password = "secret",
            nc = 1,
            cnonce = "0a4f113b"
        )
        assertNotNull(header)
        assertTrue(header!!.startsWith("Digest "))
        assertTrue(header.contains("""username="reader""""))
        assertTrue(header.contains("""realm="calibre""""))
        assertTrue(header.contains("qop=auth"))
        assertTrue(header.contains("nc=00000001"))
    }

    @Test
    fun authenticatesWithDigestAndUpdatesCustomFields() = runTest {
        // 1. Challenge with Digest 401
        server.enqueue(
            MockResponse()
                .setResponseCode(401)
                .addHeader(
                    "WWW-Authenticate",
                    """Digest realm="calibre", nonce="abc123", qop="auth", algorithm=MD5"""
                )
        )
        // 2. Accept retried request
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"default_library":"Calibre_Library","library_map":{"Calibre_Library":"Calibre Library"}}""")
        )
        // 3. Accept set-fields POST
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"42":{}}""")
        )

        val client = CalibreApiClient(
            rawServerUrl = server.url("/").toString(),
            username = "reader",
            password = "secret"
        )

        val info = client.getLibraryInfo()
        assertEquals("Calibre_Library", info.defaultLibraryId)

        client.updateBookFields(
            libraryId = "Calibre_Library",
            bookId = 42,
            changes = mapOf(
                "#progress" to JsonPrimitive(85),
                "#read" to JsonPrimitive(false)
            )
        )

        val firstReq = server.takeRequest()
        assertEquals("/ajax/library-info", firstReq.path)

        val authedReq = server.takeRequest()
        assertTrue(authedReq.getHeader("Authorization").orEmpty().startsWith("Digest "))

        val postReq = server.takeRequest()
        assertEquals("POST", postReq.method)
        assertEquals("/cdb/set-fields/42/Calibre_Library", postReq.path)
        val sentBody = postReq.body.readUtf8()
        assertTrue(sentBody.contains(""""#progress":85"""))
        assertTrue(sentBody.contains(""""#read":false"""))
    }

    @Test
    fun searchesBooksPreservingOrderAndParsesFormatsAndSeries() = runTest {
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody("""{"total_num":2,"book_ids":[20,10]}""")
        )
        server.enqueue(
            MockResponse()
                .setResponseCode(200)
                .setBody(
                    """
                    {
                      "10": {
                        "application_id": 10,
                        "title": "Dune",
                        "authors": ["Frank Herbert"],
                        "formats": ["epub", "pdf"],
                        "series": "Dune",
                        "series_index": 1.0,
                        "tags": ["Sci-Fi"]
                      },
                      "20": {
                        "application_id": 20,
                        "title": "Dune Messiah",
                        "authors": ["Frank Herbert"],
                        "formats": ["epub"],
                        "series": "Dune",
                        "series_index": 2.0
                      }
                    }
                    """.trimIndent()
                )
        )

        val client = CalibreApiClient(server.url("/").toString(), "", "")
        val page = client.searchBooks(
            libraryId = "Calibre_Library",
            query = "Dune",
            sort = BookSortOption.RECENT,
            offset = 0,
            limit = 30
        )

        assertEquals(2, page.totalCount)
        assertEquals(listOf(20, 10), page.books.map { it.bookId })
        assertEquals(listOf("EPUB", "PDF"), page.books[1].formats)
        assertEquals("Dune", page.books[0].series)
        assertEquals(2.0, page.books[0].seriesIndex ?: 0.0, 0.01)

        val searchReq = server.takeRequest()
        assertTrue(searchReq.path!!.startsWith("/ajax/search/Calibre_Library?"))
        assertTrue(searchReq.path!!.contains("query=Dune"))
        assertTrue(searchReq.path!!.contains("sort=timestamp"))
    }

    @Test
    fun downloadsBookAndCoverThumbnail() = runTest {
        val fakeEpub = "PK\u0003\u0004fake-epub-bytes".toByteArray()
        val fakeThumb = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xD9.toByte())

        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(fakeEpub)))
        server.enqueue(MockResponse().setResponseCode(200).setBody(Buffer().write(fakeThumb)))

        val client = CalibreApiClient(server.url("/").toString(), "", "")
        val dest = File(tempFolder.root, "Dune.epub")
        var lastProgress = 0f

        client.downloadBook(
            libraryId = "Calibre_Library",
            bookId = 10,
            format = "EPUB",
            targetFile = dest,
            onProgress = { lastProgress = it }
        )

        assertTrue(dest.exists())
        assertArrayEquals(fakeEpub, dest.readBytes())
        assertEquals(1f, lastProgress, 0.01f)

        val thumb = client.fetchCoverThumbnail("Calibre_Library", 10)
        assertArrayEquals(fakeThumb, thumb)

        assertEquals("/get/epub/10/Calibre_Library", server.takeRequest().path)
        assertEquals("/get/thumb/10/Calibre_Library?sz=180x270", server.takeRequest().path)
    }
}
