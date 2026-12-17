package com.vibeplayer.app.player.hls

import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.ensureActive

/** One playback session. Only verified ciphertext can outlive a demand read. */
internal class SegmentReads(
    private val source: HlsByteSource,
    private val sizeOf: (String) -> Long?,
    private val budget: Long = minOf(16L * 1024 * 1024, Runtime.getRuntime().maxMemory() / 16)
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val active = mutableMapOf<String, Deferred<Result<ByteArray>>>()
    private var ahead: Pair<String, Deferred<Result<ByteArray>>>? = null

    private fun fetch(path: String) = scope.async { source.load(path) }

    suspend fun load(path: String): ByteArray? {
        val caller = coroutineContext
        val read = synchronized(this) {
            caller.ensureActive()
            active.getOrPut(path) {
                val pending = ahead
                ahead = null
                if (pending != null && pending.first == path) {
                    // A speculative failure gets one ordinary demand attempt.
                    scope.async { pending.second.await().takeIf { it.isSuccess } ?: source.load(path) }
                } else {
                    pending?.second?.cancel()
                    fetch(path)
                }
            }
        }
        return try {
            read.await().getOrNull().also { caller.ensureActive() }
        } finally {
            synchronized(this) {
                if (active[path] === read && read.isCompleted) active.remove(path)
            }
        }
    }

    suspend fun prefetch(path: String) {
        val size = sizeOf(path) ?: return
        if (size !in 1..budget) return
        val caller = coroutineContext
        synchronized(this) {
            caller.ensureActive()
            if (ahead == null && active.isEmpty()) ahead = path to fetch(path)
        }
    }

    @Synchronized
    fun interrupt() {
        ahead = null
        active.clear()
        // An adopted prefetch is a sibling of its waiter. Cancel both on seek.
        scope.coroutineContext.cancelChildren()
    }

    fun close() {
        interrupt()
        scope.cancel()
    }
}
