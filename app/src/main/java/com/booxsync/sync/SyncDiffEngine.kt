package com.booxsync.sync

import com.booxsync.data.SettingsRepository
import com.booxsync.data.SyncSettings
import com.booxsync.model.BooxBook
import com.booxsync.model.CalibreLibraryBook
import com.booxsync.model.MatchConfidence
import com.booxsync.model.ReadingStatus
import com.booxsync.model.SyncAction
import com.booxsync.model.SyncPlanItem
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Pure diff engine computing the minimal set of Calibre custom column updates
 * needed for each NeoReader book.
 */
object SyncDiffEngine {

    private val isoUtcFormatter: DateTimeFormatter = DateTimeFormatter.ISO_OFFSET_DATE_TIME

    fun buildPlanItem(
        booxBook: BooxBook,
        matchResult: BookMatchResult,
        settings: SyncSettings
    ): SyncPlanItem {
        val calibreBook = matchResult.calibreBook
            ?: return SyncPlanItem(
                booxBook = booxBook,
                matchedCalibreBook = null,
                matchConfidence = MatchConfidence.UNMATCHED,
                plannedChanges = emptyMap(),
                action = SyncAction.UNMATCHED,
                detail = "No matching book found in Calibre library"
            )

        if (settings.onlySyncOpenedBooks &&
            booxBook.readingStatus == ReadingStatus.UNREAD &&
            booxBook.progressPercent <= 0.0
        ) {
            return SyncPlanItem(
                booxBook = booxBook,
                matchedCalibreBook = calibreBook,
                matchConfidence = matchResult.confidence,
                plannedChanges = emptyMap(),
                action = SyncAction.SKIPPED_UNREAD,
                detail = "Unread in NeoReader"
            )
        }

        val readCol = SettingsRepository.normalizeColumnName(settings.readColumn)
        val isBooxFinished = booxBook.readingStatus == ReadingStatus.FINISHED
        val existingCalibreRead = readCol.takeIf { it.isNotEmpty() }?.let { col ->
            parseExistingReadFlag(calibreBook.customValues[col])
        } ?: false

        if (settings.neverDowngradeReadStatus && existingCalibreRead && !isBooxFinished) {
            return SyncPlanItem(
                booxBook = booxBook,
                matchedCalibreBook = calibreBook,
                matchConfidence = matchResult.confidence,
                plannedChanges = emptyMap(),
                action = SyncAction.SKIPPED_NO_DOWNGRADE,
                detail = "Already marked Read in Calibre"
            )
        }

        val changes = LinkedHashMap<String, JsonElement>()

        // 1. Progress column
        val progressCol = SettingsRepository.normalizeColumnName(settings.progressColumn)
        if (progressCol.isNotEmpty()) {
            val targetProgress = buildProgressValue(
                percent = booxBook.progressPercent,
                datatype = settings.progressColumnDatatype
            )
            val currentVal = calibreBook.customValues[progressCol]
            if (!valuesEquivalent(currentVal, targetProgress, settings.progressColumnDatatype)) {
                changes[progressCol] = targetProgress
            }
        }

        // 2. Read column
        if (readCol.isNotEmpty()) {
            val targetRead = buildReadValue(
                finished = isBooxFinished,
                status = booxBook.readingStatus,
                datatype = settings.readColumnDatatype
            )
            val currentVal = calibreBook.customValues[readCol]
            if (!valuesEquivalent(currentVal, targetRead, settings.readColumnDatatype)) {
                changes[readCol] = targetRead
            }
        }

        // 3. Optional reading status column
        val statusCol = SettingsRepository.normalizeColumnName(settings.statusColumn)
        if (statusCol.isNotEmpty()) {
            val targetStatus = JsonPrimitive(booxBook.readingStatus.displayLabel)
            val currentVal = calibreBook.customValues[statusCol]
            if (!valuesEquivalent(currentVal, targetStatus, settings.statusColumnDatatype)) {
                changes[statusCol] = targetStatus
            }
        }

        // 4. Optional last read date column
        val lastReadCol = SettingsRepository.normalizeColumnName(settings.lastReadColumn)
        val lastAccessMillis = booxBook.lastAccessMillis
        if (lastReadCol.isNotEmpty() && lastAccessMillis != null &&
            (booxBook.readingStatus != ReadingStatus.UNREAD || booxBook.progressPercent > 0.0)
        ) {
            val existingMillis = parseCalibreTimestampMillis(calibreBook.customValues[lastReadCol])
            // Update if missing or newer by more than 60 seconds
            if (existingMillis == null || lastAccessMillis - existingMillis > 60_000L) {
                val isoString = Instant.ofEpochMilli(lastAccessMillis)
                    .atOffset(ZoneOffset.UTC)
                    .format(isoUtcFormatter)
                changes[lastReadCol] = JsonPrimitive(isoString)
            }
        }

        return if (changes.isEmpty()) {
            SyncPlanItem(
                booxBook = booxBook,
                matchedCalibreBook = calibreBook,
                matchConfidence = matchResult.confidence,
                plannedChanges = emptyMap(),
                action = SyncAction.UNCHANGED,
                detail = "Calibre already matches NeoReader"
            )
        } else {
            val summary = changes.entries.joinToString(", ") { (k, v) -> "$k=$v" }
            SyncPlanItem(
                booxBook = booxBook,
                matchedCalibreBook = calibreBook,
                matchConfidence = matchResult.confidence,
                plannedChanges = changes,
                action = SyncAction.UPDATE,
                detail = summary
            )
        }
    }

    private fun buildProgressValue(percent: Double, datatype: String): JsonElement {
        val clamped = percent.coerceIn(0.0, 100.0)
        return when (datatype.lowercase()) {
            "float" -> {
                val rounded = (clamped * 10.0).roundToInt() / 10.0
                JsonPrimitive(rounded)
            }
            "text", "enumeration", "comments" -> {
                JsonPrimitive("${clamped.roundToInt()}%")
            }
            else -> {
                JsonPrimitive(clamped.roundToInt())
            }
        }
    }

    private fun buildReadValue(
        finished: Boolean,
        status: ReadingStatus,
        datatype: String
    ): JsonElement {
        return when (datatype.lowercase()) {
            "bool" -> JsonPrimitive(finished)
            "int" -> JsonPrimitive(if (finished) 1 else 0)
            "text", "enumeration" -> JsonPrimitive(
                when (status) {
                    ReadingStatus.FINISHED -> "Read"
                    ReadingStatus.READING -> "Reading"
                    ReadingStatus.UNREAD -> "Unread"
                }
            )
            else -> JsonPrimitive(finished)
        }
    }

    private fun parseExistingReadFlag(element: JsonElement?): Boolean {
        val prim = element as? JsonPrimitive ?: return false
        prim.booleanOrNull?.let { return it }
        prim.intOrNull?.let { return it != 0 }
        val text = prim.content.trim().lowercase()
        return text == "true" || text == "yes" || text == "read" || text == "finished"
    }

    private fun parseCalibreTimestampMillis(element: JsonElement?): Long? {
        val prim = element as? JsonPrimitive ?: return null
        if (!prim.isString) return null
        val text = prim.content.trim()
        if (text.isEmpty() || text.startsWith("0101-")) return null
        return runCatching { OffsetDateTime.parse(text).toInstant().toEpochMilli() }
            .recoverCatching { Instant.parse(text).toEpochMilli() }
            .getOrNull()
    }

    private fun valuesEquivalent(
        current: JsonElement?,
        target: JsonElement,
        datatype: String
    ): Boolean {
        if (current == null) return false
        val curPrim = current as? JsonPrimitive ?: return current == target
        val tgtPrim = target as? JsonPrimitive ?: return current == target

        return when (datatype.lowercase()) {
            "bool" -> curPrim.booleanOrNull == tgtPrim.booleanOrNull
            "int" -> curPrim.intOrNull == tgtPrim.intOrNull
            "float" -> {
                val a = curPrim.doubleOrNull
                val b = tgtPrim.doubleOrNull
                a != null && b != null && abs(a - b) < 0.05
            }
            else -> curPrim.content.trim().equals(tgtPrim.content.trim(), ignoreCase = true)
        }
    }
}
