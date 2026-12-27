package me.enivzoy.anilife.app.data

import java.net.InetAddress
import java.net.NetworkInterface
import java.net.Proxy
import java.net.URI
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import me.enivzoy.anilife.core.net.DnsRuntime
import me.enivzoy.anilife.core.net.ProxyRuntime
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request

/** Separate, credential-free transport for public HLS segments on a different CDN.
 * No redirects, cookies, proxy bypass, or second DNS lookup after validation. */
internal object HlsCdn {
    private val publicDns = object : Dns {
        override fun lookup(hostname: String): List<InetAddress> {
            val addresses = kotlinx.coroutines.runBlocking { DnsRuntime.resolve(hostname) } ?: Dns.SYSTEM.lookup(hostname)
            if (addresses.isEmpty() || addresses.any {
                    !isPublicChapterAddress(it) || NetworkInterface.getByInetAddress(it) != null
                }) throw UnknownHostException("Non-public media address")
            return addresses
        }
    }
    val client by lazy {
        OkHttpClient.Builder().proxy(Proxy.NO_PROXY).dns(publicDns)
            .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
            .callTimeout(30, TimeUnit.SECONDS).build()
    }
    val probeClient by lazy { client.newBuilder().callTimeout(2, TimeUnit.SECONDS).build() }

    fun publicHost(uri: URI): String? {
        if (!uri.scheme.equals("https", true) || (uri.port != -1 && uri.port != 443) || uri.rawUserInfo != null) return null
        // OkHttp skips Dns.lookup for numeric addresses. Allow DNS names only.
        val host = uri.host?.lowercase() ?: return null
        if (!host.contains('.') || host.none { it in 'a'..'z' } || ':' in host || host.endsWith('.')) return null
        return host
    }

    fun segmentRequest(origin: URI, target: URI, headers: Map<String, String>): Request? {
        if (ProxyRuntime.isActive || publicHost(origin) == null) return null
        val host = publicHost(target) ?: return null
        val request = Request.Builder().url(target.toASCIIString())
        for ((key, value) in headers) {
            if (value.length !in 1..512 || value.any { it.isISOControl() }) return null
            when (key.lowercase()) {
                "referer", "origin" -> {
                    val root = runCatching { URI(value) }.getOrNull() ?: return null
                    if (publicHost(root) == null || root.rawPath !in listOf("", "/") ||
                        root.rawQuery != null || root.rawFragment != null) return null
                    request.header(key, value)
                }
                "user-agent" -> Unit // Let the client supply its own.
                else -> return null
            }
        }
        return request.build().takeIf { it.url.host == host && it.url.port == 443 }
    }
}
