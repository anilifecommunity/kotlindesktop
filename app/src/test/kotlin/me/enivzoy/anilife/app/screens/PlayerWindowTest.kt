package me.enivzoy.anilife.app.screens

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.data.Presence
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

/** Opt in on a desktop with ANILIFE_TEST_PLAYER_WINDOWS=1. All events target these test frames only. */
class PlayerWindowTest {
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
                visible = !pip,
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
                    fun Frame.press(key: Int) {
                        val owner = checkNotNull(focusOwner)
                        for (type in listOf(KeyEvent.KEY_PRESSED, KeyEvent.KEY_RELEASED)) {
                            val event = KeyEvent(owner, type, System.currentTimeMillis(), 0, key, KeyEvent.CHAR_UNDEFINED)
                            KeyboardFocusManager.getCurrentKeyboardFocusManager().redispatchEvent(owner, event)
                            if (type == KeyEvent.KEY_PRESSED) {
                                check(event.isConsumed) { "$title missed ${KeyEvent.getKeyText(key)} on ${owner.javaClass}" }
                            }
                        }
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
                    awaitPlayback(paused = false)
                    repeat(2) { cycle ->
                        val main = activeFrame(false)
                        main.press(KeyEvent.VK_UP)
                        assertEquals(55, settings.volume)
                        main.press(KeyEvent.VK_I)
                        val mini = activeFrame(true)
                        mini.press(KeyEvent.VK_DOWN)
                        assertEquals(50, settings.volume)
                        mini.press(KeyEvent.VK_SPACE)
                        val paused = awaitPlayback(paused = true)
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
