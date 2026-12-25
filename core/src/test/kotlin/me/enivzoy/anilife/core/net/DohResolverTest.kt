package me.enivzoy.anilife.core.net

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.URI
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DohResolverTest {
    @Test
    fun resolvesAAndAaaaRecordsAndFiltersBlockPages() = runBlocking {
        val ipv4 = byteArrayOf(93, 184.toByte(), 216.toByte(), 34)
        val ipv6 = byteArrayOf(
            0x26, 0x06, 0x28, 0x00, 0x02, 0x20, 0x00, 0x01,
            0x02, 0x48, 0x18, 0x93.toByte(), 0x25, 0xc8.toByte(), 0x19, 0x46,
        )
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        server.createContext("/dns-query") { exchange ->
            val query = exchange.requestBody.readBytes()
            val type = ((query[query.size - 4].toInt() and 0xFF) shl 8) or (query[query.size - 3].toInt() and 0xFF)
            val answer = when (type) {
                1 -> ipv4
                28 -> ipv6
                else -> ByteArray(0)
            }
            val response = buildResponse(query, type, listOf(answer))
            exchange.responseHeaders.add("Content-Type", "application/dns-message")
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
            val addresses = resolver.resolve("example.test")
            assertEquals(2, addresses.size)
            assertEquals("93.184.216.34", addresses[0].hostAddress)
            assertEquals("example.test", addresses[0].hostName)
            assertEquals(InetAddress.getByName("2606:2800:220:1:248:1893:25c8:1946"), addresses[1])
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun dropsFilteredZeroAnswers() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        server.createContext("/dns-query") { exchange ->
            val query = exchange.requestBody.readBytes()
            val type = query[query.size - 3].toInt()
            val response = buildResponse(query, type, listOf(ByteArray(if (type == 1) 4 else 16)))
            exchange.sendResponseHeaders(200, response.size.toLong())
            exchange.responseBody.use { it.write(response) }
        }
        server.start()
        try {
            val resolver = DohResolver(
                DnsProvider.ADGUARD,
                http = noProxyClient(),
                baseUrl = "http://127.0.0.1:${server.address.port}/dns-query",
            )
            assertTrue(resolver.resolve("ads.example.test").isEmpty())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun aNewResolverNeverReusesAnswersFromTheOldProvider() = runBlocking {
        val requests = AtomicInteger()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            requests.incrementAndGet()
            val query = exchange.requestBody.readBytes()
            val type = query[query.size - 3].toInt()
            val records = if (exchange.requestURI.path == "/first" && type == 1) {
                listOf(byteArrayOf(1, 2, 3, 4))
            } else emptyList()
            val response = buildResponse(query, type, records)
            exchange.sendResponseHeaders(200, response.size.toLong())
            exchange.responseBody.use { it.write(response) }
        }
        server.start()
        try {
            val base = "http://127.0.0.1:${server.address.port}"
            noProxyClient().use { http ->
                val old = DohResolver(DnsProvider.GOOGLE, http, baseUrl = "$base/first")
                val next = DohResolver(DnsProvider.ADGUARD, http, baseUrl = "$base/second")
                assertEquals("1.2.3.4", old.resolve("switch.test").single().hostAddress)
                assertTrue(next.resolve("switch.test").isEmpty())
                assertTrue(next.resolve("SWITCH.TEST.").isEmpty())
                assertEquals(4, requests.get())
            }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun cancellingTheFirstLookupDoesNotCancelAnotherCaller() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            val query = exchange.requestBody.readBytes()
            if (started.complete(Unit)) release.await(10, TimeUnit.SECONDS)
            val type = query[query.size - 3].toInt()
            val records = if (type == 1) listOf(byteArrayOf(1, 2, 3, 4)) else emptyList()
            val response = buildResponse(query, type, records)
            exchange.sendResponseHeaders(200, response.size.toLong())
            exchange.responseBody.use { it.write(response) }
        }
        server.start()
        val http = noProxyClient()
        try {
            val resolver = DohResolver(DnsProvider.QUAD9, http, baseUrl = "http://127.0.0.1:${server.address.port}/")
            val first = async { resolver.resolve("cancel.test") }
            withTimeout(5_000) { started.await() }
            val next = async(start = CoroutineStart.UNDISPATCHED) { resolver.resolve("cancel.test") }
            first.cancelAndJoin()
            release.countDown()
            assertEquals("1.2.3.4", withTimeout(5_000) { next.await() }.single().hostAddress)
        } finally {
            release.countDown()
            server.stop(0)
            http.close()
        }
    }

    @Test
    fun aResolverDeadlineCountsAsTransportFailureAndSwitchingProviderResetsIt() = runBlocking {
        val previous = DnsRuntime.provider
        try {
            DnsRuntime.install(DnsProvider.GOOGLE)
            // A zero deadline expires before any network request can start.
            assertNull(DnsRuntime.resolve("deadline.test", timeoutMillis = 0))
            assertEquals("DNS-over-HTTPS deadline exceeded", DnsRuntime.lastError)
            DnsRuntime.install(DnsProvider.SYSTEM)
            assertNull(DnsRuntime.lastError)
        } finally {
            DnsRuntime.install(previous)
        }
    }

    @Test
    fun providerCatalogueHasUsableDoHEndpoints() {
        assertTrue(DnsProvider.selectable.isNotEmpty())
        DnsProvider.selectable.forEach { provider ->
            assertTrue(provider.host.contains('.'))
            assertTrue(provider.path.startsWith("/"))
        }
        assertTrue(DnsProvider.ADGUARD.isFiltering)
        assertEquals(DnsProvider.GOOGLE, DnsProvider.parse("google"))
        assertEquals(DnsProvider.SYSTEM, DnsProvider.parse("unknown"))
    }

    @Test
    fun resolverProviderIsRegistered() {
        val providers = java.util.ServiceLoader.load(java.net.spi.InetAddressResolverProvider::class.java).toList()
        assertTrue(providers.any { it.name() == "AniLife DNS provider" }, "provider names=${providers.map { it.name() }}")
        assertTrue(InetAddress.getByName("localhost").isLoopbackAddress)
    }

    @Test
    fun javaResolverUsesConfiguredDoH() {
        assumeTrue(System.getenv("ANILIFE_LIVE_TEST") == "1", "Opt-in live DNS and HTTPS check")
        val before = DnsRuntime.resolverLookups
        DnsRuntime.install(DnsProvider.CLOUDFLARE)
        try {
            val addresses = InetAddress.getAllByName("example.com")
            assertTrue(addresses.isNotEmpty())
            assertTrue(DnsRuntime.resolverLookups > before, "the JVM resolver bypassed the DoH provider")
            val response = java.net.http.HttpClient.newHttpClient().send(
                java.net.http.HttpRequest.newBuilder(URI.create("https://example.com/")).GET().build(),
                java.net.http.HttpResponse.BodyHandlers.discarding(),
            )
            assertEquals(200, response.statusCode())
        } finally {
            DnsRuntime.install(DnsProvider.SYSTEM)
        }
    }

    private fun buildResponse(query: ByteArray, type: Int, records: List<ByteArray>): ByteArray {
        val out = java.io.ByteArrayOutputStream()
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

    private fun noProxyClient(): java.net.http.HttpClient =
        java.net.http.HttpClient.newBuilder().proxy(object : ProxySelector() {
            override fun select(uri: URI?): List<Proxy> = listOf(Proxy.NO_PROXY)
            override fun connectFailed(uri: URI?, sa: java.net.SocketAddress?, ioe: java.io.IOException?) = Unit
        }).build()
}
