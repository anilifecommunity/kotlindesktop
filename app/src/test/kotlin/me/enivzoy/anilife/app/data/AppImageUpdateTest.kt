package me.enivzoy.anilife.app.data

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir

class AppImageUpdateTest {
    private val digest = "ab".repeat(32)
    private val url = "https://github.com/anilifecommunity/kotlindesktop/releases/download/v1.3.0/$LINUX_APPIMAGE"
    private val release = """{
        "tag_name":"v1.3.0","published_at":"2026-03-01T00:00:00Z",
        "assets":[
            {"name":"anilife-1.3.0.base.msi","browser_download_url":"https://example.test/windows.msi","size":10},
            {"name":"$LINUX_APPIMAGE","browser_download_url":"$url","size":120,"digest":"sha256:$digest"}
        ]
    }"""

    @Test
    fun matchesTheRunningArchitectureAndNeverOffersWindowsInstallersToLinux() {
        assertEquals("linux", currentUpdatePlatform("Linux", "amd64"))
        assertEquals("linux", currentUpdatePlatform("Linux", "x86_64"))
        assertEquals("unsupported", currentUpdatePlatform("Linux", "aarch64"))
        assertEquals("unsupported", currentUpdatePlatform("Darwin", "x86_64"))
        assertEquals("windows", currentUpdatePlatform("Windows 11", "amd64"))
        assertEquals(url, parseReleaseList("[$release]", "1.2.9", "linux")?.url)
        assertEquals("https://example.test/windows.msi", parseUpdateManifest(release, "1.2.9", "windows")?.url)
        val old = """{"tag_name":"v1.2.9","published_at":"2026-02-01T00:00:00Z"}"""
        assertEquals(url, parseCandidateReleases(listOf("[$release,$old]"), "1.2.9", "linux")?.url)
        assertNull(parseUpdateManifest(release, "1.3.0", "linux"))
        assertNull(parseUpdateManifest(release.replace(LINUX_APPIMAGE, "AniLife-aarch64.AppImage"), "1.2.9", "linux"))
        assertNull(parseUpdateManifest(release.replace(url, "$url.exe"), "1.2.9", "linux"))
        assertNull(parseUpdateManifest(release.replace("/v1.3.0/", "/v1.2.0/"), "1.2.9", "linux"))
        assertNull(parseUpdateManifest(release.replace(digest, "missing"), "1.2.9", "linux"))
    }

    @Test
    fun manifestUsesOnlyTheLinuxAssetSizeAndHash() {
        val manifest = """{
            "version":"1.3.0","url":"https://example.test/windows.msi","sha256":"wrong","sizeBytes":42,
            "assets":[{"platform":"linux","name":"$LINUX_APPIMAGE","url":"$url","sizeBytes":120,"sha256":"$digest"}]
        }"""
        val update = parseUpdateManifest(manifest, "1.2.9", "linux")
        assertEquals(url, update?.url)
        assertEquals(120L, update?.sizeBytes)
        assertEquals(digest, update?.sha256)
        assertNull(parseUpdateManifest(manifest.replace("\"linux\"", "\"windows\""), "1.2.9", "linux"))
        assertNull(parseUpdateManifest("""{"version":"1.3.0","url":"https://example.test/a.exe"}""", "1.2.9", "linux"))
    }

    @Test
    fun rejectsUnrelatedOrMissingAppImageEnvironment(@TempDir root: Path) {
        assertFailsWith<UpdateException> { AppImageInstall.prepare(null, null, null) }
        val file = Files.write(root.resolve("AniLife.AppImage"), image(1))
        assertFailsWith<UpdateException> {
            AppImageInstall.prepare(file.toString(), root.resolve("mount").toString(), root.resolve("other").toString())
        }
        assertContentEquals(image(1), Files.readAllBytes(file))
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    fun failedHandoffRestoresTheOriginalAndCleansStaging(@TempDir root: Path) {
        val file = Files.write(root.resolve("renamed app's image.AppImage"), image(1))
        val stage = prepare(file)
        stage.use {
            Files.write(stage.destination, image(2))
            assertFailsWith<IOException> {
                stage.install { active, previous ->
                    assertContentEquals(image(2), Files.readAllBytes(active))
                    assertTrue(Files.isExecutable(active))
                    assertContentEquals(image(1), Files.readAllBytes(previous))
                    throw IOException("handoff failed")
                }
            }
        }
        assertContentEquals(image(1), Files.readAllBytes(file))
        assertFalse(Files.exists(stage.destination.parent))
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    fun cancelledOrInvalidReplacementLeavesOriginalIntact(@TempDir root: Path) {
        val file = Files.write(root.resolve("AniLife.AppImage"), image(1))
        val cancelled = prepare(file)
        cancelled.use { Files.write(it.destination, image(2)) }
        assertFalse(Files.exists(cancelled.destination.parent))
        prepare(file).use { stage ->
            Files.writeString(stage.destination, "not an AppImage")
            assertFailsWith<UpdateException> { stage.install { _, _ -> error("invalid update launched") } }
        }
        assertContentEquals(image(1), Files.readAllBytes(file))
    }

    @Test
    @EnabledOnOs(OS.LINUX)
    fun failingNewRuntimeRestartsThePreviousImageUsingLiteralPaths(@TempDir root: Path) {
        val staging = Files.createDirectory(root.resolve("app's staging"))
        val target = Files.writeString(root.resolve("literal $ image.AppImage"), "#!/bin/sh\nexit 7\n")
        val previous = Files.writeString(staging.resolve("old image"), "#!/bin/sh\necho restored\n")
        assertTrue(target.toFile().setExecutable(true))
        assertTrue(previous.toFile().setExecutable(true))
        val process = ProcessBuilder(
            "/bin/sh", "-c", appImageRestartScript, "test", "2147483647",
            target.toString(), previous.toString(), staging.toString(),
        ).start()
        try {
            assertTrue(process.waitFor(20, TimeUnit.SECONDS))
            assertEquals(0, process.exitValue())
            assertEquals("restored", process.inputStream.bufferedReader().readText().trim())
            assertFalse(Files.exists(staging))
        } finally {
            if (process.isAlive) process.destroyForcibly()
        }
    }

    // Run after packaging. Use an isolated target and the same staging + atomic replacement as UpdateSession.
    @Test
    @EnabledOnOs(OS.LINUX)
    @EnabledIfEnvironmentVariable(named = "ANILIFE_TEST_APPIMAGE", matches = ".+")
    fun installsAndPlaysThePackagedAppImage(@TempDir root: Path) {
        val candidate = Path.of(System.getenv("ANILIFE_TEST_APPIMAGE"))
        val target = Files.write(root.resolve("AniLife test.AppImage"), image(1))
        prepare(target).use { stage ->
            Files.copy(candidate, stage.destination)
            stage.install { active, previous ->
                assertTrue(Files.isExecutable(active))
                assertContentEquals(image(1), Files.readAllBytes(previous))
                assertEquals(-1L, Files.mismatch(candidate, active))
                val smoke = ProcessBuilder("/bin/bash", "../scripts/smoke-appimage.sh", active.toString())
                    .inheritIO().start()
                try {
                    assertTrue(smoke.waitFor(150, TimeUnit.SECONDS), "Packaged launch timed out")
                    assertEquals(0, smoke.exitValue(), "Packaged playback or updater smoke failed")
                } finally {
                    if (smoke.isAlive) smoke.destroyForcibly()
                }
            }
        }
    }

    private fun prepare(file: Path): AppImageInstall {
        val mount = file.parent.resolve("mount")
        return AppImageInstall.prepare(file.toString(), mount.toString(), mount.resolve("bin/AniLife").toString())
    }

    private fun image(version: Byte) = byteArrayOf(
        127, 69, 76, 70, 2, 1, 1, 0, 65, 73, 2, 0, 0, 0, 0, 0, 3, 0, 62, 0, version,
    )
}
