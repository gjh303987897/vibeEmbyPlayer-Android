package com.vibeplayer.app.domain.navidrome

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlin.math.roundToLong

/**
 * OpenSubsonic `getLyricsBySongId` (songLyrics v1/v2) parser and timing index,
 * mirroring the Qt desktop client's `NavidromeLyrics`.
 *
 * - Prefers the first valid timed `kind == "main"` track; falls back to plain unsynced text.
 * - Normalizes timestamps by `start - offset` and merges simultaneous bilingual lines.
 * - Supports word-by-word karaoke highlighting when valid UTF-8 byte cues are supplied.
 */
class NavidromeLyrics private constructor(
    val lines: List<String>,
    private val startsMs: LongArray,
    private val cuesByLine: Map<Int, List<WordCue>>
) {
    data class WordCue(val startMs: Long, val charEndLength: Int)

    val timed: Boolean get() = startsMs.isNotEmpty()
    val isEmpty: Boolean get() = lines.isEmpty()

    /** Index of the active lyric line for [positionMs], or -1 before the first timed line. */
    fun lineAt(positionMs: Long): Int {
        if (!timed || positionMs < 0L) return -1
        var low = 0
        var high = startsMs.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (startsMs[mid] <= positionMs) low = mid + 1 else high = mid
        }
        return low - 1
    }

    /** Convenience overload accepting seconds (mirrors Qt `NavidromeLyrics::lineAt(double)`). */
    fun lineAtSeconds(seconds: Double): Int {
        if (!seconds.isFinite() || seconds < 0.0) return -1
        return lineAt((seconds * 1000.0).roundToLong())
    }

    /** Seek target in milliseconds for [index], or -1 if untimed or out of range. */
    fun timeMsAt(index: Int): Long =
        if (index in startsMs.indices) startsMs[index] else -1L

    /**
     * UTF-16 prefix length already sung within [index] at [positionMs],
     * or -1 when this line has no word-level timing cues.
     */
    fun sungLength(index: Int, positionMs: Long): Int {
        val cues = cuesByLine[index] ?: return -1
        if (positionMs < 0L) return 0
        var low = 0
        var high = cues.size
        while (low < high) {
            val mid = (low + high) ushr 1
            if (cues[mid].startMs <= positionMs) low = mid + 1 else high = mid
        }
        return if (low == 0) 0 else cues[low - 1].charEndLength
    }

    companion object {
        private const val MAX_LINES = 4096
        private const val MAX_LINE_LENGTH = 2048

        val EMPTY = NavidromeLyrics(emptyList(), LongArray(0), emptyMap())

        fun fromResponse(subsonicResponse: JsonObject): NavidromeLyrics {
            val tracks = subsonicResponse["lyricsList"]
                ?.let { it as? JsonObject }
                ?.get("structuredLyrics")
                ?.let { it as? JsonArray }
                ?: return EMPTY

            var fallback: NavidromeLyrics? = null

            for (entry in tracks) {
                val track = entry as? JsonObject ?: continue
                val kind = track["kind"]?.jsonPrimitive?.contentOrNull ?: "main"
                if (kind != "main") continue

                val rows = track["line"] as? JsonArray ?: continue
                if (rows.isEmpty() || rows.size > MAX_LINES) continue

                val offset = track["offset"]?.jsonPrimitive?.longOrNull ?: 0L
                val lines = ArrayList<String>(rows.size)
                val starts = ArrayList<Long>(rows.size)
                val rowToLineIndex = ArrayList<Int>(rows.size)
                var synced = track["synced"]?.jsonPrimitive?.booleanOrNull == true
                var hasText = false

                for (rowElem in rows) {
                    if (lines.size >= MAX_LINES) break
                    val obj = rowElem as? JsonObject ?: continue
                    val rawValue = obj["value"]?.jsonPrimitive?.contentOrNull.orEmpty()

                    // Unsynced tags can carry an entire song in one newline-delimited value.
                    if (!synced && rawValue.contains('\n')) {
                        for (part in rawValue.split('\n')) {
                            if (lines.size >= MAX_LINES) break
                            val trimmed = part.take(MAX_LINE_LENGTH).trim()
                            if (trimmed.isNotEmpty()) hasText = true
                            lines.add(trimmed)
                        }
                        continue
                    }

                    val text = rawValue.take(MAX_LINE_LENGTH)
                    val start = parseTimeMs(obj, offset)
                    if (text.trim().isNotEmpty()) hasText = true
                    if (start < 0L || (starts.isNotEmpty() && start < starts.last())) {
                        synced = false
                    }

                    // Merge simultaneous lines (e.g. bilingual LRC) into a single seekable entry.
                    if (synced && starts.isNotEmpty() && starts.last() == start &&
                        lines.last().length + text.length < MAX_LINE_LENGTH
                    ) {
                        lines[lines.lastIndex] = "${lines.last()}\n$text"
                    } else {
                        starts.add(start)
                        lines.add(text)
                    }
                    rowToLineIndex.add(lines.lastIndex)
                }

                if (!hasText) continue

                if (!synced) {
                    if (fallback == null) {
                        fallback = NavidromeLyrics(lines, LongArray(0), emptyMap())
                    }
                    continue
                }

                // Parse optional word-by-word cueLine entries when UTF-8 byte slices match displayed text.
                val cuesByLine = LinkedHashMap<Int, List<WordCue>>()
                val cueLines = track["cueLine"] as? JsonArray
                if (cueLines != null) {
                    for (layerElem in cueLines) {
                        val layer = layerElem as? JsonObject ?: continue
                        val rowIdx = layer["index"]?.jsonPrimitive?.intOrNull ?: -1
                        val lineIdx = rowToLineIndex.getOrNull(rowIdx) ?: -1
                        if (lineIdx !in lines.indices) continue
                        val expectedValue = layer["value"]?.jsonPrimitive?.contentOrNull ?: continue
                        if (lines[lineIdx] != expectedValue) continue

                        val lineBytes = lines[lineIdx].toByteArray(Charsets.UTF_8)
                        val wordArray = layer["cue"] as? JsonArray ?: continue
                        val cues = ArrayList<WordCue>(wordArray.size)
                        var previousEnd = -1
                        var charLength = 0
                        var valid = true

                        for (wordElem in wordArray) {
                            val cueObj = wordElem as? JsonObject
                            val begin = cueObj?.get("byteStart")?.jsonPrimitive?.intOrNull ?: -1
                            val end = cueObj?.get("byteEnd")?.jsonPrimitive?.intOrNull ?: -1
                            val start = if (cueObj != null) parseTimeMs(cueObj, offset) else -1L
                            val wordText = cueObj?.get("value")?.jsonPrimitive?.contentOrNull
                            if (wordText == null || begin <= previousEnd || end < begin || end >= lineBytes.size ||
                                start < 0L || (cues.isNotEmpty() && start < cues.last().startMs)
                            ) {
                                valid = false
                                break
                            }
                            val slice = lineBytes.copyOfRange(begin, end + 1)
                            if (!slice.contentEquals(wordText.toByteArray(Charsets.UTF_8))) {
                                valid = false
                                break
                            }
                            val chunkStr = String(lineBytes, previousEnd + 1, end - previousEnd, Charsets.UTF_8)
                            charLength += chunkStr.length
                            cues.add(WordCue(start, charLength))
                            previousEnd = end
                        }

                        if (valid && cues.isNotEmpty()) {
                            cuesByLine[lineIdx] = cues
                        }
                    }
                }

                return NavidromeLyrics(lines, starts.toLongArray(), cuesByLine)
            }

            return fallback ?: EMPTY
        }

        private fun parseTimeMs(obj: JsonObject, offset: Long): Long {
            val raw = obj["start"]?.jsonPrimitive?.longOrNull ?: return -1L
            return if (raw < 0L) -1L else (raw - offset).coerceAtLeast(0L)
        }
    }
}
