package com.booxsync.data.calibre

import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CalibreApiClientTest {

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
}
