package me.enivzoy.anilife.app.screens

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.ui.AniLifeTheme
import me.enivzoy.anilife.app.ui.GlassHost
import me.enivzoy.anilife.core.model.AiringEntry
import me.enivzoy.anilife.core.model.AnimeCard
import java.time.LocalDate
import java.time.ZoneOffset
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalComposeUiApi::class)
class ProfileScheduleLayoutTest {
    @Test
    fun heatmapHitTestingTracksWeekdayOffsetAcrossResizes() {
        for (padding in 0..6) {
            val weeks = (210 + padding + 6) / 7
            for (size in listOf(IntSize(567, 119), IntSize(1310, 203))) {
                for (day in 0 until 210) {
                    val cell = day + padding
                    val center = Offset((cell / 7 + 0.5f) * size.width / weeks, (cell % 7 + 0.5f) * size.height / 7)
                    assertEquals(day, activityCellIndex(center, size, weeks, padding))
                }
                assertEquals(-1, activityCellIndex(Offset(size.width.toFloat(), 0f), size, weeks, padding))
            }
        }
        assertEquals(-1, activityCellIndex(Offset.Zero, IntSize.Zero, 30, 0))
    }

    @Test
    fun profileTabsStayClickableWithEitherGlassRenderer() {
        for (mode in listOf("LIQUID_GLASS", "FROSTED_GLASS")) {
            val clicks = mutableListOf<Int>()
            val scene = ImageComposeScene(720, 64, Density(1f)) {
                AniLifeTheme(AppSettings(themeMode = mode)) {
                    GlassHost { TabPills(0) { clicks.add(it) } }
                }
            }
            try {
                repeat(3) { scene.render().close() }
                scene.click(360f, 25f)
                scene.click(600f, 25f)
                assertEquals(listOf(1, 2), clicks)
            } finally {
                scene.close()
            }
        }
    }

    @Test
    fun singleAiringUsesWholeRowAndSimultaneousAiringsStayDistinct() {
        assertEquals(1, scheduleColumnCount(460.dp))
        assertEquals(2, scheduleColumnCount(900.dp))
        assertEquals(3, scheduleColumnCount(1390.dp))
        val date = LocalDate.of(2026, 12, 25)
        val now = date.atTime(12, 0).toEpochSecond(ZoneOffset.UTC)
        val entries = listOf(1L, 2L, 3L).map { id ->
            AiringEntry(now + if (id == 1L) 60 else 3600, 1, AnimeCard(id, "Episode $id"))
        }
        val opened = mutableListOf<Long>()
        val scene = ImageComposeScene(1280, 800, Density(1f)) {
            AniLifeTheme(AppSettings()) {
                ScheduleContent(
                    entries, setOf(1L, 2L, 3L), emptySet(), date, date, date, ZoneOffset.UTC, now,
                    false, null, {}, false, null, true, false, {}, {}, { opened.add(it) },
                )
            }
        }
        try {
            repeat(4) { scene.render().close() }
            scene.click(790f, 290f)
            scene.click(250f, 435f)
            scene.click(790f, 435f)
            assertEquals(listOf(1L, 2L, 3L), opened)
        } finally {
            scene.close()
        }
    }

    private fun ImageComposeScene.click(x: Float, y: Float) {
        sendPointerEvent(PointerEventType.Press, Offset(x, y))
        sendPointerEvent(PointerEventType.Release, Offset(x, y))
    }
}
