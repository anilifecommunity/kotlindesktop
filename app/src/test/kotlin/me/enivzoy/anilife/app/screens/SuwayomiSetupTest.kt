package me.enivzoy.anilife.app.screens

import androidx.compose.runtime.collectAsState
import androidx.compose.ui.test.*
import me.enivzoy.anilife.app.data.*
import me.enivzoy.anilife.app.ui.AniLifeTheme
import org.junit.jupiter.api.io.TempDir
import java.net.ConnectException
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.*

@OptIn(ExperimentalTestApi::class)
class SuwayomiSetupTest {
    @Test
    fun setupRequiresExplicitAcceptanceAndRejectsUnverifiedFiles(@TempDir root: Path) {
        val downloads = AtomicInteger()
        val installer = SuwayomiInstall(root.toFile(), download = { downloads.incrementAndGet(); byteArrayOf(0).inputStream() })
        // No executable will be run. A corrupt release must fail before ProcessBuilder.
        root.resolve("jre/bin").toFile().mkdirs()
        root.resolve("jre/bin/java.exe").toFile().createNewFile()
        SuwayomiRuntime(installer, probe = { throw ConnectException() }, allowed = { true }).use { runtime ->
            runDesktopComposeUiTest(940, 760) {
                val settings = AppSettings(expManga = true, reducedMotion = true)
                setContent {
                    AniLifeTheme(settings) {
                        SuwayomiSetup(runtime, runtime.status.collectAsState().value, settings, {})
                    }
                }
                waitUntil(timeoutMillis = 5000) { runtime.status.value.phase == ServerPhase.Offline }
                onNodeWithText("Set up Suwayomi").performClick()
                onNodeWithText("not affiliated", substring = true).assertExists()
                onNodeWithText("Decline").performClick()
                assertEquals(0, downloads.get())
                onNodeWithText("Set up Suwayomi").performClick()
                onNodeWithText("Accept and install").performClick()
                waitUntil(timeoutMillis = 5000) { runtime.status.value.phase == ServerPhase.InvalidFile }
                assertEquals(1, downloads.get())
                assertFalse(installer.installed())
            }
        }
    }
}
