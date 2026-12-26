package me.enivzoy.anilife.app.player

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.Density
import java.nio.ByteOrder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CinemaBarsTest {
    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun extendsOppositeEdgesIntoTheBarsWithoutTintingTheVideo() {
        val red = 0xffff0000.toInt()
        val blue = 0xff0000ff.toInt()
        for (sides in listOf(false, true)) {
            val width = if (sides) 16 else 32
            val height = if (sides) 32 else 16
            VideoFrames(width, height).use { frames ->
                frames.render { bytes ->
                    val pixels = bytes.order(ByteOrder.LITTLE_ENDIAN).asIntBuffer()
                    repeat(height) { row ->
                        repeat(width) { column ->
                            val near = if (sides) column < width / 2 else row < height / 2
                            pixels.put(if (near) red else blue)
                        }
                    }
                    true
                }
                val scene = ImageComposeScene(64, 64, Density(1f)) {
                    VideoCanvas(frames, Modifier.fillMaxSize(), cinema = true)
                }
                try {
                    scene.render(0L).use { image ->
                        image.toComposeImageBitmap().asSkiaBitmap().use { bitmap ->
                            fun color(at: Int) = if (sides) bitmap.getColor(at, 32) else bitmap.getColor(32, at)
                            assertEquals(red, color(17))
                            assertEquals(blue, color(46))
                            assertTrue(color(12) ushr 24 > color(2) ushr 24)
                            assertTrue(color(51) ushr 24 > color(61) ushr 24)
                            assertEquals(0, color(12) and 0x00ffff)
                            assertEquals(0, color(51) and 0xffff00)
                        }
                    }
                } finally {
                    scene.close()
                }
            }
        }
    }
}
