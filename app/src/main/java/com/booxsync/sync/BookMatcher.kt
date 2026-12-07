package com.booxsync.sync

import com.booxsync.data.calibre.MetadataCalibreParser
import com.booxsync.model.BooxBook
import com.booxsync.model.CalibreDeviceBook
import com.booxsync.model.CalibreLibraryBook
import com.booxsync.model.MatchConfidence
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

        // Unambiguous exact title match even if NeoReader didn't populate author
        val exactTitleMatches = byNormalizedTitle[normTitle].orEmpty()
        if (exactTitleMatches.size == 1) {
            return BookMatchResult(exactTitleMatches.first(), MatchConfidence.TITLE_ONLY)
        }
        if (candidates.size == 1) {
            return BookMatchResult(candidates.first(), MatchConfidence.TITLE_ONLY)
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
    }
}
