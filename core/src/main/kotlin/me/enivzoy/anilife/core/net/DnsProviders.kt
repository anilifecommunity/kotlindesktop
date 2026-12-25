package me.enivzoy.anilife.core.net

import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.net.InetAddress
import java.net.URI
import java.net.UnknownHostException
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.net.http.HttpTimeoutException
import java.time.Duration
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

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

        val selectable: List<DnsProvider> = entries.filter { it != SYSTEM }
    }
}

private class DnsAnswers {
    private val cache = LinkedHashMap<String, CacheEntry>(128, 0.75f, true)

    private class CacheEntry(val addresses: List<InetAddress>, val expiresAt: Long)

    @Synchronized
    fun get(key: String, now: Long = System.currentTimeMillis()): List<InetAddress>? {
        val entry = cache[key] ?: return null
        if (entry.expiresAt <= now) {
            cache.remove(key, entry)
            return null
        }
        return entry.addresses
    }

    @Synchronized
    fun put(key: String, addresses: List<InetAddress>, ttlSeconds: Long) {
        val ttl = ttlSeconds.coerceIn(30L, 86_400L)
        cache[key] = CacheEntry(addresses, System.currentTimeMillis() + ttl * 1_000L)
        if (cache.size > 2048) cache.remove(cache.keys.first())
    }
}

/**
 * Minimal DNS-over-HTTPS (RFC 8484) client. A and AAAA lookups run in parallel, identical
 * in-flight lookups share one exchange, and the HTTP future is cancelled when the caller's
 * timeout fires so a stalled provider cannot pin a thread for the full connect timeout.
 */
internal class DohResolver(
    val provider: DnsProvider,
    private val http: HttpClient = sharedHttp(),
    private val timeoutMillis: Long = 4_000L,
    private val baseUrl: String = "https://${provider.host}${provider.path}",
) {
    // In-flight answers from a previous provider must never populate the new provider's cache.
    private val answers = DnsAnswers()
    private val inFlight = ConcurrentHashMap<String, CompletableDeferred<List<InetAddress>>>()

    init {
        require(provider != DnsProvider.SYSTEM) { "The system resolver has no DoH endpoint." }
    }

    suspend fun resolve(host: String): List<InetAddress> {
        val key = host.lowercase(Locale.ROOT).trimEnd('.')
        val v4 = answers.get("$key/1")
        val v6 = answers.get("$key/28")
        if (v4 != null && v6 != null) return v4 + v6
        val own = CompletableDeferred<List<InetAddress>>()
        while (true) {
            val existing = inFlight.putIfAbsent(key, own) ?: break
            try {
                return existing.await()
            } catch (cancelled: CancellationException) {
                // A cancelled waiter must stop. A live waiter can take over a cancelled lookup.
                currentCoroutineContext().ensureActive()
                inFlight.remove(key, existing)
            }
        }
        try {
            val result = queryBoth(host)
            own.complete(result)
            return result
        } catch (cancelled: CancellationException) {
            own.completeExceptionally(cancelled)
            throw cancelled
        } catch (failure: Exception) {
            own.completeExceptionally(failure)
            throw failure
        } finally {
            inFlight.remove(key, own)
        }
    }

    private suspend fun queryBoth(host: String): List<InetAddress> = coroutineScope {
        val a = async { runCatching { query(host, type = 1) } }
        val aaaa = async { runCatching { query(host, type = 28) } }
        val v4 = a.await()
        val v6 = aaaa.await()
        if (v4.isFailure && v6.isFailure) {
            val failure = v4.exceptionOrNull() ?: v6.exceptionOrNull()
            if (failure is CancellationException) throw failure
            throw (failure as? Exception) ?: IllegalStateException("DNS-over-HTTPS failed", failure)
        }
        val addresses = ArrayList<InetAddress>(4)
        v4.getOrNull()?.let(addresses::addAll)
        v6.getOrNull()?.let(addresses::addAll)
        addresses.distinctBy { it.hostAddress }
    }

    private suspend fun query(host: String, type: Int): List<InetAddress> {
        val key = host.lowercase(Locale.ROOT).trimEnd('.') + "/$type"
        answers.get(key)?.let { return it }
        val request = HttpRequest.newBuilder(URI.create(baseUrl))
            .timeout(Duration.ofMillis(timeoutMillis))
            .header("Content-Type", "application/dns-message")
            .header("Accept", "application/dns-message")
            .POST(HttpRequest.BodyPublishers.ofByteArray(buildQuery(host, type)))
            .build()
        val response = withContext(Dispatchers.IO) {
            http.sendCancellable(request, HttpResponse.BodyHandlers.ofByteArray())
        }
        if (response.statusCode() != 200) throw UnknownHostException("$host: DNS-over-HTTPS returned HTTP ${response.statusCode()}")
        val (records, ttl) = parseResponse(response.body(), host)
        answers.put(key, records, ttl)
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
            if (offset + 10 > body.size) throw UnknownHostException("$host: DNS answer was truncated")
            val type = readU16(body, offset)
            val recordTtl = readU32(body, offset + 4)
            val length = readU16(body, offset + 8)
            val data = offset + 10
            if (data + length > body.size) throw UnknownHostException("$host: DNS answer was truncated")
            if (type == 1 && length == 4) {
                addresses += InetAddress.getByAddress(host, body.copyOfRange(data, data + 4))
                ttl = minOf(ttl, recordTtl)
            } else if (type == 28 && length == 16) {
                addresses += InetAddress.getByAddress(host, body.copyOfRange(data, data + 16))
                ttl = minOf(ttl, recordTtl)
            }
            offset = data + length
        }
        return addresses.filterNot { it.isAnyLocalAddress } to ttl
    }

    private fun readU16(data: ByteArray, offset: Int): Int {
        if (offset + 2 > data.size) throw UnknownHostException("DNS response was truncated")
        return ((data[offset].toInt() and 0xFF) shl 8) or (data[offset + 1].toInt() and 0xFF)
    }

    private fun readU32(data: ByteArray, offset: Int): Long {
        if (offset + 4 > data.size) throw UnknownHostException("DNS response was truncated")
        return ((data[offset].toLong() and 0xFF) shl 24) or ((data[offset + 1].toLong() and 0xFF) shl 16) or
            ((data[offset + 2].toLong() and 0xFF) shl 8) or (data[offset + 3].toLong() and 0xFF)
    }

    private fun skipName(data: ByteArray, start: Int): Int {
        var offset = start
        var steps = 0
        while (true) {
            if (offset >= data.size || steps++ > 128) throw UnknownHostException("DNS name was malformed")
            val length = data[offset].toInt() and 0xFF
            offset += when {
                length == 0 -> 1
                length and 0xC0 == 0xC0 -> 2
                else -> length + 1
            }
            if (length == 0 || length and 0xC0 == 0xC0) return offset
        }
    }

    companion object {
        private val shared: HttpClient by lazy {
            HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(5))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build()
        }

        fun sharedHttp(): HttpClient = shared
    }
}

/** The JVM resolver is fixed at launch. Its selected provider can change at runtime. */
object DnsRuntime {
    private const val FAILURE_THRESHOLD = 3
    private const val BYPASS_MILLIS = 30_000L

    @Volatile
    private var resolver: DohResolver? = null

    @Volatile
    var lastError: String? = null
        private set

    @Volatile
    private var bypassUntil: Long = 0L

    private val consecutiveFailures = AtomicInteger(0)
    private val lookups = AtomicLong(0)

    /** Number of lookups answered through DoH; lets a diagnostic prove the resolver is in use. */
    val resolverLookups: Long get() = lookups.get()

    internal fun noteLookup() {
        lookups.incrementAndGet()
    }

    val provider: DnsProvider get() = resolver?.provider ?: DnsProvider.SYSTEM

    val isActive: Boolean get() = resolver != null

    /**
     * Resolves [host] through the active DoH provider, or returns null so callers can use the
     * platform resolver. Never throws for transport problems: a failing DNS provider must not
     * make the app unusable. After repeated transport failures the provider is bypassed briefly
     * so every connection does not pay the full timeout.
     */
    suspend fun resolve(host: String): List<InetAddress>? = resolve(host, 4_000L)

    internal suspend fun resolve(host: String, timeoutMillis: Long): List<InetAddress>? {
        val active = resolver ?: return null
        if (System.currentTimeMillis() < bypassUntil) return null
        return try {
            // The SPI deadline includes dispatch time and can expire before the HTTP timer.
            // Count that timeout as a failure, while still propagating caller cancellation.
            val result = withTimeoutOrNull(timeoutMillis) { active.resolve(host) }
                ?: throw HttpTimeoutException("DNS-over-HTTPS deadline exceeded")
            if (consecutiveFailures.get() > 0) synchronized(this) {
                if (active === resolver) consecutiveFailures.set(0)
            }
            result
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            synchronized(this) {
                if (active !== resolver) return null
                lastError = failure.message
                if (consecutiveFailures.incrementAndGet() >= FAILURE_THRESHOLD) {
                    consecutiveFailures.set(0)
                    bypassUntil = System.currentTimeMillis() + BYPASS_MILLIS
                    logger.warn(failure) { "dns provider=${active.provider.id} failing; using the system resolver for 30s" }
                } else {
                    logger.warn(failure) { "dns lookup failed provider=${active.provider.id}" }
                }
            }
            null
        }
    }

    /** Installs the provider for this process. */
    @Synchronized
    fun install(provider: DnsProvider) {
        if (provider == this.provider) return
        bypassUntil = 0L
        consecutiveFailures.set(0)
        lastError = null
        if (provider == DnsProvider.SYSTEM) {
            resolver = null
            return
        }
        resolver = DohResolver(provider)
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
