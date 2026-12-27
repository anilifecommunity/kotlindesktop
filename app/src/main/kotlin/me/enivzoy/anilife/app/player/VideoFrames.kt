package me.enivzoy.anilife.app.player

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.sun.jna.Pointer
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ColorType
import org.jetbrains.skia.Image
import org.jetbrains.skia.ImageInfo
import java.nio.ByteBuffer
import kotlin.math.roundToInt

/**
 * The render worker writes only to the back bitmap. Drawing records the front bitmap under
 * the swap lock, then Skia owns its recorded image. Never retain the borrowed bitmap.
 */
internal class VideoFrames(width: Int, height: Int) : AutoCloseable {
    private val info = ImageInfo(width, height, ColorType.BGRA_8888, ColorAlphaType.OPAQUE)
    private val swap = Any()
    private var front: Slot? = null
    private var back: Slot? = null
    private var closed = false
    private var generation by mutableIntStateOf(0)
    var hasFrame by mutableStateOf(false)
        private set

    private class Slot(info: ImageInfo) {
        val bitmap = Bitmap().apply { check(allocPixels(info, info.width * 4)) }
        val image = bitmap.asComposeImageBitmap()
        // The Bitmap owns this memory until close. Its allocation and stride never change.
        val bytes = checkNotNull(bitmap.peekPixels()).use { pixels ->
            check(pixels.rowBytes == info.width * 4 && pixels.addr != 0L)
            Pointer(pixels.addr).getByteBuffer(0, pixels.computeByteSize().toLong())
        }
    }

    @Synchronized
    fun render(paint: (ByteBuffer) -> Boolean): Boolean {
        if (closed) return false
        val slot = back ?: Slot(info).also { back = it }
        if (!paint(slot.bytes.clear())) return false
        slot.bitmap.notifyPixelsChanged()
        synchronized(swap) {
            back = front
            front = slot
            hasFrame = true
            generation++
        }
        return true
    }

    fun withFrame(draw: (ImageBitmap) -> Unit) {
        synchronized(swap) {
            // Reading here invalidates only the draw pass when a new frame arrives.
            generation
            front?.let { draw(it.image) }
        }
    }

    fun snapshot(): ImageBitmap? {
        var result: ImageBitmap? = null
        withFrame { frame ->
            Image.makeFromBitmap(frame.asSkiaBitmap()).use { result = it.toComposeImageBitmap() }
        }
        return result
    }

    @Synchronized
    override fun close() {
        if (closed) return
        closed = true
        synchronized(swap) {
            front?.bitmap?.close()
            back?.bitmap?.close()
            front = null
            back = null
            hasFrame = false
            generation++
        }
    }
}

@Composable
internal fun VideoCanvas(frames: VideoFrames, modifier: Modifier, cinema: Boolean = false) {
    val bars = if (cinema) remember(frames) { CinemaBars() } else null
    Canvas(modifier) {
        frames.withFrame { image ->
            val scale = minOf(size.width / image.width, size.height / image.height)
            val width = (image.width * scale).roundToInt()
            val height = (image.height * scale).roundToInt()
            if (width > 0 && height > 0) {
                val offset = IntOffset((size.width.toInt() - width) / 2, (size.height.toInt() - height) / 2)
                if (bars != null && (offset.x > 0 || offset.y > 0)) {
                    bars.draw(this, image, offset)
                }
                drawImage(
                    image,
                    dstOffset = offset,
                    dstSize = IntSize(width, height),
                )
            }
        }
    }
}
