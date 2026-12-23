package com.vibeplayer.app.data.remote.navidrome

import android.content.Context
import android.util.Log
import com.vibeplayer.app.di.OkHttpClientFactory
import com.vibeplayer.app.model.ServerConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import javax.inject.Inject
import javax.inject.Singleton
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request

sealed class NavidromeApiResult {
    data class Ok(val response: JsonObject) : NavidromeApiResult()
    data class Error(val kind: NavidromeErrorKind, val message: String = "") : NavidromeApiResult()
}

enum class NavidromeErrorKind {
    AUTH,
    NETWORK,
    INVALID
}

/**
 * OpenSubsonic / Subsonic 1.16.1 REST client for Navidrome.
 *
 * Mirrors Qt's `NavidromeClient`:
 * - Preserves reverse-proxy path prefixes on `baseUrl` and appends `/rest/<endpoint>.view`.
 * - Signs every request with a fresh random salt and UTF-8 MD5 digest (`t = md5(password + salt)`).
 * - Enforces response size caps (2 MiB lyrics, 32 MiB JSON, 4 MiB artwork) and never logs signed URLs.
 * - Caches cover artwork as local files (max 256 files / 64 MiB) so signed URLs are never handed to UI.
 */
@Singleton
class NavidromeClient @Inject constructor(
    @ApplicationContext private val context: Context,
    private val clientFactory: OkHttpClientFactory,
    private val json: Json
) {
    private val coverCacheDir: File by lazy {
        File(context.cacheDir, "navidrome_covers").apply { mkdirs() }
    }
    private val cacheLock = Mutex()
    private val coverLru = LinkedHashMap<String, File>(64, 0.75f, true)
    private var totalCoverBytes = 0L

    suspend fun ping(server: ServerConfig, password: String): NavidromeApiResult =
        request(server, password, "ping")

    suspend fun request(
        server: ServerConfig,
        password: String,
        endpoint: String,
        params: List<Pair<String, String>> = emptyList()
    ): NavidromeApiResult = withContext(Dispatchers.IO) {
        Log.i(TAG, "Request $endpoint")
        val targetUrl = buildSubsonicUrl(server.baseUrl, server.username, password, endpoint, params)
            ?: return@withContext NavidromeApiResult.Error(NavidromeErrorKind.INVALID, "Invalid server URL")
        val byteLimit = if (endpoint == "getLyricsBySongId") LYRICS_BYTE_LIMIT else JSON_BYTE_LIMIT

        val (httpCode, bodyBytes) = fetchBytes(server, targetUrl, byteLimit)
        if (httpCode == 401 || httpCode == 403) {
            return@withContext NavidromeApiResult.Error(NavidromeErrorKind.AUTH)
        }
        if (bodyBytes == null || bodyBytes.isEmpty()) {
            return@withContext NavidromeApiResult.Error(NavidromeErrorKind.NETWORK)
        }
        parseSubsonicJson(bodyBytes)
    }

    /**
     * Fetches cover artwork (512 px, max 4 MiB) and stores it in a bounded local cache file,
     * returning the local [File] so the Compose UI never receives a credential-bearing URL.
     */
    suspend fun fetchCoverFile(server: ServerConfig, password: String, coverId: String): File? {
        if (coverId.isBlank()) return null
        val cacheKey = "${server.id}:$coverId"
        cacheLock.withLock {
            coverLru[cacheKey]?.takeIf { it.exists() && it.length() > 0L }?.let { return it }
        }
        return withContext(Dispatchers.IO) {
            val targetUrl = buildSubsonicUrl(
                baseUrl = server.baseUrl,
                username = server.username,
                password = password,
                endpoint = "getCoverArt",
                params = listOf("id" to coverId, "size" to "512")
            ) ?: return@withContext null

            val (_, bytes) = fetchBytes(server, targetUrl, ARTWORK_BYTE_LIMIT)
            if (bytes == null || bytes.isEmpty()) return@withContext null

            val safeName = sha256Hex(cacheKey).take(32) + ".img"
            val targetFile = File(coverCacheDir, safeName)
            val written = runCatching {
                val tmp = File(coverCacheDir, "$safeName.tmp")
                tmp.writeBytes(bytes)
                if (!tmp.renameTo(targetFile)) {
                    targetFile.writeBytes(bytes)
                    tmp.delete()
                }
                targetFile
            }.getOrNull() ?: return@withContext null

            cacheLock.withLock {
                coverLru.remove(cacheKey)?.let { old -> totalCoverBytes = (totalCoverBytes - old.length()).coerceAtLeast(0L) }
                coverLru[cacheKey] = written
                totalCoverBytes += written.length()
                evictCoverCacheLocked()
            }
            written
        }
    }

    /** Builds a freshly signed raw audio stream URL (passed only to PlayerManager's loopback proxy). */
    fun streamUrl(server: ServerConfig, password: String, songId: String): String? =
        buildSubsonicUrl(
            baseUrl = server.baseUrl,
            username = server.username,
            password = password,
            endpoint = "stream",
            params = listOf("id" to songId, "format" to "raw")
        )

    /** Removes cached cover artwork files (invoked when leaving/resetting the Navidrome service). */
    suspend fun clearCoverCache() {
        cacheLock.withLock {
            coverLru.clear()
            totalCoverBytes = 0L
        }
        withContext(Dispatchers.IO) {
            runCatching { coverCacheDir.listFiles()?.forEach { it.delete() } }
        }
    }

    private fun evictCoverCacheLocked() {
        val iter = coverLru.entries.iterator()
        while ((coverLru.size > MAX_COVER_FILES || totalCoverBytes > MAX_COVER_BYTES) && iter.hasNext()) {
            val oldest = iter.next()
            val len = oldest.value.length()
            runCatching { oldest.value.delete() }
            totalCoverBytes = (totalCoverBytes - len).coerceAtLeast(0L)
            iter.remove()
        }
    }

    private fun fetchBytes(server: ServerConfig, url: String, maxBytes: Int): Pair<Int, ByteArray?> {
        return try {
            val client = clientFactory.client(
                trustSelfSigned = server.trustSelfSignedCertificate,
                allowInsecureHttp = server.allowInsecureHttp
            )
            val req = Request.Builder().url(url).get().build()
            client.newCall(req).execute().use { response ->
                val code = response.code
                if (!response.isSuccessful) return code to null
                val stream = response.body?.byteStream() ?: return code to null
                val out = ByteArrayOutputStream()
                val buf = ByteArray(16 * 1024)
                var total = 0
                while (true) {
                    val read = stream.read(buf)
                    if (read <= 0) break
                    total += read
                    if (total > maxBytes) {
                        Log.w(TAG, "Response exceeded size limit ($maxBytes bytes)")
                        return code to null
                    }
                    out.write(buf, 0, read)
                }
                code to out.toByteArray()
            }
        } catch (e: IOException) {
            Log.w(TAG, "Request transport failed (${e.javaClass.simpleName})")
            -1 to null
        } catch (e: IllegalArgumentException) {
            Log.w(TAG, "Invalid request configuration (${e.javaClass.simpleName})")
            -1 to null
        }
    }

    internal fun parseSubsonicJson(bytes: ByteArray): NavidromeApiResult {
        return try {
            val root = json.parseToJsonElement(bytes.toString(Charsets.UTF_8))
                .jsonObject["subsonic-response"]?.jsonObject
                ?: return NavidromeApiResult.Error(NavidromeErrorKind.INVALID)
            val status = root["status"]?.jsonPrimitive?.contentOrNull
            if (status == "ok") {
                NavidromeApiResult.Ok(root)
            } else {
                val errorObj = root["error"]?.jsonObject
                val code = errorObj?.get("code")?.jsonPrimitive?.intOrNull ?: -1
                val msg = errorObj?.get("message")?.jsonPrimitive?.contentOrNull.orEmpty()
                val kind = if (code in 40..44) NavidromeErrorKind.AUTH else NavidromeErrorKind.INVALID
                NavidromeApiResult.Error(kind, msg)
            }
        } catch (_: Throwable) {
            NavidromeApiResult.Error(NavidromeErrorKind.INVALID)
        }
    }

    companion object {
        private const val TAG = "NavidromeClient"
        private const val JSON_BYTE_LIMIT = 32 * 1024 * 1024
        private const val LYRICS_BYTE_LIMIT = 2 * 1024 * 1024
        private const val ARTWORK_BYTE_LIMIT = 4 * 1024 * 1024
        private const val MAX_COVER_FILES = 256
        private const val MAX_COVER_BYTES = 64L * 1024L * 1024L
        private val random = SecureRandom()

        /**
         * Builds a signed Subsonic 1.16.1 REST URL preserving any reverse-proxy base path.
         * Exposed as `internal` for unit testing.
         */
        internal fun buildSubsonicUrl(
            baseUrl: String,
            username: String,
            password: String,
            endpoint: String,
            params: List<Pair<String, String>> = emptyList(),
            saltOverride: String? = null
        ): String? {
            val parsed = baseUrl.trim().trimEnd('/').toHttpUrlOrNull() ?: return null
            val salt = saltOverride ?: generateSalt()
            val token = md5Hex(password + salt)
            val builder = parsed.newBuilder()
                .addPathSegment("rest")
                .addPathSegment("$endpoint.view")
            for ((k, v) in params) {
                builder.addQueryParameter(k, v)
            }
            builder.addQueryParameter("u", username)
            builder.addQueryParameter("s", salt)
            builder.addQueryParameter("t", token)
            builder.addQueryParameter("c", "VibePlayer")
            builder.addQueryParameter("v", "1.16.1")
            builder.addQueryParameter("f", "json")
            return builder.build().toString()
        }

        internal fun generateSalt(): String {
            val bytes = ByteArray(16)
            random.nextBytes(bytes)
            return bytes.joinToString("") { "%02x".format(it) }
        }

        internal fun md5Hex(input: String): String {
            val digest = MessageDigest.getInstance("MD5").digest(input.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }

        private fun sha256Hex(input: String): String {
            val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
            return digest.joinToString("") { "%02x".format(it) }
        }
    }
}
