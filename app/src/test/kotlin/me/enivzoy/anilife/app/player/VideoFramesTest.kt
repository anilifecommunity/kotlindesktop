package me.enivzoy.anilife.app.player

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.Density
import com.sun.jna.Native
import com.sun.jna.Pointer
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class VideoFramesTest {
    private fun paint(buffer: ByteBuffer, color: Int) {
        val pixels = buffer.order(ByteOrder.LITTLE_ENDIAN).asIntBuffer()
        while (pixels.hasRemaining()) pixels.put(color)
    }

    @Test
    fun swapsOnlyCompleteFramesAndReusesTwoBuffers() {
        val frames = VideoFrames(32, 16)
        val addresses = mutableSetOf<Long>()
        frames.use {
            assertNull(frames.snapshot())
            frames.render { paint(it, RED); true }
            val first = checkNotNull(frames.snapshot()).asSkiaBitmap()
            first.use {
                assertFalse(frames.render { paint(it, BLUE); false })
                frames.withFrame { assertEquals(RED, it.asSkiaBitmap().getColor(0, 0)) }
                repeat(40) { index ->
                    val color = if (index % 2 == 0) BLUE else RED
                    assertTrue(frames.render { buffer ->
                        addresses += Pointer.nativeValue(Native.getDirectBufferPointer(buffer))
                        paint(buffer, color)
                        true
                    })
                    frames.withFrame { assertEquals(color, it.asSkiaBitmap().getColor(31, 15)) }
                    assertEquals(RED, first.getColor(0, 0))
                }
            }
            assertEquals(2, addresses.size)
        }
        frames.close()
        assertFalse(frames.hasFrame)
        assertFalse(frames.render { error("Renderer called after close") })
    }

    @OptIn(ExperimentalComposeUiApi::class)
    @Test
    fun drawPassUpdatesWithoutRecomposingAndPreservesFit() {
        VideoFrames(32, 16).use { frames ->
            var compositions = 0
            val scene = ImageComposeScene(64, 64, Density(1f)) {
                compositions++
                VideoCanvas(frames, Modifier.fillMaxSize())
            }
            try {
                listOf(RED, BLUE, RED).forEachIndexed { index, color ->
                    frames.render { paint(it, color); true }
                    androidx.compose.runtime.snapshots.Snapshot.sendApplyNotifications()
                    scene.render(index * 40_000_000L).use { image ->
                        image.toComposeImageBitmap().asSkiaBitmap().use { bitmap ->
                            assertEquals(color, bitmap.getColor(32, 32))
                            assertEquals(0, bitmap.getColor(32, 5))
                        }
                    }
                }
                assertEquals(1, compositions)
            } finally {
                scene.close()
            }
        }
    }

    companion object {
        private const val RED = -65536
        private const val BLUE = -16776961
    }
}
