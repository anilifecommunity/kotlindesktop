package me.enivzoy.anilife.app.screens

import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEvent
import androidx.compose.ui.input.key.KeyEventType
import me.enivzoy.anilife.app.data.AnimeVideoSource
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.data.AudioLanguage
import me.enivzoy.anilife.app.data.PlayerAction
import me.enivzoy.anilife.app.data.DefaultPlayerKeyBindings
import androidx.compose.ui.test.runDesktopComposeUiTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PlayerPreferencesTest {
    @Test
    fun offsetsSurviveASettingsRestart(@org.junit.jupiter.api.io.TempDir root: java.nio.file.Path) {
        val file = root.resolve("settings.properties").toFile()
        file.writeText("audio=dub\n")
        val store = me.enivzoy.anilife.app.data.AppSettingsStore(file)
        val local = subtitleOffsetKey(21, null, remote = false)
        store.update { it.withSubtitleOffset(local, -0.7) }
        val restored = me.enivzoy.anilife.app.data.AppSettingsStore(file).settings.value
        assertEquals(-0.7, restored.subtitleOffset(local))
        assertEquals("dub", restored.audio)
    }

    @Test
    fun sleepModesReplaceEachOtherAndStopOnlyOnFinalEpisode() {
        val sleep = PlayerSleepTimer()
        sleep.set(15)
        sleep.afterEpisodes(3)
        assertNull(sleep.deadline)
        assertFalse(sleep.stopAfterCurrent)
        sleep.episodeChanged()
        assertEquals(2, sleep.episodesLeft)
        sleep.episodeChanged()
        assertTrue(sleep.stopAfterCurrent)
        sleep.set(30)
        assertFalse(sleep.stopAfterCurrent)
        assertEquals(30, sleep.remaining)
        sleep.afterEpisodes(1)
        assertTrue(sleep.stopAfterCurrent)
        sleep.set(0)
        assertFalse(sleep.stopAfterCurrent)
    }

    @Test
    fun undoOnlyOfferedForSubstantialManualJumps() {
        assertNull(undoForSeek(100.0, 110.0))
        assertNull(undoForSeek(Double.NaN, 130.0))
        assertEquals(100.0, undoForSeek(100.0, 130.0)?.origin)
        assertEquals(110.0, undoForSeek(110.0, 0.0)?.origin)
    }

    @Test
    fun subtitleOffsetsArePerSeriesAndServerWithoutSavingPaths() {
        val source = AnimeVideoSource("Provider", "Server", "Dub", "hls", "720p", "https://test/secret", emptyMap())
        val key = subtitleOffsetKey(9, source, true)
        val saved = AppSettings().withSubtitleOffset(key, 0.3000001)
        assertFalse(saved.seriesSubtitleOffsets.contains("secret"))
        assertEquals(0.3, saved.subtitleOffset(subtitleOffsetKey(9, source.copy(url = "new"), true)))
        assertEquals(0.0, saved.subtitleOffset(subtitleOffsetKey(10, source, true)))
        assertEquals(0.0, saved.subtitleOffset(subtitleOffsetKey(9, source.copy(server = "B"), true)))
        assertEquals(0.0, saved.subtitleOffset(subtitleOffsetKey(9, null, false)))
        assertEquals(0.0, saved.copy(rememberSeriesPlayback = false).subtitleOffset(key))
        assertEquals(saved, saved.withSubtitleOffset(subtitleOffsetKey(null, source, true), 5.0))
        assertEquals("", saved.withSubtitleOffset(key, 0.0).seriesSubtitleOffsets)
    }

    @OptIn(androidx.compose.ui.InternalComposeUiApi::class, androidx.compose.ui.test.ExperimentalTestApi::class)
    @Test
    fun spaceTapAndHoldAreExclusiveEvenOnRepeatAndFocusLoss() = runDesktopComposeUiTest(320, 160) {
        val hold = SpeedHold()
        var taps = 0
        val down = KeyEvent(Key.Spacebar, KeyEventType.KeyDown)
        val up = KeyEvent(Key.Spacebar, KeyEventType.KeyUp)
        fun press(event: KeyEvent) = hold.preview(event, false, DefaultPlayerKeyBindings) { taps++ }
        setContent { hold.ArmSpaceHold() }
        mainClock.autoAdvance = false
        runOnIdle {
            assertTrue(press(down))
            assertTrue(press(up))
            assertEquals(1, taps)
            assertTrue(press(down))
            assertTrue(press(down))
        }
        mainClock.advanceTimeBy(450)
        runOnIdle {
            assertTrue(hold.held)
            assertTrue(press(down))
            assertTrue(press(up))
            assertFalse(hold.held)
            assertEquals(1, taps)
            press(down)
            hold.reset()
            assertFalse(press(up))
            assertEquals(1, taps)
            assertFalse(hold.preview(down, true, DefaultPlayerKeyBindings))
            assertFalse(hold.preview(down, false, mapOf(PlayerAction.PLAY_PAUSE to Key.Q)))
            assertFalse(press(KeyEvent(Key.Spacebar, KeyEventType.KeyDown, isCtrlPressed = true)))
        }
        mainClock.advanceTimeBy(450)
        runOnIdle { assertFalse(hold.held) }
    }

    @Test
    fun preferencesOnlyRememberExplicitSelectionsForTheSameSeries() {
        val prefs = AppSettings().updateSeriesPlayback(12) { it.copy(speed = 1.25f, audio = "spa", captions = "pt-BR") }
            .updateSeriesPlayback(18) { it.copy(captions = "off") }
        assertEquals(SeriesPlayback(1.25f, "es", "pt-br"), prefs.seriesPlayback(12))
        assertFalse(prefs.seriesPlayback(18).captionsEnabled(true))
        assertEquals(SeriesPlayback(), prefs.seriesPlayback(null))
        assertEquals(prefs, prefs.updateSeriesPlayback(null) { error("private playback should never write") })
        val disabled = prefs.copy(rememberSeriesPlayback = false)
        assertEquals(SeriesPlayback(), disabled.seriesPlayback(12))
        assertEquals(disabled, disabled.updateSeriesPlayback(12) { error("disabled") })
        assertEquals(SeriesPlayback(), AppSettings(seriesPlaybackPreferences = "12,NaN,ja,en").seriesPlayback(12))
    }

    @Test
    fun onlyTheMostRecentlyChangedHundredSeriesAreKept() {
        var prefs = AppSettings()
        for (id in 1L..101L) prefs = prefs.updateSeriesPlayback(id) { it.copy(speed = 1.5f) }
        assertEquals(1f, prefs.seriesPlayback(1).speed)
        assertEquals(1.5f, prefs.seriesPlayback(2).speed)
        assertEquals(1.5f, prefs.seriesPlayback(101).speed)
    }

    @Test
    fun verifiedFillerIsOnlyExcludedFromAutomaticSelection() {
        val items = listOf(2.0, 3.0, 4.0, 4.5)
        assertEquals(3.0, nextEpisodeNumber(items, 2.0))
        assertEquals(3.0, nextAutoplayEpisode(items, 2.0, emptySet()))
        assertEquals(4.5, nextAutoplayEpisode(items, 2.0, setOf(3.0, 4.0)))
        assertNull(nextAutoplayEpisode(items, 4.0, setOf(4.5)))
    }

    @Test
    @OptIn(androidx.compose.ui.InternalComposeUiApi::class)
    fun pressAndReleaseShiftAndResetOnBlur() {
        val hold = SpeedHold()
        val down = KeyEvent(Key.ShiftLeft, KeyEventType.KeyDown)
        assertFalse(hold.preview(down, true))
        assertTrue(hold.preview(down, false))
        assertTrue(hold.held)
        assertTrue(hold.preview(KeyEvent(Key.ShiftLeft, KeyEventType.KeyUp), false))
        assertFalse(hold.held)
        hold.preview(down, false)
        hold.reset()
        assertFalse(hold.held)
        assertEquals(PlayerDoubleClick.REWIND, playerDoubleClick(0.15f))
        assertEquals(PlayerDoubleClick.FULLSCREEN, playerDoubleClick(0.5f))
        assertEquals(PlayerDoubleClick.FORWARD, playerDoubleClick(0.95f))
    }

    @Test
    fun expiryUsesTheActualDeadlineAndOffCancelsIt() {
        val timer = PlayerSleepTimer()
        timer.set(15)
        val deadline = checkNotNull(timer.deadline)
        assertEquals(2, sleepMinutesLeft(deadline, deadline - 60_000_000_001L))
        assertEquals(1, sleepMinutesLeft(deadline, deadline - 1))
        assertEquals(0, sleepMinutesLeft(deadline, deadline))
        timer.remaining = 0
        assertTrue(timer.expired)
        timer.set(0)
        assertNull(timer.deadline)
        assertFalse(timer.expired)
    }

    @Test
    fun stallAttemptsEachRecoveryOnlyOnceUntilPlaybackResumes() {
        val watchdog = StreamWatchdog()
        watchdog.check(0, 10.0, true)
        assertNull(watchdog.recovery(7_999))
        assertEquals(StreamRecovery.SEEK_IN_PLACE, watchdog.recovery(8_000))
        assertNull(watchdog.recovery(9_000))
        assertEquals(StreamRecovery.LOWER_QUALITY, watchdog.recovery(12_000))
        assertNull(watchdog.recovery(13_000))
        watchdog.check(14_000, 12.0, true)
        assertNull(watchdog.recovery(16_000))
        assertEquals(StreamRecovery.SEEK_IN_PLACE, watchdog.recovery(22_000))
        watchdog.check(23_000, 12.0, false)
        assertNull(watchdog.recovery(40_000))
    }

    @Test
    fun qualityFallbackMustBeLowerPlayableAndMatchTheActiveAudio() {
        val current = AnimeVideoSource("A", "B", "Dub", "hls", "1080p", "https://a.test/1", emptyMap(), language = "eng")
        val lower = current.copy(url = "https://a.test/2", quality = "720p")
        val lowest = current.copy(url = "https://a.test/3", quality = "360p")
        val pool = listOf(current, lowest, lower, lower.copy(quality = "900p", language = "jpn", url = "https://a.test/4"))
        assertEquals(lower, slowerConnectionSource(current, pool, emptySet(), null))
        assertEquals(lowest, slowerConnectionSource(current, pool, setOf(lower.url), null))
        assertNull(slowerConnectionSource(current, pool, emptySet(), AudioLanguage("fr")))
        assertNull(slowerConnectionSource(lowest, pool, emptySet(), null))
    }
}
