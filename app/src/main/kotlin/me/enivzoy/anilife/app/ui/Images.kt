package me.enivzoy.anilife.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import io.github.oshai.kotlinlogging.KotlinLogging
import org.jetbrains.skia.Image as SkiaImage
import java.io.File
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.ByteBuffer
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.util.HexFormat
import me.enivzoy.anilife.core.diagnostics.ResourceTracker
import java.time.Duration
import java.util.concurrent.Flow

 



object RemoteImages {
    @Volatile
    var diskCacheEnabled: Boolean = true

    private val cacheDir: File by lazy {
        val base = System.getenv("LOCALAPPDATA")?.takeIf { it.isNotBlank() }
            ?: System.getProperty("user.home")
        File(base, "AniLife/image-cache").also { it.mkdirs() }
    }

    private val loader = ArtworkLoader { if (diskCacheEnabled) cacheDir else null }

    fun cached(url: String): ImageBitmap? = loader.cached(url)
    internal fun setLowMemory(enabled: Boolean) = loader.setBudget(if (enabled) 48L * 1024 * 1024 else 128L * 1024 * 1024)
    suspend fun load(url: String): ImageBitmap? = loader.load(url)
}

private val artworkLogger = KotlinLogging.logger("AniLife.artwork")
private const val MAX_ARTWORK_BYTES = 16 * 1024 * 1024

// Keep the HTTP request timeout active for the whole body, even for chunked responses.
private class ArtworkBody(
    private val delegate: HttpResponse.BodySubscriber<ByteArray> = HttpResponse.BodySubscribers.ofByteArray(),
) : HttpResponse.BodySubscriber<ByteArray> by delegate {
    private lateinit var subscription: Flow.Subscription
    private var remaining = MAX_ARTWORK_BYTES.toLong()

    override fun onSubscribe(value: Flow.Subscription) {
        subscription = value
        delegate.onSubscribe(value)
    }

    override fun onNext(items: List<ByteBuffer>) {
        remaining -= items.sumOf { it.remaining().toLong() }
        if (remaining < 0) {
            subscription.cancel()
            delegate.onError(IOException("Artwork exceeds size limit"))
        } else delegate.onNext(items)
    }
}

/** Rebuild once from disk and update incrementally. Only own hash-named regular files. */
internal class ArtworkDiskBudget(
    private val maxBytes: Long = 256L * 1024 * 1024,
    private val maxFiles: Int = 2_048,
) {
    private val owned = Regex("[0-9a-f]{64}")
    private val entries = LinkedHashMap<File, Long>(128, 0.75f, true)
    private var directory: File? = null
    private var bytes = 0L

    @Synchronized
    fun access(file: File) {
        val parent = file.parentFile ?: return
        if (directory != parent) {
            entries.clear()
            bytes = 0L
            directory = parent
            parent.listFiles().orEmpty().filter {
                owned.matches(it.name) && Files.isRegularFile(it.toPath(), LinkOption.NOFOLLOW_LINKS)
            }.map { it to it.lastModified() }.sortedBy { it.second }.forEach { (entry, _) ->
                entries[entry] = entry.length()
                bytes += entries.getValue(entry)
            }
        }
        if (owned.matches(file.name) && Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS)) {
            val length = file.length()
            bytes += length - (entries.put(file, length) ?: 0L)
            if (System.currentTimeMillis() - file.lastModified() > 3_600_000L) file.setLastModified(System.currentTimeMillis())
        }
        val iterator = entries.iterator()
        while ((bytes > maxBytes || entries.size > maxFiles) && iterator.hasNext()) {
            val (old, size) = iterator.next()
            if (!old.exists() || old.delete()) {
                bytes -= size
                iterator.remove()
            }
        }
    }
}

internal class ArtworkLoader(
    private var maxDecodedBytes: Long = 128L * 1024 * 1024,
    private val cacheDirectory: () -> File?,
) {
    private companion object {
        const val MAX_DECODED_EDGE = 1_280
        val workers = Dispatchers.IO.limitedParallelism(4)
        val client: HttpClient by lazy {
            HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build()
        }
    }

    private val lock = Any()
    private val disk = ArtworkDiskBudget()
    private val memory = LinkedHashMap<String, ImageBitmap>(96, 0.75f, true)
    private val loading = mutableMapOf<String, CompletableDeferred<ImageBitmap?>>()
    private var decodedBytes = 0L

    fun cached(url: String): ImageBitmap? = synchronized(lock) { memory[url] }

    private val ImageBitmap.decodedSize: Long get() = width.toLong() * height * 4L

    private fun store(url: String, bitmap: ImageBitmap) = synchronized(lock) {
        if (bitmap.decodedSize > maxDecodedBytes) return@synchronized
        memory[url] = bitmap
        decodedBytes += bitmap.decodedSize
        trimCache()
    }

    internal fun setBudget(bytes: Long) = synchronized(lock) {
        maxDecodedBytes = bytes.coerceAtLeast(0L)
        trimCache()
    }

    private fun trimCache() {
        while (memory.size > 140 || decodedBytes > maxDecodedBytes) {
            decodedBytes -= memory.pollFirstEntry().value.decodedSize
        }
    }

    suspend fun load(url: String): ImageBitmap? {
        while (true) {
            currentCoroutineContext().ensureActive()
            val pending = CompletableDeferred<ImageBitmap?>()
            val existing = synchronized(lock) {
                memory[url]?.let { return it }
                loading.putIfAbsent(url, pending)
            }
            if (existing != null) {
                try {
                    return existing.await()
                } catch (cancelled: CancellationException) {
                    // The owner scrolled away. Only a still-visible card should retry.
                    currentCoroutineContext().ensureActive()
                    continue
                }
            }
            try {
                val bitmap = withContext(workers) { fetch(url) }
                if (bitmap != null) store(url, bitmap)
                pending.complete(bitmap)
                return bitmap
            } catch (failure: Throwable) {
                synchronized(lock) { loading.remove(url, pending) }
                pending.completeExceptionally(failure)
                throw failure
            } finally {
                synchronized(lock) { loading.remove(url, pending) }
            }
        }
    }

    private suspend fun fetch(url: String): ImageBitmap? {
        if (url.startsWith("file:", ignoreCase = true)) {
            val source = runCatching { File(URI.create(url)) }.getOrNull() ?: return null
            return readImage(source)
        }
        val file = cacheDirectory()?.let { File(it, keyFor(url)) }
        if (file != null) {
            disk.access(file)
            if (!Files.isSymbolicLink(file.toPath())) readImage(file)?.let { return it }
        }
        val bytes = download(url) ?: return null
        currentCoroutineContext().ensureActive()
        val bitmap = runCatching { decodeBounded(bytes, MAX_DECODED_EDGE) }.getOrNull() ?: return null
        // An invalid cache entry should recover, and an HTTP 200 error page must never be cached.
        currentCoroutineContext().ensureActive()
        if (file != null && cacheDirectory() == file.parentFile) writeDisk(file, bytes)
        return bitmap
    }

    private fun decodeBounded(bytes: ByteArray, maxEdge: Int): ImageBitmap? = SkiaImage.makeFromEncoded(bytes).use { image ->
        if (image.width.toLong() * image.height > 40_000_000L) return null
        val longest = maxOf(image.width, image.height)
        if (longest <= maxEdge) return image.toComposeImageBitmap()
        val scale = maxEdge.toDouble() / longest
        val targetWidth = (image.width * scale).toInt().coerceAtLeast(1)
        val targetHeight = (image.height * scale).toInt().coerceAtLeast(1)
        val info = org.jetbrains.skia.ImageInfo(
            targetWidth,
            targetHeight,
            org.jetbrains.skia.ColorType.BGRA_8888,
            org.jetbrains.skia.ColorAlphaType.PREMUL,
        )
        org.jetbrains.skia.Bitmap().use { target ->
            if (!target.allocPixels(info)) return null
            val pixels = target.peekPixels() ?: return null
            pixels.use {
                if (!image.scalePixels(it, org.jetbrains.skia.SamplingMode.LINEAR, true)) return null
            }
            SkiaImage.makeFromBitmap(target).use { it.toComposeImageBitmap() }
        }
    }

    private suspend fun download(url: String): ByteArray? = try {
        val request = HttpRequest.newBuilder(URI.create(url))
            .timeout(Duration.ofSeconds(30))
            .header("User-Agent", "AniLife/1.0")
            .header("Accept", "image/*")
            .GET()
            .build()
        val response = ResourceTracker.networkOpened(request.uri().host).use {
            runInterruptible { client.send(request) { ArtworkBody() } }
        }
        if (response.statusCode() in 200..299) response.body() else null
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (failure: Exception) {
        artworkLogger.debug { "Artwork unavailable: ${failure.javaClass.simpleName}" }
        null
    }

    private fun readImage(file: File): ImageBitmap? = runCatching {
        if (file.isFile && file.length() in 1L..MAX_ARTWORK_BYTES.toLong()) decodeBounded(file.readBytes(), MAX_DECODED_EDGE) else null
    }.getOrNull()

    private fun writeDisk(file: File, bytes: ByteArray) {
        runCatching {
            val temporary = Files.createTempFile(file.parentFile.toPath(), file.name, ".tmp")
            try {
                Files.write(temporary, bytes)
                try {
                    Files.move(temporary, file.toPath(), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
                } catch (_: AtomicMoveNotSupportedException) {
                    Files.move(temporary, file.toPath(), StandardCopyOption.REPLACE_EXISTING)
                }
                disk.access(file)
            } finally {
                Files.deleteIfExists(temporary)
            }
        }.onFailure { artworkLogger.debug { "Artwork disk cache unavailable: ${it.javaClass.simpleName}" } }
    }

    private fun keyFor(url: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(url.toByteArray(Charsets.UTF_8))
        return HexFormat.of().formatHex(digest)
    }
}

private sealed interface RemoteImageState {
    data object Loading : RemoteImageState
    data object Unavailable : RemoteImageState
    data class Ready(val bitmap: ImageBitmap) : RemoteImageState
}

 
@Composable
private fun rememberRemoteImage(url: String?): RemoteImageState {
    if (url.isNullOrBlank()) return RemoteImageState.Unavailable
    var state by remember(url) {
        mutableStateOf(RemoteImages.cached(url)?.let(RemoteImageState::Ready) ?: RemoteImageState.Loading)
    }
    LaunchedEffect(url) {
        if (state == RemoteImageState.Loading) {
            // Don't start requests for cards that briefly pass through a scrolling viewport.
            if (!url.startsWith("file:", ignoreCase = true)) delay(75)
            state = RemoteImages.load(url)?.let(RemoteImageState::Ready) ?: RemoteImageState.Unavailable
        }
    }
    return state
}

 
@Composable
fun RemoteImage(
    url: String?,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    placeholderColor: Color = AniLifeColors.CardHover,
    tint: Color? = null,
    ambientArtwork: Boolean = false,
    showMissingLabel: Boolean = true,
    fallbackUrl: String? = null,
) {
    val primary = rememberRemoteImage(url)
    val state = if (primary == RemoteImageState.Unavailable && !fallbackUrl.isNullOrBlank() && fallbackUrl != url) {
        rememberRemoteImage(fallbackUrl)
    } else primary
    if (ambientArtwork) ArtworkTintSource((state as? RemoteImageState.Ready)?.bitmap)
    Box(modifier.background(placeholderColor), contentAlignment = Alignment.Center) {
        when (state) {
            is RemoteImageState.Ready -> Image(
                bitmap = state.bitmap,
                contentDescription = contentDescription,
                modifier = Modifier.fillMaxSize(),
                contentScale = contentScale,
            )
            RemoteImageState.Loading -> Shimmer(Modifier.fillMaxSize())
            RemoteImageState.Unavailable -> if (showMissingLabel) Text(
                text = "No Artwork",
                color = AniLifeColors.MutedForeground.copy(alpha = 0.8f),
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
            )
        }
        if (tint != null) {
            Box(Modifier.fillMaxSize().background(tint))
        }
    }
}

