package me.enivzoy.anilife.core.net

import java.net.Authenticator
import java.net.Authenticator.RequestorType
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ProxyAuthenticationTest {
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
