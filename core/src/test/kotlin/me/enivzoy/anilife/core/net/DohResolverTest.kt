package me.enivzoy.anilife.core.net

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.URI
import java.util.concurrent.Executors
import kotlin.test.Test
import kotlin.test.assertEquals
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
            val response = buildResponse(query, 1, listOf(byteArrayOf(0, 0, 0, 0)))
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
    fun providerCatalogueHasUsableDoHEndpoints() {        assertTrue(DnsProvider.selectable.isNotEmpty())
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
        if (System.getenv("ANILIFE_LIVE_TEST") != "1") return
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
