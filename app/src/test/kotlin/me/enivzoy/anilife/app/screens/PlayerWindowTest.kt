package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runDesktopComposeUiTest
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.data.PlayerAction
import me.enivzoy.anilife.app.data.Presence
import me.enivzoy.anilife.app.ui.UiText
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.io.TempDir
import java.awt.Frame
import java.awt.GraphicsEnvironment
import java.awt.KeyboardFocusManager
import java.awt.event.KeyEvent
import java.awt.event.WindowEvent
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import kotlin.test.Test
import kotlin.test.assertEquals

class PlayerWindowTest {
    @OptIn(ExperimentalTestApi::class)
    @Test
    fun pipReadsTransportAndExpiresFeedbackWithoutRecomposingItsOwner() = runDesktopComposeUiTest(400, 225) {
        val playing = mutableStateOf(true)
        val feedback = PlayerFeedbackState()
        val toggle = { playing.value = !playing.value }
        feedback.report(PlayerAction.TOGGLE_PIP, 0.0)
        var ownerCompositions = 0
        setContent {
            ownerCompositions++
            Box(Modifier.fillMaxSize()) {
                PipPlaybackOverlay(
                    showControls = true,
                    isPlaying = { playing.value },
                    feedback = { feedback.visible()?.label(playing.value, false, 50, 1f, 0.0, false, true) },
                    onTogglePause = toggle,
                    onSeek = {},
                    onClose = {},
                )
            }
        }
        onNodeWithText(UiText.SHORTCUT_PIP.english).assertDoesNotExist()
        val initialCount = runOnIdle { ownerCompositions }
        onNodeWithContentDescription("Pause").assertIsDisplayed().performClick()
        onNodeWithContentDescription("Play").assertIsDisplayed()
        onNodeWithContentDescription("Pause").assertDoesNotExist()

        // Keyboard and external mpv changes update the same observable playing state.
        runOnIdle {
            toggle()
            feedback.report(PlayerAction.PLAY_PAUSE, 0.0)
        }
        onNodeWithContentDescription("Pause").assertIsDisplayed()
        onNodeWithText(UiText.PLAYER_PLAYING.english).assertIsDisplayed()
        mainClock.advanceTimeBy(1_100)
        waitUntil(timeoutMillis = 3_000) {
            onAllNodesWithText(UiText.PLAYER_PLAYING.english).fetchSemanticsNodes().isEmpty()
        }
        runOnIdle { assertEquals(initialCount, ownerCompositions) }
    }

    /** Opt in with ANILIFE_TEST_PLAYER_WINDOWS=1. All events target these test frames only. */
    @Test
    fun oneVisibleFrameAndWorkingKeysAcrossPipRoundTrips(@TempDir root: Path) {
        assumeTrue(System.getenv("ANILIFE_TEST_PLAYER_WINDOWS") == "1" && !GraphicsEnvironment.isHeadless())
        val clip = testClip(root)
        val playback = AtomicReference<Presence?>()
        var failure: Throwable? = null
        application(exitProcessOnExit = false) {
            val playerWindow = remember { PlayerWindowState() }
            var pip by playerWindow.pipMode
            var settings by remember { mutableStateOf(AppSettings(volume = 50)) }
            Window(
                visible = playerWindow.mainVisible,
                title = "AniLife player test",
                onPreviewKeyEvent = playerWindow.keys::preview,
                state = rememberWindowState(width = 800.dp, height = 480.dp),
                onCloseRequest = ::exitApplication,
            ) {
                PlayerScreen(
                    title = "Window test",
                    url = clip,
                    onPresence = playback::set,
                    settings = settings,
                    onSettingsChange = { transform -> settings = transform(settings) },
                    isPipMode = pip,
                    onPipReady = { playerWindow.pipReady = it },
                    windowKeys = playerWindow.keys,
                    onTogglePip = { pip = !pip },
                    onClosePip = { pip = false },
                    onBack = {},
                )
            }
            LaunchedEffect(Unit) {
                try {
                    suspend fun activeFrame(expectPip: Boolean): Frame {
                        val result = withTimeoutOrNull(10_000) {
                            var frame: Frame?
                            do {
                                delay(10)
                                frame = Frame.getFrames().singleOrNull { it.isShowing }
                            } while (frame == null || frame.isAlwaysOnTop != expectPip || frame.focusOwner == null)
                            frame
                        }
                        return checkNotNull(result) {
                            "Expected one active window (PiP=$expectPip), got " +
                                Frame.getFrames().map { "${it.title}: showing=${it.isShowing}, focused=${it.isFocused}" }
                        }
                    }
                    fun Frame.sendKey(key: Int, type: Int) {
                        val owner = checkNotNull(focusOwner)
                        val event = KeyEvent(owner, type, System.currentTimeMillis(), 0, key, KeyEvent.CHAR_UNDEFINED)
                        KeyboardFocusManager.getCurrentKeyboardFocusManager().redispatchEvent(owner, event)
                        if (type == KeyEvent.KEY_PRESSED) {
                            check(event.isConsumed) { "$title missed ${KeyEvent.getKeyText(key)} on ${owner.javaClass}" }
                        }
                    }
                    fun Frame.press(key: Int) {
                        sendKey(key, KeyEvent.KEY_PRESSED)
                        sendKey(key, KeyEvent.KEY_RELEASED)
                    }
                    suspend fun awaitPlayback(paused: Boolean, after: Double = 0.0): Presence {
                        return checkNotNull(withTimeoutOrNull(10_000) {
                            var snapshot: Presence?
                            do {
                                delay(50)
                                snapshot = playback.get()
                            } while (snapshot == null || snapshot.paused != paused || snapshot.position <= after)
                            snapshot
                        }) { "Expected paused=$paused past $after seconds, got ${playback.get()}" }
                    }
                    // Measure actual media time between two fresh mpv samples, excluding the
                    // hold threshold and any stale sample from the previous playback speed.
                    suspend fun checkRate(expected: Double) {
                        delay(650)
                        val start = awaitPlayback(false, checkNotNull(playback.get()).position)
                        val at = System.nanoTime()
                        val end = awaitPlayback(false, start.position)
                        val rate = (end.position - start.position) * 1e9 / (System.nanoTime() - at)
                        check(kotlin.math.abs(rate - expected) < 0.45) { "Expected ${expected}x, observed ${rate}x" }
                    }
                    awaitPlayback(paused = false)
                    repeat(2) { cycle ->
                        val main = activeFrame(false)
                        main.press(KeyEvent.VK_UP)
                        assertEquals(55, settings.volume)
                        main.press(KeyEvent.VK_I)
                        val mini = activeFrame(true)
                        mini.press(KeyEvent.VK_DOWN)
                        assertEquals(50, settings.volume)
                        if (cycle == 0 && clip != null) {
                            mini.sendKey(KeyEvent.VK_SPACE, KeyEvent.KEY_PRESSED)
                            checkRate(2.0)
                            mini.sendKey(KeyEvent.VK_SPACE, KeyEvent.KEY_RELEASED)
                            checkRate(1.0)
                        }
                        mini.press(KeyEvent.VK_SPACE)
                        val firstPause = awaitPlayback(paused = true)
                        mini.press(KeyEvent.VK_K)
                        awaitPlayback(paused = false, after = firstPause.position)
                        mini.press(KeyEvent.VK_SPACE)
                        val paused = awaitPlayback(paused = true, after = firstPause.position)
                        if (cycle == 0) mini.press(KeyEvent.VK_I)
                        else mini.dispatchEvent(WindowEvent(mini, WindowEvent.WINDOW_CLOSING))
                        assertEquals(main, activeFrame(false))
                        main.press(KeyEvent.VK_SPACE)
                        awaitPlayback(paused = false, after = paused.position)
                    }
                    activeFrame(false).press(KeyEvent.VK_UP)
                    assertEquals(55, settings.volume)
                } catch (error: Throwable) {
                    failure = error
                } finally {
                    exitApplication()
                }
            }
        }
        failure?.let { throw it }
    }

    // Exercise libmpv when available, otherwise use the player's simulated timeline.
    private fun testClip(root: Path): String? {
        val tools = System.getenv("ANILIFE_TEST_FFMPEG_DIR") ?: return null
        if (System.getenv("ANILIFE_MPV_LIBRARY").isNullOrBlank()) return null
        val ffmpeg = if (System.getProperty("os.name").startsWith("Windows")) "ffmpeg.exe" else "ffmpeg"
        val clip = root.resolve("player-test.mkv")
        val process = ProcessBuilder(
            Path.of(tools, ffmpeg).toString(), "-v", "error", "-f", "lavfi", "-i",
            "testsrc2=s=320x180:r=24:d=30", "-c:v", "libx264", "-preset", "ultrafast", clip.toString(),
        ).redirectErrorStream(true).start()
        try {
            check(process.waitFor(30, TimeUnit.SECONDS)) { "ffmpeg timed out" }
            check(process.exitValue() == 0) { process.inputStream.bufferedReader().use { it.readText() } }
        } finally {
            if (process.isAlive) process.destroyForcibly()
        }
        return clip.toUri().toString()
    }
}
