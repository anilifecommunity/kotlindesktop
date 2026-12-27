package me.enivzoy.anilife.app.ui

import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import java.awt.image.BufferedImage
import java.nio.file.Files
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class WallpaperTest {
    @Test
    fun readsLargeImagesAtBoundedSizeAndRejectsInvalidFiles() {
        val file = Files.createTempFile("wallpaper", ".png").toFile()
        try {
            for (format in listOf("jpeg", "png")) {
                val source = BufferedImage(4096, 96, BufferedImage.TYPE_INT_RGB)
                assertTrue(ImageIO.write(source, format, file))
                val decoded = decodeWallpaper(file)
                assertTrue(decoded.width in 1..1920)
                assertEquals(32, decoded.height)
                decoded.asSkiaBitmap().close()
            }
            file.writeText("not an image")
            assertFailsWith<IllegalStateException> { decodeWallpaper(file) }
            file.writeBytes(byteArrayOf())
            assertFailsWith<IllegalArgumentException> { decodeWallpaper(file) }
        } finally {
            file.delete()
        }
    }

    @Test
    fun blurMixesAdjacentPixelsAndZeroKeepsOriginal() {
        val source = BufferedImage(960, 64, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until source.height) for (x in 480 until source.width) source.setRGB(x, y, 0xffffff)
        val bitmap = source.toComposeImageBitmap()
        try {
            assertSame(bitmap, blurWallpaper(bitmap, 0f))
            blurWallpaper(bitmap, 16f).asSkiaBitmap().use { blurred ->
                assertEquals(960, blurred.width)
                assertEquals(64, blurred.height)
                assertTrue(blurred.getColor(479, 32) and 255 in 1..254)
                assertEquals(255, blurred.getColor(959, 32) and 255)
            }
            assertEquals(0, bitmap.asSkiaBitmap().getColor(479, 32) and 255)
        } finally {
            bitmap.asSkiaBitmap().close()
        }
    }

    @Test
    fun transparentAndGrayImagesRetainThemeAndDominantToneOutweighsSmallAccent() {
        val image = BufferedImage(32, 24, BufferedImage.TYPE_INT_ARGB)
        fun sample() = image.toComposeImageBitmap().let { bitmap ->
            try { artworkTone(bitmap) } finally { bitmap.asSkiaBitmap().close() }
        }
        assertNull(sample())
        for (y in 0 until 24) for (x in 0 until 32) image.setRGB(x, y, 0xffa0a0a0.toInt())
        assertNull(sample())
        for (y in 0 until 24) for (x in 0 until 32) {
            image.setRGB(x, y, if (x < 28) 0xff3571ce.toInt() else 0xffff0000.toInt())
        }
        val tone = assertNotNull(sample())
        assertTrue(tone.blue > tone.green && tone.green > tone.red)
    }
}
