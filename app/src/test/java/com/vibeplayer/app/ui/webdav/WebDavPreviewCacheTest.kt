package com.vibeplayer.app.ui.webdav

import com.vibeplayer.app.model.ServerConfig
import com.vibeplayer.app.model.WebDavItem
import com.vibeplayer.app.player.hls.EncryptedHlsMetadata
import org.junit.Assert.*
import org.junit.Test

class WebDavPreviewCacheTest {
    @Test
    fun cacheIsBoundToVersionAccountAndLocalStore() {
        var now = 0L
        val cache = WebDavPreviewCache { now }
        val server = ServerConfig("id", "DAV", "https://example.org", "user")
        val item = WebDavItem("a.m3u8sp", "a.m3u8sp", false, 40, etag = "v1")
        val preview = EncryptedHlsMetadata("code", "name")
        cache.put(server, item, 1, preview)
        assertEquals(preview, cache.get(server, item, 1))
        assertNull(cache.get(server, item.copy(etag = "v2"), 1))
        assertNull(cache.get(server, item.copy(size = 41), 1))
        assertNull(cache.get(server.copy(username = "other"), item, 1))
        assertNull(cache.get(server, item, 2))
        now += 301_000_000_000L
        assertNull(cache.get(server, item, 1))
        val unversioned = item.copy(etag = "")
        cache.put(server, unversioned, 1, preview)
        assertNull(cache.get(server, unversioned, 1))
    }
}
