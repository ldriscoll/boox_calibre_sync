package com.booxsync.data.calibre

import android.content.Context
import android.net.Uri
import android.os.Environment
import com.booxsync.model.CalibreDeviceBook
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import java.io.File

data class MetadataCalibreLoadResult(
    val books: List<CalibreDeviceBook>,
    val sourceDescription: String?,
    val error: String? = null
)

/**
 * Parses Calibre's `metadata.calibre` JSON file written to the Boox device
 * whenever books are transferred via Calibre USB "Send to device".
 */
object MetadataCalibreParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }

    private val candidateRelativePaths = listOf(
        "metadata.calibre",
        "Books/metadata.calibre",
        "Books/Calibre/metadata.calibre",
        "Calibre/metadata.calibre",
        "Documents/metadata.calibre"
    )

    fun parseJson(rawJson: String): List<CalibreDeviceBook> {
        val trimmed = rawJson.trim()
        if (trimmed.isEmpty()) return emptyList()

        val root = json.parseToJsonElement(trimmed) as? JsonArray ?: return emptyList()
        val result = ArrayList<CalibreDeviceBook>(root.size)

        for (element in root) {
            val obj = element as? JsonObject ?: continue
            val lpath = obj.stringOrNull("lpath")?.trim().orEmpty()
            if (lpath.isEmpty()) continue

            val appId = (obj["application_id"] as? JsonPrimitive)?.intOrNull
            val uuid = obj.stringOrNull("uuid")
            val title = obj.stringOrNull("title").orEmpty()

            val authors = when (val a = obj["authors"]) {
                is JsonArray -> a.mapNotNull { (it as? JsonPrimitive)?.content?.trim()?.takeIf(String::isNotEmpty) }
                is JsonPrimitive -> a.content.split("&", ",").map { it.trim() }.filter { it.isNotEmpty() }
                else -> emptyList()
            }

            val identifiers = (obj["identifiers"] as? JsonObject)?.entries?.mapNotNull { (k, v) ->
                val str = (v as? JsonPrimitive)?.content?.trim()
                if (!str.isNullOrEmpty()) k to str else null
            }?.toMap().orEmpty()

            result += CalibreDeviceBook(
                applicationId = appId,
                uuid = uuid,
                lpath = lpath,
                title = title,
                authors = authors,
                identifiers = identifiers
            )
        }
        return result
    }

    /**
     * Attempts to load `metadata.calibre` first from a user-selected SAF URI (if set),
     * otherwise probes standard Boox internal storage locations.
     */
    fun loadFromDevice(context: Context, customUriString: String?): MetadataCalibreLoadResult {
        if (!customUriString.isNullOrBlank()) {
            val uri = Uri.parse(customUriString)
            try {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    val content = stream.bufferedReader(Charsets.UTF_8).readText()
                    val books = parseJson(content)
                    return MetadataCalibreLoadResult(
                        books = books,
                        sourceDescription = "Selected file (${uri.lastPathSegment ?: uri})"
                    )
                }
            } catch (t: Throwable) {
                return MetadataCalibreLoadResult(
                    books = emptyList(),
                    sourceDescription = null,
                    error = "Failed to read selected metadata.calibre: ${t.message}"
                )
            }
        }

        val storageRoot = runCatching { Environment.getExternalStorageDirectory() }.getOrNull()
        val roots = buildList {
            if (storageRoot != null) add(storageRoot)
            add(File("/storage/emulated/0"))
            add(File("/sdcard"))
        }.distinctBy { it.absolutePath }

        var lastPermissionError: String? = null
        for (root in roots) {
            for (rel in candidateRelativePaths) {
                val candidate = File(root, rel)
                if (candidate.exists()) {
                    if (!candidate.canRead()) {
                        lastPermissionError =
                            "Found ${candidate.absolutePath} but lack storage permission. " +
                                "Pick metadata.calibre in Settings or grant All Files Access."
                        continue
                    }
                    return runCatching {
                        val content = candidate.readText(Charsets.UTF_8)
                        MetadataCalibreLoadResult(
                            books = parseJson(content),
                            sourceDescription = candidate.absolutePath
                        )
                    }.getOrElse { err ->
                        MetadataCalibreLoadResult(
                            books = emptyList(),
                            sourceDescription = candidate.absolutePath,
                            error = "Found ${candidate.absolutePath} but failed to parse: ${err.message}"
                        )
                    }
                }
            }
        }

        return MetadataCalibreLoadResult(
            books = emptyList(),
            sourceDescription = null,
            error = lastPermissionError
        )
    }

    /**
     * Normalizes device paths so `/storage/emulated/0/Books/Author/Book.epub`,
     * `/sdcard/Books/Author/Book.epub`, and `Books/Author/Book.epub` all normalize consistently.
     */
    fun normalizeRelativePath(path: String): String {
        var normalized = path.replace('\\', '/').trim()
        val prefixes = listOf(
            "/storage/emulated/0/",
            "/storage/self/primary/",
            "/sdcard/",
            "/mnt/sdcard/"
        )
        for (prefix in prefixes) {
            if (normalized.startsWith(prefix, ignoreCase = true)) {
                normalized = normalized.substring(prefix.length)
                break
            }
        }
        return normalized.trimStart('/').lowercase()
    }

    private fun JsonObject.stringOrNull(key: String): String? =
        (this[key] as? JsonPrimitive)?.takeIf { it.isString }?.jsonPrimitive?.content
}
