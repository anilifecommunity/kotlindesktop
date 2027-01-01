package me.enivzoy.anilife.app.ui

import androidx.compose.ui.geometry.Rect
import me.enivzoy.anilife.app.data.AppSettingsStore
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlin.test.assertFalse

class CoverPreviewTest {
    @Test
    fun portraitOpensOverItsCoverAndStaysInsideTheContentArea() {
        val viewport = Rect(90f, 30f, 1370f, 750f)
        for (poster in listOf(Rect(90f, 30f, 250f, 330f), Rect(1200f, 430f, 1360f, 730f))) {
            val preview = previewBounds(poster, viewport, 1f)
            assertEquals(9f / 16f, preview.width / preview.height, .001f)
            assertTrue(preview.width > poster.width && preview.height > poster.height)
            assertTrue(preview.left >= viewport.left && preview.right <= viewport.right)
            assertTrue(preview.top >= viewport.top && preview.bottom <= viewport.bottom)
            assertTrue(preview.contains(poster.center))
        }
    }

    @Test
    fun shortWindowClampsEvenAtHighDpi() {
        val viewport = Rect(0f, 0f, 800f, 300f)
        val preview = previewBounds(Rect(500f, 50f, 700f, 350f), viewport, 2f)
        assertEquals(viewport.height, preview.height)
        assertEquals(9f / 16f, preview.width / preview.height, .001f)
    }

    @Test
    fun onlyImmediateNeighboursMove() {
        val source = Rect(200f, 50f, 360f, 350f)
        fun shift(dx: Float, dy: Float) = neighbourShift(source, source.translate(dx, dy), 1f)
        assertEquals(-12f, shift(-176f, 0f))
        assertEquals(12f, shift(176f, 0f))
        assertEquals(0f, shift(0f, 0f))
        assertEquals(0f, shift(352f, 0f))
        assertEquals(0f, shift(176f, 320f))
    }

    @Test
    fun enabledByDefaultAndOptOutSurvivesRestart(@TempDir dir: File) {
        val file = File(dir, "preferences.properties")
        file.writeText("performanceMode=false\n")
        val store = AppSettingsStore(file)
        assertTrue(store.settings.value.coverPreviews)
        store.update { it.copy(coverPreviews = false) }
        assertFalse(AppSettingsStore(file).settings.value.coverPreviews)
    }
}
