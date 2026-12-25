package me.enivzoy.anilife.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalComposeUiApi::class)
class EdgeOutlineTest {
    @Test
    fun posterAndPanelOutlinesDoNotPaintOverContent() {
        for ((width, height, panel) in listOf(Triple(160, 240, false), Triple(1542, 920, true))) {
            val radius = if (panel) 18 else 8
            val scene = ImageComposeScene(width, height, Density(1f)) {
                Box(Modifier.fillMaxSize().background(Color.Black)
                    .edgeOutline(if (panel) 1.dp else 2.dp, radius.dp, Color.White, topOnly = panel))
            }
            try {
                scene.render().use { image ->
                    image.toComposeImageBitmap().asSkiaBitmap().use { bitmap ->
                        assertEquals(Color.White.toArgb(), bitmap.getColor(width / 2, 0))
                        assertEquals(Color.White.toArgb(), bitmap.getColor(0, height / 2))
                        for (y in radius until height - radius step 7) {
                            for (x in radius until width - radius step 13) {
                                assertEquals(Color.Black.toArgb(), bitmap.getColor(x, y))
                            }
                        }
                    }
                }
            } finally {
                scene.close()
            }
        }
    }
}
