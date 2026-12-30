package me.enivzoy.anilife.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.time.Duration
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.concurrent.atomic.AtomicBoolean
import javax.crypto.Cipher
import javax.crypto.spec.IvParameterSpec
import javax.crypto.spec.SecretKeySpec
import kotlin.coroutines.coroutineContext

internal data class HlsVariant(
    val url: URI,
    val height: Int?,
    val bandwidth: Long?,
    val audioGroup: String? = null,
)

internal data class HlsMediaPlaylist(
    val segments: List<HlsSegment>,
    val initSegment: URI?,
    val expectedSeconds: Double? = null,
    val manifestId: String? = null,
    val discontinuous: Boolean = false,
    val audioOrigin: URI? = null,
    val externalAudio: URI? = null,
    val audioCdnHosts: Set<String> = emptySet(),
) {
    val isFragmented: Boolean get() = initSegment != null
}

internal data class HlsSegment(val url: URI, val sequence: Int, val key: HlsKey?, val explicitIv: ByteArray?)

internal data class HlsKey(val url: URI)

internal data class ValidatedSource(
    val url: String,
    val headers: Map<String, String>,
    val kind: SourceKind,
    val detail: String,
    val playlist: HlsMediaPlaylist? = null,
)

internal enum class SourceKind { DirectMedia, HlsMedia, Dash }

internal enum class SourceFailure {
    QualityMismatch,
    MissingAudio,
    InvalidMedia,
    Expired,
    Forbidden,
    NotFound,
    RateLimited,
    ServerError,
    NotPlaylist,
    EmptyPlaylist,
    UnsupportedEncryption,
    Unreachable,
    ;

    fun describe(status: Int?, contentType: String?): String = when (this) {
        QualityMismatch -> "The video does not match the requested resolution."
        MissingAudio -> "This video source did not include an audio track."
        InvalidMedia -> "The downloaded video is incomplete or missing a required track."
        Expired -> "The episode link expired before the download could start."
        Forbidden -> "The provider refused the download (HTTP ${status ?: 403}); the link needs a fresh session."
        NotFound -> "The provider no longer has this episode (HTTP ${status ?: 404})."
        RateLimited -> "The provider is rate limiting downloads (HTTP ${status ?: 429})."
        ServerError -> "The provider failed to serve the episode (HTTP ${status ?: 500})."
        NotPlaylist -> "The provider sent ${contentType ?: "a non-video response"} instead of a video stream."
        EmptyPlaylist -> "The provider sent a playlist without any segments."
        UnsupportedEncryption -> "This stream uses encryption the downloader cannot handle."
        Unreachable -> "Could not reach the provider to check the episode source."
    }

    val retryWithFreshSource: Boolean
        get() = this == Expired || this == Forbidden || this == NotFound || this == RateLimited ||
            this == ServerError || this == NotPlaylist || this == EmptyPlaylist || this == QualityMismatch ||
                this == InvalidMedia || this == MissingAudio
}

internal class SourceException(
    val reason: SourceFailure,
    val status: Int? = null,
    val contentType: String? = null,
    val retryAfterMillis: Long? = null,
    cause: Throwable? = null,
    val refusedHost: String? = null,
) : IOException(reason.describe(status, contentType), cause)

internal fun Throwable.sourceException(): SourceException? {
    var current: Throwable? = this
    var guard = 0
    while (current != null && guard++ < 8) {
        (current as? SourceException)?.let { return it }
        current = current.cause
    }
    return null
}

// Keep the compatibility downloader's in-memory batches small. Only grow after
// consecutive clean windows, and reduce pressure when requests stall or retry.
internal class HlsRequestWindow(recovering: Boolean = false) {
    private val maximum = if (recovering) 2 else 4
    var size = if (recovering) 1 else 2
        private set
    private var fastWindows = 0

    fun completed(elapsedMs: Long, retried: Boolean) {
        if (retried || elapsedMs >= 5_000L) {
            size = (size / 2).coerceAtLeast(1)
            fastWindows = 0
        } else if (elapsedMs <= 1_500L && size < maximum) {
            if (++fastWindows >= 2) {
                size++
                fastWindows = 0
            }
        } else {
            fastWindows = 0
        }
    }
}

internal object HlsSource {
    private const val MAX_PLAYLIST_BYTES = 2 * 1024 * 1024
    private const val RETRIES = 3
    private val resolutionPattern = Regex("RESOLUTION=\\d+x(\\d+)", RegexOption.IGNORE_CASE)
    private val bandwidthPattern = Regex("BANDWIDTH=(\\d+)", RegexOption.IGNORE_CASE)
    private val MAX_RETRY_AFTER_MILLIS = Duration.ofMinutes(5).toMillis()
    private val restrictedHeaders = setOf(
        "host", "connection", "content-length", "expect", "upgrade", "date", "transfer-encoding", "keep-alive",
    )

    private val client: HttpClient by lazy {
        HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(20))
            .followRedirects(HttpClient.Redirect.ALWAYS)
            .build()
    }

    private val audioClient: HttpClient by lazy {
        HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(20))
            .followRedirects(HttpClient.Redirect.NEVER)
            .build()
    }

    // providers also serve playlists from extension-less paths, which validate() sniffs instead
    fun looksLikePlaylist(url: String): Boolean {
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        return path.endsWith(".m3u8") || path.endsWith(".m3u")
    }

    fun isDash(url: String): Boolean =
        url.substringBefore('?').substringBefore('#').lowercase().endsWith(".mpd")

    suspend fun validate(
        url: String,
        headers: Map<String, String>,
        maxHeight: Int = Int.MAX_VALUE,
        sourceFormat: String? = null,
        switchServers: Boolean = false,
        strictResolution: Boolean = false,
    ): ValidatedSource {
        if (isDash(url) || sourceFormat.equals("dash", true)) return ValidatedSource(url, headers, SourceKind.Dash, "dash manifest")
        if (looksLikePlaylist(url) || sourceFormat.equals("hls", true)) return validatePlaylist(URI(url), headers, maxHeight, switchServers, strictResolution)
        val head = probeDirect(url, headers)
        // a tokenised cdn url often hides the manifest behind a path without .m3u8
        if (head.contains("#EXTM3U", ignoreCase = true)) {
            return validatePlaylist(URI(url), headers, maxHeight, switchServers, strictResolution)
        }
        return ValidatedSource(url, headers, SourceKind.DirectMedia, "direct media")
    }

    private suspend fun validatePlaylist(uri: URI, headers: Map<String, String>, maxHeight: Int, switchServers: Boolean, strictResolution: Boolean): ValidatedSource {
        val (playlist, finalUri) = resolvePlaylist(uri, headers, maxHeight, switchServers, strictResolution)
        val detail = buildString {
            append("hls ")
            append(playlist.segments.size)
            append(" segments")
            if (playlist.isFragmented) append(" fragmented")
        }
        return ValidatedSource(finalUri.toString(), headers, SourceKind.HlsMedia, detail, playlist)
    }

    suspend fun resolvePlaylist(
        uri: URI,
        headers: Map<String, String>,
        maxHeight: Int = Int.MAX_VALUE,
        switchServers: Boolean = false,
        strictResolution: Boolean = false,
    ): Pair<HlsMediaPlaylist, URI> {
        val fetched = fetchText(uri, headers)
        if (isMaster(fetched.text)) {
            val variant = pickDownloadVariant(parseMasterPlaylist(fetched.text, fetched.uri), maxHeight, switchServers, strictResolution)
                ?: throw SourceException(SourceFailure.EmptyPlaylist)
            val media = fetchText(variant.url, headers)
            val playlist = parseMediaPlaylist(media.text, media.uri)
                ?: throw SourceException(SourceFailure.NotPlaylist, contentType = sniff(media.text))
            if (playlist.segments.isEmpty()) throw SourceException(SourceFailure.EmptyPlaylist)
            val audio = variant.audioGroup?.let { group ->
                selectAudio(fetched, group, coroutineContext[DownloadPolicy]?.audioLanguage)
                    ?.also { checkAudioTarget(uri, it, headers) }
            }
            return playlist.copy(externalAudio = audio) to media.uri
        }
        val playlist = parseMediaPlaylist(fetched.text, fetched.uri)
            ?: throw SourceException(SourceFailure.NotPlaylist, contentType = sniff(fetched.text))
        if (playlist.segments.isEmpty()) throw SourceException(SourceFailure.EmptyPlaylist)
        return playlist to fetched.uri
    }

    internal fun audioLanguages(text: String, origin: URI, height: Int): List<AudioLanguage> {
        if (!text.trimStart().startsWith("#EXTM3U") || !isMaster(text)) return emptyList()
        val group = pickVariant(parseMasterPlaylist(text, origin), height)?.audioGroup ?: return emptyList()
        return audioRenditions(text, group)
            .map { AudioLanguages.fromMpv(it["LANGUAGE"], it["NAME"]) }
            .filter { it.code != null }
            .distinctBy { it.key }
            .toList()
    }

    private fun audioRenditions(text: String, group: String) = text.lineSequence()
        .map(String::trim)
        .filter { it.startsWith("#EXT-X-MEDIA:", ignoreCase = true) }
        .map { parseAttributes(it.substringAfter(':')) }
        .filter { it["TYPE"].equals("AUDIO", true) && it["GROUP-ID"] == group }

    // RFC 8216: an AUDIO value names one rendition group. A rendition without URI
    // uses the selected video stream's embedded audio, including when it is DEFAULT.
    private fun selectAudio(master: Fetched, group: String, preferred: String?): URI? {
        val wanted = AudioLanguages.parse(preferred)
        val rendition = audioRenditions(master.text, group)
            .maxByOrNull { attributes ->
                val match = if (wanted == null) 0 else {
                    val track = AudioLanguages.fromMpv(attributes["LANGUAGE"], attributes["NAME"])
                    when {
                        track.code != wanted.code -> 0
                        wanted.region != null && track.region == wanted.region -> 2
                        else -> 1
                    }
                }
                val priority = when {
                    attributes["DEFAULT"].equals("YES", true) -> 2
                    attributes["AUTOSELECT"].equals("YES", true) -> 1
                    else -> 0
                }
                match * 3 + priority
            }
        val reference = rendition?.get("URI") ?: return null
        return reference.takeIf(String::isNotBlank)?.let { resolve(master.uri, it) }
            ?: throw SourceException(SourceFailure.MissingAudio)
    }

    suspend fun resolveAudioPlaylist(
        uri: URI, headers: Map<String, String>, video: HlsMediaPlaylist? = null,
    ): HlsMediaPlaylist {
        val media = fetchText(uri, headers, audioOrigin = uri)
        // The segment client issues whole-file GETs. Ranged audio may reference
        // the same full track hundreds of times, once for each byte interval.
        val ranged = media.text.lineSequence().map(String::trim).any {
            it.startsWith("#EXT-X-BYTERANGE:", true) ||
                (it.startsWith("#EXT-X-MAP:", true) && "BYTERANGE" in parseAttributes(it.substringAfter(':')))
        }
        if (ranged) throw SourceException(SourceFailure.MissingAudio)
        val playlist = parseMediaPlaylist(media.text, media.uri)
            ?: throw SourceException(SourceFailure.MissingAudio)
        if (playlist.segments.isEmpty()) throw SourceException(SourceFailure.MissingAudio)
        return validateAudioTargets(uri, headers, video, playlist)
    }

    internal fun validateAudioTargets(
        uri: URI, headers: Map<String, String>, video: HlsMediaPlaylist?, playlist: HlsMediaPlaylist,
    ): HlsMediaPlaylist {
        playlist.initSegment?.let { checkAudioTarget(uri, it, headers) }
        // A rendition can share the video's CDN even though its manifest lives on the player host.
        // This exception applies to media segments only. Keys, redirects and init files stay restricted.
        val videoHosts = video?.segments?.mapNotNullTo(mutableSetOf()) { HlsCdn.publicHost(it.url) }.orEmpty()
        val allowed = mutableSetOf<String>()
        playlist.segments.forEach { segment ->
            val host = HlsCdn.publicHost(segment.url)
            if (host != null && host in videoHosts && !host.equals(uri.host, true)) {
                if (allowed.add(host) && HlsCdn.segmentRequest(uri, segment.url, headers) == null)
                    throw SourceException(SourceFailure.MissingAudio)
            } else checkAudioTarget(uri, segment.url, headers)
            segment.key?.let { checkAudioTarget(uri, it.url, headers) }
        }
        return playlist.copy(audioOrigin = uri, audioCdnHosts = allowed)
    }

    fun pickVariant(variants: List<HlsVariant>, maxHeight: Int): HlsVariant? {
        if (variants.isEmpty()) return null
        val sized = variants.filter { it.height != null }
        val withinCap = sized.filter { (it.height ?: 0) <= maxHeight }
        if (withinCap.isNotEmpty()) {
            return withinCap.maxWithOrNull(compareBy<HlsVariant> { it.height ?: 0 }.thenBy { it.bandwidth ?: 0L })
        }
        sized.minByOrNull { it.height ?: 0 }?.let { return it }
        return variants.maxByOrNull { it.bandwidth ?: 0L }
    }

    fun isMaster(body: String): Boolean = body.contains("#EXT-X-STREAM-INF", ignoreCase = true)

    fun parseMasterPlaylist(body: String, base: URI): List<HlsVariant> {
        val variants = mutableListOf<HlsVariant>()
        var height: Int? = null
        var bandwidth: Long? = null
        var audioGroup: String? = null
        body.lineSequence().forEach { raw ->
            val line = raw.trim()
            when {
                line.isEmpty() -> Unit
                line.startsWith("#EXT-X-STREAM-INF", ignoreCase = true) -> {
                    height = resolutionPattern
                        .find(line)?.groupValues?.getOrNull(1)?.toIntOrNull()
                    bandwidth = bandwidthPattern
                        .find(line)?.groupValues?.getOrNull(1)?.toLongOrNull()
                    audioGroup = parseAttributes(line.substringAfter(':', ""))["AUDIO"]?.takeIf(String::isNotBlank)
                }

                line.startsWith("#") -> Unit
                else -> {
                    if (height != null || bandwidth != null) {
                        resolve(base, line)?.let { variants += HlsVariant(it, height, bandwidth, audioGroup) }
                    }
                    height = null
                    bandwidth = null
                    audioGroup = null
                }
            }
        }
        return variants
    }

    fun parseMediaPlaylist(body: String, base: URI): HlsMediaPlaylist? {
        val lines = body.lineSequence().map(String::trim).filter(String::isNotEmpty).toList()
        if (lines.none { it.startsWith("#EXTM3U", ignoreCase = true) }) return null
        if (isMaster(body)) return null
        var sequence = lines.firstOrNull { it.startsWith("#EXT-X-MEDIA-SEQUENCE", ignoreCase = true) }
            ?.substringAfter(':', "")
            ?.trim()
            ?.toIntOrNull() ?: 0
        var key: HlsKey? = null
        var explicitIv: ByteArray? = null
        var initSegment: URI? = null
        val segments = mutableListOf<HlsSegment>()
        lines.forEach { line ->
            when {
                line.startsWith("#EXT-X-KEY", ignoreCase = true) -> {
                    val attributes = parseAttributes(line.substringAfter(':', ""))
                    when (attributes["METHOD"]?.uppercase()) {
                        "NONE" -> {
                            key = null
                            explicitIv = null
                        }

                        "AES-128" -> {
                            key = attributes["URI"]?.let { resolve(base, it) }?.let(::HlsKey)
                            explicitIv = attributes["IV"]?.let(::parseIv)
                        }

                        else -> throw SourceException(SourceFailure.UnsupportedEncryption)
                    }
                }

                line.startsWith("#EXT-X-MAP", ignoreCase = true) -> {
                    initSegment = parseAttributes(line.substringAfter(':', ""))["URI"]
                        ?.let { resolve(base, it) }
                }

                line.startsWith("#EXT-X-MEDIA-SEQUENCE", ignoreCase = true) -> {
                    sequence = line.substringAfter(':', "").trim().toIntOrNull() ?: sequence
                }

                line.startsWith("#") -> Unit
                else -> {
                    val resolved = resolve(base, line) ?: return@forEach
                    // RFC 8216: an IV on EXT-X-KEY applies to every following segment until the
                    // next key tag (METHOD=NONE or a new key). Only a missing IV falls back to
                    // the media sequence number.
                    segments += HlsSegment(resolved, sequence, key, explicitIv)
                    sequence++
                }
            }
        }
        val durations = lines.filter { it.startsWith("#EXTINF:", true) }
            .mapNotNull { it.substringAfter(':').substringBefore(',').toDoubleOrNull()?.takeIf { n -> n.isFinite() && n > 0 } }
        val vod = lines.any { it.equals("#EXT-X-ENDLIST", true) }
        val expected = if (vod && durations.size == segments.size && durations.isNotEmpty()) durations.sum() else null
        val reusable = expected != null && initSegment == null && segments.none { it.key != null } &&
            lines.none { it.startsWith("#EXT-X-BYTERANGE", true) || it.startsWith("#EXT-X-KEY", true) }
        return HlsMediaPlaylist(
            segments, initSegment, expected, if (reusable) downloadManifestId(base, lines) else null,
            discontinuous = lines.any { it.equals("#EXT-X-DISCONTINUITY", true) },
        )
    }

    suspend fun downloadMediaPlaylist(
        playlist: HlsMediaPlaylist,
        headers: Map<String, String>,
        output: Path,
        checkFirst: Int? = null,
        cachedParts: DownloadParts? = null,
        onProgress: (written: Long, fraction: Float) -> Unit,
    ): Long = withContext(Dispatchers.IO) {
        val part = File("$output.part")
        val audioCheck = earlyAudioCheck(playlist)
        // If the server still refuses the failed segment, stop before writing any
        // video. A successful check is used in sequence, never fetched twice.
        var checked = checkFirst?.let { index ->
            coroutineContext[DownloadPlaybackGate]?.awaitBandwidth()
            fetchBytes(playlist.segments[index].url, headers, playlist.audioOrigin, cdnHosts = playlist.audioCdnHosts)
        }
        val keys = playlist.segments.mapNotNull { it.key }
            .distinctBy { it.url.toString() }
            .associate { it.url.toString() to fetchBytes(it.url, headers, playlist.audioOrigin) }
        var written = 0L
        try {
            part.outputStream().buffered().use { file ->
                playlist.initSegment?.let { init ->
                    val bytes = fetchBytes(init, headers, playlist.audioOrigin)
                    file.write(bytes)
                    written += bytes.size
                }
                val parallelism = HlsRequestWindow(recovering = checkFirst != null)
                val checkedHost = checkFirst?.let { playlist.segments[it].url.host }
                val burstRetry = AtomicBoolean(false)
                var index = 0
                while (index < playlist.segments.size) {
                    coroutineContext.ensureActive()
                    coroutineContext[DownloadPlaybackGate]?.awaitBandwidth()
                    if (cachedParts != null && index != checkFirst) {
                        val copied = cachedParts.copyTo(index, playlist.segments[index].url, file, audioCheck)
                        if (copied != null) {
                            written += copied
                            index++
                            onProgress(written, index.toFloat() / playlist.segments.size)
                            continue
                        }
                    }
                    // Native workers finish out of order. A missing segment must not
                    // make us fetch its already completed neighbours a second time.
                    val end = minOf(index + parallelism.size, playlist.segments.size)
                    val nextCached = if (cachedParts == null) null else (index + 1 until end).firstOrNull { i ->
                        i != checkFirst && cachedParts.hasCandidate(i, playlist.segments[i].url)
                    }
                    val window = playlist.segments.subList(index, nextCached ?: end)
                    val retried = AtomicBoolean()
                    val startedAt = System.nanoTime()
                    val fetched = coroutineScope {
                        window.mapIndexed { offset, segment ->
                            val probe = if (index + offset == checkFirst) checked else null
                            async {
                                val body = probe ?: fetchBytes(
                                    segment.url, headers, playlist.audioOrigin, cdnHosts = playlist.audioCdnHosts,
                                    burstRetry = burstRetry.takeIf {
                                        window.size > 1 && checkedHost != null && checkedHost.equals(segment.url.host, true)
                                    },
                                ) { retried.set(true) }
                                if (body.isEmpty()) throw SourceException(SourceFailure.InvalidMedia)
                                val key = segment.key ?: return@async body
                                decrypt(body, keys.getValue(key.url.toString()), segment)
                            }
                        }.awaitAll()
                    }
                    val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000
                    parallelism.completed(elapsedMs, retried.get())
                    // Count only fresh requests on the host that refused TurboDL, not cached parts or audio.
                    if (checkedHost != null && window.all { checkedHost.equals(it.url.host, true) }) {
                        val fresh = window.size - if (checkFirst in index until index + window.size) 1 else 0
                        coroutineContext[DownloadPlaybackGate]?.hlsBudget?.compatibilityProgress(
                            checkedHost, fresh, elapsedMs, retried.get(),
                        )
                    }
                    fetched.forEachIndexed { fetchedIndex, bytes ->
                        audioCheck?.inspect(index + fetchedIndex, bytes)
                        file.write(bytes)
                        written += bytes.size
                        val completedSegments = index + fetchedIndex + 1
                        onProgress(written, completedSegments.toFloat() / playlist.segments.size.coerceAtLeast(1))
                    }
                    index += window.size
                    if (checkFirst != null && index > checkFirst) checked = null
                }
            }
            move(part.toPath(), output)
            written
        } catch (error: Throwable) {
            Files.deleteIfExists(part.toPath())
            throw error
        }
    }

    private fun decrypt(body: ByteArray, material: ByteArray, segment: HlsSegment): ByteArray {
        val key = normaliseKey(material) ?: throw SourceException(SourceFailure.UnsupportedEncryption)
        val iv = segment.explicitIv ?: sequenceIv(segment.sequence)
        val cipher = Cipher.getInstance("AES/CBC/PKCS5Padding")
        cipher.init(Cipher.DECRYPT_MODE, SecretKeySpec(key, "AES"), IvParameterSpec(iv))
        return try {
            cipher.doFinal(body)
        } catch (failure: Exception) {
            throw SourceException(SourceFailure.UnsupportedEncryption, cause = failure)
        }
    }

    private fun normaliseKey(material: ByteArray): ByteArray? {
        if (material.size == 16) return material
        if (material.size == 32) {
            val hex = material.toString(Charsets.US_ASCII)
            if (hex.all { it.isDigit() || it.lowercaseChar() in 'a'..'f' }) {
                runCatching {
                    ByteArray(16) { index -> hex.substring(index * 2, index * 2 + 2).toInt(16).toByte() }
                }.getOrNull()?.let { return it }
            }
        }
        return runCatching { java.util.Base64.getDecoder().decode(material) }.getOrNull()?.takeIf { it.size == 16 }
    }

    private fun sequenceIv(sequence: Int): ByteArray {
        val iv = ByteArray(16)
        val value = sequence.toLong()
        for (index in 0 until 8) iv[15 - index] = ((value ushr (8 * index)) and 0xFF).toByte()
        return iv
    }

    private fun parseIv(raw: String): ByteArray? {
        val hex = raw.trim().removePrefix("0x").removePrefix("0X")
        if (hex.isEmpty() || hex.length > 32) return null
        val padded = hex.padStart(32, '0')
        return runCatching {
            ByteArray(16) { index -> padded.substring(index * 2, index * 2 + 2).toInt(16).toByte() }
        }.getOrNull()
    }

    private fun parseAttributes(raw: String): Map<String, String> {
        val result = linkedMapOf<String, String>()
        val key = StringBuilder()
        val value = StringBuilder()
        var inValue = false
        var quoted = false
        raw.forEach { char ->
            when {
                char == '"' -> quoted = !quoted
                char == '=' && !inValue && !quoted -> inValue = true
                char == ',' && !quoted -> {
                    if (key.isNotBlank()) result[key.toString().trim().uppercase()] = value.toString().trim()
                    key.clear()
                    value.clear()
                    inValue = false
                }

                inValue -> value.append(char)
                else -> key.append(char)
            }
        }
        if (key.isNotBlank()) result[key.toString().trim().uppercase()] = value.toString().trim()
        return result
    }

    private fun resolve(base: URI, reference: String): URI? =
        runCatching { base.resolve(reference.trim()) }.getOrNull()

    // a direct media url can still be a hidden manifest, so the first bytes are returned to decide
    private suspend fun probeDirect(url: String, headers: Map<String, String>): String {
        var response = sendRangeProbe(url, headers, ranged = true)
        // a ranged request on a playlist is meaningless to some cdns, so retry plainly
        if (response.statusCode() == 416) {
            response.body().close()
            response = sendRangeProbe(url, headers, ranged = false)
        }
        val type = response.headers().firstValue("Content-Type").orElse(null)
        val body = response.body().use { stream -> runCatching { readLimited(stream, 2048) }.getOrDefault(ByteArray(0)) }
        val status = response.statusCode()
        if (status !in 200..299) throw SourceException(sourceFailureFor(status), status, type)
        if (type != null) {
            val lowered = type.lowercase()
            if (lowered.startsWith("application/vnd.apple.mpegurl") || lowered.startsWith("application/x-mpegurl")) {
                return body.toString(Charsets.UTF_8)
            }
            if (lowered.startsWith("text/html") || lowered.startsWith("application/json") || lowered.startsWith("text/plain")) {
                throw SourceException(SourceFailure.NotPlaylist, status, type)
            }
        }
        return body.toString(Charsets.UTF_8)
    }

    private suspend fun sendRangeProbe(
        url: String,
        headers: Map<String, String>,
        ranged: Boolean,
    ): HttpResponse<InputStream> {
        val builder = request(URI(url), headers).GET()
        if (ranged) builder.header("Range", "bytes=0-2047")
        return try {
            client.send(builder.build(), HttpResponse.BodyHandlers.ofInputStream())
        } catch (failure: Exception) {
            throw SourceException(SourceFailure.Unreachable, cause = failure)
        }
    }

    private fun checkAudioTarget(origin: URI, target: URI, headers: Map<String, String>) {
        val secure = target.scheme.equals("https", true)
        if ((!secure && (!target.scheme.equals("http", true) || origin.scheme.equals("https", true))) ||
            target.host.isNullOrBlank() || target.userInfo != null ||
            !subtitleOriginAllowed(origin.toString(), target.toString(), headers)
        ) throw SourceException(SourceFailure.MissingAudio)
    }

    private fun fetchResponse(uri: URI, headers: Map<String, String>, audioOrigin: URI?): HttpResponse<InputStream> {
        val handler = HttpResponse.BodyHandlers.ofInputStream()
        if (audioOrigin == null) return client.send(request(uri, headers).GET().build(), handler)
        // A separate audio playlist can redirect its manifest, init, key or any segment.
        // Check every hop before forwarding playback headers to the next host.
        var target = uri
        repeat(6) {
            checkAudioTarget(audioOrigin, target, headers)
            val response = audioClient.send(request(target, headers).GET().build(), handler)
            when (response.statusCode()) {
                301, 302, 303, 307, 308 -> {
                    response.body().close()
                    val location = response.headers().firstValue("Location").orElse(null)
                    target = location?.let { resolve(target, it) } ?: throw SourceException(SourceFailure.MissingAudio)
                }
                else -> return response
            }
        }
        throw SourceException(SourceFailure.MissingAudio)
    }

    // Only provider-backed jobs can hand off a 429. Direct URLs retain their normal retry policy.
    private suspend fun retryInPlace(failure: SourceFailure): Boolean =
        failure == SourceFailure.ServerError ||
            (failure == SourceFailure.RateLimited && coroutineContext[DownloadPolicy]?.canResolve != true)

    private suspend fun fetchText(uri: URI, headers: Map<String, String>, audioOrigin: URI? = null): Fetched {
        var attempt = 0
        while (true) {
            attempt++
            try {
                val response = fetchResponse(uri, headers, audioOrigin)
                val status = response.statusCode()
                if (status in 200..299) {
                    val body = response.body().use { readLimited(it, MAX_PLAYLIST_BYTES) }
                    return Fetched(body.toString(Charsets.UTF_8), response.uri())
                }
                val head = response.body().use { stream ->
                    runCatching { readLimited(stream, 256).toString(Charsets.UTF_8) }.getOrDefault("")
                }
                val failure = sourceFailureFor(status)
                if (retryInPlace(failure)) {
                    if (attempt < RETRIES) {
                        delay(retryDelayMillis(failure, response.headers().firstValue("Retry-After").orElse(null), attempt))
                        continue
                    }
                }
                throw SourceException(
                    failure,
                    status,
                    sniff(head),
                    retryAfterMillis = parseRetryAfterMillis(response.headers().firstValue("Retry-After").orElse(null)),
                    refusedHost = response.uri().host,
                )
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (source: SourceException) {
                throw source
            } catch (failure: Exception) {
                if (attempt < RETRIES) {
                    delay(500L * attempt)
                    continue
                }
                throw SourceException(SourceFailure.Unreachable, cause = failure)
            }
        }
    }

    private suspend fun fetchBytes(
        uri: URI,
        headers: Map<String, String>,
        audioOrigin: URI?,
        cdnHosts: Set<String> = emptySet(),
        burstRetry: AtomicBoolean? = null,
        onRetry: () -> Unit = {},
    ): ByteArray {
        val gate = coroutineContext[DownloadPlaybackGate]
        return if (gate == null) fetchSegment(uri, headers, audioOrigin, cdnHosts, burstRetry, onRetry)
        else gate.hlsBudget.withSlots(uri.host, normal = coroutineContext[DownloadPolicy]?.hlsConnections ?: 8, wanted = 1) {
            fetchSegment(uri, headers, audioOrigin, cdnHosts, burstRetry, onRetry)
        }.also { streamingBandwidth.pace(it.size) }
    }

    private suspend fun fetchSegment(
        uri: URI,
        headers: Map<String, String>,
        audioOrigin: URI?,
        cdnHosts: Set<String>,
        burstRetry: AtomicBoolean?,
        onRetry: () -> Unit,
    ): ByteArray {
        var attempt = 0
        while (true) {
            attempt++
            if (attempt > 1) {
                coroutineContext[DownloadPlaybackGate]?.awaitBandwidth()
                onRetry()
            }
            try {
                if (audioOrigin != null && uri.host?.lowercase() in cdnHosts) {
                    val request = HlsCdn.segmentRequest(audioOrigin, uri, headers)
                        ?: throw SourceException(SourceFailure.MissingAudio)
                    var retryAfter: String? = null
                    val part = withContext(Dispatchers.IO) {
                        HlsCdn.client.newCall(request).execute().use { response ->
                            if (!response.isSuccessful) {
                                val failure = sourceFailureFor(response.code)
                                retryAfter = response.header("Retry-After")
                                if (attempt < RETRIES && failure == SourceFailure.ServerError) return@use null
                                throw SourceException(failure, response.code, retryAfterMillis = parseRetryAfterMillis(retryAfter), refusedHost = uri.host)
                            }
                            val limit = 16 * 1024 * 1024
                            response.body?.byteStream()?.let { readLimited(it, limit + 1) }
                                ?.takeIf { it.size in 1..limit } ?: throw SourceException(SourceFailure.InvalidMedia)
                        }
                    }
                    if (part != null) return part
                    delay(retryDelayMillis(SourceFailure.ServerError, retryAfter, attempt))
                    continue
                }
                val response = withContext(Dispatchers.IO) {
                    fetchResponse(uri, headers, audioOrigin)
                }
                val status = response.statusCode()
                if (status in 200..299) {
                    return withContext(Dispatchers.IO) { response.body().use { it.readBytes() } }
                }
                response.body().close()
                val failure = sourceFailureFor(status)
                // Only after the refused segment succeeded in isolation. Retry one
                // later burst failure once, leaving the URL and headers untouched.
                if (status == 403 && attempt == 1 && response.headers().firstValue("Retry-After").isEmpty &&
                    burstRetry?.compareAndSet(false, true) == true
                ) {
                    delay(750L)
                    continue
                }
                if (retryInPlace(failure) && attempt < RETRIES) {
                    delay(retryDelayMillis(failure, response.headers().firstValue("Retry-After").orElse(null), attempt))
                    continue
                }
                throw SourceException(
                    failure,
                    status,
                    retryAfterMillis = parseRetryAfterMillis(response.headers().firstValue("Retry-After").orElse(null)),
                    refusedHost = response.uri().host,
                )
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (source: SourceException) {
                throw source
            } catch (failure: Exception) {
                if (attempt < RETRIES) {
                    delay(500L * attempt)
                    continue
                }
                throw SourceException(SourceFailure.Unreachable, cause = failure)
            }
        }
    }

    // The TurboDL HLS plugin supplies its own User-Agent regardless of TurboConfig.
    // Keep requests consistent with the client that negotiated the playlist.
    internal fun transferHeaders(headers: Map<String, String>): Map<String, String> = buildMap {
        forEachRequestHeader(headers) { key, value -> put(key, value) }
    }

    private fun request(uri: URI, headers: Map<String, String>): HttpRequest.Builder {
        val builder = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(60))
        forEachRequestHeader(headers) { key, value -> builder.header(key, value) }
        return builder
    }

    private inline fun forEachRequestHeader(headers: Map<String, String>, add: (String, String) -> Unit) {
        var accept = false
        var userAgent = false
        headers.forEach { (name, value) ->
            val key = name.trim()
            if (key.isEmpty() || value.isBlank() || key.lowercase() in restrictedHeaders) return@forEach
            if (key.equals("Accept", ignoreCase = true)) accept = true
            if (key.equals("User-Agent", ignoreCase = true)) userAgent = true
            add(key, value.replace('\n', ' ').replace('\r', ' '))
        }
        if (!accept) add("Accept", "*/*")
        if (!userAgent) add("User-Agent", "AniLife/1.0")
    }

    internal fun parseRetryAfterMillis(value: String?, nowMillis: Long = System.currentTimeMillis()): Long? {
        val header = value?.trim()?.takeIf(String::isNotEmpty) ?: return null
        val millis = header.toLongOrNull()?.let { seconds ->
            if (seconds < 0L) return null
            runCatching { Math.multiplyExact(seconds, 1_000L) }.getOrNull()
        } ?: runCatching {
            (ZonedDateTime.parse(header, DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() - nowMillis)
                .coerceAtLeast(0L)
        }.getOrNull() ?: return null
        return millis.coerceAtMost(MAX_RETRY_AFTER_MILLIS)
    }

    private fun retryDelayMillis(failure: SourceFailure, retryAfter: String?, attempt: Int): Long =
        parseRetryAfterMillis(retryAfter) ?: if (failure == SourceFailure.RateLimited) {
            1_000L * (1L shl (attempt - 1).coerceIn(0, 8))
        } else {
            500L * attempt
        }

    internal fun sourceFailureFor(status: Int): SourceFailure = when {
        status == 401 || status == 410 -> SourceFailure.Expired
        status == 403 -> SourceFailure.Forbidden
        status == 404 -> SourceFailure.NotFound
        status == 429 -> SourceFailure.RateLimited
        status >= 500 -> SourceFailure.ServerError
        else -> SourceFailure.Unreachable
    }

    private fun sniff(body: String): String {
        val head = body.trimStart().take(64).lowercase()
        return when {
            head.startsWith("<!doctype html") || head.startsWith("<html") -> "an html page"
            body.isBlank() -> "an empty response"
            else -> "an unsupported response"
        }
    }

    private fun readLimited(stream: InputStream, limit: Int): ByteArray {
        val buffer = ByteArrayOutputStream()
        val chunk = ByteArray(64 * 1024)
        while (buffer.size() < limit) {
            val read = stream.read(chunk)
            if (read < 0) break
            buffer.write(chunk, 0, read)
        }
        return buffer.toByteArray()
    }

    private fun move(from: Path, to: Path) {
        try {
            Files.move(from, to, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
            Files.move(from, to, StandardCopyOption.REPLACE_EXISTING)
        }
    }

    private data class Fetched(val text: String, val uri: URI)
}

// keeps tokens out of logs; only the host and file name survive
internal fun redactUrl(url: String): String = runCatching {
    val uri = URI(url)
    val host = uri.host ?: return@runCatching "<url>"
    val name = uri.path.orEmpty().trimEnd('/').substringAfterLast('/').ifBlank { "stream" }
    "${uri.scheme ?: "https"}://$host/.../$name"
}.getOrElse { "<url>" }
