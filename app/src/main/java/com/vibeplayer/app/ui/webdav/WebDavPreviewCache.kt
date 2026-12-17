package com.vibeplayer.app.ui.webdav

import com.vibeplayer.app.model.ServerConfig
import com.vibeplayer.app.model.WebDavItem
import com.vibeplayer.app.player.hls.EncryptedHlsMetadata

/** Confined to the browse ViewModel. Never persist a recovered filename. */
internal class WebDavPreviewCache(private val now: () -> Long = System::nanoTime) {
    private data class Key(
        val id: String, val base: String, val account: String, val path: String,
        val size: Long, val modified: String, val etag: String, val revision: Long
    )
    private val entries = LinkedHashMap<Key, Pair<Long, EncryptedHlsMetadata>>(16, 0.75f, true)

    private fun key(server: ServerConfig, item: WebDavItem, revision: Long) =
        Key(server.id, server.normalizedBaseUrl, server.username, item.path, item.size,
            item.modifiedAt, item.etag, revision)

    fun get(server: ServerConfig, item: WebDavItem, revision: Long): EncryptedHlsMetadata? {
        val key = key(server, item, revision)
        val (time, value) = entries[key] ?: return null
        if (now() - time < 300_000_000_000L) return value
        entries.remove(key)
        return null
    }

    fun put(server: ServerConfig, item: WebDavItem, revision: Long, value: EncryptedHlsMetadata) {
        if (!value.available || item.etag.startsWith("W/", true) || (item.etag.isBlank() && item.modifiedAt.isBlank())) return
        entries[key(server, item, revision)] = now() to value
        if (entries.size > 4096) entries.remove(entries.keys.first())
    }

    fun clear() = entries.clear()
}
