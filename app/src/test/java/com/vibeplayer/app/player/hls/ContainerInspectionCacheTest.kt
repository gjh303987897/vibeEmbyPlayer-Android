package com.vibeplayer.app.player.hls

import com.vibeplayer.app.data.remote.webdav.WebDavInitialRange
import com.vibeplayer.app.model.ServerConfig
import org.junit.Assert.*
import org.junit.Test

class ContainerInspectionCacheTest {
    private val server = ServerConfig("id", "DAV", "https://example.org", "user")
    private val name = "renamed.m3u8sp"
    private val tag = "\"object-v1\""

    @Test
    fun onlyFreshMatchingHeaderCanConsumeAnInspectionOnce() {
        val cache = ContainerInspectionCache()
        val initial = WebDavInitialRange(ByteArray(512), 4096, tag)
        val key = ContainerVersion(server, name, initial)
        val index = EncryptedHlsTarIndex(4096, "index.m3u8s", emptyMap(), byteArrayOf(1), "hash")
        val value = ContainerInspection(index, byteArrayOf(2))
        cache.put(key, value)
        assertNull(cache.take(key.copy(user = "someone else")))
        assertNull(cache.take(key.copy(etag = "\"other\"")))
        assertNull(cache.take(key.copy(length = 8192)))
        assertNull(cache.take(ContainerVersion(server, name, initial.copy(bytes = ByteArray(512) { 1 }))))
        assertSame(value, cache.take(key))
        assertNull(cache.take(key))
        val weak = key.copy(etag = "W/$tag")
        cache.put(weak, value)
        assertNull(cache.take(weak))
    }

    @Test
    fun persistentKeyRequiresStrongVersionAndIsScopedToAccountPathAndFile() {
        val key = versionHash(server, name, 4096, tag, "")
        assertEquals(64, key?.length)
        assertNotEquals(key, versionHash(server.copy(username = "other"), name, 4096, tag, ""))
        assertNotEquals(key, versionHash(server, "other.m3u8sp", 4096, tag, ""))
        assertNotEquals(key, versionHash(server, name, 4096, tag, "updated"))
        assertNull(versionHash(server, name, 4096, "W/$tag", ""))
        assertNull(versionHash(server, name, 4096, "", ""))
        assertNull(versionHash(server, name, 0, tag, ""))
    }
}
