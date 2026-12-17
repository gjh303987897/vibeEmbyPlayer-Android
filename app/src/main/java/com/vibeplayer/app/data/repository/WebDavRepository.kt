package com.vibeplayer.app.data.repository

import com.vibeplayer.app.data.local.datastore.SecureSessionStore
import com.vibeplayer.app.data.local.db.dao.WebDavPreview
import com.vibeplayer.app.data.local.db.dao.WebDavPreviewDao
import com.vibeplayer.app.data.remote.webdav.WebDavClient
import com.vibeplayer.app.data.remote.webdav.WebDavInitialRange
import com.vibeplayer.app.data.remote.webdav.WebDavPrefix
import com.vibeplayer.app.model.ServerConfig
import com.vibeplayer.app.model.WebDavItem
import java.io.InputStream
import java.io.File
import java.io.OutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * WebDAV repository. Wraps [WebDavClient] and resolves the securely stored
 * password for each request. Credentials never leave secure storage.
 */
@Singleton
class WebDavRepository @Inject constructor(
    private val client: WebDavClient,
    private val secureSessionStore: SecureSessionStore,
    private val previews: WebDavPreviewDao? = null
) {
    suspend fun findPreview(version: String): WebDavPreview? = try {
        previews?.find(version)
    } catch (_: android.database.sqlite.SQLiteException) {
        null
    }

    suspend fun rememberPreview(entry: WebDavPreview) {
        try {
            previews?.remember(entry)
        } catch (_: android.database.sqlite.SQLiteException) {
            // A cache write failure must not make a readable file unavailable.
        }
    }


    fun saveCredentials(server: ServerConfig, password: String) {
        secureSessionStore.savePassword(server.id, password)
    }

    fun hasPassword(server: ServerConfig): Boolean = !secureSessionStore.password(server.id).isNullOrEmpty()

    /** Resolves the raw playback URL for a given server path. */
    fun playUrl(server: ServerConfig, path: String): String = client.resolveUrl(server, path)

    suspend fun list(server: ServerConfig, path: String): Result<List<WebDavItem>> {
        val password = secureSessionStore.password(server.id)
            ?: return Result.failure(IllegalStateException("WebDAV password not set"))
        return client.list(server, password, path)
    }

    suspend fun createDirectory(server: ServerConfig, path: String): Result<Unit> {
        val password = secureSessionStore.password(server.id)
            ?: return Result.failure(IllegalStateException("WebDAV password not set"))
        return client.createDirectory(server, password, path)
    }

    suspend fun download(server: ServerConfig, path: String): Result<ByteArray> {
        val password = secureSessionStore.password(server.id)
            ?: return Result.failure(IllegalStateException("WebDAV password not set"))
        return client.download(server, password, path)
    }

    suspend fun downloadInitialRange(
        server: ServerConfig,
        path: String,
        maximumLength: Long
    ): Result<WebDavInitialRange> {
        val password = secureSessionStore.password(server.id)
            ?: return Result.failure(IllegalStateException("WebDAV password not set"))
        return client.downloadInitialRange(server, password, path, maximumLength)
    }

    /** Bounded leading bytes of an object; used for encrypted-HLS list metadata. */
    suspend fun downloadPrefix(
        server: ServerConfig,
        path: String,
        maximumLength: Long
    ): Result<WebDavPrefix> {
        val password = secureSessionStore.password(server.id)
            ?: return Result.failure(IllegalStateException("WebDAV password not set"))
        return client.downloadPrefix(server, password, path, maximumLength)
    }

    suspend fun downloadRange(
        server: ServerConfig,
        path: String,
        offset: Long,
        length: Long,
        expectedTotalLength: Long,
        etag: String,
        prefix: ByteArray? = null,
        onBytes: ((Int) -> Unit)? = null
    ): Result<ByteArray> {
        val password = secureSessionStore.password(server.id)
            ?: return Result.failure(IllegalStateException("WebDAV password not set"))
        return client.downloadRange(server, password, path, offset, length, expectedTotalLength, etag, prefix, onBytes)
    }

    suspend fun upload(server: ServerConfig, path: String, bytes: ByteArray): Result<Unit> {
        val password = secureSessionStore.password(server.id)
            ?: return Result.failure(IllegalStateException("WebDAV password not set"))
        return client.upload(server, password, path, bytes)
    }

    suspend fun listBackups(server: ServerConfig, path: String): Result<List<WebDavItem>> {
        val password = requirePassword(server) ?: return Result.failure(IllegalStateException("WebDAV password not set"))
        return client.listBackups(server, password, path)
    }

    suspend fun uploadBackup(server: ServerConfig, path: String, file: File): Result<Unit> {
        val password = requirePassword(server) ?: return Result.failure(IllegalStateException("WebDAV password not set"))
        return client.uploadBackup(server, password, path, file)
    }

    suspend fun downloadBackup(server: ServerConfig, path: String, file: File, maximum: Long): Result<Unit> {
        val password = requirePassword(server) ?: return Result.failure(IllegalStateException("WebDAV password not set"))
        return client.downloadBackup(server, password, path, file, maximum)
    }

    /** Password gate kept internal; relies on [requirePassword] below. */
    private fun requirePassword(server: ServerConfig): String? =
        secureSessionStore.password(server.id)

    suspend fun streamDownload(
        server: ServerConfig,
        path: String,
        output: OutputStream,
        totalBytes: Long,
        onProgress: (Float) -> Unit,
        isCancelled: () -> Boolean
    ): Result<Unit> {
        val password = requirePassword(server)
            ?: return Result.failure(IllegalStateException("WebDAV password not set"))
        return client.downloadTo(server, password, path, output, totalBytes, onProgress, isCancelled)
    }

    suspend fun streamUpload(
        server: ServerConfig,
        path: String,
        input: InputStream,
        totalBytes: Long,
        onProgress: (Float) -> Unit,
        isCancelled: () -> Boolean
    ): Result<Unit> {
        val password = requirePassword(server)
            ?: return Result.failure(IllegalStateException("WebDAV password not set"))
        return client.uploadFrom(server, password, path, input, totalBytes, onProgress, isCancelled)
    }
}
