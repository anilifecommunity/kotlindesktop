package me.enivzoy.anilife.app.data

import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import me.enivzoy.anilife.app.player.VideoFrames
import me.enivzoy.anilife.core.model.AnimeDetail
import java.io.File

private const val WIDTH = 384
private const val HEIGHT = 216
private const val FPS = 15
private const val SECONDS = 25
private val trailerLog = KotlinLogging.logger("AniLife.trailers")
private val previewSlot = Mutex()
private val youtubeId = Regex("[A-Za-z0-9_-]{11}")
private var verifiedTool: File? = null // Guarded by previewSlot. Avoid probing yt-dlp on every hover.

internal fun trailerFrames() = VideoFrames(WIDTH, HEIGHT)

internal fun trailerUrl(trailer: AnimeDetail.Trailer): String? =
    if (trailer.site.equals("youtube", ignoreCase = true) && youtubeId.matches(trailer.id)) {
        "https://www.youtube.com/watch?v=${trailer.id}"
    } else null

/** Only request a silent video stream. No temporary media, playback session or audio device. */
internal suspend fun streamTrailerFrames(trailer: AnimeDetail.Trailer, frames: VideoFrames) {
    val url = trailerUrl(trailer) ?: return
    previewSlot.withLock {
        try {
            withContext(Dispatchers.IO) {
                val ffmpeg = DirectMediaDownloader.findFfmpeg() ?: return@withContext
                val tool = verifiedTool?.takeIf { it.isFile && it.canExecute() }
                    ?: withTimeoutOrNull(12_000) { YtDlp.executable() }?.also { verifiedTool = it }
                    ?: return@withContext
                val source = ProcessBuilder(
                    tool.absolutePath, "--ignore-config", "--no-playlist", "--no-cache-dir", "--no-progress",
                    "--socket-timeout", "5", "--retries", "1", "--extractor-retries", "1",
                    "-f", "bestvideo[protocol=https][height<=360]/bestvideo[protocol=https][height<=480]",
                    "-o", "-", url,
                )
                decodeTrailerFrames(source, ffmpeg, frames)
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            trailerLog.debug { "Trailer unavailable (${failure.javaClass.simpleName}), keeping artwork." }
        }
    }
}

internal suspend fun decodeTrailerFrames(source: ProcessBuilder, ffmpeg: String, frames: VideoFrames) =
    withContext(Dispatchers.IO) {
        val decoder = ProcessBuilder(
            ffmpeg, "-nostdin", "-loglevel", "error", "-threads", "1", "-protocol_whitelist", "pipe",
            "-i", "pipe:0", "-map", "0:v:0", "-an", "-sn", "-dn", "-filter_threads", "1",
            "-vf", "fps=$FPS,scale=$WIDTH:$HEIGHT:force_original_aspect_ratio=decrease:flags=fast_bilinear," +
                "pad=$WIDTH:$HEIGHT:(ow-iw)/2:(oh-ih)/2",
            "-t", SECONDS.toString(), "-threads", "1", "-pix_fmt", "bgra", "-f", "rawvideo", "pipe:1",
        )
        val pipeline = ProcessBuilder.startPipeline(
            listOf(source, decoder).onEach { it.redirectError(ProcessBuilder.Redirect.DISCARD) },
        )
        // A read from a native pipe may ignore thread interrupts. This sibling can always
        // close the writer, even on cancellation before the very first frame arrives.
        val watchdog = launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                delay(12_000)
                if (frames.hasFrame) delay(SECONDS * 1_000L)
            } finally {
                for (process in pipeline.asReversed()) {
                    if (!process.isAlive) continue
                    try {
                        process.descendants().use { children -> children.forEach { it.destroyForcibly() } }
                    } catch (_: SecurityException) {
                        trailerLog.debug { "Cannot enumerate trailer helper processes." }
                    } finally {
                        process.toHandle().destroyForcibly()
                    }
                }
            }
        }
        try {
            pipeline.first().outputStream.close()
            pipeline.last().inputStream.use { input ->
                val pixels = ByteArray(WIDTH * HEIGHT * 4)
                repeat(SECONDS * FPS) {
                    if (input.readNBytes(pixels, 0, pixels.size) != pixels.size) return@use
                    ensureActive()
                    if (!frames.render { it.put(pixels); true }) return@use
                    delay(1_000L / FPS)
                }
            }
            if (!frames.hasFrame) trailerLog.debug { "No trailer frames available, keeping artwork." }
        } finally {
            watchdog.cancel()
        }
    }
