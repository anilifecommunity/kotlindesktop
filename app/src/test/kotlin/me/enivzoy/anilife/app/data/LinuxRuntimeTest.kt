package me.enivzoy.anilife.app.data

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LinuxRuntimeTest {
    @Test
    fun onlyTargetsLinuxX64() {
        assertTrue(linuxHost("Linux") && linuxX64("amd64") && linuxX64("x86_64"))
        assertFalse(linuxHost("Mac OS X"))
        assertFalse(linuxHost("Windows 11"))
        assertFalse(linuxHost("FreeBSD"))
        assertFalse(linuxX64("aarch64"))
    }

    @Test
    fun selectsChecksummedNonSharedLinuxAssets() {
        val sha = "a".repeat(64)
        val ff = "ffmpeg-master-latest-linux64-gpl.tar.xz"
        val checksums = "$sha  $BTBN_ASSET\n$sha  $ff"
        val sources = Dependency.entries.associateWith {
            val candidates = linuxSources(it) { checksums }
            (if (it == Dependency.JRE) candidates.last() else candidates.first()).second()
        }
        assertTrue(sources.values.all { it.sha256.matches(Regex("[a-f0-9]{64}")) && "windows" !in it.url })
        assertTrue(sources.getValue(Dependency.JRE).url.endsWith(".tar.gz"))
        assertTrue(sources.getValue(Dependency.MPV).url.endsWith("libmpv_x86_64.zip"))
        assertTrue(sources.getValue(Dependency.UPSCALER).url.endsWith("-ubuntu.zip"))
        assertTrue(sources.getValue(Dependency.FFMPEG).url.endsWith(ff))
        val asset = "ffmpeg-N-1234-gabcdef-linux64-gpl.tar.xz"
        val api = """{"assets":[{"name":"ffmpeg-master-latest-linux64-gpl-shared.tar.xz"},
            {"name":"$asset","browser_download_url":"https://example.org/$asset","digest":"sha256:$sha"}]}"""
        assertTrue(linuxSources(Dependency.FFMPEG) { api }.last().second().url.endsWith(asset))
    }

    @Test
    fun incompleteOrUnsafeArchiveCannotReplaceExistingInstallation(@TempDir root: Path) {
        val target = root.resolve("upscaler")
        val zip = root.resolve("runtime.zip")
        fun pack(vararg paths: String) {
            ZipOutputStream(Files.newOutputStream(zip)).use { out ->
                for (name in paths) {
                    out.putNextEntry(ZipEntry(name))
                    out.write(42)
                    out.closeEntry()
                }
            }
        }
        val binary = "realesrgan-ncnn-vulkan"
        val model = "models/realesr-animevideov3-x4"
        pack(binary, "$model.bin", "$model.param", "input.jpg", "models/../../escape")
        installLinuxArchive(zip, target, Dependency.UPSCALER)
        assertTrue(linuxInstalled(target, Dependency.UPSCALER))
        assertFalse(Files.exists(target.resolve("input.jpg")))
        assertFalse(Files.exists(root.resolve("escape")))
        pack(binary, "$model.bin")
        assertFailsWith<IllegalStateException> { installLinuxArchive(zip, target, Dependency.UPSCALER) }
        assertTrue(linuxInstalled(target, Dependency.UPSCALER))
        Files.write(target.resolve("$model.bin"), byteArrayOf())
        assertFalse(linuxInstalled(target, Dependency.UPSCALER))
    }

    @Test
    fun firstRunInstallsLinuxToolsAndSecondRunReusesThem() {
        val fixture = System.getenv("ANILIFE_LINUX_FIXTURES")
        assumeTrue(linuxHost() && !fixture.isNullOrBlank() && System.getenv("ANILIFE_LIVE_TEST") == "1")
        val root = Path.of(requireNotNull(fixture))
        runBlocking {
            val manager = DependencyManager(this, root.toFile())
            manager.downloadAndInstall { _, _ -> }.getOrThrow()
            assertTrue(manager.isSetupComplete())
            assertEquals(manager.mpvDir.resolve(LINUX_MPV).toString(), System.getProperty("AniLife.mpv.library"))
            val tools = listOf(manager.jreDir.resolve("bin/java"), manager.ffmpegDir.resolve("ffmpeg"), manager.ffmpegDir.resolve("ffprobe"))
            for (tool in tools) {
                val process = ProcessBuilder(tool.toString(), "-version").inheritIO().start()
                assertEquals(0, process.waitFor())
            }
            manager.downloadAndInstall { _, _ -> error("Second launch downloaded a runtime again") }.getOrThrow()
            val ytdlp = YtDlpManager({ listOf(root.resolve("bin/yt-dlp").toFile()) })
            assertTrue(ytdlp.executable().canExecute())
        }
    }
}
