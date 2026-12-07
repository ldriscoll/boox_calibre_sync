package com.booxsync.data.onyx

import android.content.ContentResolver
import android.database.Cursor
import android.net.Uri
import com.booxsync.model.BooxBook
import com.booxsync.model.DiagnosticsSnapshot
import java.io.File

/**
 * Reads NeoReader book metadata and reading progress from Onyx Boox's ContentProvider.
 *
 * Primary URI: content://com.onyx.content.database.ContentProvider/Metadata
 * Defensively inspects column names at runtime so firmware variations (V3.x / V4.x)
 * work smoothly without brittle hardcoded column indices.
 */
class OnyxMetadataReader(
    private val contentResolver: ContentResolver
) {
    companion object {
        const val METADATA_URI_STRING = "content://com.onyx.content.database.ContentProvider/Metadata"
        val METADATA_URI: Uri = Uri.parse(METADATA_URI_STRING)

        private val BOOK_EXTENSIONS = setOf(
            "epub", "pdf", "mobi", "azw", "azw3", "fb2", "djvu", "cbz", "cbr", "txt", "rtf", "doc", "docx", "kepub"
        )
    }

    fun readBooks(finishedThresholdPercent: Int = 98): Result<List<BooxBook>> {
        return runCatching {
            val cursor = contentResolver.query(METADATA_URI, null, null, null, null)
                ?: throw IllegalStateException(
                    "Unable to query Onyx NeoReader ContentProvider ($METADATA_URI_STRING). " +
                        "Make sure you are running on an Onyx Boox device and have opened NeoReader at least once."
                )

            cursor.use { c ->
                val columnMap = buildColumnIndexMap(c)
                val books = mutableListOf<BooxBook>()

                while (c.moveToNext()) {
                    val filePath = c.getFirstString(columnMap, "nativeAbsolutePath", "path", "filePath", "location").orEmpty()
                    if (filePath.isBlank()) continue
                    if (!looksLikeBookFile(filePath)) continue

                    val rawTitle = c.getFirstString(columnMap, "title", "name")
                    val fallbackTitle = File(filePath).nameWithoutExtension
                    val title = rawTitle?.takeIf { it.isNotBlank() } ?: fallbackTitle

                    val rawAuthors = c.getFirstString(columnMap, "authors", "author")
                    val authors = OnyxProgressParser.parseAuthors(rawAuthors)

                    val rawProgress = c.getFirstString(columnMap, "progress", "readingProgress")
                    val extraAttrs = c.getFirstString(columnMap, "extraAttributes", "extra_attributes")
                    val parsedProgress = OnyxProgressParser.parseProgress(rawProgress, extraAttrs)

                    val rawStatus = c.getFirstString(columnMap, "readingStatus", "reading_status", "status")
                    val (status, resolvedPercent) = OnyxProgressParser.resolveReadingStatus(
                        rawStatus = rawStatus,
                        progressPercent = parsedProgress.percent,
                        finishedThresholdPercent = finishedThresholdPercent
                    )

                    val rawLastAccess = c.getFirstString(
                        columnMap,
                        "lastAccess",
                        "last_access",
                        "lastModified",
                        "updatedAt"
                    )
                    val lastAccessMillis = OnyxProgressParser.normalizeEpochMillis(rawLastAccess)

                    val idString = c.getFirstString(columnMap, "idString", "id_string", "md5")
                    val uuid = c.getFirstString(columnMap, "uuid")
                    val rowId = c.getFirstString(columnMap, "_id", "id") ?: idString ?: filePath

                    books += BooxBook(
                        id = rowId,
                        idString = idString,
                        uuid = uuid,
                        title = title,
                        authors = authors,
                        filePath = filePath,
                        progressPercent = resolvedPercent,
                        currentPage = parsedProgress.currentPage,
                        totalPages = parsedProgress.totalPages,
                        readingStatus = status,
                        lastAccessMillis = lastAccessMillis,
                        rawProgress = rawProgress
                    )
                }

                books.sortedWith(
                    compareByDescending<BooxBook> { it.lastAccessMillis ?: 0L }
                        .thenBy { it.title.lowercase() }
                )
            }
        }
    }

    fun inspectProvider(maxSampleRows: Int = 5): DiagnosticsSnapshot {
        return try {
            val cursor = contentResolver.query(METADATA_URI, null, null, null, null)
                ?: return DiagnosticsSnapshot(
                    providerUri = METADATA_URI_STRING,
                    providerReachable = false,
                    providerError = "ContentResolver returned null cursor for $METADATA_URI_STRING"
                )

            cursor.use { c ->
                val columns = c.columnNames.toList()
                val totalRows = c.count
                val samples = mutableListOf<Map<String, String>>()
                var taken = 0
                while (c.moveToNext() && taken < maxSampleRows) {
                    val row = linkedMapOf<String, String>()
                    for (i in columns.indices) {
                        val value = c.getSafeString(i)
                        if (value != null && value.isNotBlank()) {
                            row[columns[i]] = if (value.length > 160) value.take(160) + "…" else value
                        }
                    }
                    samples += row
                    taken++
                }
                DiagnosticsSnapshot(
                    providerUri = METADATA_URI_STRING,
                    providerReachable = true,
                    columns = columns,
                    totalRowCount = totalRows,
                    sampleRows = samples
                )
            }
        } catch (se: SecurityException) {
            DiagnosticsSnapshot(
                providerUri = METADATA_URI_STRING,
                providerReachable = false,
                providerError = "Permission denied (${se.message}). Verify com.onyx.READ_APP_DATA is granted."
            )
        } catch (t: Throwable) {
            DiagnosticsSnapshot(
                providerUri = METADATA_URI_STRING,
                providerReachable = false,
                providerError = "${t::class.simpleName}: ${t.message}"
            )
        }
    }

    private fun looksLikeBookFile(filePath: String): Boolean {
        val ext = filePath.substringAfterLast('.', "").lowercase()
        return ext.isEmpty() || ext in BOOK_EXTENSIONS
    }

    private fun buildColumnIndexMap(cursor: Cursor): Map<String, Int> {
        val map = HashMap<String, Int>(cursor.columnCount)
        cursor.columnNames.forEachIndexed { index, name ->
            map[name.lowercase()] = index
        }
        return map
    }

    private fun Cursor.getFirstString(columnMap: Map<String, Int>, vararg candidateNames: String): String? {
        for (candidate in candidateNames) {
            val idx = columnMap[candidate.lowercase()] ?: continue
            val value = getSafeString(idx)
            if (value != null) return value
        }
        return null
    }

    private fun Cursor.getSafeString(index: Int): String? {
        if (isNull(index)) return null
        return when (getType(index)) {
            Cursor.FIELD_TYPE_STRING -> getString(index)
            Cursor.FIELD_TYPE_INTEGER -> getLong(index).toString()
            Cursor.FIELD_TYPE_FLOAT -> getDouble(index).toString()
            Cursor.FIELD_TYPE_BLOB -> "<blob:${getBlob(index).size}B>"
            else -> null
        }
    }
}
