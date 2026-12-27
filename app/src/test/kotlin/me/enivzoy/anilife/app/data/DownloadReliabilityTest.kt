package me.enivzoy.anilife.app.data

import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import java.security.MessageDigest
import java.util.HexFormat
import java.util.UUID
import org.junit.jupiter.api.io.TempDir
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class DownloadReliabilityTest {
    @Test
    fun separateAudioFilesKeepTheirEpisodeNumbers(@TempDir root: Path) {
        for (direct in listOf(false, true)) {
            fun destination(audio: String) = if (direct)
                DirectMediaDownloader.directDestination("https://example.test/file.mp4", "Test", 2.5, "Title", root, audio)
            else DirectMediaDownloader.streamDestination("Test", 2.5, "Title", root, audio)
            val sub = destination("sub")
            val dub = destination("dub")
            assertNotEquals(sub, dub)
            assertTrue(sub.name.contains("[Sub]") && dub.name.contains("[Dub]"))
            assertEquals(2.5, MediaAutoDetector.episodeNumber(dub.name))
        }
    }

    @Test
    fun concurrentEpisodesShareOneSeriesIndexWithoutLosingAudioVariants(@TempDir root: Path) {
        val anime = me.enivzoy.anilife.core.model.AnimeCard(id = 10L, title = "Concurrent")
        val workers = java.util.concurrent.Executors.newFixedThreadPool(4)
        try {
            val results = (1..12).flatMap { number ->
                listOf("sub", "dub").map { audio ->
                    workers.submit<LocalEpisode> {
                        val episode = number.toDouble()
                        val file = DirectMediaDownloader.streamDestination(anime.title, episode, null, root, audio)
                        file.writeText("fixture")
                        DirectMediaDownloader.finalizeDownload(file, root, anime.title, episode, audio, anime, null)
                    }
                }
            }.map { it.get(20, java.util.concurrent.TimeUnit.SECONDS) }
            root.resolve("Concurrent/Concurrent - E20 [Dub].mkv.part.ts").toFile().writeText("incomplete")
            val discovered = LocalDownloadDiscovery.scan(root)
            assertEquals(24, discovered.size)
            assertEquals(results.map { it.episode to it.audio }.toSet(), discovered.map { it.episode to it.audio }.toSet())
            assertEquals(listOf(SavedLibHint(10L, anime.title, 12.0)), AutoDetectMatcher.readSavedLib(root))
        } finally {
            workers.shutdownNow()
        }
    }

    @Test
    fun missingVerifierIsALocalErrorOnlyWhenExactResolutionIsRequired() {
        assertNull(downloadVerifier(null, null))
        assertEquals("ffprobe", downloadVerifier(720, "ffprobe"))
        val error = assertFailsWith<IllegalStateException> { downloadVerifier(720, null) }
        assertTrue(error.message.orEmpty().contains("ffprobe"))
    }

    @Test
    fun checksActualTracksHeightAndDurationBeforePublishing() {
        val media = inspectMedia("""{"streams":[{"codec_type":"video","height":720},{"codec_type":"audio"}],"format":{"duration":"179.6"}}""")
        media.check(true, 720, 180.0)
        assertEquals(SourceFailure.QualityMismatch, assertFailsWith<SourceException> { media.check(true, 1080, null) }.reason)
        assertFailsWith<SourceException> { media.check(true, null, 200.0) }
        assertFailsWith<SourceException> { media.copy(audio = false).check(true, null, null) }
        assertFailsWith<SourceException> { inspectMedia("""{"streams":[{"codec_type":"audio"}]}""").check(false, null, null) }
        assertFailsWith<SourceException> {
            inspectMedia("""{"streams":[{"codec_type":"video","height":720,"disposition":{"attached_pic":1}}]}""")
                .check(false, null, null)
        }
    }

    @Test
    fun aMillionProgressEventsOnlyReachTheMeterAtTheExistingUiCadence() {
        var now = 0L
        val meter = TransferMeter { now }
        var calls = 0
        var speed: Long? = null
        val reporter = DownloadProgressReporter({ now }) { downloaded, _, _ ->
            calls++
            speed = meter.sample(downloaded)
        }
        repeat(1_000_000) {
            now = it * 10_000L
            reporter.report(it.toLong(), null, null)
        }
        reporter.close()
        assertEquals(100, calls)
        assertEquals(100_000L, speed)
    }

    @Test
    fun rateIgnoresResumeBytesAndResetsOnFallback() {
        var time = 0L
        val meter = TransferMeter { time }
        assertNull(meter.sample(100_000))
        time += 1_000_000_000
        assertEquals(2000L, meter.sample(102_000))
        assertEquals(2L, estimateDownloadSeconds(102_000, 105_000, null, 2000))
        assertEquals(51L, estimateDownloadSeconds(102_000, null, 0.5f, 2000))
        assertNull(estimateDownloadSeconds(102_000, null, null, 2000))
        assertNull(meter.sample(10))
    }

    @Test
    fun compatibilityOnlyUsesMatchingVodPartsAndCleanupRespectsQueue(@TempDir root: Path) {
        val uri = URI("https://example.test/video.m3u8")
        val text = "#EXTM3U\n#EXTINF:6.0,\npart.ts\n#EXT-X-ENDLIST"
        val playlist = requireNotNull(HlsSource.parseMediaPlaylist(text, uri))
        assertEquals(6.0, playlist.expectedSeconds)
        val key = "anilife-${UUID.randomUUID()}"
        val dir = Files.createDirectories(root.resolve("key_$key/hls-segments"))
        val marker = Files.writeString(dir.resolve(".playlist-id"), requireNotNull(playlist.manifestId))
        val url = playlist.segments.single().url
        val hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest("0|$url".toByteArray()))
        val bytes = ByteArray(188).also { it[0] = 0x47 }
        val part = Files.write(dir.resolve("seg-000000-$hash.part"), bytes)
        val cache = requireNotNull(DownloadParts.open(key, playlist, root))
        val output = java.io.ByteArrayOutputStream()
        assertEquals(188L, cache.copyTo(0, url, output))
        assertContentEquals(bytes, output.toByteArray())
        assertNull(cache.copyTo(0, uri.resolve("other.ts"), output))
        assertNull(DownloadParts.open(key, playlist.copy(manifestId = "a".repeat(64)), root))
        assertNull(HlsSource.parseMediaPlaylist(text.substringBefore("#EXT-X-ENDLIST"), uri)?.manifestId)
        assertTrue(scanDownloadParts(root).isEmpty())
        val unrelated = Files.writeString(root.resolve("owned-by-user.part"), "keep")
        listOf(marker, part).forEach { Files.setLastModifiedTime(it, FileTime.fromMillis(1)) }
        val stale = scanDownloadParts(root)
        assertEquals(188L, stale.single().bytes)
        assertFailsWith<IllegalStateException> { cleanDownloadParts(root, stale) { true } }
        Files.setLastModifiedTime(part, FileTime.fromMillis(System.currentTimeMillis()))
        assertEquals(0L, cleanDownloadParts(root, stale) { false })
        Files.setLastModifiedTime(part, FileTime.fromMillis(1))
        assertEquals(188L, cleanDownloadParts(root, stale) { false })
        assertTrue(Files.exists(unrelated))
    }
}
