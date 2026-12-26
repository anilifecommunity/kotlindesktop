package me.enivzoy.anilife.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.Density
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue
import me.enivzoy.anilife.app.ui.theme.GlassStyle

@OptIn(ExperimentalComposeUiApi::class)
class AuroraWallpaperTest {
    @Test
    fun monoStaysNeutralAcrossStylesAndPhases() {
        val mono = ThemeCss.colorPresets.single { it.name == "Mono" }.colors
        fun color(key: String) = ThemeCss.color(checkNotNull(ThemeCss.resolved(mono, key)))
        for (style in GlassStyle.entries) {
            val phase = mutableFloatStateOf(0f)
            val scene = ImageComposeScene(240, 140, Density(1f)) {
                Box(Modifier.fillMaxSize().aurora(color("background"), color("primary"), color("secondary"), style) {
                    phase.floatValue
                })
            }
            fun sample(): List<Int> {
                Snapshot.sendApplyNotifications()
                return scene.render().use { image ->
                    image.toComposeImageBitmap().asSkiaBitmap().use { bitmap ->
                        buildList {
                            for (y in 5 until 140 step 10) for (x in 5 until 240 step 10) {
                                val rgb = bitmap.getColor(x, y)
                                val r = rgb shr 16 and 255
                                val g = rgb shr 8 and 255
                                val b = rgb and 255
                                assertTrue(maxOf(r,g,b) - minOf(r,g,b) <= 1, "Colored cast in $style at $x, $y")
                                add(rgb)
                            }
                        }
                    }
                }
            }
            try {
                val initial = sample()
                assertTrue(initial.distinct().size > 5)
                assertEquals(initial, sample())
                phase.floatValue = .25f
                assertNotEquals(initial, sample())
            } finally {
                scene.close()
            }
        }
    }

    @Test
    fun customWarmPaletteHasNoCoolGlow() {
        val scene = ImageComposeScene(200, 100, Density(1f)) {
            Box(Modifier.fillMaxSize().aurora(Color.Black, Color.Red, Color.Red, GlassStyle.LIQUID) { 0f })
        }
        try {
            scene.render().use { image ->
                image.toComposeImageBitmap().asSkiaBitmap().use { bitmap ->
                    for ((x, y) in listOf(32 to 5, 160 to 80, 50 to 40)) {
                        val rgb = bitmap.getColor(x, y)
                        assertTrue((rgb shr 16 and 255) > 0)
                        assertEquals(0, rgb and 65535)
                    }
                }
            }
        } finally {
            scene.close()
        }
    }
}
