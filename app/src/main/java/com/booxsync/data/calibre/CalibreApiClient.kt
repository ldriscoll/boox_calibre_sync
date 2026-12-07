package com.booxsync.data.calibre

import com.booxsync.model.CalibreColumnInfo
import com.booxsync.model.CalibreLibraryBook
import com.booxsync.model.CalibreLibraryInfo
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
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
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
 * - GET  /ajax/search/{library_id}?num=...&offset=...
 * - GET  /ajax/books/{library_id}?ids=...
 * - POST /cdb/set-fields/{book_id}/{library_id}
 */
class CalibreApiClient(
    rawServerUrl: String,
    username: String,
    password: String,
    baseClient: OkHttpClient? = null
) {
    private val baseUrl: String = normalizeServerUrl(rawServerUrl)
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val jsonMediaType = "application/json; charset=utf-8".toMediaType()

    private val client: OkHttpClient = (baseClient ?: OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .build())
        .newBuilder()
        .apply {
            if (username.isNotBlank()) {
                authenticator(HttpDigestAuthenticator(username.trim(), password))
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

        val result = ArrayList<CalibreLibraryBook>(allIds.size)
        for (chunk in allIds.chunked(150)) {
            val idsParam = chunk.joinToString(",")
            val booksBody = executeGet("$baseUrl/ajax/books/$encodedLib?ids=$idsParam")
            val booksRoot = json.parseToJsonElement(booksBody).jsonObject

            for ((idKey, bookElement) in booksRoot) {
                val bookObj = bookElement as? JsonObject ?: continue
                val bookId = idKey.toIntOrNull()
                    ?: (bookObj["application_id"] as? JsonPrimitive)?.intOrNull
                    ?: continue

                val title = (bookObj["title"] as? JsonPrimitive)?.content.orEmpty()
                val uuid = (bookObj["uuid"] as? JsonPrimitive)?.takeIf { it.isString }?.content
                val authors = (bookObj["authors"] as? JsonArray)
                    ?.mapNotNull { (it as? JsonPrimitive)?.content?.trim()?.takeIf(String::isNotEmpty) }
                    .orEmpty()

                val customValues = LinkedHashMap<String, JsonElement?>()
                val userMeta = bookObj["user_metadata"] as? JsonObject
                userMeta?.forEach { (colName, colElem) ->
                    if (colName.startsWith("#")) {
                        val valueElem = (colElem as? JsonObject)?.get("#value#")
                        customValues[colName] = valueElem?.takeUnless { it is JsonNull }
                    }
                }
                // Also inspect top-level custom keys if present
                bookObj.forEach { (key, valueElem) ->
                    if (key.startsWith("#") && !customValues.containsKey(key)) {
                        customValues[key] = valueElem.takeUnless { it is JsonNull }
                    }
                }

                result += CalibreLibraryBook(
                    bookId = bookId,
                    uuid = uuid,
                    title = title,
                    authors = authors,
                    customValues = customValues
                )
            }
        }
        result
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
