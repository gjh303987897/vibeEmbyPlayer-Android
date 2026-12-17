package com.vibeplayer.app.player.hls

import java.io.IOException
import java.util.concurrent.atomic.AtomicInteger
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Test

class SegmentReadsTest {
    @Test
    fun prefetchAndConcurrentConsumersShareACiphertextRead() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val done = CompletableDeferred<Unit>()
        val calls = AtomicInteger()
        val reads = SegmentReads(HlsByteSource {
            calls.incrementAndGet()
            started.complete(Unit)
            done.await()
            Result.success(byteArrayOf(42))
        }, { 4 }, 4)
        try {
            reads.prefetch("a")
            withTimeout(2000) { started.await() }
            val first = async(start = CoroutineStart.UNDISPATCHED) { reads.load("a") }
            val second = async(start = CoroutineStart.UNDISPATCHED) { reads.load("a") }
            done.complete(Unit)
            assertArrayEquals(byteArrayOf(42), first.await())
            assertSame(first.await(), second.await())
            assertEquals(1, calls.get())
        } finally { reads.close() }
    }

    @Test
    fun oversizedAndUnregisteredMembersAreSkippedAndFailureRetriesOnDemand() = runBlocking {
        val paths = java.util.concurrent.ConcurrentLinkedQueue<String>()
        val reads = SegmentReads(HlsByteSource {
            paths.add(it)
            if (paths.size == 1) Result.failure(IOException()) else Result.success(byteArrayOf(5))
        }, { mapOf("large" to 5L, "small" to 4L)[it] }, 4)
        try {
            reads.prefetch("large")
            reads.prefetch("unknown")
            reads.prefetch("small")
            assertArrayEquals(byteArrayOf(5), reads.load("small"))
            assertEquals(listOf("small", "small"), paths.toList())
        } finally { reads.close() }
    }

    @Test
    fun seekCancelsAdoptedPrefetchAndNextReadStillWorks() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val cancelled = CompletableDeferred<Unit>()
        val reads = SegmentReads(HlsByteSource {
            if (it == "old") {
                started.complete(Unit)
                try { awaitCancellation() } finally { cancelled.complete(Unit) }
            }
            Result.success(byteArrayOf(3))
        }, { 1 })
        try {
            reads.prefetch("old")
            withTimeout(2000) { started.await() }
            val request = async(start = CoroutineStart.UNDISPATCHED) { reads.load("old") }
            reads.interrupt()
            withTimeout(2000) { cancelled.await(); request.join() }
            assertTrue(request.isCancelled)
            assertArrayEquals(byteArrayOf(3), reads.load("new"))
        } finally { reads.close() }
    }
}
