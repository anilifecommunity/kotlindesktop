package me.enivzoy.anilife.app.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import me.enivzoy.anilife.app.data.BackgroundMode
import me.enivzoy.anilife.app.ui.theme.LocalAppearance
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.Paint
import org.jetbrains.skia.Surface
import org.jetbrains.skia.Image as SkiaImage
import java.io.File
import javax.imageio.ImageIO
import javax.imageio.stream.FileImageInputStream

private const val MAX_IMAGE_BYTES = 32L * 1024 * 1024
private const val MAX_EDGE = 1920
private val wallpaperWorker = Mutex()

/** Read dimensions before allocating pixels. A 4K photo never needs a full 4K raster in memory. */
internal fun decodeWallpaper(file: File): ImageBitmap {
    require(file.isFile && file.length() in 1..MAX_IMAGE_BYTES)
    return FileImageInputStream(file).use { input ->
        val reader = ImageIO.getImageReaders(input).asSequence().firstOrNull() ?: error("Unsupported image")
        try {
            require(reader.formatName.lowercase() in setOf("png", "jpeg", "jpg"))
            reader.setInput(input, true, true)
            val width = reader.getWidth(0)
            val height = reader.getHeight(0)
            require(width in 1..16384 && height in 1..16384 && width.toLong() * height <= 48_000_000L)
            val step = (maxOf(width, height) + MAX_EDGE - 1) / MAX_EDGE
            val params = reader.defaultReadParam.apply { setSourceSubsampling(step, step, 0, 0) }
            val bitmap = reader.read(0, params)
            try {
                bitmap.toComposeImageBitmap()
            } finally {
                bitmap.flush()
            }
        } finally {
            reader.dispose()
        }
    }
}

// Blur once per settled slider change, not on every frame or once per theme preview.
internal fun blurWallpaper(bitmap: ImageBitmap, blur: Float): ImageBitmap {
    if (blur <= 0f) return bitmap
    val sigma = blur.coerceAtMost(32f) * maxOf(bitmap.width, bitmap.height) / MAX_EDGE
    return Surface.makeRasterN32Premul(bitmap.width, bitmap.height).use { target ->
        SkiaImage.makeFromBitmap(bitmap.asSkiaBitmap()).use { source ->
            ImageFilter.makeBlur(sigma, sigma, FilterTileMode.CLAMP).use { filter ->
                Paint().use { paint ->
                    paint.imageFilter = filter
                    target.canvas.drawImage(source, 0f, 0f, paint)
                }
            }
        }
        target.makeImageSnapshot().use { it.toComposeImageBitmap() }
    }
}

internal class WallpaperState {
    var photo by mutableStateOf<LoadState<ImageBitmap>>(LoadState.Loading)
    var revision by mutableIntStateOf(0)
    val sources = mutableStateListOf<ArtworkTone>()
}

internal class ArtworkTone {
    var color by mutableStateOf<Color?>(null)
}

internal val LocalWallpaper = staticCompositionLocalOf<WallpaperState?> { null }

@Composable
internal fun WallpaperHost(content: @Composable () -> Unit) {
    val appearance = LocalAppearance.current
    val path = appearance.wallpaperPath.takeIf { appearance.backgroundMode == BackgroundMode.IMAGE && it.isNotBlank() }
    val session = remember { WallpaperState() }
    if (path != null) {
        var original by remember(path, session.revision) { mutableStateOf<ImageBitmap?>(null) }
        LaunchedEffect(path, session.revision) {
            session.photo = LoadState.Loading
            val result = loadState {
                withContext(Dispatchers.IO) { wallpaperWorker.withLock { decodeWallpaper(File(path)) } }
            }
            if (result is LoadState.Ready) original = result.value else session.photo = result
        }
        original?.let { image ->
            val radius = appearance.wallpaperBlur
            LaunchedEffect(image, radius) {
                if (session.photo is LoadState.Ready) delay(130)
                session.photo = loadState {
                    withContext(Dispatchers.Default) { wallpaperWorker.withLock { blurWallpaper(image, radius) } }
                }
            }
        }
        DisposableEffect(path) { onDispose { session.photo = LoadState.Loading } }
    }
    CompositionLocalProvider(LocalWallpaper provides session, content = content)
}

@Composable
internal fun ImageWallpaper() {
    val base = AniLifeColors.Background
    Box(Modifier.fillMaxSize().background(base)) {
        val photo = LocalWallpaper.current?.photo
        if (photo is LoadState.Ready) {
            Image(photo.value, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            // Shade toward the theme background, keeping dark text legible on light palettes too.
            val shade = if (base.luminance() < .5f) Color.Black else base
            Box(Modifier.fillMaxSize().background(shade.copy(alpha = LocalAppearance.current.wallpaperDim)))
        }
    }
}

/** Sample the already displayed raster. Never issue a second request for a background color. */
internal fun artworkTone(bitmap: ImageBitmap): Color? {
    val pixels = bitmap.asSkiaBitmap() // borrowed from the image cache
    val counts = IntArray(512)
    val reds = IntArray(512)
    val greens = IntArray(512)
    val blues = IntArray(512)
    val cols = minOf(bitmap.width, 32)
    val rows = minOf(bitmap.height, 24)
    for (y in 0 until rows) for (x in 0 until cols) {
        val pixel = pixels.getColor((2 * x + 1) * bitmap.width / (2 * cols), (2 * y + 1) * bitmap.height / (2 * rows))
        if ((pixel ushr 24) < 192) continue
        val red = pixel ushr 16 and 255
        val green = pixel ushr 8 and 255
        val blue = pixel and 255
        val high = maxOf(red, green, blue)
        if (high < 40 || high - minOf(red, green, blue) < 20) continue
        val bucket = (red shr 5) * 64 + (green shr 5) * 8 + (blue shr 5)
        counts[bucket]++
        reds[bucket] += red
        greens[bucket] += green
        blues[bucket] += blue
    }
    val bucket = counts.indices.maxBy { counts[it] }
    val n = counts[bucket]
    if (n == 0) return null
    return Color(reds[bucket] / n, greens[bucket] / n, blues[bucket] / n)
}

@Composable
internal fun ArtworkTintSource(bitmap: ImageBitmap?) {
    val appearance = LocalAppearance.current
    if (!appearance.adaptiveArtwork || appearance.backgroundMode !in listOf(BackgroundMode.AURORA, BackgroundMode.STILL)) return
    val session = LocalWallpaper.current ?: return
    val tone = remember { ArtworkTone() }
    // AnimatedContent can keep both routes alive. An outgoing banner must never replace a newer one.
    DisposableEffect(session, tone) {
        session.sources.add(tone)
        onDispose { session.sources.remove(tone) }
    }
    LaunchedEffect(bitmap) {
        if (bitmap != null) tone.color = withContext(Dispatchers.Default) { artworkTone(bitmap) }
    }
}

@Composable
internal fun artworkPrimary(primary: Color): Color {
    val tone = LocalWallpaper.current?.sources?.lastOrNull()?.color ?: return primary
    return lerp(primary, tone, .80f)
}
