package me.enivzoy.anilife.core.net

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.URI
import java.net.http.HttpClient
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Stress/latency checks for the DoH path. These use a local server, so they are deterministic:
 * the numbers printed are useful when comparing resolver changes on the same machine.
 */
class NetworkStressTest {
    @Test
    fun concurrentLookupsAreDeduplicatedAndAaaaRunsInParallel() = runBlocking {
        val requests = AtomicInteger(0)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        server.createContext("/dns-query") { exchange ->
            requests.incrementAndGet()
            val query = exchange.requestBody.readBytes()
            val type = ((query[query.size - 4].toInt() and 0xFF) shl 8) or (query[query.size - 3].toInt() and 0xFF)
            Thread.sleep(250)
            val data = when (type) {
                1 -> byteArrayOf(1, 2, 3, 4)
                28 -> byteArrayOf(0x20, 0x01, 0x0d, 0xb8.toByte(), 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1)
                else -> ByteArray(0)
            }
            val response = response(query, type, listOf(data))
            exchange.sendResponseHeaders(200, response.size.toLong())
            exchange.responseBody.use { it.write(response) }
        }
        server.start()
        try {
            val resolver = DohResolver(
                DnsProvider.CLOUDFLARE,
                http = noProxyClient(),
                baseUrl = "http://127.0.0.1:${server.address.port}/dns-query",
            )
            val started = System.nanoTime()
            val results = coroutineScope {
                (1..50).map { async(Dispatchers.IO) { resolver.resolve("stress.test") } }.awaitAll()
            }
            val elapsedMs = (System.nanoTime() - started) / 1_000_000
            results.forEach { assertEquals(2, it.size) }
            assertTrue(requests.get() <= 4, "single-flight issued ${requests.get()} DoH requests")
            assertTrue(elapsedMs < 1_500, "parallel A/AAAA took ${elapsedMs}ms (serial would be >= 500ms)")

            server.stop(0)
            val cachedAt = System.nanoTime()
            val cached = resolver.resolve("stress.test")
            val cacheMicros = (System.nanoTime() - cachedAt) / 1_000
            assertEquals(2, cached.size)
            assertTrue(cacheMicros < 20_000, "cache hit took ${cacheMicros}us")
            println("doh stress: first=${elapsedMs}ms cache=${cacheMicros}us requests=${requests.get()}")
        } finally {
            runCatching { server.stop(0) }
        }
    }

    @Test
    fun malformedAnswersFailFast() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/dns-query") { exchange ->
            exchange.requestBody.readBytes()
            // header claims one answer but carries none
            val response = byteArrayOf(0, 0, 0x81.toByte(), 0x80.toByte(), 0, 1, 0, 1, 0, 0, 0, 0)
            exchange.sendResponseHeaders(200, response.size.toLong())
            exchange.responseBody.use { it.write(response) }
        }
        server.start()
        try {
            val resolver = DohResolver(
                DnsProvider.QUAD9,
                http = noProxyClient(),
                baseUrl = "http://127.0.0.1:${server.address.port}/dns-query",
            )
            val started = System.nanoTime()
            val failed = runCatching { resolver.resolve("broken.test") }.isFailure
            val elapsedMs = (System.nanoTime() - started) / 1_000_000
            assertTrue(failed, "a truncated answer must not be accepted")
            assertTrue(elapsedMs < 1_000, "malformed answer took ${elapsedMs}ms")
        } finally {
            server.stop(0)
        }
    }

    private fun response(query: ByteArray, type: Int, records: List<ByteArray>): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(query[0].toInt())
        out.write(query[1].toInt())
        out.write(0x81)
        out.write(0x80)
        out.write(byteArrayOf(0, 1, 0, records.size.toByte(), 0, 0, 0, 0))
        out.write(query, 12, query.size - 12)
        records.forEach { data ->
            out.write(byteArrayOf(0xC0.toByte(), 0x0C, (type shr 8).toByte(), type.toByte(), 0, 0, 0, 0, 0, 60, 0, data.size.toByte()))
            out.write(data)
        }
        return out.toByteArray()
    }

    private fun noProxyClient(): HttpClient = HttpClient.newBuilder().proxy(object : ProxySelector() {
        override fun select(uri: URI?): List<Proxy> = listOf(Proxy.NO_PROXY)
        override fun connectFailed(uri: URI?, sa: java.net.SocketAddress?, ioe: java.io.IOException?) = Unit
    }).build()
}
