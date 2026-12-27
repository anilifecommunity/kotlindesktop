package me.enivzoy.anilife.app.player

import java.io.IOException
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.Proxy
import java.net.URI
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import me.enivzoy.anilife.app.data.AnimeVideoSource
import me.enivzoy.anilife.app.data.AudioLanguage
import me.enivzoy.anilife.app.data.HlsCdn
import me.enivzoy.anilife.app.data.HlsSource
import me.enivzoy.anilife.app.data.isPublicChapterAddress
import me.enivzoy.anilife.core.net.DnsRuntime
import me.enivzoy.anilife.core.net.ProxyRuntime
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/** Session-local, positive evidence that an exact backup URL recently served media. */
internal class RecentPlaybackProbes(private val now: () -> Long = System::nanoTime) {
    private val checked = linkedMapOf<String, Long>()

    operator fun plusAssign(url: String) {
        checked.remove(url)
        if (checked.size >= 8) checked.remove(checked.keys.first())
        checked[url] = now()
    }

    operator fun contains(url: String): Boolean {
        val at = checked[url] ?: return false
        return now() - at in 0L..TimeUnit.SECONDS.toNanos(30)
    }
}

/** Only positive results influence playback. Never substitute the probed URL for the player's master. */
internal object PlaybackProbe {
    private val slots = Semaphore(2)
    private val client by lazy {
        OkHttpClient.Builder().proxy(Proxy.NO_PROXY).followRedirects(false).followSslRedirects(false)
            .retryOnConnectionFailure(false).callTimeout(2, TimeUnit.SECONDS).build()
    }

    fun eligible(source: AnimeVideoSource): Boolean = !source.isAdult &&
        source.url.startsWith("https://", ignoreCase = true) &&
        (source.format.equals("hls", true) || HlsSource.looksLikePlaylist(source.url)) &&
        canProbeTimeline(source.url, source.headers, direct = true)

    suspend fun measure(source: AnimeVideoSource, height: Int): Long? =
        withPinnedHost(source) { uri, pinned, started ->
            if (checkStream(uri, source.headers, height, pinned)) (System.nanoTime() - started) / 1_000_000L else null
        }

    // Only read the master. Don't start a second player or follow rendition URLs.
    suspend fun audioLanguages(source: AnimeVideoSource, height: Int): List<AudioLanguage>? =
        withPinnedHost(source) { uri, pinned, _ ->
            readLanguages(uri, source.headers, height, pinned)
        }

    internal suspend fun readLanguages(
        origin: URI, headers: Map<String, String>, height: Int, http: OkHttpClient,
    ): List<AudioLanguage>? {
        if (ProxyRuntime.isActive || origin.rawUserInfo != null) return null
        val request = Request.Builder().url(origin.toASCIIString()).apply {
            headers.forEach { (key, value) -> header(key, value) }
        }.build()
        if (!request.url.host.equals(origin.host, true)) return null
        val text = readPrefix(http.newCall(request), 64 * 1024)?.toString(Charsets.UTF_8) ?: return null
        return HlsSource.audioLanguages(text, origin, height)
    }

    private suspend fun <T> withPinnedHost(
        source: AnimeVideoSource, block: suspend (URI, OkHttpClient, Long) -> T?,
    ): T? = withContext(Dispatchers.IO) {
        if (!eligible(source) || ProxyRuntime.isActive) return@withContext null
        withTimeoutOrNull(4_000L) {
            slots.withPermit {
                val started = System.nanoTime()
                try {
                    val uri = URI(source.url)
                    val host = uri.host
                    val addresses = DnsRuntime.resolve(host) ?: runInterruptible { Dns.SYSTEM.lookup(host) }
                    if (addresses.isEmpty() || addresses.any {
                            !isPublicChapterAddress(it) || NetworkInterface.getByInetAddress(it) != null
                        }) return@withPermit null
                    val pinned = client.newBuilder().dns(object : Dns {
                        override fun lookup(hostname: String): List<InetAddress> {
                            if (!host.equals(hostname, true)) throw UnknownHostException("Unexpected host")
                            return addresses
                        }
                    }).build()
                    block(uri, pinned, started)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: IOException) {
                    null
                } catch (failure: Exception) {
                    me.enivzoy.anilife.app.data.ServerLog.warn("Backup check unavailable reason=${failure.javaClass.simpleName}")
                    null
                }
            }
        }
    }

    internal suspend fun checkStream(origin: URI, headers: Map<String, String>, height: Int, http: OkHttpClient): Boolean {
        suspend fun fetch(uri: URI, segment: Boolean = false): ByteArray? {
            if (ProxyRuntime.isActive || !origin.scheme.equals(uri.scheme, true) || uri.rawUserInfo != null) return null
            if (!origin.rawAuthority.equals(uri.rawAuthority, true)) {
                if (!segment) return null
                val request = HlsCdn.segmentRequest(origin, uri, headers)?.newBuilder()
                    ?.header("Range", "bytes=0-1023")?.build() ?: return null
                return readPrefix(HlsCdn.probeClient.newCall(request), 1024)
            }
            val request = Request.Builder().url(uri.toASCIIString()).apply {
                headers.forEach { (key, value) -> header(key, value) }
                if (segment) header("Range", "bytes=0-1023")
            }.build()
            if (!request.url.host.equals(origin.host, true)) return null
            return readPrefix(http.newCall(request), if (segment) 1024 else 64 * 1024)
        }

        var playlist = origin
        var body = fetch(playlist)?.toString(Charsets.UTF_8) ?: return false
        if (!body.trimStart().startsWith("#EXTM3U")) return false
        if (HlsSource.isMaster(body)) {
            val variants = HlsSource.parseMasterPlaylist(body, playlist)
            playlist = HlsSource.pickVariant(variants, height)?.url ?: return false
            body = fetch(playlist)?.toString(Charsets.UTF_8) ?: return false
        }
        if (!body.trimStart().startsWith("#EXTM3U") || HlsSource.isMaster(body) ||
            "#EXT-X-BYTERANGE" in body || "#EXTINF:" !in body) return false
        val first = body.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() && !it.startsWith('#') }
            ?: return false
        val sample = fetch(playlist.resolve(first), segment = true) ?: return false
        val prefix = sample.take(32).toByteArray().toString(Charsets.UTF_8).trimStart()
        return sample.size >= 32 && !prefix.startsWith('<') && !prefix.startsWith('{') && !prefix.startsWith("#EXTM3U")
    }

    private suspend fun readPrefix(call: Call, limit: Int): ByteArray? = suspendCancellableCoroutine { continuation ->
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) = continuation.resumeWithException(e)

            override fun onResponse(call: Call, response: Response) {
                val result = try {
                    response.use {
                        if (!it.isSuccessful) null else it.body?.byteStream()?.readNBytes(limit)
                    }
                } catch (e: Exception) {
                    continuation.resumeWithException(e)
                    return
                }
                continuation.resume(result)
            }
        })
    }
}
