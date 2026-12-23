package com.vibeplayer.app.data.remote.navidrome

import androidx.compose.ui.unit.dp
import com.vibeplayer.app.model.ServiceType
import com.vibeplayer.app.ui.navidrome.computeMusicGridColumns
import com.vibeplayer.app.ui.navidrome.formatMusicTime
import com.vibeplayer.app.ui.services.defaultServerPort
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Test

class NavidromeClientTest {

    @Test
    fun buildSubsonicUrlPreservesReverseProxyPrefixAndSignsWithMd5Salt() {
        val salt = "c19b2d"
        val url = NavidromeClient.buildSubsonicUrl(
            baseUrl = "https://music.example.org/navidrome/",
            username = "alice",
            password = "sesame",
            endpoint = "getAlbumList2",
            params = listOf("type" to "newest", "size" to "37", "offset" to "0"),
            saltOverride = salt
        )
        assertNotNull(url)
        val parsed = url!!.toHttpUrl()
        assertEquals("/navidrome/rest/getAlbumList2.view", parsed.encodedPath)
        assertEquals("alice", parsed.queryParameter("u"))
        assertEquals(salt, parsed.queryParameter("s"))
        // Subsonic official spec example: md5("sesame" + "c19b2d") == 26719a1196d2a940705a59634eb18eab
        assertEquals("26719a1196d2a940705a59634eb18eab", parsed.queryParameter("t"))
        assertEquals("1.16.1", parsed.queryParameter("v"))
        assertEquals("json", parsed.queryParameter("f"))
        assertEquals("newest", parsed.queryParameter("type"))
    }

    @Test
    fun navidromeServiceTypeAndDefaultPortsMatchSpec() {
        assertEquals("Navidrome", ServiceType.NAVIDROME.displayName)
        assertEquals(ServiceType.NAVIDROME, ServiceType.fromDisplayName("Navidrome"))
        assertEquals("443", defaultServerPort(ServiceType.NAVIDROME, "https"))
        assertEquals("4533", defaultServerPort(ServiceType.NAVIDROME, "http"))
    }

    @Test
    fun musicGridColumnsAndTimeFormattingAdaptAcrossPhoneAndTablet() {
        assertEquals(2, computeMusicGridColumns(340.dp))
        assertEquals(3, computeMusicGridColumns(500.dp))
        assertEquals(4, computeMusicGridColumns(680.dp))
        assertEquals(6, computeMusicGridColumns(1100.dp))
        assertEquals("00:00", formatMusicTime(0L))
        assertEquals("03:55", formatMusicTime(235_000L))
        assertEquals("1:02:05", formatMusicTime(3_725_000L))
    }
}
