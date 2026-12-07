package com.booxsync.data.calibre

import com.booxsync.model.BookSortOption
import com.booxsync.model.CalibreColumnInfo
import com.booxsync.model.CalibreLibraryBook
import com.booxsync.model.CalibreLibraryInfo
import com.booxsync.model.CalibreSearchPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

class CalibreApiException(
    message: String,
    val httpCode: Int? = null,
    cause: Throwable? = null
) : IOException(message, cause)

/**
 * HTTP client for the built-in Calibre Content Server (`calibre-server` or Calibre GUI server).
 *
 * Uses:
 * - GET  /ajax/library-info
 * - GET  /interface-data/books-init?library_id=...&num=1 (for custom column field_metadata)
 * - GET  /ajax/search/{library_id}?query=...&sort=...&sort_order=...&num=...&offset=...
 * - GET  /ajax/books/{library_id}?ids=...
 * - GET  /get/thumb/{book_id}/{library_id}?sz=180x270
 * - GET  /get/{format}/{book_id}/{library_id}
 * - POST /cdb/set-fields/{book_id}/{library_id}
 */
class CalibreApiClient(
    rawServerUrl: String,
    username: String,
    password: String,
    trustedCertSha256: String = "",
    baseClient: OkHttpClient? = null
) {
    private val baseUrl: String = normalizeServerUrl(rawServerUrl)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val client: OkHttpClient = (baseClient ?: OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build())
        .newBuilder()
        .apply {
            if (username.isNotBlank()) {
                authenticator(HttpDigestAuthenticator(username.trim(), password))
            }
            if (trustedCertSha256.isNotBlank()) {
                TlsPinning.applyPinnedCertificate(this, trustedCertSha256)
            }
        }
        .build()

    suspend fun getLibraryInfo(): CalibreLibraryInfo = withContext(Dispatchers.IO) {
        val body = executeGet("$baseUrl/ajax/library-info")
        val root = json.parseToJsonElement(body).jsonObject
        val defaultLib = (root["default_library"] as? JsonPrimitive)?.content.orEmpty()
        val libMapObj = root["library_map"] as? JsonObject
        val libraries = linkedMapOf<String, String>()
        libMapObj?.entries?.forEach { (id, nameElem) ->
            libraries[id] = (nameElem as? JsonPrimitive)?.content ?: id
        }
        val effectiveDefault = defaultLib.ifBlank { libraries.keys.firstOrNull().orEmpty() }
        if (effectiveDefault.isBlank()) {
            throw CalibreApiException("No Calibre libraries returned by server at $baseUrl.")
        }
        CalibreLibraryInfo(
            defaultLibraryId = effectiveDefault,
            libraries = libraries
        )
    }

    suspend fun getCustomColumns(libraryId: String): List<CalibreColumnInfo> = withContext(Dispatchers.IO) {
        val encodedLib = encodeQuery(libraryId)
        val body = runCatching {
            executeGet("$baseUrl/interface-data/books-init?library_id=$encodedLib&num=1")
        }.getOrElse {
            executeGet("$baseUrl/interface-data/init")
        }

        val root = json.parseToJsonElement(body).jsonObject
        val fieldMetadata = (root["metadata"] as? JsonObject)?.get("field_metadata") as? JsonObject
            ?: root["field_metadata"] as? JsonObject
            ?: return@withContext emptyList()

        val columns = mutableListOf<CalibreColumnInfo>()
        for ((lookupName, element) in fieldMetadata) {
            if (!lookupName.startsWith("#")) continue
            val obj = element as? JsonObject ?: continue
            val datatype = (obj["datatype"] as? JsonPrimitive)?.content ?: "text"
            val displayName = (obj["name"] as? JsonPrimitive)?.content ?: lookupName
            val displayObj = obj["display"] as? JsonObject
            val enumValues = (displayObj?.get("enum_values") as? JsonArray)
                ?.mapNotNull { (it as? JsonPrimitive)?.content }
                .orEmpty()

            columns += CalibreColumnInfo(
                lookupName = lookupName,
                displayName = displayName,
                datatype = datatype,
                enumValues = enumValues
            )
        }
        columns.sortedBy { it.lookupName.lowercase() }
    }

    suspend fun searchBooks(
        libraryId: String,
        query: String = "",
        sort: BookSortOption = BookSortOption.RECENT,
        offset: Int = 0,
        limit: Int = 30
    ): CalibreSearchPage = withContext(Dispatchers.IO) {
        val encodedLib = encodePath(libraryId)
        val url = buildString {
            append("$baseUrl/ajax/search/$encodedLib")
            append("?num=$limit")
            append("&offset=$offset")
            append("&sort=${encodeQuery(sort.calibreField)}")
            append("&sort_order=${encodeQuery(sort.sortOrder)}")
            if (query.isNotBlank()) {
                append("&query=${encodeQuery(query.trim())}")
            }
        }

        val searchBody = executeGet(url)
        val searchRoot = json.parseToJsonElement(searchBody).jsonObject
        val bookIds = (searchRoot["book_ids"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.intOrNull }
            .orEmpty()
        val totalNum = (searchRoot["total_num"] as? JsonPrimitive)?.intOrNull ?: bookIds.size

        if (bookIds.isEmpty()) {
            return@withContext CalibreSearchPage(
                libraryId = libraryId,
                books = emptyList(),
                totalCount = totalNum,
                offset = offset
            )
        }

        val booksById = fetchBooksByIds(libraryId, bookIds).associateBy { it.bookId }
        val ordered = bookIds.mapNotNull { booksById[it] }

        CalibreSearchPage(
            libraryId = libraryId,
            books = ordered,
            totalCount = totalNum,
            offset = offset
        )
    }

    suspend fun fetchAllBooks(libraryId: String): List<CalibreLibraryBook> = withContext(Dispatchers.IO) {
        val encodedLib = encodePath(libraryId)
        val allIds = mutableListOf<Int>()
        var offset = 0
        val pageSize = 5000

        while (true) {
            val searchBody = executeGet("$baseUrl/ajax/search/$encodedLib?num=$pageSize&offset=$offset")
            val searchRoot = json.parseToJsonElement(searchBody).jsonObject
            val bookIds = (searchRoot["book_ids"] as? JsonArray)
                ?.mapNotNull { (it as? JsonPrimitive)?.intOrNull }
                .orEmpty()
            val totalNum = (searchRoot["total_num"] as? JsonPrimitive)?.intOrNull ?: bookIds.size
            allIds.addAll(bookIds)
            if (bookIds.isEmpty() || allIds.size >= totalNum) break
            offset += bookIds.size
        }

        if (allIds.isEmpty()) return@withContext emptyList()
        fetchBooksByIds(libraryId, allIds)
    }

    private fun fetchBooksByIds(libraryId: String, ids: List<Int>): List<CalibreLibraryBook> {
        val encodedLib = encodePath(libraryId)
        val result = ArrayList<CalibreLibraryBook>(ids.size)
        for (chunk in ids.chunked(150)) {
            val idsParam = chunk.joinToString(",")
            val booksBody = executeGet("$baseUrl/ajax/books/$encodedLib?ids=$idsParam")
            val booksRoot = json.parseToJsonElement(booksBody).jsonObject

            for ((idKey, bookElement) in booksRoot) {
                val bookObj = bookElement as? JsonObject ?: continue
                val bookId = idKey.toIntOrNull()
                    ?: (bookObj["application_id"] as? JsonPrimitive)?.intOrNull
                    ?: continue
                result += parseBookObject(bookId, bookObj)
            }
        }
        return result
    }

    private fun parseBookObject(bookId: Int, bookObj: JsonObject): CalibreLibraryBook {
        val title = (bookObj["title"] as? JsonPrimitive)?.content.orEmpty()
        val uuid = (bookObj["uuid"] as? JsonPrimitive)?.takeIf { it.isString }?.content
        val authors = (bookObj["authors"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.content?.trim()?.takeIf(String::isNotEmpty) }
            .orEmpty()

        val formats = (bookObj["formats"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.content?.trim()?.uppercase()?.takeIf(String::isNotEmpty) }
            ?.distinct()
            ?.takeIf { it.isNotEmpty() }
            ?: (bookObj["format_metadata"] as? JsonObject)?.keys?.map { it.uppercase() }?.distinct().orEmpty()

        val series = (bookObj["series"] as? JsonPrimitive)?.takeIf { it.isString }?.content?.takeIf { it.isNotBlank() }
        val seriesIndex = (bookObj["series_index"] as? JsonPrimitive)?.doubleOrNull
        val tags = (bookObj["tags"] as? JsonArray)
            ?.mapNotNull { (it as? JsonPrimitive)?.content?.trim()?.takeIf(String::isNotEmpty) }
            .orEmpty()
        val timestamp = (bookObj["timestamp"] as? JsonPrimitive)?.takeIf { it.isString }?.content

        val customValues = LinkedHashMap<String, JsonElement?>()
        val userMeta = bookObj["user_metadata"] as? JsonObject
        userMeta?.forEach { (colName, colElem) ->
            if (colName.startsWith("#")) {
                val valueElem = (colElem as? JsonObject)?.get("#value#")
                customValues[colName] = valueElem?.takeUnless { it is JsonNull }
            }
        }
        bookObj.forEach { (key, valueElem) ->
            if (key.startsWith("#") && !customValues.containsKey(key)) {
                customValues[key] = valueElem.takeUnless { it is JsonNull }
            }
        }

        return CalibreLibraryBook(
            bookId = bookId,
            uuid = uuid,
            title = title,
            authors = authors,
            customValues = customValues,
            formats = formats,
            series = series,
            seriesIndex = seriesIndex,
            tags = tags,
            timestamp = timestamp
        )
    }

    suspend fun fetchCoverThumbnail(
        libraryId: String,
        bookId: Int,
        size: String = "180x270"
    ): ByteArray? = withContext(Dispatchers.IO) {
        val encodedLib = encodePath(libraryId)
        val request = Request.Builder()
            .url("$baseUrl/get/thumb/$bookId/$encodedLib?sz=${encodeQuery(size)}")
            .get()
            .build()

        runCatching {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return@use null
                response.body?.bytes()?.takeIf { it.isNotEmpty() }
            }
        }.getOrNull()
    }

    suspend fun downloadBook(
        libraryId: String,
        bookId: Int,
        format: String,
        targetFile: File,
        onProgress: (Float) -> Unit = {}
    ): File = withContext(Dispatchers.IO) {
        val encodedLib = encodePath(libraryId)
        val fmtLower = format.trim().lowercase()
        val request = Request.Builder()
            .url("$baseUrl/get/$fmtLower/$bookId/$encodedLib")
            .get()
            .build()

        targetFile.parentFile?.mkdirs()
        val tempFile = File(targetFile.parentFile, "${targetFile.name}.part")

        try {
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    val hint = when (response.code) {
                        401 -> "Authentication failed (401) while downloading."
                        404 -> "Format '$format' was not found on Calibre server for book #$bookId."
                        else -> "Download failed with HTTP ${response.code}."
                    }
                    throw CalibreApiException(hint, httpCode = response.code)
                }

                val body = response.body ?: throw CalibreApiException("Empty response body from Calibre server.")
                val totalBytes = body.contentLength()
                var downloadedBytes = 0L

                body.byteStream().use { input ->
                    FileOutputStream(tempFile).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        var read: Int
                        var lastReportedPct = -1
                        while (input.read(buffer).also { read = it } != -1) {
                            output.write(buffer, 0, read)
                            downloadedBytes += read
                            if (totalBytes > 0L) {
                                val fraction = (downloadedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f)
                                val pct = (fraction * 100).toInt()
                                if (pct != lastReportedPct) {
                                    lastReportedPct = pct
                                    onProgress(fraction)
                                }
                            } else if (lastReportedPct == -1) {
                                lastReportedPct = 0
                                onProgress(-1f)
                            }
                        }
                        output.flush()
                    }
                }
            }

            if (targetFile.exists()) targetFile.delete()
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }
            onProgress(1f)
            targetFile
        } catch (t: Throwable) {
            tempFile.delete()
            throw t
        }
    }

    suspend fun updateBookFields(
        libraryId: String,
        bookId: Int,
        changes: Map<String, JsonElement>
    ) = withContext(Dispatchers.IO) {
        if (changes.isEmpty()) return@withContext
        val encodedLib = encodePath(libraryId)
        val payload = buildJsonObject {
            put("changes", JsonObject(changes))
            put("loaded_book_ids", buildJsonArray {})
            put("all_dirtied", JsonPrimitive(false))
        }.toString()

        val request = Request.Builder()
            .url("$baseUrl/cdb/set-fields/$bookId/$encodedLib")
            .header("Accept", "application/json")
            .post(payload.toRequestBody(jsonMediaType))
            .build()

        executeRequest(request)
    }

    private fun executeGet(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("Accept", "application/json")
            .get()
            .build()
        return executeRequest(request)
    }

    private fun executeRequest(request: Request): String {
        client.newCall(request).execute().use { response ->
            val bodyString = response.body?.string().orEmpty()
            if (response.isSuccessful) return bodyString

            val hint = when (response.code) {
                401 -> "Authentication failed (401). Check your Calibre Content Server username and password."
                403 -> "Write permission denied (403). In Calibre → Preferences → Sharing over the net → User accounts, make sure this user has 'Allow making changes (write)' enabled."
                404 -> "Endpoint or library not found (404): ${request.url.encodedPath}"
                500 -> "Calibre server error (500): check that all configured custom columns exist in Calibre and match their column types."
                else -> "Calibre server returned HTTP ${response.code}: ${bodyString.take(200)}"
            }
            throw CalibreApiException(hint, httpCode = response.code)
        }
    }

    companion object {
        fun normalizeServerUrl(raw: String): String {
            var url = raw.trim().trimEnd('/')
            if (url.isEmpty()) return ""
            if (!url.startsWith("http://", ignoreCase = true) && !url.startsWith("https://", ignoreCase = true)) {
                url = "http://$url"
            }
            return url
        }

        private fun encodePath(segment: String): String =
            URLEncoder.encode(segment, "UTF-8").replace("+", "%20")

        private fun encodeQuery(value: String): String =
            URLEncoder.encode(value, "UTF-8")
    }
}
