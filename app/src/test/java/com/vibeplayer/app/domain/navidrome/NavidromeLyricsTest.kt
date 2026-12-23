package com.vibeplayer.app.domain.navidrome

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NavidromeLyricsTest {

    private val json = Json { ignoreUnknownKeys = true }

    @Test
    fun timedLyricsNormalizeOffsetAndMergeBilingualSimultaneousLines() {
        val payload = """
            {
              "lyricsList": {
                "structuredLyrics": [
                  {
                    "kind": "main",
                    "synced": true,
                    "offset": 500,
                    "line": [
                      { "start": 1000, "value": "First line" },
                      { "start": 1000, "value": "第一行" },
                      { "start": 4500, "value": "Second line" }
                    ]
                  }
                ]
              }
            }
        """.trimIndent()
        val lyrics = NavidromeLyrics.fromResponse(json.parseToJsonElement(payload).jsonObject)
        assertTrue(lyrics.timed)
        assertEquals(2, lyrics.lines.size)
        assertEquals("First line\n第一行", lyrics.lines[0])
        assertEquals(500L, lyrics.timeMsAt(0))
        assertEquals(4000L, lyrics.timeMsAt(1))
        assertEquals(-1, lyrics.lineAt(499L))
        assertEquals(0, lyrics.lineAt(500L))
        assertEquals(0, lyrics.lineAt(3999L))
        assertEquals(1, lyrics.lineAt(4000L))
    }

    @Test
    fun wordByWordChineseUtf8CuesHighlightProgressAccurately() {
        // "我的每一天" in UTF-8: each CJK char is 3 bytes -> 15 bytes total (0..14)
        // "我的" = bytes 0..5, "每一天" = bytes 6..14
        val payload = """
            {
              "lyricsList": {
                "structuredLyrics": [
                  {
                    "kind": "main",
                    "synced": true,
                    "offset": 0,
                    "line": [
                      { "start": 2000, "value": "我的每一天" }
                    ],
                    "cueLine": [
                      {
                        "index": 0,
                        "value": "我的每一天",
                        "cue": [
                          { "byteStart": 0, "byteEnd": 5, "start": 2000, "value": "我的" },
                          { "byteStart": 6, "byteEnd": 14, "start": 2600, "value": "每一天" }
                        ]
                      }
                    ]
                  }
                ]
              }
            }
        """.trimIndent()
        val lyrics = NavidromeLyrics.fromResponse(json.parseToJsonElement(payload).jsonObject)
        assertTrue(lyrics.timed)
        assertEquals(0, lyrics.sungLength(0, 1999L))
        assertEquals(2, lyrics.sungLength(0, 2000L))
        assertEquals(2, lyrics.sungLength(0, 2599L))
        assertEquals(5, lyrics.sungLength(0, 2600L))
    }

    @Test
    fun outOfOrderTimestampsFallBackToPlainUnsyncedLyrics() {
        val payload = """
            {
              "lyricsList": {
                "structuredLyrics": [
                  {
                    "kind": "main",
                    "synced": true,
                    "line": [
                      { "start": 5000, "value": "Late line" },
                      { "start": 2000, "value": "Out of order" }
                    ]
                  }
                ]
              }
            }
        """.trimIndent()
        val lyrics = NavidromeLyrics.fromResponse(json.parseToJsonElement(payload).jsonObject)
        assertFalse(lyrics.timed)
        assertEquals(listOf("Late line", "Out of order"), lyrics.lines)
        assertEquals(-1L, lyrics.timeMsAt(0))
        assertEquals(-1, lyrics.sungLength(0, 3000L))
    }

    @Test
    fun unsyncedMultilineTextSplitsIntoReadableLines() {
        val payload = """
            {
              "lyricsList": {
                "structuredLyrics": [
                  {
                    "kind": "main",
                    "synced": false,
                    "line": [
                      { "value": "Line A\nLine B\nLine C" }
                    ]
                  }
                ]
              }
            }
        """.trimIndent()
        val lyrics = NavidromeLyrics.fromResponse(json.parseToJsonElement(payload).jsonObject)
        assertFalse(lyrics.timed)
        assertEquals(listOf("Line A", "Line B", "Line C"), lyrics.lines)
    }

    @Test
    fun emptyOrMissingLyricsReturnsEmpty() {
        val lyrics = NavidromeLyrics.fromResponse(json.parseToJsonElement("{}").jsonObject)
        assertTrue(lyrics.isEmpty)
        assertFalse(lyrics.timed)
        assertEquals(-1, lyrics.lineAt(1000L))
    }
}
