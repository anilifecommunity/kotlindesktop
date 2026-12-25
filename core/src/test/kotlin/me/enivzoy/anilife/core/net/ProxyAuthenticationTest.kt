package me.enivzoy.anilife.core.net

import java.io.IOException
import java.net.Authenticator
import java.net.Authenticator.RequestorType
import java.net.InetSocketAddress
import java.net.Socket
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNull

class ProxyAuthenticationTest {
    @Test
    fun changingProxiesReleasesTheBridgeAndClearsTheRateLimitWindow() {
        val mode = ProxyRuntime.mode
        val fallback = ProxyRuntime.fallbackOnly
        val previous = Authenticator.getDefault()
        val proxy = NetworkProxy(ProxyKind.SOCKS5, "127.0.0.1", 8080)
        try {
            ProxyRuntime.apply(ProxyMode.Manual(proxy), fallbackOnly = true)
            ProxyRuntime.escalateForRateLimit()
            val bridge = checkNotNull(ProxyRuntime.effectiveProxy())
            val address = InetSocketAddress(bridge.host, bridge.port)
            // Exercise the listener before switching, without reaching the upstream proxy.
            Socket(java.net.Proxy.NO_PROXY).use { client ->
                client.connect(address, 2_000)
                client.soTimeout = 2_000
                client.getOutputStream().write("INVALID\r\n\r\n".toByteArray())
                assertEquals("HTTP/1.1 400 Bad Request", client.getInputStream().bufferedReader().readLine())
            }
            ProxyRuntime.apply(ProxyMode.Manual(proxy.copy(kind = ProxyKind.HTTP)), fallbackOnly = true)
            assertNull(ProxyRuntime.effectiveProxy())
            assertFailsWith<IOException> {
                Socket(java.net.Proxy.NO_PROXY).use { it.connect(address, 2_000) }
            }
        } finally {
            ProxyRuntime.apply(mode, fallback)
            Authenticator.setDefault(previous)
        }
    }

    @Test
    fun credentialsAreOnlyForTheActiveHttpProxy() {
        val proxy = NetworkProxy(ProxyKind.HTTP, "proxy.example", 8080, "tester", "fixture")
        val previous = Authenticator.getDefault()
        val mode = ProxyRuntime.mode
        val fallback = ProxyRuntime.fallbackOnly
        fun request(type: RequestorType, host: String = proxy.host, port: Int = proxy.port) =
            Authenticator.requestPasswordAuthentication(host, null, port, "http", "test", "basic", null, type)

        try {
            ProxyRuntime.apply(ProxyMode.Manual(proxy), fallbackOnly = true)
            assertNull(request(RequestorType.PROXY))
            ProxyRuntime.escalateForRateLimit()
            assertNull(request(RequestorType.SERVER))
            assertNull(request(RequestorType.PROXY, host = "other.example"))
            assertNull(request(RequestorType.PROXY, port = 8081))
            assertEquals("tester", request(RequestorType.PROXY, host = "PROXY.EXAMPLE")?.userName)
            ProxyRuntime.apply(ProxyMode.Manual(proxy.copy(kind = ProxyKind.SOCKS5)))
            assertNull(request(RequestorType.PROXY))
            ProxyRuntime.apply(ProxyMode.Direct)
            assertNull(request(RequestorType.PROXY))
        } finally {
            ProxyRuntime.apply(mode, fallback)
            Authenticator.setDefault(previous)
        }
    }
}
