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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jetbrains.skia.Image as SkiaImage
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.MessageDigest
import java.util.HexFormat
import me.enivzoy.anilife.core.diagnostics.ResourceTracker
import java.time.Duration

 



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
    suspend fun load(url: String): ImageBitmap? = loader.load(url)
}

internal class ArtworkLoader(
    private val maxDecodedBytes: Long = 128L * 1024 * 1024,
    private val cacheDirectory: () -> File?,
) {
    private companion object {
        const val MAX_DECODED_EDGE = 1_280
        val client: HttpClient by lazy {
            HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build()
        }
    }

    private val lock = Any()
    private val memory = LinkedHashMap<String, ImageBitmap>(96, 0.75f, true)
    private val loading = mutableMapOf<String, CompletableDeferred<ImageBitmap?>>()
    private var decodedBytes = 0L

    fun cached(url: String): ImageBitmap? = synchronized(lock) { memory[url] }

    private val ImageBitmap.decodedSize: Long get() = width.toLong() * height * 4L

    private fun store(url: String, bitmap: ImageBitmap) = synchronized(lock) {
        if (bitmap.decodedSize > maxDecodedBytes) return@synchronized
        memory[url] = bitmap
        decodedBytes += bitmap.decodedSize
        while (memory.size > 140 || decodedBytes > maxDecodedBytes) {
            decodedBytes -= memory.pollFirstEntry().value.decodedSize
        }
    }

    suspend fun load(url: String): ImageBitmap? {
        cached(url)?.let { return it }
        return withContext(Dispatchers.IO) {
            val pending = CompletableDeferred<ImageBitmap?>()
            val existing = synchronized(lock) {
                memory[url]?.let { return@withContext it }
                loading.putIfAbsent(url, pending)
            }
            if (existing != null) return@withContext existing.await()
            try {
                val bitmap = fetch(url)
                if (bitmap != null) store(url, bitmap)
                pending.complete(bitmap)
                bitmap
            } catch (failure: Throwable) {
                pending.completeExceptionally(failure)
                throw failure
            } finally {
                synchronized(lock) { loading.remove(url) }
            }
        }
    }

    private fun fetch(url: String): ImageBitmap? {
        if (url.startsWith("file:", ignoreCase = true)) {
            val source = runCatching { File(URI.create(url)) }.getOrNull() ?: return null
            return readImage(source)
        }
        val file = cacheDirectory()?.let { File(it, keyFor(url)) }
        if (file != null) readImage(file)?.let { return it }
        val bytes = download(url) ?: return null
        val bitmap = runCatching { decodeBounded(bytes, MAX_DECODED_EDGE) }.getOrNull() ?: return null
        // An invalid cache entry should recover, and an HTTP 200 error page must never be cached.
        if (file != null) writeDisk(file, bytes)
        return bitmap
    }

    private fun decodeBounded(bytes: ByteArray, maxEdge: Int): ImageBitmap {
        val image = SkiaImage.makeFromEncoded(bytes)
        val longest = maxOf(image.width, image.height)
        if (longest <= maxEdge) return image.toComposeImageBitmap()
        val scale = maxEdge.toDouble() / longest
        val targetWidth = (image.width * scale).toInt().coerceAtLeast(1)
        val targetHeight = (image.height * scale).toInt().coerceAtLeast(1)
        val target = org.jetbrains.skia.Bitmap()
        val info = org.jetbrains.skia.ImageInfo(
            targetWidth,
            targetHeight,
            org.jetbrains.skia.ColorType.BGRA_8888,
            org.jetbrains.skia.ColorAlphaType.PREMUL,
        )
        if (!target.allocPixels(info)) return image.toComposeImageBitmap()
        val pixels = target.peekPixels() ?: return image.toComposeImageBitmap()
        return if (image.scalePixels(pixels, org.jetbrains.skia.SamplingMode.LINEAR, true)) {
            org.jetbrains.skia.Image.makeFromBitmap(target).toComposeImageBitmap()
        } else {
            image.toComposeImageBitmap()
        }
    }

    private fun download(url: String): ByteArray? = runCatching {
        val request = HttpRequest.newBuilder(URI.create(url))
            .timeout(Duration.ofSeconds(30))
            .header("User-Agent", "AniLife/1.0")
            .header("Accept", "image/*")
            .GET()
            .build()
        val response = ResourceTracker.networkOpened(request.uri().host).use {
            client.send(request, HttpResponse.BodyHandlers.ofByteArray())
        }
        if (response.statusCode() in 200..299) response.body() else null
    }.getOrNull()

    private fun readImage(file: File): ImageBitmap? = runCatching {
        if (file.isFile && file.length() > 0) decodeBounded(file.readBytes(), MAX_DECODED_EDGE) else null
    }.getOrNull()

    private fun writeDisk(file: File, bytes: ByteArray) {
        runCatching {
            val temporary = File(file.parentFile, "${file.name}.tmp")
            temporary.writeBytes(bytes)
            if (!temporary.renameTo(file)) {
                file.writeBytes(bytes)
                temporary.delete()
            }
        }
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
) {
    val state = rememberRemoteImage(url)
    Box(modifier.background(placeholderColor), contentAlignment = Alignment.Center) {
        when (state) {
            is RemoteImageState.Ready -> Image(
                bitmap = state.bitmap,
                contentDescription = contentDescription,
                modifier = Modifier.fillMaxSize(),
                contentScale = contentScale,
            )
            RemoteImageState.Loading -> Shimmer(Modifier.fillMaxSize())
            RemoteImageState.Unavailable -> Text(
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

