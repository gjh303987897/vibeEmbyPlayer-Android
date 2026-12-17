package com.vibeplayer.app.player.hls

import com.vibeplayer.app.data.local.tssl.TsslStore
import com.vibeplayer.app.data.remote.webdav.WebDavInitialRange
import com.vibeplayer.app.domain.tssl.TsslCrypto
import com.vibeplayer.app.domain.tssl.TsslDocument
import com.vibeplayer.app.model.ServerConfig

private val packageName = Regex("""(?:m3u8s_)?([0-9a-f]{64})(?:_[1-9][0-9]*)?\.m3u8sp""", RegexOption.IGNORE_CASE)

internal suspend fun TsslStore.previewDocument(path: String, length: Long): TsslDocument? {
    if (length <= 0 || !path.endsWith(".m3u8sp", true)) return null
    val digest = packageName.matchEntire(path.substringAfterLast('/'))?.groupValues?.get(1) ?: return null
    return documentForDigest(digest)?.takeIf { it.version == 4 && it.containerLength == length }
}

internal data class ContainerVersion(
    val serverId: String, val base: String, val user: String, val path: String,
    val length: Long, val etag: String, val headerHash: String
) {
    constructor(server: ServerConfig, path: String, header: WebDavInitialRange) :
        this(server.id, server.normalizedBaseUrl, server.username, path, header.totalLength, header.etag,
            TsslCrypto.sha256Hex(header.bytes))
}

internal fun versionHash(server: ServerConfig, path: String, size: Long, etag: String, modified: String): String? {
    if (size <= 0 || !strongTag.matches(etag) || !path.endsWith(".m3u8sp", true)) return null
    val fields = listOf(server.id, server.normalizedBaseUrl, server.username, path, size.toString(), etag, modified)
    return TsslCrypto.sha256Hex(fields.joinToString("") { it.length.toString() + ":" + it }.toByteArray())
}

private val strongTag = Regex("\"[^\\s\"]*\"")

internal data class ContainerInspection(val index: EncryptedHlsTarIndex, val manifest: ByteArray)

/** Small, single-use handoff from remote previews to playback. No keys or plaintext names. */
internal class ContainerInspectionCache {
    private val entries = linkedMapOf<ContainerVersion, ContainerInspection>()

    @Synchronized
    fun put(version: ContainerVersion, value: ContainerInspection) {
        if (!strongTag.matches(version.etag) || value.index.serialized.size > 1024 * 1024 ||
            value.index.entries.size > 4096 || value.manifest.size > 512 * 1024) return
        entries[version] = value
        while (entries.size > 8 || entries.values.sumOf { it.index.entries.size } > 8192 ||
            entries.values.sumOf { it.manifest.size + it.index.serialized.size } > 2 * 1024 * 1024) entries.remove(entries.keys.first())
    }

    @Synchronized
    fun take(version: ContainerVersion): ContainerInspection? = entries.remove(version)
}
