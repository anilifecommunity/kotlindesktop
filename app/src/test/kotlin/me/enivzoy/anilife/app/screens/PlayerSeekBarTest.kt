package me.enivzoy.anilife.app.screens

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.snapshots.Snapshot
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.unit.Density
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import me.enivzoy.anilife.app.data.AppSettings

@OptIn(ExperimentalComposeUiApi::class)
class PlayerSeekBarTest {
    @OptIn(androidx.compose.ui.test.ExperimentalTestApi::class)
    @Test
    fun pausingDuringPreloadAllowsOneCompletedRetry() = androidx.compose.ui.test.runDesktopComposeUiTest(320, 180) {
        val due = mutableStateOf(true)
        val calls = mutableListOf<Double>()
        setContent {
            NextEpisodePreloadEffect(due.value, 2.0, "current") { episode ->
                calls += episode
                if (calls.size == 1) kotlinx.coroutines.awaitCancellation()
            }
        }
        mainClock.advanceTimeBy(1_000)
        runOnIdle { assertEquals(listOf(2.0), calls) }
        repeat(2) {
            runOnIdle { due.value = false }
            waitForIdle()
            runOnIdle { due.value = true }
            mainClock.advanceTimeBy(1_000)
            runOnIdle { assertEquals(listOf(2.0, 2.0), calls) }
        }
    }

    @Test
    fun theWholeBarSeeksBeyondTheBufferAndCommitsOnlyOnRelease() {
        val seeks = mutableListOf<Double>()
        var scrub: Double? = null
        val duration = mutableStateOf(1200.0)
        val scene = ImageComposeScene(412, 48, Density(1f)) {
            PlayerSeekBar(10.0, duration.value, { seeks += it }, bufferedSeconds = 20.0, onScrubChange = { scrub = it })
        }
        fun send(type: PointerEventType, x: Float, y: Float = 33f) = scene.sendPointerEvent(type, Offset(x, y))
        try {
            scene.render(0).close()
            for (x in listOf(1f, 206f, 406f, 411f)) {
                send(PointerEventType.Press, x)
                send(PointerEventType.Release, x)
            }
            assertEquals(listOf(0.0, 600.0, 1200.0, 1200.0), seeks)
            send(PointerEventType.Press, 6f, 8f)
            send(PointerEventType.Move, 306f)
            assertEquals(900.0, scrub)
            assertEquals(4, seeks.size)
            // mpv can refine its duration during a drag. The gesture must survive.
            duration.value = 1240.0
            Snapshot.sendApplyNotifications()
            scene.render(100_000_000L).close()
            send(PointerEventType.Release, 306f)
            assertEquals(930.0, seeks.last())
            assertEquals(5, seeks.size)
            assertNull(scrub)
            send(PointerEventType.Press, 306f)
            send(PointerEventType.Move, -25f)
            send(PointerEventType.Release, -25f)
            assertEquals(0.0, seeks.last())
            assertEquals(6, seeks.size)
        } finally {
            scene.close()
        }
    }

    @Test
    fun unknownDurationAndDisabledControlsIgnoreClicks() {
        for (enabled in listOf(true, false)) {
            var seeks = 0
            val scene = ImageComposeScene(412, 48, Density(1f)) {
                PlayerSeekBar(1.0, if (enabled) 0.0 else 120.0, { seeks++ }, enabled = enabled)
            }
            try {
                scene.render(0).close()
                scene.sendPointerEvent(PointerEventType.Press, Offset(200f, 30f))
                scene.sendPointerEvent(PointerEventType.Release, Offset(200f, 30f))
                assertEquals(0, seeks)
            } finally {
                scene.close()
            }
        }
    }

    @Test
    fun preloadIsRestrictedToTheAutoplayWindowAndDoesNotDuplicateSmartDownloads() {
        val settings = AppSettings()
        assertFalse(shouldPreloadNext(settings, 1200.0, 1300.0))
        assertFalse(shouldPreloadNext(settings, 4.0, 30.0))
        assertFalse(shouldPreloadNext(settings, 1290.0, Double.NaN))
        assertTrue(shouldPreloadNext(settings, 1255.0, 1300.0))
        for (disabled in listOf(
            settings.copy(expSmartDownloads = true),
            settings.copy(autoplayNextEpisode = false),
            settings.copy(offlineMode = true),
            settings.copy(expServerSelectionAvailability = true),
            settings.copy(preferredResolution = "720p"),
        )) assertFalse(shouldPreloadNext(disabled, 1290.0, 1300.0))
    }
}
