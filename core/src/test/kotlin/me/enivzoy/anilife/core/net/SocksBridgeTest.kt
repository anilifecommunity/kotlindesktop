package me.enivzoy.anilife.core.net

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import java.io.Closeable
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class SocksBridgeTest {
    @Test
    fun connectKeepsBytesBufferedWithTheHeadersAndTheSocksReply() {
        withSocks4Connection("ping") { client, peer ->
            peer.getOutputStream().write(byteArrayOf(0, 90, 0, 0, 0, 0, 0, 0) + "pong".toByteArray())
            val expected = "HTTP/1.1 200 Connection Established\r\n\r\npong"
            assertEquals(expected, String(client.getInputStream().readNBytes(expected.length)))
            assertEquals("ping", String(peer.getInputStream().readNBytes(4)))
        }
    }

    @Test
    fun aTruncatedSocksReplyFailsAndReleasesTheUpstreamSocket() {
        withSocks4Connection("") { client, peer ->
            peer.getOutputStream().write(byteArrayOf(0, 90))
            peer.shutdownOutput()
            assertEquals("HTTP/1.1 502 Bad Gateway", client.getInputStream().bufferedReader().readLine())
            assertEquals(-1, peer.getInputStream().read())
        }
    }

    private fun withSocks4Connection(payload: String, check: (Socket, Socket) -> Unit) {
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { upstream ->
            val proxy = NetworkProxy(ProxyKind.SOCKS4, "127.0.0.1", upstream.localPort)
            val bridgePort = checkNotNull(SocksBridge.ensure(proxy))
            try {
                Socket("127.0.0.1", bridgePort).use { client ->
                    client.soTimeout = 5_000
                    client.getOutputStream().write("CONNECT 127.0.0.1:80 HTTP/1.1\r\n\r\n$payload".toByteArray())
                    upstream.soTimeout = 5_000
                    upstream.accept().use { peer ->
                        peer.soTimeout = 5_000
                        assertEquals(9, peer.getInputStream().readNBytes(9).size)
                        check(client, peer)
                    }
                }
            } finally {
                SocksBridge.stop()
            }
        }
    }

    @Test
    fun proxiesPlainHttpThroughSocks5() = runBlocking {
        val target = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        target.createContext("/") { exchange ->
            val body = "ok".toByteArray()
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        target.start()
        val socks = FakeSocks5()
        socks.start()
        try {
            ProxyRuntime.apply(
                ProxyMode.Manual(NetworkProxy(ProxyKind.SOCKS5, "127.0.0.1", socks.port)),
            )
            val client = HttpClient.newHttpClient()
            val request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:${target.address.port}/"))
                .GET().build()
            val response = client.send(request, HttpResponse.BodyHandlers.ofString())
            assertEquals(200, response.statusCode())
            assertEquals("ok", response.body())
        } finally {
            ProxyRuntime.apply(ProxyMode.Direct)
            socks.close()
            target.stop(0)
        }
    }

    @Test
    fun handlesConcurrentTunnelsAndLargePayloads() = runBlocking {
        val payload = ByteArray(4 * 1024 * 1024) { (it % 251).toByte() }
        val target = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        target.executor = Executors.newCachedThreadPool()
        target.createContext("/") { exchange ->
            exchange.sendResponseHeaders(200, payload.size.toLong())
            exchange.responseBody.use { it.write(payload) }
        }
        target.start()
        val socks = FakeSocks5()
        socks.start()
        try {
            ProxyRuntime.apply(ProxyMode.Manual(NetworkProxy(ProxyKind.SOCKS5, "127.0.0.1", socks.port)))
            val client = HttpClient.newBuilder().connectTimeout(java.time.Duration.ofSeconds(10)).build()
            val url = URI.create("http://127.0.0.1:${target.address.port}/")

            val started = System.nanoTime()
            val results = coroutineScope {
                (1..20).map {
                    async(Dispatchers.IO) {
                        client.send(HttpRequest.newBuilder(url).GET().build(), HttpResponse.BodyHandlers.ofByteArray())
                    }
                }.awaitAll()
            }
            val elapsedMs = (System.nanoTime() - started) / 1_000_000
            results.forEach { response ->
                assertEquals(200, response.statusCode())
                assertEquals(payload.size, response.body().size)
            }
            val mbPerSecond = (payload.size.toDouble() * results.size / (1024.0 * 1024.0)) / (elapsedMs / 1000.0)
            assertTrue(elapsedMs < 30_000, "20 tunnels took ${elapsedMs}ms")
            println("socks stress: 20x4MiB in ${elapsedMs}ms (${"%.1f".format(mbPerSecond)} MiB/s aggregate)")
        } finally {
            ProxyRuntime.apply(ProxyMode.Direct)
            socks.close()
            target.stop(0)
        }
    }

    private class FakeSocks5 : Closeable {
        private val server = ServerSocket(0, 10, InetAddress.getLoopbackAddress())
        private val running = AtomicBoolean(true)
        val port: Int get() = server.localPort

        fun start() {
            thread(name = "fake-socks", isDaemon = true) {
                while (running.get()) {
                    val client = runCatching { server.accept() }.getOrNull() ?: break
                    thread(name = "fake-socks-conn", isDaemon = true) { handle(client) }
                }
            }
        }

        private fun handle(client: Socket) {
            client.use { socket ->
                val input = DataInputStream(socket.getInputStream())
                val output = DataOutputStream(socket.getOutputStream())
                val version = input.readUnsignedByte()
                if (version != 5) return
                repeat(input.readUnsignedByte()) { input.readUnsignedByte() }
                output.write(byteArrayOf(5, 0))
                output.flush()
                if (input.readUnsignedByte() != 5) return
                input.readUnsignedByte()
                input.readUnsignedByte()
                val host = when (input.readUnsignedByte()) {
                    1 -> (1..4).joinToString(".") { input.readUnsignedByte().toString() }
                    3 -> {
                        val length = input.readUnsignedByte()
                        val bytes = ByteArray(length)
                        input.readFully(bytes)
                        String(bytes, Charsets.US_ASCII)
                    }
                    else -> return
                }
                val port = input.readUnsignedShort()
                val upstream = runCatching { Socket(host, port) }.getOrElse { return }
                output.write(byteArrayOf(5, 0, 0, 1, 0, 0, 0, 0, 0, 0))
                output.flush()
                val pump = thread(name = "fake-socks-pump", isDaemon = true) {
                    runCatching { socket.getInputStream().copyTo(upstream.getOutputStream()) }
                }
                runCatching { upstream.getInputStream().copyTo(socket.getOutputStream()) }
                pump.join(1_000)
                upstream.close()
            }
        }

        override fun close() {
            running.set(false)
            runCatching { server.close() }
        }
    }
}
