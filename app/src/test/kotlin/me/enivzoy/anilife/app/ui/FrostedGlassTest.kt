package me.enivzoy.anilife.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import me.enivzoy.anilife.app.ui.theme.AppearanceConfig
import me.enivzoy.anilife.app.ui.theme.LocalAppearance
import me.enivzoy.anilife.app.ui.theme.ThemeMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalComposeUiApi::class)
class FrostedGlassTest {
    @Test
    fun slidersChangeArtworkDiffusionAndVisibilityWithoutBlurringContent() {
        val config = mutableStateOf(
            AppearanceConfig(themeMode = ThemeMode.FROSTED_GLASS, glassBlurIntensity = 0.5f, glassTransparency = 0.25f),
        )
        val scene = ImageComposeScene(256, 96, Density(1f)) {
            CompositionLocalProvider(LocalAppearance provides config.value) {
                ArtworkBackdrop(
                    modifier = Modifier.fillMaxSize(),
                    source = {
                        Box(Modifier.fillMaxSize().background(Color.Blue))
                        Box(Modifier.size(128.dp, 96.dp).background(Color.Red))
                    },
                ) {
                    Box(Modifier.fillMaxSize().glassSurface()) {
                        Box(Modifier.offset(126.dp, 20.dp).size(4.dp).background(Color.Green))
                    }
                }
            }
        }
        fun sample(x: Int): Color {
            Snapshot.sendApplyNotifications()
            scene.render().close()
            return scene.render().use { image ->
                image.toComposeImageBitmap().asSkiaBitmap().use { bitmap ->
                    assertEquals(Color.Green.toArgb(), bitmap.getColor(126, 20))
                    Color(bitmap.getColor(x, 48))
                }
            }
        }
        try {
            val tinted = sample(60)
            config.value = config.value.copy(glassTransparency = 0.85f)
            val clear = sample(60)
            assertTrue(clear.red - clear.blue > tinted.red - tinted.blue + 0.10f, "Expected clearer artwork, got $clear after $tinted")
            val narrow = sample(110)
            config.value = config.value.copy(glassBlurIntensity = 2f)
            val diffuse = sample(110)
            assertTrue(diffuse.blue > narrow.blue + 0.05f, "Expected blue to spread across the red edge, got $diffuse after $narrow")
            assertEquals(diffuse, sample(110), "Static grain should stay still")
        } finally {
            scene.close()
        }
    }
}
