package com.booxsync.data.onyx

import com.booxsync.model.ReadingStatus
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.roundToInt

data class ParsedProgress(
    val percent: Double,
    val currentPage: Int? = null,
    val totalPages: Int? = null
)

/**
 * Parses Onyx NeoReader metadata fields across Boox firmware versions (V3.x - V4.x).
 */
object OnyxProgressParser {
    private val json = Json { ignoreUnknownKeys = true; isLenient = true }
    private val slashRegex = Regex("""(\d+(?:\.\d+)?)\s*/\s*(\d+(?:\.\d+)?)""")
    private val percentRegex = Regex("""(\d+(?:\.\d+)?)\s*%""")

    fun parseProgress(rawProgress: String?, extraAttributes: String? = null): ParsedProgress {
        val trimmed = rawProgress?.trim().orEmpty()
        if (trimmed.isNotEmpty() && trimmed != "null") {
            parseSingleProgressValue(trimmed)?.let { return it }
        }
        if (!extraAttributes.isNullOrBlank()) {
            parseFromExtraAttributes(extraAttributes)?.let { return it }
        }
        return ParsedProgress(percent = 0.0)
    }

    private fun parseSingleProgressValue(value: String): ParsedProgress? {
        // 1. JSON object, e.g. {"current":42,"total":250} or {"currentPage":42,"totalPage":250}
        if (value.startsWith("{")) {
            val parsed = runCatching { json.parseToJsonElement(value) as? JsonObject }.getOrNull()
            if (parsed != null) {
                val current = parsed.findInt("current", "currentPage", "page", "current_page", "position")
                val total = parsed.findInt("total", "totalPage", "totalPages", "total_page", "count")
                if (current != null && total != null && total > 0) {
                    val pct = clampPercent((current.toDouble() / total.toDouble()) * 100.0)
                    return ParsedProgress(pct, current, total)
                }
                val directPct = parsed.findDouble("percent", "progress", "percentage", "ratio")
                if (directPct != null) {
                    return ParsedProgress(normalizeNumericProgress(directPct))
                }
            }
        }

        // 2. Fraction string, e.g. "42/250" or "Page 42 / 250"
        slashRegex.find(value)?.let { match ->
            val current = match.groupValues[1].toDoubleOrNull()
            val total = match.groupValues[2].toDoubleOrNull()
            if (current != null && total != null && total > 0.0) {
                val pct = clampPercent((current / total) * 100.0)
                return ParsedProgress(pct, current.roundToInt(), total.roundToInt())
            }
        }

        // 3. Explicit percent string, e.g. "65%" or "65.4%"
        percentRegex.find(value)?.let { match ->
            val pct = match.groupValues[1].toDoubleOrNull()
            if (pct != null) {
                return ParsedProgress(clampPercent(pct))
            }
        }

        // 4. Plain numeric value: 0..1 ratio, 0..100 percent, or 0..1000 permillage
        value.toDoubleOrNull()?.let { numeric ->
            return ParsedProgress(normalizeNumericProgress(numeric))
        }

        return null
    }

    private fun parseFromExtraAttributes(extraAttributes: String): ParsedProgress? {
        if (!extraAttributes.trim().startsWith("{")) return null
        val obj = runCatching { json.parseToJsonElement(extraAttributes) as? JsonObject }.getOrNull()
            ?: return null
        val progressField = obj["progress"] ?: obj["readingProgress"] ?: obj["percent"]
        if (progressField != null) {
            val str = if (progressField is JsonPrimitive) progressField.content else progressField.toString()
            parseSingleProgressValue(str)?.let { return it }
        }
        return null
    }

    /**
     * Onyx stores numeric progress differently depending on firmware/format:
     * - 0.0..1.0 (exclusive of >1) -> fraction (e.g. 0.42 -> 42%)
     *   Note: exactly 1.0 is ambiguous between 1% and 100%; caller reconciles with readingStatus.
     * - 1.0..100.0 -> percentage
     * - >100.0..1000.0 -> permillage (e.g. 425 -> 42.5%)
     */
    fun normalizeNumericProgress(value: Double): Double {
        if (value <= 0.0) return 0.0
        return when {
            value < 1.0 -> clampPercent(value * 100.0)
            value <= 100.0 -> clampPercent(value)
            value <= 1000.0 -> clampPercent(value / 10.0)
            else -> 100.0
        }
    }

    fun resolveReadingStatus(
        rawStatus: String?,
        progressPercent: Double,
        finishedThresholdPercent: Int = 98
    ): Pair<ReadingStatus, Double> {
        val statusFromRaw = parseRawStatus(rawStatus)
        val clampedThreshold = finishedThresholdPercent.coerceIn(50, 100).toDouble()

        val status = when {
            statusFromRaw == ReadingStatus.FINISHED -> ReadingStatus.FINISHED
            progressPercent >= clampedThreshold -> ReadingStatus.FINISHED
            statusFromRaw == ReadingStatus.READING -> ReadingStatus.READING
            progressPercent > 0.0 -> ReadingStatus.READING
            else -> ReadingStatus.UNREAD
        }

        val adjustedPercent = if (status == ReadingStatus.FINISHED && progressPercent < clampedThreshold) {
            100.0
        } else {
            progressPercent
        }

        return status to clampPercent(adjustedPercent)
    }

    fun parseRawStatus(rawStatus: String?): ReadingStatus? {
        val trimmed = rawStatus?.trim()?.lowercase().orEmpty()
        if (trimmed.isEmpty() || trimmed == "null") return null

        trimmed.toIntOrNull()?.let { code ->
            return when (code) {
                0 -> ReadingStatus.UNREAD
                1 -> ReadingStatus.READING
                2 -> ReadingStatus.FINISHED
                else -> if (code > 2) ReadingStatus.FINISHED else ReadingStatus.UNREAD
            }
        }

        return when {
            trimmed.contains("finish") || trimmed.contains("read_complete") || trimmed == "read" ->
                ReadingStatus.FINISHED
            trimmed.contains("reading") || trimmed.contains("progress") ->
                ReadingStatus.READING
            trimmed.contains("unread") || trimmed.contains("new") ->
                ReadingStatus.UNREAD
            else -> null
        }
    }

    fun parseAuthors(rawAuthors: String?): List<String> {
        val trimmed = rawAuthors?.trim().orEmpty()
        if (trimmed.isEmpty() || trimmed == "null" || trimmed == "[]") return emptyList()

        if (trimmed.startsWith("[")) {
            val array = runCatching { json.parseToJsonElement(trimmed) as? JsonArray }.getOrNull()
            if (array != null) {
                return array.mapNotNull {
                    (it as? JsonPrimitive)?.takeIf { p -> p.isString }?.content?.trim()?.takeIf(String::isNotEmpty)
                }
            }
        }

        return trimmed
            .split(Regex("""[,;&]+"""))
            .map { it.trim() }
            .filter { it.isNotEmpty() }
    }

    fun normalizeEpochMillis(rawTimestamp: String?): Long? {
        val raw = rawTimestamp?.trim()?.toLongOrNull() ?: return null
        if (raw <= 0L) return null
        // Epoch seconds (10 digits, e.g. 1700000000) vs epoch millis (13 digits)
        return if (raw < 10_000_000_000L) raw * 1000L else raw
    }

    private fun clampPercent(value: Double): Double = value.coerceIn(0.0, 100.0)

    private fun JsonObject.findInt(vararg keys: String): Int? {
        for (key in keys) {
            val prim = this[key] as? JsonPrimitive ?: continue
            prim.intOrNull?.let { return it }
            prim.doubleOrNull?.let { return it.roundToInt() }
        }
        return null
    }

    private fun JsonObject.findDouble(vararg keys: String): Double? {
        for (key in keys) {
            val prim = this[key] as? JsonPrimitive ?: continue
            prim.doubleOrNull?.let { return it }
        }
        return null
    }
}
