package me.enivzoy.anilife.app.player

import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import me.enivzoy.anilife.app.data.AnimeSubtitleSource
import me.enivzoy.anilife.mpv.Event
import me.enivzoy.anilife.mpv.Format
import me.enivzoy.anilife.mpv.Mpv
import me.enivzoy.anilife.mpv.PropertyValue
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.io.TempDir
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MpvSubtitleIntegrationTest {
	@TempDir lateinit var root: Path

	@Test
	fun embeddedAndLateSubtitleTracksAreReportedAndSelectable() = runBlocking {
		val library = System.getenv("ANILIFE_TEST_MPV_LIBRARY")
		val ffmpegDir = System.getenv("ANILIFE_TEST_FFMPEG_DIR")
		assumeTrue(!library.isNullOrBlank() && !ffmpegDir.isNullOrBlank(), "Opt-in mpv/ffmpeg test")
		val suffix = if (System.getProperty("os.name").startsWith("Windows")) ".exe" else ""
		val subtitle = root.resolve("captions.srt")
		Files.writeString(subtitle, "1\n00:00:00,000 --> 00:00:10,000\nTest caption\n")
		val video = root.resolve("with-subs.mkv")
		val ffmpeg = Path.of(ffmpegDir!!, "ffmpeg$suffix").toString()
		val process = ProcessBuilder(ffmpeg, "-v", "error", "-y", "-f", "lavfi", "-i", "color=c=blue:s=160x90:r=5:d=15",
			"-i", subtitle.toString(), "-map", "0:v", "-map", "1:0", "-c:v", "mpeg4", "-c:s", "srt",
			"-metadata:s:s:0", "language=eng", video.toString()).redirectErrorStream(true).start()
		assertTrue(process.waitFor(30, TimeUnit.SECONDS), "ffmpeg timed out")
		assertEquals(0, process.exitValue(), process.inputStream.bufferedReader().readText())

		val mpv = Mpv(libraryPath = library, initialOptions = listOf("vo" to "null", "ao" to "null", "pause" to "yes"))
		try {
			val loaded = CompletableDeferred<Unit>()
			val lateTrack = CompletableDeferred<Unit>()
			mpv.observeProperty("track-list/count", Format.INT64)
			mpv.startEvents { event ->
				if (event is Event.FileLoaded) loaded.complete(Unit)
				if (event is Event.PropertyChange && event.name == "track-list/count" &&
					(event.value as? PropertyValue.Int64)?.value == 3L) lateTrack.complete(Unit)
			}
			mpv.loadfile(video.toString())
			withTimeout(10_000) { loaded.await() }
			assertEquals(1, parseSubtitleTracks(mpv.getStringProperty("track-list")!!).size)
			mpv.setPropertyValue("sid", "no")
			mpv.addSubtitle(subtitle.toString(), "External English", "en", select = false)
			withTimeout(10_000) { lateTrack.await() }
			assertEquals(2, parseSubtitleTracks(mpv.getStringProperty("track-list")!!).size)
		} finally {
			mpv.shutdown()
		}

		val previous = System.getProperty("AniLife.mpv.library")
		System.setProperty("AniLife.mpv.library", library!!)
		val engine = MpvPlaybackEngine(url = video.toString(), renderWidth = 160, renderHeight = 90)
		try {
			engine.start()
			withTimeout(15_000) { while (engine.subtitleTracks.isEmpty()) delay(50) }
			val track = engine.subtitleTracks.single()
			engine.selectSubtitleTrack(null)
			withTimeout(5_000) { while (engine.subtitleTracks.any { it.selected }) delay(50) }
			engine.selectSubtitleTrack(track.id)
			withTimeout(5_000) { while (engine.subtitleTracks.none { it.id == track.id && it.selected }) delay(50) }
			engine.addSubtitle(AnimeSubtitleSource(subtitle.toString(), "External English", "en"))
			withTimeout(10_000) { while (engine.subtitleTracks.size < 2) delay(50) }
			assertEquals(subtitle.toString(), engine.subtitleTracks.first { it.external }.externalFilename)
			engine.close()

			// Exercise the interval before mpv publishes FileLoaded deterministically.
			val early = MpvPlaybackEngine(url = video.toString(), renderWidth = 160, renderHeight = 90)
			try {
				early.selectSubtitleTrack(track.id)
				early.selectSubtitleTrack(null)
				early.start()
				withTimeout(15_000) {
					while (early.currentLoadedUrl == null || early.subtitleTracks.isEmpty() || early.subtitleTracks.any { it.selected }) delay(50)
				}
				assertEquals(null, early.error)
			} finally {
				early.close()
			}
		} finally {
			engine.close()
			if (previous == null) System.clearProperty("AniLife.mpv.library") else System.setProperty("AniLife.mpv.library", previous)
		}
	}

	@Test
	fun providerSubtitlesLoadOnlyWhenEnabledOrSelected() = runBlocking {
		val library = System.getenv("ANILIFE_TEST_MPV_LIBRARY")
		val ffmpegDir = System.getenv("ANILIFE_TEST_FFMPEG_DIR")
		assumeTrue(!library.isNullOrBlank() && !ffmpegDir.isNullOrBlank(), "Opt-in mpv/ffmpeg test")
		val suffix = if (System.getProperty("os.name").startsWith("Windows")) ".exe" else ""
		val video = root.resolve("no-subs.mkv")
		val subtitle = root.resolve("english.srt")
		val alternate = root.resolve("french.srt")
		Files.writeString(subtitle, "1\n00:00:00,000 --> 00:00:10,000\nEnglish\n")
		Files.writeString(alternate, "1\n00:00:00,000 --> 00:00:10,000\nFrench\n")
		val process = ProcessBuilder(Path.of(ffmpegDir!!, "ffmpeg$suffix").toString(), "-v", "error", "-y", "-f", "lavfi", "-i", "color=c=blue:s=160x90:r=5:d=15", "-c:v", "mpeg4", video.toString()).redirectErrorStream(true).start()
		assertTrue(process.waitFor(30, TimeUnit.SECONDS), "ffmpeg timed out")
		assertEquals(0, process.exitValue(), process.inputStream.bufferedReader().readText())
		val sources = listOf(AnimeSubtitleSource(subtitle.toString(), "English", "en"), AnimeSubtitleSource(alternate.toString(), "French", "fr"))
		val previous = System.getProperty("AniLife.mpv.library")
		System.setProperty("AniLife.mpv.library", library!!)
		try {
			val enabled = MpvPlaybackEngine(url = video.toString(), serverSubtitles = sources, subtitleLanguage = "fr", renderWidth = 160, renderHeight = 90)
			try {
				enabled.start()
				withTimeout(15_000) { while (enabled.subtitleTracks.none { it.selected }) delay(50) }
				assertEquals("French", enabled.subtitleTracks.single().label)
				enabled.addSubtitle(sources.first())
				withTimeout(10_000) { while (enabled.subtitleTracks.none { it.label == "English" && it.selected }) delay(50) }
			} finally { enabled.close() }
			val disabled = MpvPlaybackEngine(url = video.toString(), serverSubtitles = sources, subtitlesByDefault = false, renderWidth = 160, renderHeight = 90)
			try {
				disabled.start()
				withTimeout(15_000) { while (disabled.currentLoadedUrl == null) delay(50) }
				assertTrue(disabled.subtitleTracks.isEmpty())
				disabled.addSubtitle(sources.first())
				withTimeout(10_000) { while (disabled.subtitleTracks.none { it.selected }) delay(50) }
				val other = Files.copy(video, root.resolve("other.mkv")).toString()
				disabled.switchSource(other, emptyMap(), emptyList(), null)
				withTimeout(10_000) { while (disabled.currentLoadedUrl != other) delay(50) }
				assertTrue(disabled.subtitleTracks.isEmpty(), "A previous stream's external subtitles leaked into the new file")
			} finally { disabled.close() }
		} finally {
			if (previous == null) System.clearProperty("AniLife.mpv.library") else System.setProperty("AniLife.mpv.library", previous)
		}
	}
}
