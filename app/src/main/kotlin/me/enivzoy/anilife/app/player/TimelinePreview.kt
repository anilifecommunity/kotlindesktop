package me.enivzoy.anilife.app.player

import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import me.enivzoy.anilife.mpv.EndReason
import me.enivzoy.anilife.mpv.Event
import me.enivzoy.anilife.core.diagnostics.MpvRole
import me.enivzoy.anilife.mpv.Mpv
import java.io.File
import java.net.URI
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.coroutineContext
import kotlin.math.abs

private const val WIDTH = 160
private const val HEIGHT = 90
private const val CACHE_SIZE = 80
private val previewDecoder = Mutex()

// Only the current video may be probed. Never pass cookies or custom authentication
// headers to a second request, or bypass the user's proxy with a preview.
internal fun canProbeTimeline(url: String, headers: Map<String, String>, direct: Boolean): Boolean {
    if (url.any { it.isISOControl() } || url.startsWith("//") || url.startsWith("\\\\")) return false
    if (File(url).isAbsolute) return true
    val uri = runCatching { URI(url) }.getOrNull() ?: return false
    return when (uri.scheme?.lowercase()) {
        "file" -> uri.rawAuthority == null && uri.path?.let { it.startsWith("/") && !it.startsWith("//") } == true
        "http", "https" -> direct && headers.all { (key, value) -> publicPreviewHeader(key, value) } &&
            uri.host != null && uri.rawUserInfo == null
        else -> false
    }
}

// Some CDNs require an ordinary browser origin even for public thumbnails.
// Never copy path, query, cookie, token or custom headers to the preview decoder.
private fun publicPreviewHeader(name: String, value: String): Boolean {
    if (value.length !in 1..512 || value.any { it.isISOControl() }) return false
    return when (name.lowercase()) {
        "user-agent" -> value.startsWith("Mozilla/") && ',' !in value
        "origin", "referer" -> {
            val uri = runCatching { URI(value) }.getOrNull() ?: return false
            uri.scheme in setOf("http", "https") && uri.host != null && uri.rawUserInfo == null &&
                uri.rawPath in listOf("", "/") && uri.rawQuery == null && uri.rawFragment == null
        }
        else -> false
    }
}

/** One memory-only cache per source. Each 160×90 image costs 56 KiB. */
internal class TimelinePreview(
    private val url: String,
    allowProbe: Boolean,
    headers: Map<String, String> = emptyMap(),
) {
    private val mayProbe = allowProbe && canProbeTimeline(url, headers, true)
    private val fields = if (mayProbe && url.startsWith("http", true)) {
        httpHeaderFields(headers)
    } else ""
    private val frames = LinkedHashMap<Int, ImageBitmap>(CACHE_SIZE, 0.75f, true)
    private var misses = 0
    private var nextProbeNanos = 0L

    @Synchronized
    internal fun cached(second: Int): ImageBitmap? = frames[second] ?: frames[second - 1] ?: frames[second + 1]

    @Synchronized
    private fun cache(second: Int, image: ImageBitmap) {
        frames[second] = image
        if (frames.size > CACHE_SIZE) frames.remove(frames.keys.first())
    }

    // Recording scaled frames works even with single-use URLs and authenticated streams.
    // Draw directly from the borrowed bitmap while holding the frame lock, never retain it.
    internal fun sample(second: Int, video: VideoFrames) {
        if (cached(second) != null) return
        video.withFrame { frame ->
            val small = ImageBitmap(WIDTH, HEIGHT)
            Canvas(small).drawImageRect(
                frame, IntOffset.Zero, IntSize(frame.width, frame.height),
                IntOffset.Zero, IntSize(WIDTH, HEIGHT), Paint(),
            )
            cache(second, small)
        }
    }

    suspend fun at(second: Int): ImageBitmap? {
        cached(second)?.let { return it }
        if (!mayProbe) return null
        // Scrubbing through the bar should not spin up a decoder.
        delay(420)
        return withContext(Dispatchers.IO) {
            previewDecoder.withLock {
                cached(second)?.let { return@withLock it }
                if (misses >= 2) return@withLock null
                val remaining = (nextProbeNanos - System.nanoTime()) / 1_000_000
                if (remaining > 0) delay(remaining)
                coroutineContext.ensureActive()
                nextProbeNanos = System.nanoTime() + 1_200_000_000
                val image = try {
                    withTimeoutOrNull(4_000) { decodeTimelineFrame(url, second, fields) }
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    // Some sources don't support random access. Keep the time label
                    // and sampled frames available without retrying at every position.
                    null
                }
                if (image != null) {
                    cache(second, image)
                    misses = 0
                } else misses++
                image
            }
        }
    }
}

internal fun previewOptions(second: Int) = listOf(
    "config" to "no", "load-scripts" to "no", "ytdl" to "no", "terminal" to "no",
    "vo" to "libmpv", "hwdec" to "no", "vd-lavc-threads" to "1",
    "aid" to "no", "sid" to "no", "sub-auto" to "no", "audio-file-auto" to "no",
    "osd-level" to "0", "pause" to "yes", "keep-open" to "yes",
    "cache" to "no", "demuxer-max-bytes" to "2MiB", "demuxer-max-back-bytes" to "0",
    "demuxer-readahead-secs" to "0", "network-timeout" to "3",
    "start" to second.coerceAtLeast(0).toString(),
)

// The preview never changes the playback engine's clock, tracks, presence or volume.
// A single paused decoder is released on the same IO worker on exit, timeout or source change.
private suspend fun decodeTimelineFrame(url: String, second: Int, fields: String): ImageBitmap? {
    val options = previewOptions(second).toMutableList()
    if (fields.isNotEmpty()) options.add("http-header-fields" to fields)
    val mpv = Mpv(role = MpvRole.PREVIEW, initialOptions = options)
    try {
        val loaded = AtomicBoolean()
        val failed = AtomicBoolean()
        mpv.startEvents {
            if (it == Event.FileLoaded) loaded.set(true)
            if (it is Event.EndFile && it.reason == EndReason.ERROR) failed.set(true)
        }
        mpv.createSoftwareVideoSurface(WIDTH, HEIGHT).use { surface ->
            VideoFrames(WIDTH, HEIGHT).use { video ->
                coroutineContext.ensureActive()
                mpv.loadfile(url)
                var hasFrame = false
                while (!failed.get()) {
                    delay(25)
                    if (surface.needsRender()) hasFrame = video.render(surface::renderInto)
                    if (!loaded.get() || !hasFrame) continue
                    val position = mpv.getDoubleProperty("time-pos") ?: continue
                    if (abs(position - second) <= 2.0) return video.snapshot()
                }
            }
        }
    } finally {
        mpv.shutdown()
    }
    return null
}
