package me.enivzoy.anilife.app.screens

import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit
import me.enivzoy.anilife.app.ui.LoadState
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import org.jetbrains.skia.SamplingMode
import kotlin.math.sqrt

private const val MAX_PAGE_PIXELS = 2_621_440 // 10 MiB in BGRA
private const val MAX_RESIDENT_PAGES = 6

// These limits also apply when an old chapter still has a blocking read in flight.
private val pageReads = Semaphore(2)
private val pageDecoder = Mutex()

internal fun decodeMangaPage(bytes: ByteArray): Image = Image.makeFromEncoded(bytes).use { encoded ->
    val pixels = encoded.width.toLong() * encoded.height
    require(encoded.width in 1..32768 && encoded.height in 1..32768 && pixels <= 32_000_000)
    val scale = minOf(1.0, sqrt(MAX_PAGE_PIXELS / pixels.toDouble()))
    val width = (encoded.width * scale).toInt().coerceAtLeast(1)
    val height = (encoded.height * scale).toInt().coerceAtLeast(1)
    Bitmap().use { target ->
        check(target.allocPixels(ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.PREMUL)))
        if (scale == 1.0) {
            check(encoded.readPixels(target))
        } else {
            checkNotNull(target.peekPixels()).use { dest ->
                check(encoded.scalePixels(dest, SamplingMode.LINEAR, false))
            }
        }
        // An immutable raster can share pixel storage with the image. Drop the encoded data now.
        Image.makeFromBitmap(target.setImmutable())
    }
}

/** Owned by the reader on the UI thread. No chapter-sized list or process-wide image cache. */
internal class MangaPageWindow(
    private val count: Int,
    private val scope: CoroutineScope,
    private val load: suspend (Int) -> ByteArray,
) : AutoCloseable {
    private val pages = mutableStateMapOf<Int, LoadState<Image>>()
    private val jobs = mutableMapOf<Int, Job>()
    private var closed = false

    operator fun get(index: Int): LoadState<Image> = pages[index] ?: LoadState.Loading
    internal val size get() = pages.size

    fun show(first: Int, last: Int, continuous: Boolean) {
        if (closed || first !in 0 until count) return
        val end = minOf(count - 1, first + MAX_RESIDENT_PAGES - 1, last + if (continuous) 1 else 0)
        val start = if (continuous && first > 0 && end - first + 1 < MAX_RESIDENT_PAGES) first - 1 else first
        val range = start..end
        pages.keys.filterNot { it in range }.forEach(::drop)
        for (index in first..end) if (index !in pages) request(index)
        if (start < first && start !in pages) request(start)
    }

    fun retry(index: Int) {
        if (!closed && pages[index] is LoadState.Failed) request(index)
    }

    private fun request(index: Int) {
        pages[index] = LoadState.Loading
        jobs[index] = scope.launch {
            var decoded: Image? = null
            try {
                pageReads.withPermit {
                    val encoded = load(index)
                    pageDecoder.withLock {
                        withContext(Dispatchers.Default) { decoded = decodeMangaPage(encoded) }
                    }
                }
                ensureActive()
                pages[index] = LoadState.Ready(checkNotNull(decoded))
                decoded = null // ownership passes to the window
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (isActive) pages[index] = LoadState.Failed("Page unavailable")
            } finally {
                // Dispatch back to the UI can be cancelled after native decoding completes.
                decoded?.close()
            }
        }
    }

    private fun drop(index: Int) {
        jobs.remove(index)?.cancel()
        (pages.remove(index) as? LoadState.Ready)?.value?.close()
    }

    override fun close() {
        closed = true
        pages.keys.toList().forEach(::drop)
    }
}
