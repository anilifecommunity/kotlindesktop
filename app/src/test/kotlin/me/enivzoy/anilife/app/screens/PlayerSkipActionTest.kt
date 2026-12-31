package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalComposeUiApi::class)
class PlayerSkipActionTest {
    @Test
    fun skipLabelStaysBrightAndClickableWithAndWithoutTheControls() {
        for (controls in listOf(true, false)) for (video in listOf(Color.Black, Color.White)) {
            var clicks = 0
            val scene = ImageComposeScene(640, 360, Density(1f)) {
                Box(Modifier.fillMaxSize().background(video)) {
                    PlayerControlLayers(visible = controls, prompts = {
                        PlayerSkipAction("Skip Intro") { clicks++ }
                    }) {}
                }
            }
            try {
                scene.render(0L).use { frame ->
                    frame.toComposeImageBitmap().asSkiaBitmap().use { pixels ->
                        // Sample inside the pill, excluding the border and surrounding video.
                        var white = 0
                        var dark = 0
                        for (y in 185..203) for (x in 538..582) {
                            val channel = pixels.getColor(x, y) and 255
                            if (channel > 235) white++
                            if (channel < 80) dark++
                        }
                        assertTrue(white > 5 && dark > 300, "controls=$controls video=$video white=$white dark=$dark")
                    }
                }
                val center = Offset(560f, 194f)
                scene.sendPointerEvent(PointerEventType.Press, center)
                scene.sendPointerEvent(PointerEventType.Release, center)
                assertEquals(1, clicks)
            } finally {
                scene.close()
            }
        }
    }
}
