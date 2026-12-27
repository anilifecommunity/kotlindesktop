package me.enivzoy.anilife.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import me.enivzoy.anilife.app.ui.theme.AppearanceConfig
import me.enivzoy.anilife.app.ui.theme.LocalAppearance
import me.enivzoy.anilife.app.ui.theme.ThemeMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalComposeUiApi::class)
class LiquidGlassTest {
    @Test
    fun reflectionFollowsThePointerFadesOutAndPreservesClicks() {
        val liquid = AppearanceConfig(themeMode = ThemeMode.LIQUID_GLASS)
        val appearance = mutableStateOf(liquid)
        val enabled = mutableStateOf(true)
        var clicks = 0
        val scene = ImageComposeScene(180, 60, Density(1f)) {
            CompositionLocalProvider(LocalAppearance provides appearance.value) {
                Box(Modifier.fillMaxSize().background(Color.Black)) {
                    Box(
                        Modifier.offset(10.dp, 10.dp).size(160.dp, 40.dp)
                            .liquidGlint(CircleShape, enabled.value)
                            .clickable(enabled = enabled.value) { clicks++ },
                    )
                }
            }
        }
        var frame = 0L
        fun sample(frames: Int): Pair<Int, Int> {
            repeat(frames - 1) {
                Snapshot.sendApplyNotifications()
                scene.render(++frame * 16_666_667L).close()
            }
            Snapshot.sendApplyNotifications()
            return scene.render(++frame * 16_666_667L).use { image ->
                image.toComposeImageBitmap().asSkiaBitmap().use { bitmap ->
                    (bitmap.getColor(36, 10) and 255) to (bitmap.getColor(144, 10) and 255)
                }
            }
        }
        val left = Offset(36f, 15f)
        val right = Offset(144f, 15f)
        fun move(point: Offset) = scene.sendPointerEvent(PointerEventType.Move, point)
        try {
            val idle = sample(3)
            move(left)
            val entering = sample(4)
            val lit = sample(22)
            assertTrue(entering.first in 1 until lit.first && lit.first > 100 && lit.second == 0)
            move(right)
            val moved = sample(24)
            assertTrue(moved.second > 100 && moved.first == 0)
            scene.sendPointerEvent(PointerEventType.Press, right)
            scene.sendPointerEvent(PointerEventType.Release, right)
            assertEquals(1, clicks)
            move(Offset.Zero)
            assertTrue(sample(4).second in 1 until moved.second)
            assertEquals(idle, sample(30))
            move(left)
            sample(12)
            scene.sendPointerEvent(PointerEventType.Press, left)
            move(Offset.Zero)
            scene.sendPointerEvent(PointerEventType.Release, Offset.Zero)
            assertEquals(idle, sample(32))
            assertEquals(1, clicks)
            for (config in listOf(
                liquid.copy(reducedMotion = true),
                liquid.copy(performanceMode = true),
                liquid.copy(glassHighlightIntensity = 0f),
                liquid.copy(themeMode = ThemeMode.FROSTED_GLASS),
                liquid.copy(themeMode = ThemeMode.DEFAULT),
            )) {
                appearance.value = config
                sample(3)
                move(left)
                assertEquals(idle, sample(16))
                move(Offset.Zero)
            }
            appearance.value = liquid
            enabled.value = false
            sample(3)
            move(left)
            assertEquals(idle, sample(16))
        } finally {
            scene.close()
        }
    }

    @Test
    fun selectionStretchesInTransitAndSettlesOnNestedTarget() {
        val selected = mutableStateOf(false)
        val reduced = mutableStateOf(false)
        val scene = ImageComposeScene(64, 160, Density(1f)) {
            val config = AppearanceConfig(themeMode = ThemeMode.LIQUID_GLASS, reducedMotion = reduced.value)
            CompositionLocalProvider(LocalAppearance provides config) {
                GlassSelectionColumn(Modifier.fillMaxSize(), lensHeight = 40.dp, lensWidth = 40.dp) {
                    Box(Modifier.size(40.dp).then(if (!selected.value) Modifier.glassAnchor() else Modifier))
                    Box(Modifier.size(40.dp, 80.dp))
                    Box {
                        Box(Modifier.size(40.dp).then(if (selected.value) Modifier.glassAnchor() else Modifier))
                    }
                }
            }
        }
        fun lens(frame: Int): List<Int> {
            Snapshot.sendApplyNotifications()
            return scene.render(frame * 16_666_667L).use { image ->
                image.toComposeImageBitmap().asSkiaBitmap().use { bitmap ->
                    (0 until 160).filter { y -> bitmap.getColor(32, y) != 0 }
                }
            }
        }
        try {
            repeat(4) { lens(it) }
            assertEquals(0, lens(4).first())
            selected.value = true
            val moving = (5..25).map(::lens)
            assertTrue(moving.any { it.size > 44 && it.first() in 1..100 }, "Expected a moving, elongated lens")
            assertEquals(120, lens(60).first())
            reduced.value = true
            selected.value = false
            repeat(3) { lens(61 + it) }
            assertEquals(0, lens(64).first())
        } finally {
            scene.close()
        }
    }

    @Test
    fun smallLensBendsArtworkAndLeavesForegroundSharp() {
        val stripe = mutableStateOf(Color.Red)
        val appearance = AppearanceConfig(
            themeMode = ThemeMode.LIQUID_GLASS,
            glassHighlightIntensity = 0f,
            glassBlurIntensity = 0.5f,
            reducedMotion = true,
        )
        val scene = ImageComposeScene(112, 64, Density(1f)) {
            CompositionLocalProvider(LocalAppearance provides appearance) {
                GlassBackdrop(
                    modifier = Modifier.fillMaxSize(),
                    source = {
                        Box(Modifier.fillMaxSize().background(Color.Black))
                        Box(Modifier.offset(23.dp).size(10.dp, 64.dp).background(stripe.value))
                    },
                ) {
                    Box(Modifier.offset(16.dp, 12.dp).size(80.dp, 40.dp).glassSurface(CircleShape)) {
                        Box(Modifier.offset(38.dp, 18.dp).size(4.dp).background(Color.Green))
                    }
                }
            }
        }
        try {
            scene.render(0L).close()
            for (color in listOf(Color.Red, Color.Blue)) {
                stripe.value = color
                Snapshot.sendApplyNotifications()
                scene.render().use { image ->
                    image.toComposeImageBitmap().asSkiaBitmap().use { bitmap ->
                        // x=18 is five pixels outside the stripe, well beyond the blur sigma.
                        val edge = Color(bitmap.getColor(18, 32))
                        val middle = Color(bitmap.getColor(43, 32))
                        val shift = if (color == Color.Red) edge.red - middle.red else edge.blue - middle.blue
                        assertTrue(shift > 0.25f, "Expected $color refracted at the edge, got $edge vs $middle")
                        assertEquals(Color.Green.toArgb(), bitmap.getColor(54, 30))
                        assertEquals(Color.Black.toArgb(), bitmap.getColor(16, 12))
                    }
                }
            }
        } finally {
            scene.close()
        }
    }
}
