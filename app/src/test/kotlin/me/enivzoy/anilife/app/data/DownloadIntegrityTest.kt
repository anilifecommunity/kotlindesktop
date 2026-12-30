package me.enivzoy.anilife.app.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import me.enivzoy.anilife.core.model.AnimeCard
import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.TimeUnit
import kotlin.test.*

class DownloadIntegrityTest {
    @TempDir lateinit var root: Path

    private fun item(): LocalEpisode {
        val folder = Files.createDirectories(root.resolve("Road"))
        Files.createDirectories(folder.resolve("Resources"))
        Files.writeString(folder.resolve("Resources/info.json"), """{"animeId":42}""")
        val path = Files.writeString(folder.resolve("Road - E1 [Dub].mkv"), "original")
        return LocalEpisode(AnimeCard(42, "Road"), 1.0, "dub", path, 9)
    }

    @Test
    fun smallerThanRegisteredFileIsIncompleteButOnlyManagedDownloadsCanBeRepaired() = runBlocking {
        val item = item()
        val found = checkEpisodeIntegrity(item, root)
        assertEquals(IntegrityIssue.Incomplete, found.issue)
        assertNotNull(found.repair)
        assertNull(checkEpisodeIntegrity(item, root.resolve("Elsewhere")).repair)
        assertNull(checkEpisodeIntegrity(item.copy(anime = item.anime.copy(isAdult = true)), root).repair)
        assertNull(checkEpisodeIntegrity(item.copy(audio = "sub"), root).repair)
        assertNull(checkEpisodeIntegrity(item.copy(anime = AnimeCard(43, "Road")), root).repair)
        assertNull(checkEpisodeIntegrity(item.copy(anime = AnimeCard(Long.MAX_VALUE, "Road")), root).repair)
        Files.writeString(item.path.parent.resolve(".anilife-collection"), "")
        assertEquals(IntegrityIssue.Unreadable, checkEpisodeIntegrity(item, root).issue)
        val missing = checkEpisodeIntegrity(item.copy(path = root.resolve("absent")), root)
        assertEquals(IntegrityIssue.Missing, missing.issue)
        assertNull(missing.repair)
    }

    @Test
    fun failedCancelledAndStaleRepairsKeepTheOriginalAndDeleteStaging() = runBlocking {
        val item = item()
        val repair = assertNotNull(checkEpisodeIntegrity(item, root).repair)
        suspend fun prepare(dir: Path) = item.copy(path = Files.writeString(dir.resolve("episode.mkv"), "new video"))
        assertFailsWith<SourceException> { repair.replace({ IntegrityIssue.Corrupt }, ::prepare) }
        assertFailsWith<CancellationException> { repair.replace({ throw CancellationException() }, ::prepare) }
        assertEquals("original", Files.readString(item.path))
        assertFailsWith<IllegalStateException> {
            repair.replace({ Files.writeString(item.path, "changed on disk"); null }, ::prepare)
        }
        assertEquals("changed on disk", Files.readString(item.path))
        Files.list(item.path.parent).use { paths -> assertEquals(2L, paths.count()) }
    }

    @Test
    fun verifiedReplacementKeepsTheSamePathAndUpdatesTheActualSize() = runBlocking {
        val item = item()
        val repair = assertNotNull(checkEpisodeIntegrity(item, root).repair)
        val result = repair.replace({ path ->
            assertEquals("original", Files.readString(item.path))
            assertEquals("new video", Files.readString(path))
            null
        }) { dir -> item.copy(path = Files.writeString(dir.resolve("episode.mkv"), "new video")) }
        assertEquals(item.path, result.path)
        assertEquals("new video", Files.readString(result.path))
        assertEquals(9L, result.bytes)
    }

    @Test
    fun repairQueuesOnlyOnceAndNeverRestoresUnverifiedConsent() = runBlocking {
        val episode = item()
        val target = assertNotNull(checkEpisodeIntegrity(episode, root).repair)
        val done = CompletableDeferred<Unit>()
        val storage = DownloadQueueStore(root.resolve("queue.properties").toFile())
        val queue = DownloadQueueManager(null, this, runner = { _, _, _, _ ->
            error("A failed lookup cannot reach the writer")
        }, performance = SeriesProviderPerformanceStore(root.resolve("perf").toFile()))
        assertFalse(queue.enqueueRepair(target, 1))
        queue.restorePending(storage, allowResume = true) { request, _ ->
            assertEquals(episode.anime.id, request.anime?.id)
            assertEquals(episode.audio, request.audio)
            done.await()
            null
        }
        assertTrue(queue.enqueueRepair(target, 1))
        assertFalse(queue.enqueueRepair(target, 1))
        done.complete(Unit)
        withTimeout(5000) { queue.jobs.first { it.single().status == DownloadStatus.Failed } }
        assertTrue(storage.read().isEmpty())
        assertEquals("original", Files.readString(episode.path))
    }

    @Test
    fun generatedClipsDetectMissingAudioAndBadMedia() = runBlocking {
        val ffmpeg = DirectMediaDownloader.findFfmpeg()
        assumeTrue(ffmpeg != null && DirectMediaDownloader.findFfprobe() != null, "Requires managed FFmpeg and FFprobe")
        val item = item().copy(bytes = 0)
        assertEquals(IntegrityIssue.Corrupt, checkEpisodeIntegrity(item, root).issue)
        fun render(audio: Boolean) {
            val args = listOf(requireNotNull(ffmpeg), "-nostdin", "-loglevel", "error", "-y", "-f", "lavfi", "-i",
                "color=size=32x32:rate=2:duration=1") +
                (if (audio) listOf("-f", "lavfi", "-i", "anullsrc=d=1", "-c:a", "aac") else emptyList()) +
                listOf("-c:v", "mpeg4", item.path.toString())
            val process = ProcessBuilder(args).redirectError(ProcessBuilder.Redirect.INHERIT).start()
            try {
                assertTrue(process.waitFor(30, TimeUnit.SECONDS))
                assertEquals(0, process.exitValue())
            } finally {
                if (process.isAlive) process.destroyForcibly()
            }
        }
        render(false)
        assertEquals(IntegrityIssue.MissingAudio, checkEpisodeIntegrity(item, root).issue)
        render(true)
        assertNull(checkEpisodeIntegrity(item, root).issue)
    }
}
