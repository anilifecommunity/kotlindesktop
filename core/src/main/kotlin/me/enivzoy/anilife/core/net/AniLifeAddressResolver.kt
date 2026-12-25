package me.enivzoy.anilife.core.net

import io.github.oshai.kotlinlogging.KotlinLogging
import java.net.InetAddress
import java.net.UnknownHostException
import java.net.spi.InetAddressResolver
import java.net.spi.InetAddressResolverProvider
import java.util.stream.Stream
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

private val resolverLogger = KotlinLogging.logger("AniLife.net.resolver")

/**
 * Process-wide DNS hook. The JVM instantiates this once through [InetAddressResolverProvider]'s
 * service loader, so every client (java.net.http, OkHttp/TurboDL, sockets) resolves through the
 * selected provider. Filtered answers are never silently replaced by the system resolver, but a
 * transport failure falls back so a broken network cannot brick the app.
 */
class AniLifeAddressResolverProvider : InetAddressResolverProvider() {
    override fun get(configuration: Configuration): InetAddressResolver {
        DnsBootstrap.installFromEnvironment()
        return AniLifeAddressResolver(configuration.builtinResolver())
    }

    override fun name(): String = "AniLife DNS provider"
}

internal class AniLifeAddressResolver(
    private val builtin: InetAddressResolver,
    private val timeoutMillis: Long = 4_000L,
) : InetAddressResolver {
    override fun lookupByName(host: String, lookupPolicy: InetAddressResolver.LookupPolicy): Stream<InetAddress> {
        if (host.isNullOrBlank() || !DnsRuntime.isActive) return builtin.lookupByName(host, lookupPolicy)
        // why: the resolver API is synchronous; never run DoH on the UI thread, just use the system resolver
        if (java.awt.EventQueue.isDispatchThread()) return builtin.lookupByName(host, lookupPolicy)
        // The DoH endpoint's own name must resolve through the platform, or the query loops.
        if (host.equals(DnsRuntime.provider.host, ignoreCase = true)) return builtin.lookupByName(host, lookupPolicy)
        if (isLiteralAddress(host) || host.equals("localhost", ignoreCase = true)) {
            return builtin.lookupByName(host, lookupPolicy)
        }
        DnsRuntime.noteLookup()
        val resolved = runBlocking {
            withTimeoutOrNull(timeoutMillis) { DnsRuntime.resolve(host) }
        }
        if (resolved == null) return builtin.lookupByName(host, lookupPolicy)
        if (resolved.isEmpty()) throw UnknownHostException("$host is blocked or has no address")
        return resolved.stream()
    }

    override fun lookupByAddress(addr: ByteArray): String {
        if (!DnsRuntime.isActive || java.awt.EventQueue.isDispatchThread()) return builtin.lookupByAddress(addr)
        val active = runBlocking {
            withTimeoutOrNull(timeoutMillis) { DnsRuntime.resolve(reverseName(addr)) }
        }
        if (active.isNullOrEmpty()) return builtin.lookupByAddress(addr)
        return active.first().hostName
    }

    private fun isLiteralAddress(host: String): Boolean {
        val value = host.removePrefix("[").removeSuffix("]")
        if (value.contains(':')) return value.all { it.isDigit() || it in 'a'..'f' || it in 'A'..'F' || it == ':' || it == '.' }
        val parts = value.split('.')
        return parts.size == 4 && parts.all { part -> part.toIntOrNull()?.let { it in 0..255 } == true }
    }

    private fun reverseName(addr: ByteArray): String = when (addr.size) {
        4 -> addr.joinToString(".") { (it.toInt() and 0xFF).toString() } + ".in-addr.arpa"
        16 -> buildString {
            for (index in 15 downTo 0) {
                val byte = addr[index].toInt() and 0xFF
                append("%x.%x.".format(byte and 0x0F, byte shr 4))
            }
            append("ip6.arpa")
        }
        else -> throw UnknownHostException("Unsupported address length ${addr.size}")
    }
}

/** Exposed so tests can exercise the resolver without the service-loader path. */
internal fun resolverProviderName(): String = AniLifeAddressResolverProvider().name()

/** Logs once so a support log shows whether the custom resolver actually loaded. */
internal fun logResolverState() {
    if (DnsRuntime.isActive) {
        resolverLogger.info { "process resolver provider=${DnsRuntime.provider.id}" }
    }
}
