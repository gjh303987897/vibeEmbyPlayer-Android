package com.vibeplayer.app.player.hls

import com.vibeplayer.app.domain.tssl.TsslCrypto
import com.vibeplayer.app.domain.tssl.TsslDocument
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.Semaphore
import java.util.concurrent.ThreadFactory
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlin.coroutines.coroutineContext

/**
 * Minimal loopback-only HTTP server that exposes a verified encrypted-HLS package to
 * the IJKPlayer pipeline. The root manifest is served at the virtual [rootManifestName]
 * path; child resources are fetched from the package-relative [source] and validated
 * against [document].
 *
 * `.ts` segments are authenticated (AES-256-GCM) and decrypted in memory before
 * plaintext is written out, so ciphertext never reaches the player. Child
 * playlists and resources are verified against the TSSL digests.
 *
 * The server binds only to 127.0.0.1 and stops when [close] is called.
 *
 * Connections are served elastically. A media player keeps several loaders in
 * flight and may also hold pooled connections that have not sent a request yet,
 * so a small fixed thread pool is starvable: the manifest or a later segment
 * then waits behind idle sockets and playback fails after a black screen. Every
 * accepted socket therefore gets its own daemon thread (bounded by
 * [MAX_CONCURRENT_CONNECTIONS]) and idle sockets are reaped by the short
 * request-line timeout instead of occupying a worker.
 */
class EncryptedHlsServer(
    private val document: TsslDocument,
    private val source: HlsByteSource,
    private val rootManifestName: String,
    private val rootManifestBytes: ByteArray
) {

    private var serverSocket: ServerSocket? = null
    private var executor: ExecutorService? = null
    private val openConnections = Semaphore(MAX_CONCURRENT_CONNECTIONS)
    private val requests = mutableMapOf<Socket, Job>()
    // Keep room for the speculative ciphertext, decoder, and the rest of the app.
    private val segmentBudget = Runtime.getRuntime().maxMemory() / 4 * 3
    private val reservedBytes = MutableStateFlow(0L)
    private val segments = document.segments.associateBy { it.path }
    private val reads = (source as? IndexedTarHlsSource)?.takeIf { it.networkBytesReceived != null }
        ?.let { SegmentReads(it, it::memberSize) }
    private val successors = java.util.concurrent.ConcurrentHashMap<String, String>()

    init {
        if (source is IndexedTarHlsSource && reads != null) {
            rememberPlaylist(rootManifestBytes, source.manifestPath)
        }
    }

    /** Called only after playlist validation. TSSL keys may be in lexical order. */
    private fun rememberPlaylist(bytes: ByteArray, path: String) {
        if (reads == null) return
        var previous: String? = null
        bytes.toString(Charsets.UTF_8).lineSequence().map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith('#') }.forEach { line ->
                val segment = resolvePlaylistUri(line, path)?.takeIf { it in segments }
                if (segment != null) previous?.let { successors[it] = segment }
                previous = segment
            }
    }

    private val accessToken = java.util.UUID.randomUUID().toString()

    val baseUrl: String
        get() = serverSocket?.let { "http://127.0.0.1:${it.localPort}/$accessToken/" } ?: ""

    @Synchronized
    fun start() {
        if (serverSocket != null) return
        val socket = ServerSocket(0, BACKLOG, InetAddress.getByName("127.0.0.1"))
        serverSocket = socket
        val pool = Executors.newCachedThreadPool(DaemonThreadFactory)
        executor = pool
        Thread {
            while (!socket.isClosed) {
                try {
                    val client = socket.accept()
                    if (!openConnections.tryAcquire(CONNECTION_ACQUIRE_TIMEOUT_MS, TimeUnit.MILLISECONDS)) {
                        runCatching { client.close() }
                        continue
                    }
                    val job = Job()
                    synchronized(this) {
                        if (socket.isClosed) {
                            client.close()
                            openConnections.release()
                            return@Thread
                        }
                        requests[client] = job
                    }
                    pool.execute {
                        try {
                            handle(client, job)
                        } finally {
                            synchronized(this) { requests.remove(client) }
                            job.complete()
                            openConnections.release()
                        }
                    }
                } catch (_: Exception) {
                    break
                }
            }
        }.start()
    }

    private fun handle(socket: Socket, job: Job) {
        socket.use { s ->
            // Applies to the request line/headers only. A pooled but idle
            // connection must not hold a worker for the whole playback session.
            s.soTimeout = REQUEST_TIMEOUT_MS
            try {
                val reader = BufferedReader(InputStreamReader(s.getInputStream(), StandardCharsets.ISO_8859_1))
                val requestLine = reader.readLine() ?: return
                val parts = requestLine.split(" ")
                if (parts.size < 2 || (parts[0] != "GET" && parts[0] != "HEAD")) {
                    respond(s.getOutputStream(), 405, "text/plain", "Method Not Allowed".toByteArray())
                    return
                }
                val target = parts[1]
                var rangeHeader: String? = null
                var host: String? = null
                while (true) {
                    val header = reader.readLine() ?: break
                    if (header.isEmpty()) break
                    if (header.startsWith("Range:", ignoreCase = true)) {
                        rangeHeader = header.substringAfter(':').trim()
                    }
                    if (header.startsWith("Host:", ignoreCase = true)) host = header.substringAfter(':').trim()
                }
                val rawPath = target.substringBefore('?')
                val prefix = "/$accessToken/"
                if (!rawPath.startsWith(prefix) || host !in setOf("127.0.0.1:${s.localPort}", "localhost:${s.localPort}")) {
                    respond404(s.getOutputStream())
                    return
                }
                val rel = normalizePath(rawPath.removePrefix(prefix).substringBefore('#'))
                if (rel == null) {
                    respond(s.getOutputStream(), 400, "text/plain", "Bad path".toByteArray())
                    return
                }
                // The request has been read; now allow the (potentially slow)
                // remote package fetch to finish without dropping the player.
                s.soTimeout = RESPONSE_TIMEOUT_MS
                runBlocking(job) { serve(s.getOutputStream(), rel, parts[0] == "HEAD", rangeHeader) }
            } catch (_: Exception) {
                try { respond(s.getOutputStream(), 500, "text/plain", "Internal Error".toByteArray()) } catch (_: Exception) {}
            }
        }
    }

    private suspend fun serve(out: OutputStream, rel: String, headOnly: Boolean, rangeHeader: String?) {
        // Root manifest (pre-verified by the manager) served at its virtual name.
        if (rel == rootManifestName) {
            respondVerified(out, "application/vnd.apple.mpegurl", rootManifestBytes, headOnly, rangeHeader)
            return
        }
        // Child playlists must be registered and digest-verified.
        val childPlaylist = document.manifests.firstOrNull { it.path == rel }
        if (childPlaylist != null) {
            val bytes = loadOrNull(rel) ?: return respond404(out)
            if (TsslCrypto.sha256Hex(bytes) != childPlaylist.sha256 ||
                !validateHlsPlaylist(bytes, childPlaylist.path, document, root = false)
            ) {
                respond(out, 403, "text/plain", "Verification failed".toByteArray()); return
            }
            rememberPlaylist(bytes, rel)
            respondVerified(out, "application/vnd.apple.mpegurl", bytes, headOnly, rangeHeader)
            return
        }
        // Encrypted segments.
        val segment = segments[rel]
        if (segment != null) {
            val size = (source as? IndexedTarHlsSource)?.memberSize(rel) ?: 0L
            // Reserve both ciphertext and plaintext through the last socket write.
            val required = 2 * size
            if (required > segmentBudget) {
                respond(out, 500, "text/plain", "Segment exceeds playback memory budget".toByteArray())
                return
            }
            while (required > 0) {
                val used = reservedBytes.first { it + required <= segmentBudget }
                if (reservedBytes.compareAndSet(used, used + required)) break
            }
            try {
                val encrypted = (if (reads != null) reads.load(rel) else loadOrNull(rel)) ?: return respond404(out)
                coroutineContext.ensureActive()
                val plain = try {
                    TsslCrypto.decrypt(segment.key, encrypted)
                } catch (_: Exception) {
                    respond(out, 500, "text/plain", "Authenticated decryption failed".toByteArray())
                    return
                }
                coroutineContext.ensureActive()
                if (!headOnly && reads != null) successors[rel]?.let { reads.prefetch(it) }
                respondVerified(out, "video/mp2t", plain, headOnly, rangeHeader)
            } finally {
                if (required > 0) reservedBytes.update { it - required }
            }
            return
        }
        // Authenticated auxiliary resources (e.g. subtitles).
        if (document.resources.containsKey(rel)) {
            val bytes = loadOrNull(rel) ?: return respond404(out)
            val expected = document.resources[rel] ?: ""
            if (TsslCrypto.sha256Hex(bytes) != expected) {
                respond(out, 403, "text/plain", "Verification failed".toByteArray()); return
            }
            respondVerified(out, "text/plain", bytes, headOnly, rangeHeader)
            return
        }
        respond404(out)
    }

    private suspend fun loadOrNull(rel: String): ByteArray? =
        source.load(rel).getOrNull().also { coroutineContext.ensureActive() }

    /** Unblock IJK's old av_read_frame before it can process its queued seek. */
    @Synchronized
    fun interruptPendingReads() {
        val pending = requests.toMap()
        requests.clear()
        pending.forEach { (socket, job) ->
            runCatching { socket.close() }
            job.cancel()
        }
        reads?.interrupt()
    }

    /**
     * Normalizes the request target into a package-relative path. The leading
     * virtual-root slash of an HTTP request path is stripped; absolute links,
     * backslashes, escape sequences, and dot-segments are rejected.
     */
    private fun normalizePath(raw: String): String? {
        if (raw.contains('\\')) return null
        if (raw.contains("://")) return null
        val decoded = URLDecoder.decode(raw, StandardCharsets.UTF_8.toString())
        var p = decoded
        if (p.startsWith("/")) p = p.substring(1)
        if (p.startsWith("/") || p.isEmpty()) return null
        if (p.startsWith("://")) return null
        val segments = p.split('/')
        for (seg in segments) {
            if (seg == ".." || seg == "." || seg.isEmpty()) return null
        }
        return segments.joinToString("/")
    }

    private fun respondVerified(out: OutputStream, contentType: String, body: ByteArray, headOnly: Boolean, rangeHeader: String?) {
        val range = rangeHeader?.let { parseHttpByteRange(it, body.size.toLong()) }
        if (rangeHeader != null && range == null) {
            respond(out, 416, contentType, ByteArray(0), true, body.size.toLong())
            return
        }
        if (range != null) {
            respond(out, 206, contentType, body, headOnly, body.size.toLong(), range)
        } else respond(out, 200, contentType, body, headOnly, body.size.toLong())
    }

    private fun respond404(out: OutputStream) { respond(out, 404, "text/plain", "Not found".toByteArray()) }

    private fun respond(out: OutputStream, code: Int, contentType: String, body: ByteArray, headOnly: Boolean = false, totalLength: Long = body.size.toLong(), range: LongRange? = null) {
        try {
            val reason = when (code) {
                200 -> "OK"; 206 -> "Partial Content"; 400 -> "Bad Request"; 403 -> "Forbidden"
                404 -> "Not Found"; 405 -> "Method Not Allowed"; 416 -> "Range Not Satisfiable"; 500 -> "Internal Server Error"
                else -> "OK"
            }
            val size = range?.let { (it.last - it.first + 1).toInt() } ?: body.size
            val head = buildString {
                append("HTTP/1.1 $code $reason\r\n")
                append("Content-Type: $contentType\r\n")
                append("Content-Length: $size\r\n")
                append("Accept-Ranges: bytes\r\n")
                if (range != null) append("Content-Range: bytes ${range.first}-${range.last}/$totalLength\r\n")
                else if (code == 416) append("Content-Range: bytes */$totalLength\r\n")
                append("Cache-Control: no-store\r\n")
                append("Connection: close\r\n\r\n")
            }
            out.write(head.toByteArray(StandardCharsets.US_ASCII))
            if (!headOnly) out.write(body, range?.first?.toInt() ?: 0, size)
            out.flush()
        } catch (_: Exception) {
        }
    }

    @Synchronized
    fun close() {
        runCatching { serverSocket?.close() }
        serverSocket = null
        interruptPendingReads()
        reads?.close()
        executor?.shutdownNow()
        executor = null
    }

    private companion object {
        const val BACKLOG = 64

        /** Enough headroom for every concurrent loader/idle socket a player holds. */
        const val MAX_CONCURRENT_CONNECTIONS = 32
        const val CONNECTION_ACQUIRE_TIMEOUT_MS = 5_000L
        const val REQUEST_TIMEOUT_MS = 10_000
        const val RESPONSE_TIMEOUT_MS = 120_000

        /** Daemon threads so a stalled read can never keep the process alive. */
        val DaemonThreadFactory = ThreadFactory { runnable ->
            Thread(runnable, "encrypted-hls-conn").apply { isDaemon = true }
        }
    }
}

internal fun parseHttpByteRange(value: String, totalLength: Long): LongRange? = runCatching {
    require(totalLength > 0)
    val match = Regex("^bytes=(\\d*)-(\\d*)$").matchEntire(value) ?: return null
    val startText = match.groupValues[1]
    val endText = match.groupValues[2]
    require(startText.isNotEmpty() || endText.isNotEmpty())
    val start: Long
    val end: Long
    if (startText.isEmpty()) {
        val suffix = endText.toLong()
        require(suffix > 0)
        start = (totalLength - suffix).coerceAtLeast(0)
        end = totalLength - 1
    } else {
        start = startText.toLong()
        require(start in 0 until totalLength)
        end = if (endText.isEmpty()) totalLength - 1 else endText.toLong().coerceAtMost(totalLength - 1)
        require(end >= start)
    }
    start..end
}.getOrNull()
