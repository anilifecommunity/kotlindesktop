package me.enivzoy.anilife.app.player

import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import me.enivzoy.anilife.app.data.AudioLanguage
import me.enivzoy.anilife.mpv.Mpv
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.io.TempDir
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class MultiAudioPlaybackTest {
    @Test
    fun realDubTracksCanBeSwitchedWithoutReloading(@TempDir root: Path) = runBlocking {
        val ffmpegDir = System.getenv("ANILIFE_TEST_FFMPEG_DIR")
        assumeTrue(!ffmpegDir.isNullOrBlank() && Mpv.defaultLibraryPath() != null)
        val executable = if (System.getProperty("os.name").startsWith("Windows")) "ffmpeg.exe" else "ffmpeg"
        val video = root.resolve("languages.mkv").toString()
        val process = ProcessBuilder(Path.of(requireNotNull(ffmpegDir), executable).toString(),
            "-v", "error", "-f", "lavfi", "-i", "color=s=160x90:r=5:d=30",
            "-f", "lavfi", "-i", "anullsrc=r=44100:cl=stereo:d=30",
            "-map", "0:v", "-map", "1:a", "-map", "1:a", "-map", "1:a", "-map", "1:a",
            "-c:v", "mpeg4", "-c:a", "aac", "-metadata:s:a:0", "language=jpn",
            "-metadata:s:a:1", "language=eng", "-metadata:s:a:2", "language=hin",
            "-metadata:s:a:3", "language=eng", "-metadata:s:a:3", "title=Commentary", video)
            .redirectErrorStream(true).start()
        try {
            assertTrue(process.waitFor(30, TimeUnit.SECONDS))
            assertEquals(0, process.exitValue(), process.inputStream.bufferedReader().readText())
        } finally {
            if (process.isAlive) process.destroyForcibly()
        }
        // The first provider failed before FileLoaded. Its Hindi preference must not
        // override an explicit English choice on the replacement stream.
        val replacement = MpvPlaybackEngine(url = root.resolve("missing.mkv").toString(),
            renderWidth = 160, renderHeight = 90, preferredAudioLanguage = AudioLanguage("hi"), preferredAudioIsDub = true)
        try {
            replacement.switchSource(video, emptyMap(), emptyList(), AudioLanguage("en"), audioIsDub = true)
            replacement.start()
            withTimeout(10_000) {
                while (replacement.isLoading || replacement.positionSeconds < 0.5) delay(40)
            }
            assertEquals("en", replacement.audioTracks.single { it.selected }.language.code)
        } finally {
            replacement.close()
        }

        val player = MpvPlaybackEngine(url = video, renderWidth = 160, renderHeight = 90,
            preferredAudioLanguage = AudioLanguage("hi"), preferredAudioIsDub = true)
        try {
            player.start()
            withTimeout(10_000) {
                while (player.isLoading || player.audioTracks.none { it.selected && it.language.code == "hi" }) delay(40)
            }
            val stats = requireNotNull(player.readStats())
            assertEquals("160 × 90", stats.resolution)
            assertTrue(requireNotNull(stats.openMs) >= 0)
            player.shiftSubtitles(0.3)
            val choices = buildAudioChoices(player.audioTracks, emptyList(), video)
            assertEquals(listOf("English", "English", "Hindi", "Japanese"), choices.map { it.label }.sorted())
            assertEquals(2, choices.filter { it.label == "English" }.map { it.detail }.distinct().size)
            for (choice in choices) {
                val id = requireNotNull(choice.embeddedTrackId)
                player.selectAudioTrack(id)
                withTimeout(5_000) { while (player.audioSwitchPending) delay(30) }
                assertNull(player.switchError)
                assertEquals(id, player.audioTracks.single { it.selected }.id)
                assertEquals(video, player.currentLoadedUrl)
                assertEquals(0.3, player.subtitleDelaySeconds)
            }
        } finally {
            player.close()
        }
    }
}
