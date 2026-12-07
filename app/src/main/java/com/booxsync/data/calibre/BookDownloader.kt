package com.booxsync.data.calibre

import android.content.Context
import android.content.Intent
import android.media.MediaScannerConnection
import android.os.Build
import android.os.Environment
import androidx.core.content.FileProvider
import com.booxsync.data.SyncSettings
import com.booxsync.model.CalibreLibraryBook
import com.booxsync.model.DownloadedBookRecord
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Downloads books from Calibre Content Server into Boox internal storage (so NeoReader
 * discovers them automatically) and opens downloaded files directly in NeoReader.
 */
object BookDownloader {

    private val defaultFormatPriority = listOf(
        "EPUB", "KEPUB", "PDF", "AZW3", "MOBI", "FB2", "CBZ", "CBR", "DJVU", "TXT"
    )

    private val illegalFilenameChars = Regex("""[\\/:*?"<>|\u0000-\u001F]+""")
    private val multiSpaceRegex = Regex("""\s+""")

    fun chooseBestFormat(availableFormats: List<String>, preferredFormat: String): String? {
        if (availableFormats.isEmpty()) return null
        val upperAvailable = availableFormats.map { it.trim().uppercase() }.filter { it.isNotEmpty() }
        val pref = preferredFormat.trim().uppercase()
        if (pref.isNotEmpty() && pref in upperAvailable) return pref
        for (candidate in defaultFormatPriority) {
            if (candidate in upperAvailable) return candidate
        }
        return upperAvailable.firstOrNull()
    }

    fun sanitizeFilename(raw: String, fallback: String, maxLength: Int = 90): String {
        val cleaned = illegalFilenameChars.replace(raw, " ")
            .let { multiSpaceRegex.replace(it, " ") }
            .trim()
            .trim('.')
            .take(maxLength)
            .trim()
        return cleaned.ifEmpty { fallback }
    }

    fun buildTargetFile(
        storageRoot: File,
        downloadFolder: String,
        book: CalibreLibraryBook,
        format: String
    ): File {
        val folderPath = downloadFolder.trim().trim('/').ifBlank { "Books/Calibre" }
        val primaryAuthor = sanitizeFilename(
            book.authors.firstOrNull().orEmpty(),
            fallback = "Unknown Author",
            maxLength = 60
        )
        val safeTitle = sanitizeFilename(
            book.title,
            fallback = "Book_${book.bookId}",
            maxLength = 90
        )
        val ext = format.trim().lowercase().ifEmpty { "epub" }
        val authorDir = File(File(storageRoot, folderPath), primaryAuthor)
        return File(authorDir, "$safeTitle - $primaryAuthor.$ext")
    }

    fun hasStorageWriteAccess(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            true
        }
    }

    suspend fun downloadBook(
        context: Context,
        client: CalibreApiClient,
        store: DownloadedBooksStore,
        settings: SyncSettings,
        libraryId: String,
        book: CalibreLibraryBook,
        format: String,
        onProgress: (Float) -> Unit = {}
    ): Result<DownloadedBookRecord> = withContext(Dispatchers.IO) {
        runCatching {
            if (!hasStorageWriteAccess()) {
                throw IllegalStateException(
                    "All Files Access is needed to save books into /${settings.downloadFolder} so NeoReader can see them. " +
                        "Tap 'Grant All Files Access' in the banner or Settings."
                )
            }

            val storageRoot = Environment.getExternalStorageDirectory()
            val targetFile = buildTargetFile(
                storageRoot = storageRoot,
                downloadFolder = settings.downloadFolder,
                book = book,
                format = format
            )

            client.downloadBook(
                libraryId = libraryId,
                bookId = book.bookId,
                format = format,
                targetFile = targetFile,
                onProgress = onProgress
            )

            // Notify Android & Boox MediaStore so NeoReader picks up the new book immediately
            runCatching {
                MediaScannerConnection.scanFile(
                    context,
                    arrayOf(targetFile.absolutePath),
                    arrayOf(mimeTypeForFormat(format)),
                    null
                )
            }

            val record = DownloadedBookRecord(
                bookId = book.bookId,
                uuid = book.uuid,
                libraryId = libraryId,
                title = book.title,
                authors = book.authors,
                format = format.uppercase(),
                localPath = targetFile.absolutePath,
                downloadedAtMillis = System.currentTimeMillis()
            )
            store.recordDownload(record)
            record
        }
    }

    fun openBookInReader(context: Context, localPath: String): Result<Unit> = runCatching {
        val file = File(localPath)
        require(file.exists()) { "Downloaded file no longer exists on device: $localPath" }

        val uri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file
        )
        val mime = mimeTypeForFormat(file.extension)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(Intent.createChooser(intent, "Open in Reader").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        })
    }

    fun mimeTypeForFormat(format: String): String = when (format.trim().lowercase()) {
        "epub", "kepub" -> "application/epub+zip"
        "pdf" -> "application/pdf"
        "mobi" -> "application/x-mobipocket-ebook"
        "azw", "azw3" -> "application/vnd.amazon.ebook"
        "fb2" -> "application/x-fictionbook+xml"
        "cbz" -> "application/vnd.comicbook+zip"
        "cbr" -> "application/vnd.comicbook-rar"
        "djvu" -> "image/vnd.djvu"
        "txt" -> "text/plain"
        else -> "application/octet-stream"
    }
}
