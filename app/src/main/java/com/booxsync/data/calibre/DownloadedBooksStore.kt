package com.booxsync.data.calibre

import android.content.Context
import com.booxsync.model.CalibreDeviceBook
import com.booxsync.model.DownloadedBookRecord
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

@Serializable
internal data class StoredDownloadedBook(
    val bookId: Int,
    val uuid: String? = null,
    val libraryId: String,
    val title: String,
    val authors: List<String> = emptyList(),
    val format: String,
    val localPath: String,
    val downloadedAtMillis: Long
)

/**
 * Persists a local manifest of books downloaded directly from the Calibre Content Server.
 * Used both to show "On Boox" status in the Library tab and to feed exact Tier-1 path/ID
 * mappings into [com.booxsync.sync.BookMatcher] even without USB `metadata.calibre`.
 */
class DownloadedBooksStore(private val manifestFile: File) {

    constructor(context: Context) : this(File(context.filesDir, "downloaded_books.json"))

    private val json = Json {
        ignoreUnknownKeys = true
        prettyPrint = true
        encodeDefaults = true
    }

    @Synchronized
    fun loadAll(): List<DownloadedBookRecord> {
        if (!manifestFile.exists()) return emptyList()
        return runCatching {
            val raw = manifestFile.readText(Charsets.UTF_8)
            if (raw.isBlank()) return emptyList()
            json.decodeFromString<List<StoredDownloadedBook>>(raw).map { it.toDomain() }
        }.getOrDefault(emptyList())
    }

    @Synchronized
    fun loadExisting(): List<DownloadedBookRecord> =
        loadAll().filter { File(it.localPath).exists() }

    @Synchronized
    fun recordDownload(record: DownloadedBookRecord) {
        val current = loadAll().toMutableList()
        current.removeAll { it.bookId == record.bookId && it.libraryId == record.libraryId }
        current.add(0, record)
        writeAll(current)
    }

    @Synchronized
    fun removeRecord(libraryId: String, bookId: Int) {
        val updated = loadAll().filterNot { it.bookId == bookId && it.libraryId == libraryId }
        writeAll(updated)
    }

    fun loadAsCalibreDeviceBooks(): List<CalibreDeviceBook> =
        loadExisting().map { rec ->
            CalibreDeviceBook(
                applicationId = rec.bookId,
                uuid = rec.uuid,
                lpath = MetadataCalibreParser.normalizeRelativePath(rec.localPath),
                title = rec.title,
                authors = rec.authors
            )
        }

    private fun writeAll(records: List<DownloadedBookRecord>) {
        manifestFile.parentFile?.mkdirs()
        val encoded = json.encodeToString(records.map { it.toStored() })
        val tmp = File(manifestFile.parentFile, "${manifestFile.name}.tmp")
        tmp.writeText(encoded, Charsets.UTF_8)
        if (!tmp.renameTo(manifestFile)) {
            tmp.copyTo(manifestFile, overwrite = true)
            tmp.delete()
        }
    }

    private fun StoredDownloadedBook.toDomain() = DownloadedBookRecord(
        bookId = bookId,
        uuid = uuid,
        libraryId = libraryId,
        title = title,
        authors = authors,
        format = format,
        localPath = localPath,
        downloadedAtMillis = downloadedAtMillis
    )

    private fun DownloadedBookRecord.toStored() = StoredDownloadedBook(
        bookId = bookId,
        uuid = uuid,
        libraryId = libraryId,
        title = title,
        authors = authors,
        format = format,
        localPath = localPath,
        downloadedAtMillis = downloadedAtMillis
    )
}
