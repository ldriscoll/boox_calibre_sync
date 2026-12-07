package com.booxsync.sync

import com.booxsync.data.calibre.MetadataCalibreParser
import com.booxsync.model.BooxBook
import com.booxsync.model.CalibreDeviceBook
import com.booxsync.model.CalibreLibraryBook
import com.booxsync.model.DownloadedBookRecord
import com.booxsync.model.MatchConfidence
import java.io.File
import java.text.Normalizer

data class BookMatchResult(
    val calibreBook: CalibreLibraryBook?,
    val confidence: MatchConfidence
)

/**
 * Matches Onyx NeoReader books to Calibre library books using a deterministic 3-tier pipeline:
 * 1. Exact path lookup via Calibre's `metadata.calibre` file (written by USB "Send to device")
 * 2. Direct UUID lookup
 * 3. Normalized Title + Author (or unambiguous Title-only) fallback
 */
class BookMatcher(
    calibreLibraryBooks: List<CalibreLibraryBook>,
    deviceBooks: List<CalibreDeviceBook>
) {
    private val byBookId: Map<Int, CalibreLibraryBook> =
        calibreLibraryBooks.associateBy { it.bookId }

    private val byUuid: Map<String, CalibreLibraryBook> =
        calibreLibraryBooks
            .mapNotNull { book -> book.uuid?.lowercase()?.trim()?.takeIf(String::isNotEmpty)?.let { it to book } }
            .toMap()

    private val deviceByNormalizedPath: Map<String, CalibreDeviceBook> =
        deviceBooks.associateBy { MetadataCalibreParser.normalizeRelativePath(it.lpath) }

    private val deviceListNormalized: List<Pair<String, CalibreDeviceBook>> =
        deviceBooks.map { MetadataCalibreParser.normalizeRelativePath(it.lpath) to it }

    private val byNormalizedTitle: Map<String, List<CalibreLibraryBook>> =
        calibreLibraryBooks.groupBy { normalizeTitle(it.title) }

    private val byShortTitle: Map<String, List<CalibreLibraryBook>> =
        calibreLibraryBooks.groupBy { normalizeTitle(stripSubtitle(it.title)) }

    fun match(booxBook: BooxBook): BookMatchResult {
        // Tier 1: metadata.calibre path match
        val deviceEntry = findDeviceEntryByPath(booxBook.filePath)
        if (deviceEntry != null) {
            val resolved = resolveFromDeviceEntry(deviceEntry)
            if (resolved != null) {
                return BookMatchResult(resolved, MatchConfidence.METADATA_CALIBRE_PATH)
            }
        }

        // Tier 2: Direct UUID match
        booxBook.uuid?.lowercase()?.trim()?.let { uuid ->
            byUuid[uuid]?.let { return BookMatchResult(it, MatchConfidence.UUID) }
        }

        // Tier 3: Normalized Title + Author fallback (using metadata.calibre title/authors if available)
        val candidateTitle = deviceEntry?.title?.takeIf { it.isNotBlank() } ?: booxBook.title
        val candidateAuthors = deviceEntry?.authors?.takeIf { it.isNotEmpty() } ?: booxBook.authors

        matchByTitleAndAuthor(candidateTitle, candidateAuthors)?.let { return it }

        return BookMatchResult(null, MatchConfidence.UNMATCHED)
    }

    private fun findDeviceEntryByPath(booxPath: String): CalibreDeviceBook? {
        val normBooxPath = MetadataCalibreParser.normalizeRelativePath(booxPath)
        if (normBooxPath.isEmpty()) return null

        // Direct match (e.g. "Books/Author/Title.epub" == "Books/Author/Title.epub")
        deviceByNormalizedPath[normBooxPath]?.let { return it }

        // Suffix match (e.g. Boox path is "Books/Author/Title.epub" and metadata.calibre lpath is "Author/Title.epub")
        val suffixMatches = deviceListNormalized.filter { (lpath, _) ->
            lpath.isNotEmpty() && (
                normBooxPath.endsWith("/$lpath") ||
                    lpath.endsWith("/$normBooxPath")
                )
        }
        if (suffixMatches.size == 1) {
            return suffixMatches.first().second
        }

        // Filename-only match if unique in metadata.calibre
        val booxFileName = normBooxPath.substringAfterLast('/')
        if (booxFileName.isNotEmpty()) {
            val fileMatches = deviceListNormalized.filter { (lpath, _) ->
                lpath.substringAfterLast('/') == booxFileName
            }
            if (fileMatches.size == 1) {
                return fileMatches.first().second
            }
        }

        return null
    }

    private fun resolveFromDeviceEntry(entry: CalibreDeviceBook): CalibreLibraryBook? {
        // Prefer UUID when available because it survives Calibre library rebuilds
        entry.uuid?.lowercase()?.trim()?.let { uuid ->
            byUuid[uuid]?.let { return it }
        }
        entry.applicationId?.let { appId ->
            byBookId[appId]?.let { return it }
        }
        return null
    }

    private fun matchByTitleAndAuthor(title: String, authors: List<String>): BookMatchResult? {
        val normTitle = normalizeTitle(title)
        val normShortTitle = normalizeTitle(stripSubtitle(title))
        if (normTitle.isEmpty()) return null

        val candidates = (byNormalizedTitle[normTitle].orEmpty() + byShortTitle[normShortTitle].orEmpty())
            .distinctBy { it.bookId }

        if (candidates.isEmpty()) return null

        val booxAuthorTokens = authors.flatMap { authorTokens(it) }.toSet()
        if (booxAuthorTokens.isNotEmpty()) {
            val authorMatches = candidates.filter { calibreBook ->
                val calTokens = calibreBook.authors.flatMap { authorTokens(it) }.toSet()
                calTokens.isNotEmpty() && booxAuthorTokens.any { it in calTokens }
            }
            if (authorMatches.size == 1) {
                return BookMatchResult(authorMatches.first(), MatchConfidence.TITLE_AND_AUTHOR)
            }
            // Prefer exact full-title match among author matches
            val exactAuthorMatches = authorMatches.filter { normalizeTitle(it.title) == normTitle }
            if (exactAuthorMatches.size == 1) {
                return BookMatchResult(exactAuthorMatches.first(), MatchConfidence.TITLE_AND_AUTHOR)
            }
        }

        // Unambiguous title match only when at least one side has no author metadata
        // (avoids false positives when two different authors share a title or short title)
        val authorCompatibleExact = byNormalizedTitle[normTitle].orEmpty().filter { calibreBook ->
            booxAuthorTokens.isEmpty() || calibreBook.authors.flatMap { authorTokens(it) }.isEmpty()
        }
        if (authorCompatibleExact.size == 1 && byNormalizedTitle[normTitle].orEmpty().size == 1) {
            return BookMatchResult(authorCompatibleExact.first(), MatchConfidence.TITLE_ONLY)
        }
        val authorCompatibleCandidates = candidates.filter { calibreBook ->
            booxAuthorTokens.isEmpty() || calibreBook.authors.flatMap { authorTokens(it) }.isEmpty()
        }
        if (authorCompatibleCandidates.size == 1 && candidates.size == 1) {
            return BookMatchResult(authorCompatibleCandidates.first(), MatchConfidence.TITLE_ONLY)
        }
        return null
    }

    companion object {
        private val combiningMarksRegex = Regex("""\p{InCombiningDiacriticalMarks}+""")
        private val nonAlphaNumRegex = Regex("""[^a-z0-9\s]+""")
        private val multiSpaceRegex = Regex("""\s+""")
        private val leadingArticleRegex = Regex("""^(the|a|an)\s+""")

        fun stripSubtitle(title: String): String =
            title.substringBefore(':').substringBefore(" - ")

        fun normalizeTitle(raw: String): String {
            val folded = foldAscii(raw).lowercase()
            val cleaned = nonAlphaNumRegex.replace(folded, " ")
            val collapsed = multiSpaceRegex.replace(cleaned, " ").trim()
            return leadingArticleRegex.replace(collapsed, "").trim()
        }

        fun authorTokens(rawAuthor: String): List<String> {
            val folded = foldAscii(rawAuthor).lowercase()
            val cleaned = nonAlphaNumRegex.replace(folded, " ")
            return multiSpaceRegex.replace(cleaned, " ")
                .trim()
                .split(" ")
                .filter { it.length >= 2 }
        }

        private fun foldAscii(input: String): String {
            val decomposed = Normalizer.normalize(input, Normalizer.Form.NFD)
            return combiningMarksRegex.replace(decomposed, "")
        }

        /**
         * Resolves which Calibre library books are already present on the Boox device,
         * combining:
         * 1. Books downloaded directly via the app's Library tab ([appDownloads])
         * 2. Books present in NeoReader's local library ([booxBooks]), matched via [BookMatcher]
         * 3. Books recorded in Calibre's USB `metadata.calibre` ([usbDeviceBooks]) whose
         *    file exists on disk (even if never opened in NeoReader yet)
         * 4. Books already present on disk at the app's configured download path
         *    ([resolveExistingDownloadPath]), e.g. after app reinstall or before NeoReader scans them
         */
        fun resolveOnDeviceBooks(
            calibreBooks: List<CalibreLibraryBook>,
            libraryId: String,
            appDownloads: List<DownloadedBookRecord>,
            booxBooks: List<BooxBook>,
            usbDeviceBooks: List<CalibreDeviceBook>,
            resolveUsbFilePath: (String) -> String? = { null },
            fileExists: (String) -> Boolean = { true },
            resolveExistingDownloadPath: (CalibreLibraryBook) -> Pair<String, String>? = { null }
        ): Map<Int, DownloadedBookRecord> {
            val result = LinkedHashMap<Int, DownloadedBookRecord>()

            val calibreById = calibreBooks.associateBy { it.bookId }
            val calibreByUuid = calibreBooks
                .mapNotNull { b -> b.uuid?.lowercase()?.trim()?.takeIf(String::isNotEmpty)?.let { it to b } }
                .toMap()

            // 1. Direct app downloads (scoped to the active library, with UUID fallback)
            for (rec in appDownloads) {
                val sameLibrary = libraryId.isBlank() || rec.libraryId.isBlank() || rec.libraryId == libraryId
                if (sameLibrary) {
                    result[rec.bookId] = rec
                } else {
                    val matchedByUuid = rec.uuid?.lowercase()?.trim()?.let { calibreByUuid[it] }
                    if (matchedByUuid != null && matchedByUuid.bookId !in result) {
                        result[matchedByUuid.bookId] = rec.copy(
                            bookId = matchedByUuid.bookId,
                            libraryId = libraryId
                        )
                    }
                }
            }

            if (calibreBooks.isEmpty()) return result

            val appAsDeviceBooks = appDownloads.map { rec ->
                CalibreDeviceBook(
                    applicationId = rec.bookId,
                    uuid = rec.uuid,
                    lpath = MetadataCalibreParser.normalizeRelativePath(rec.localPath),
                    title = rec.title,
                    authors = rec.authors
                )
            }
            val combinedDeviceBooks = (appAsDeviceBooks + usbDeviceBooks)
                .distinctBy { MetadataCalibreParser.normalizeRelativePath(it.lpath) }

            // 2. Books already indexed by NeoReader on the Boox
            val matcher = BookMatcher(calibreBooks, combinedDeviceBooks)
            for (booxBook in booxBooks) {
                if (!fileExists(booxBook.filePath)) continue
                val matched = matcher.match(booxBook).calibreBook ?: continue
                if (matched.bookId in result) continue
                val ext = booxBook.filePath.substringAfterLast('.', "").uppercase().ifBlank { "EPUB" }
                result[matched.bookId] = DownloadedBookRecord(
                    bookId = matched.bookId,
                    uuid = matched.uuid,
                    libraryId = libraryId,
                    title = matched.title,
                    authors = matched.authors,
                    format = ext,
                    localPath = booxBook.filePath,
                    downloadedAtMillis = booxBook.lastAccessMillis ?: 0L
                )
            }

            // 3. Books sent via Calibre USB (in metadata.calibre) even if not yet opened in NeoReader
            for (usbBook in usbDeviceBooks) {
                val calibreBook = usbBook.uuid?.lowercase()?.trim()?.let { calibreByUuid[it] }
                    ?: usbBook.applicationId?.let { calibreById[it] }
                    ?: continue
                if (calibreBook.bookId in result) continue
                val resolvedPath = resolveUsbFilePath(usbBook.lpath) ?: continue
                val ext = resolvedPath.substringAfterLast('.', "").uppercase().ifBlank { "EPUB" }
                result[calibreBook.bookId] = DownloadedBookRecord(
                    bookId = calibreBook.bookId,
                    uuid = calibreBook.uuid,
                    libraryId = libraryId,
                    title = calibreBook.title,
                    authors = calibreBook.authors,
                    format = ext,
                    localPath = resolvedPath,
                    downloadedAtMillis = 0L
                )
            }

            // 4. Books already present on disk at the configured download path
            for (calibreBook in calibreBooks) {
                if (calibreBook.bookId in result) continue
                val (format, existingPath) = resolveExistingDownloadPath(calibreBook) ?: continue
                result[calibreBook.bookId] = DownloadedBookRecord(
                    bookId = calibreBook.bookId,
                    uuid = calibreBook.uuid,
                    libraryId = libraryId,
                    title = calibreBook.title,
                    authors = calibreBook.authors,
                    format = format.uppercase(),
                    localPath = existingPath,
                    downloadedAtMillis = 0L
                )
            }

            return result
        }

        fun resolveStorageFileForLpath(
            storageRoot: File,
            lpath: String,
            extraSearchDirs: List<File> = emptyList()
        ): String? {
            val clean = lpath.replace('\\', '/').trim().trimStart('/')
            if (clean.isEmpty()) return null
            val searchDirs = buildList {
                addAll(extraSearchDirs)
                add(storageRoot)
                add(File(storageRoot, "Books"))
                add(File(storageRoot, "Documents"))
            }.distinctBy { it.absolutePath }

            return searchDirs
                .map { dir -> File(dir, clean) }
                .firstOrNull { it.exists() && it.isFile }
                ?.absolutePath
        }
    }
}
