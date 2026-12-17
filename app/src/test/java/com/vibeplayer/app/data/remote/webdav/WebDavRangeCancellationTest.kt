package com.vibeplayer.app.data.remote.webdav

import com.vibeplayer.app.di.OkHttpClientFactory
import com.vibeplayer.app.model.ServerConfig
import com.vibeplayer.app.model.ServiceType
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test

class WebDavRangeCancellationTest {
    @Test
    fun weakTagIsComparedButNeverSentAsIfRange() = runBlocking {
        MockWebServer().use { server ->
            val client = WebDavClient(OkHttpClientFactory())
            val config = ServerConfig("dav", "DAV", server.url("/").toString(), "user", ServiceType.WEBDAV)
            val tag = "W/\"v1\""
            server.enqueue(MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes 0-3/4")
                .setHeader("ETag", tag).setBody("test"))
            assertArrayEquals("test".toByteArray(), client.downloadRange(config, "secret", "a", 0, 4, 4, tag).getOrThrow())
            assertNull(server.takeRequest().getHeader("If-Range"))
        }
    }

    @Test
    fun oneRangeSplitsHeaderAndBodyAndValidatesVersionAndLength() = runBlocking {
        MockWebServer().use { server ->
            val client = WebDavClient(OkHttpClientFactory())
            val config = ServerConfig("dav", "DAV", server.url("/").toString(), "user", ServiceType.WEBDAV)
            val header = ByteArray(512)
            var received = 0
            suspend fun load(tag: String, size: Int): Result<ByteArray> {
                server.enqueue(MockResponse().setResponseCode(206)
                    .setHeader("Content-Range", "bytes 1024-1539/2048").setHeader("ETag", tag)
                    .setChunkedBody(Buffer().write(ByteArray(size) { (it / 512 + 1).toByte() }), 100))
                return client.downloadRange(config, "secret", "a.m3u8sp", 1024, 516, 2048, "v1", header) {
                    received += it
                }
            }
            assertArrayEquals(ByteArray(4) { 2 }, load("v1", 516).getOrThrow())
            assertArrayEquals(ByteArray(512) { 1 }, header)
            assertEquals(516, received)
            assertEquals(1, server.requestCount)
            assertEquals("bytes=1024-1539", server.takeRequest().getHeader("Range"))
            assertTrue(load("v2", 516).isFailure)
            assertTrue(load("v1", 515).isFailure)
            assertTrue(load("v1", 517).isFailure)
        }
    }

    @Test
    fun `cancelling a range also interrupts response body consumption`() = runBlocking {
        MockWebServer().use { server ->
            val factory = OkHttpClientFactory()
            val client = WebDavClient(factory)
            val config = ServerConfig("dav", "DAV", server.url("/").toString(), "user", ServiceType.WEBDAV)
            server.enqueue(MockResponse().setResponseCode(206)
                .setHeader("Content-Range", "bytes 512-1049087/2097152").setHeader("ETag", "stable")
                .setBody(Buffer().write(ByteArray(1024 * 1024)))
                .throttleBody(1024, 100, TimeUnit.MILLISECONDS))
            val count = java.util.concurrent.atomic.AtomicLong()
            val read = async(Dispatchers.IO) {
                client.downloadRange(config, "secret", "video.m3u8sp", 512, 1048576, 2097152, "stable") { count.addAndGet(it.toLong()) }
            }
            val request = server.takeRequest(2, TimeUnit.SECONDS)!!
            assertEquals("bytes=512-1049087", request.getHeader("Range"))
            assertEquals("stable", request.getHeader("If-Range"))
            withTimeout(2000) { while (count.get() == 0L) delay(10) }
            assertTrue(count.get() in 1L until 1048576L)
            withTimeout(1_000) { read.cancelAndJoin() }
            withTimeout(2_000) {
                while (factory.client(false).dispatcher.runningCallsCount() > 0) delay(10)
            }
            server.enqueue(MockResponse().setResponseCode(206).setHeader("Content-Range", "bytes 0-3/4")
                .setHeader("ETag", "new").setBody("test"))
            assertArrayEquals("test".toByteArray(), client.downloadRange(config, "secret", "new", 0, 4, 4, "new").getOrThrow())
        }
    }
}
