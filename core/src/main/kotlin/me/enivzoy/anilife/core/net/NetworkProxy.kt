package me.enivzoy.anilife.core.net

import io.github.oshai.kotlinlogging.KotlinLogging
import java.net.Authenticator
import java.net.InetSocketAddress
import java.net.PasswordAuthentication
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI

private val proxyLogger = KotlinLogging.logger("AniLife.net.proxy")

enum class ProxyKind { HTTP, SOCKS5, SOCKS4 }

/**
 * A manually configured proxy. SOCKS4/5 support exists because java.net.http only understands
 * HTTP proxies: the JVM-wide proxy selector + authenticator are the only bridge that reaches it.
 */
data class NetworkProxy(
    val kind: ProxyKind,
    val host: String,
    val port: Int,
    val username: String? = null,
    val password: String? = null,
) {
    val isSocks: Boolean get() = kind != ProxyKind.HTTP

    fun validate(): NetworkProxy {
        require(host.isNotBlank()) { "Enter the proxy host." }
        require(port in 1..65535) { "The proxy port must be between 1 and 65535." }
        require(!host.any { it.isWhitespace() }) { "The proxy host must not contain spaces." }
        require(username.isNullOrBlank() || !username.contains(':')) { "The proxy username must not contain a colon." }
        return this
    }

    /** Redacted form for logs; never prints the password. */
    override fun toString(): String = "NetworkProxy(kind=$kind, host=$host, port=$port, auth=${!username.isNullOrBlank()})"
}

sealed interface ProxyMode {
    data object Direct : ProxyMode
    data object System : ProxyMode
    data class Manual(val proxy: NetworkProxy) : ProxyMode
}

/**
 * Process-wide proxy state. One [ProxySelector] is installed for the whole process and consults
 * the current mode on every request, so changing the setting does not require rebuilding clients.
 */
object ProxyRuntime {
    private const val RATE_LIMIT_ESCALATION_MILLIS = 120_000L

    @Volatile
    var mode: ProxyMode = ProxyMode.Direct
        private set

    @Volatile
    var fallbackOnly: Boolean = false
        private set

    @Volatile
    private var escalatedUntil: Long = 0L

    @Volatile
    var lastError: String? = null
        private set

    private val installed = java.util.concurrent.atomic.AtomicBoolean(false)
    private val originalSelector: ProxySelector? = runCatching { ProxySelector.getDefault() }.getOrNull()
    @Volatile
    private var socksBridgePort: Int = 0

    val isActive: Boolean get() = effectiveProxy() != null

    /** True while a rate-limit escalation is keeping provider traffic on the proxy. */
    val isEscalated: Boolean
        get() = fallbackOnly && System.currentTimeMillis() < escalatedUntil

    @Synchronized
    fun apply(newMode: ProxyMode, fallbackOnly: Boolean = false) {
        if (newMode != mode || this.fallbackOnly != fallbackOnly) escalatedUntil = 0L
        mode = newMode
        this.fallbackOnly = fallbackOnly
        lastError = null
        installSelector()
        when (newMode) {
            ProxyMode.Direct, ProxyMode.System -> {
                Authenticator.setDefault(null)
                SocksBridge.stop()
                socksBridgePort = 0
            }
            is ProxyMode.Manual -> {
                val proxy = newMode.proxy
                // SOCKS authentication happens in the bridge or the native download client.
                Authenticator.setDefault(if (!proxy.isSocks && !proxy.username.isNullOrBlank()) ProxyAuthenticator else null)
                if (proxy.isSocks) {
                    System.setProperty("socksProxyVersion", if (proxy.kind == ProxyKind.SOCKS4) "4" else "5")
                    socksBridgePort = SocksBridge.ensure(proxy) ?: 0
                    if (socksBridgePort == 0) lastError = "The SOCKS bridge could not start."
                } else {
                    SocksBridge.stop()
                    socksBridgePort = 0
                }
                proxyLogger.info { "proxy kind=${proxy.kind} host=${proxy.host} port=${proxy.port} auth=${!proxy.username.isNullOrBlank()}" }
            }
        }
    }

    /**
     * A provider hit a rate limit. When the proxy is configured as a fallback, provider traffic
     * (and downloads sharing the same route) moves to it for a short window instead of failing.
     */
    @Synchronized
    fun escalateForRateLimit(): Boolean {
        val manual = mode as? ProxyMode.Manual ?: return false
        if (!fallbackOnly) return false
        escalatedUntil = System.currentTimeMillis() + RATE_LIMIT_ESCALATION_MILLIS
        proxyLogger.warn { "rate limit reached; routing through the configured ${manual.proxy.kind} proxy for 2 minutes" }
        return true
    }

    /** The proxy java.net.http / OkHttp should use right now, or null for a direct connection. */
    fun effectiveProxy(): NetworkProxy? {
        val manual = rawProxy() ?: return null
        if (!manual.isSocks) return manual
        if (socksBridgePort == 0) return null
        return NetworkProxy(ProxyKind.HTTP, "127.0.0.1", socksBridgePort)
    }

    /** The user's actual proxy, without the SOCKS loopback bridge (for TurboDL/OkHttp). */
    fun rawProxy(): NetworkProxy? {
        val manual = mode as? ProxyMode.Manual ?: return null
        if (fallbackOnly && System.currentTimeMillis() >= escalatedUntil) return null
        return manual.proxy
    }

    private fun installSelector() {
        if (!installed.compareAndSet(false, true)) return
        ProxySelector.setDefault(object : ProxySelector() {
            override fun select(uri: URI?): List<Proxy> {
                val scheme = uri?.scheme?.lowercase()
                if (scheme == null || scheme == "file" || scheme == "jar") return listOf(Proxy.NO_PROXY)
                if (mode == ProxyMode.System) {
                    return runCatching { originalSelector?.select(uri) }.getOrNull() ?: listOf(Proxy.NO_PROXY)
                }
                val proxy = effectiveProxy() ?: return listOf(Proxy.NO_PROXY)
                // effectiveProxy() is already the HTTP bridge for SOCKS, so the type is always HTTP.
                return listOf(Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved(proxy.host, proxy.port)))
            }

            override fun connectFailed(uri: URI?, sa: SocketAddress?, ioe: java.io.IOException?) {
                proxyLogger.warn { "proxy connection failed reason=${ioe?.javaClass?.simpleName}" }
            }
        })
    }
}

private object ProxyAuthenticator : Authenticator() {
    override fun getPasswordAuthentication(): PasswordAuthentication? {
        if (requestorType != RequestorType.PROXY) return null
        val proxy = ProxyRuntime.rawProxy() ?: return null
        if (proxy.kind != ProxyKind.HTTP || requestingPort != proxy.port ||
            !proxy.host.equals(requestingHost, ignoreCase = true)
        ) return null
        return PasswordAuthentication(proxy.username ?: return null, proxy.password.orEmpty().toCharArray())
    }
}
