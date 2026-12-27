package me.enivzoy.anilife.app

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import me.enivzoy.anilife.app.data.AppSettingsStore
import me.enivzoy.anilife.app.data.Dependency
import me.enivzoy.anilife.app.data.DependencyManager
import me.enivzoy.anilife.app.ui.LoadState
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

class DesktopStartupTest {
    @Test
    fun firstRunWaitsForDependenciesAndRechecksAfterSetup() = runBlocking {
        if (!System.getProperty("os.name").startsWith("Windows", ignoreCase = true)) return@runBlocking
        val root = Files.createTempDirectory("anilife-startup").toFile()
        val previous = listOf(
            "AniLife.jre.home", "AniLife.jre.java", "AniLife.mpv.library", "AniLife.ffmpeg.dir", "AniLife.upscaler.dir",
        ).associateWith(System::getProperty)
        try {
            // Showcase avoids opening real user stores while exercising the same setup gate.
            val startup = DesktopStartup(
                this, AppSettingsStore(root.resolve("settings.properties")), DependencyManager(this, root),
                skipSetup = false, showcase = true,
            )
            suspend fun target() = withTimeout(5_000) {
                startup.state.first { it !is LoadState.Loading }
            }
            assertEquals(LoadState.Ready(StartupTarget.Setup), target())
            val binaries = listOf(
                "jre/bin/java.exe", "mpv/libmpv-2.dll", "ffmpeg/ffmpeg.exe", "ffmpeg/ffprobe.exe",
                "upscaler/realesrgan-ncnn-vulkan.exe", "upscaler/models/realesr-animevideov3-x4.param",
                "upscaler/models/realesr-animevideov3-x4.bin",
            )
            for (path in binaries + Dependency.entries.map { it.name.lowercase() + ".installed" }) {
                root.resolve(path).apply { parentFile.mkdirs(); writeText("fixture") }
            }
            startup.retry()
            startup.retry()
            assertEquals(LoadState.Ready(StartupTarget.Showcase), target())
        } finally {
            previous.forEach { (key, value) ->
                if (value == null) System.clearProperty(key) else System.setProperty(key, value)
            }
            root.deleteRecursively()
        }
    }
}
