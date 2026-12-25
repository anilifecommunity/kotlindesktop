package me.enivzoy.anilife.core.net

import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayOutputStream
import java.net.Inet4Address
import java.net.Inet6Address
import java.net.InetAddress
import java.net.URI
import java.net.UnknownHostException
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap

private val logger = KotlinLogging.logger("AniLife.net.dns")

/**
 * Public DNS-over-HTTPS endpoints. [host] is the endpoint host used for the HTTPS request, so a
 * provider is reachable without first resolving its own name through itself.
 */
enum class DnsProvider(
    val id: String,
    val label: String,
    val host: String,
    val path: String,
) {
    SYSTEM("system", "System default", "", ""),
    CLOUDFLARE("cloudflare", "Cloudflare", "cloudflare-dns.com", "/dns-query"),
    GOOGLE("google", "Google", "dns.google", "/dns-query"),
    QUAD9("quad9", "Quad9", "dns.quad9.net", "/dns-query"),
    ADGUARD("adguard", "AdGuard (blocks ads and trackers)", "dns.adguard-dns.com", "/dns-query"),
    ADGUARD_FAMILY("adguard_family", "AdGuard Family (blocks adult content)", "family.adguard-dns.com", "/dns-query"),
    NEXTDNS("nextdns", "NextDNS (blocks ads and trackers)", "dns.nextdns.io", "/dns-query"),
    ;

    val isFiltering: Boolean get() = this == ADGUARD || this == ADGUARD_FAMILY || this == NEXTDNS

    companion object {
        fun parse(value: String?): DnsProvider =
            entries.firstOrNull { it.id.equals(value?.trim(), ignoreCase = true) || it.name.equals(value?.trim(), ignoreCase = true) }
                ?: SYSTEM

        /** Only the providers a user can pick; [SYSTEM] keeps the platform resolver. */
        val selectable: List<DnsProvider> = entries.filter { it != SYSTEM }
    }
}

internal object DnsAnswers {
    private const val MAX_CACHE_ENTRIES = 2048
    private val cache = ConcurrentHashMap<String, CacheEntry>()

    private class CacheEntry(val addresses: List<InetAddress>, val expiresAt: Long, val negative: Boolean)

    fun get(key: String, now: Long = System.currentTimeMillis()): List<InetAddress>? {
        val entry = cache[key] ?: return null
        if (entry.expiresAt <= now) {
            cache.remove(key, entry)
            return null
        }
        return if (entry.negative) emptyList() else entry.addresses
    }

    fun put(key: String, addresses: List<InetAddress>, ttlSeconds: Long) {
        if (cache.size >= MAX_CACHE_ENTRIES) {
            val oldest = cache.entries.minByOrNull { it.value.expiresAt }?.key
            if (oldest != null) cache.remove(oldest)
        }
        val ttl = ttlSeconds.coerceIn(30L, 86_400L)
        cache[key] = CacheEntry(addresses, System.currentTimeMillis() + ttl * 1_000L, addresses.isEmpty())
    }

    fun clear() = cache.clear()
}

/**
 * Minimal DNS-over-HTTPS (RFC 8484) client. Queries are wire-format A and AAAA lookups sent with
 * `application/dns-message`, so a filtering provider's block list (0.0.0.0 answers) is honoured
 * and never rewritten into a "successful" connection.
 */
internal class DohResolver(
    private val provider: DnsProvider,
    private val http: HttpClient = defaultDohClient(),
    private val timeoutMillis: Long = 5_000L,
    private val baseUrl: String = "https://${provider.host}${provider.path}",
) {
    init {
        require(provider != DnsProvider.SYSTEM) { "The system resolver has no DoH endpoint." }
    }

    suspend fun resolve(host: String): List<InetAddress> {
        var succeeded = false
        var firstFailure: Exception? = null
        val addresses = ArrayList<InetAddress>(2)
        try {
            addresses += query(host, type = 1)
            succeeded = true
        } catch (cancelled: kotlin.coroutines.cancellation.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            firstFailure = failure
        }
        try {
            addresses += query(host, type = 28)
            succeeded = true
        } catch (cancelled: kotlin.coroutines.cancellation.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            if (firstFailure == null) firstFailure = failure
        }
        if (!succeeded) throw firstFailure ?: UnknownHostException(host)
        return addresses.distinctBy { it.hostAddress }
    }

    private suspend fun query(host: String, type: Int): List<InetAddress> {
        val request = HttpRequest.newBuilder(URI.create(baseUrl))
            .timeout(Duration.ofMillis(timeoutMillis))
            .header("Content-Type", "application/dns-message")
            .header("Accept", "application/dns-message")
            .POST(HttpRequest.BodyPublishers.ofByteArray(buildQuery(host, type)))
            .build()
        val response = http.send(request, HttpResponse.BodyHandlers.ofByteArray())
        if (response.statusCode() != 200) throw UnknownHostException("$host: DNS-over-HTTPS returned HTTP ${response.statusCode()}")
        val (records, ttl) = parseResponse(response.body(), host)
        if (records.isEmpty()) {
            // A provider that filters by returning no records is not a transport failure; the
            // caller falls back to the platform resolver instead of hanging.
            DnsAnswers.put("$host/$type", emptyList(), ttl)
        } else {
            DnsAnswers.put("$host/$type", records, ttl)
        }
        return records
    }

    private fun buildQuery(host: String, type: Int): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(byteArrayOf(0, 0, 0x01, 0x00, 0x00, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00))
        host.trimEnd('.').split('.').forEach { label ->
            val bytes = label.toByteArray(Charsets.UTF_8)
            require(bytes.size in 1..63) { "Invalid DNS label in $host" }
            out.write(bytes.size)
            out.write(bytes)
        }
        out.write(0)
        out.write(type shr 8)
        out.write(type and 0xFF)
        out.write(0)
        out.write(1)
        return out.toByteArray()
    }

    private fun parseResponse(body: ByteArray, host: String): Pair<List<InetAddress>, Long> {
        if (body.size < 12) throw UnknownHostException("$host: DNS response was truncated")
        val flags = ((body[2].toInt() and 0xFF) shl 8) or (body[3].toInt() and 0xFF)
        if (flags and 0x8000 == 0) throw UnknownHostException("$host: DNS response was not an answer")
        val rcode = flags and 0x0F
        if (rcode == 3) return emptyList<InetAddress>() to 300L
        if (rcode != 0) throw UnknownHostException("$host: DNS server returned error $rcode")
        val questions = readU16(body, 4)
        val answers = readU16(body, 6)
        var offset = 12
        repeat(questions) { offset = skipName(body, offset) + 4 }
        val addresses = ArrayList<InetAddress>(2)
        var ttl = 300L
        repeat(answers) {
            offset = skipName(body, offset)
            val type = readU16(body, offset)
            val recordTtl = readU32(body, offset + 4)
            val length = readU16(body, offset + 8)
            val data = offset + 10
            if (type == 1 && length == 4) {
                addresses += InetAddress.getByAddress(host, body.copyOfRange(data, data + 4))
                ttl = minOf(ttl, recordTtl)
            } else if (type == 28 && length == 16) {
                addresses += InetAddress.getByAddress(host, body.copyOfRange(data, data + 16))
                ttl = minOf(ttl, recordTtl)
            }
            offset = data + length
        }
        return addresses.filter { address ->
            // 0.0.0.0 / :: are the block-page answers filtering resolvers use.
            !(address is Inet4Address && address.hostAddress == "0.0.0.0") &&
                !(address is Inet6Address && address.hostAddress == "::")
        } to ttl
    }

    private fun readU16(data: ByteArray, offset: Int): Int =
        ((data[offset].toInt() and 0xFF) shl 8) or (data[offset + 1].toInt() and 0xFF)

    private fun readU32(data: ByteArray, offset: Int): Long =
        ((data[offset].toLong() and 0xFF) shl 24) or ((data[offset + 1].toLong() and 0xFF) shl 16) or
            ((data[offset + 2].toLong() and 0xFF) shl 8) or (data[offset + 3].toLong() and 0xFF)

    private fun skipName(data: ByteArray, start: Int): Int {
        var offset = start
        while (true) {
            val length = data[offset].toInt() and 0xFF
            offset += when {
                length == 0 -> 1
                length and 0xC0 == 0xC0 -> 2
                else -> length + 1
            }
            if (length == 0 || length and 0xC0 == 0xC0) return offset
        }
    }

    private companion object {
        fun defaultDohClient(): HttpClient = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build()
    }
}

/** Runtime state of the process-wide resolver; the provider installed at launch cannot change. */
object DnsRuntime {
    @Volatile
    private var activeProvider: DnsProvider = DnsProvider.SYSTEM

    @Volatile
    private var resolver: DohResolver? = null

    @Volatile
    var lastError: String? = null
        private set

    private val lookups = java.util.concurrent.atomic.AtomicLong(0)

    /** Number of lookups answered through DoH; lets a diagnostic prove the resolver is in use. */
    val resolverLookups: Long get() = lookups.get()

    internal fun noteLookup() {
        lookups.incrementAndGet()
    }

    val provider: DnsProvider get() = activeProvider

    val isActive: Boolean get() = activeProvider != DnsProvider.SYSTEM

    /**
     * Resolves [host] through the active DoH provider, or returns null so callers can use the
     * platform resolver. Never throws for transport problems: a failing DNS provider must not
     * make the app unusable.
     */
    suspend fun resolve(host: String): List<InetAddress>? {
        val active = resolver ?: return null
        val ipv4 = DnsAnswers.get("$host/1")
        val ipv6 = DnsAnswers.get("$host/28")
        if (ipv4 != null || ipv6 != null) return ipv4.orEmpty() + ipv6.orEmpty()
        return try {
            active.resolve(host)
        } catch (cancelled: kotlin.coroutines.cancellation.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            lastError = failure.message
            logger.warn(failure) { "dns lookup failed provider=${activeProvider.id}" }
            null
        }
    }

    /** Installs the provider for this process. The JVM resolver provider reads this once. */
    @Synchronized
    fun install(provider: DnsProvider) {
        if (provider == DnsProvider.SYSTEM) {
            activeProvider = DnsProvider.SYSTEM
            resolver = null
            DnsAnswers.clear()
            return
        }
        activeProvider = provider
        resolver = DohResolver(provider)
        DnsAnswers.clear()
        logger.info { "dns provider=${provider.id} filtering=${provider.isFiltering}" }
    }
}

/**
 * Decides which DNS provider the process resolver uses. The JVM loads
 * [AniLifeAddressResolverProvider] once, very early, so the choice must be available before any
 * client is built; the app reads the saved setting here without touching user data files twice.
 */
object DnsBootstrap {
    private const val PROPERTY = "anilife.dns.provider"
    private const val ENVIRONMENT = "ANILIFE_DNS_PROVIDER"

    @Volatile
    private var installed = false

    /** Installs from the system property or environment (used by tests and headless runs). */
    fun installFromEnvironment() {
        if (installed) return
        val requested = System.getProperty(PROPERTY) ?: System.getenv(ENVIRONMENT)
        if (requested.isNullOrBlank()) return
        installed = true
        DnsRuntime.install(DnsProvider.parse(requested))
    }

    /** Installs the saved provider; safe to call more than once, only the first call wins. */
    fun install(provider: DnsProvider) {
        if (installed) return
        installed = true
        DnsRuntime.install(provider)
    }

    val isInstalled: Boolean get() = installed
}
