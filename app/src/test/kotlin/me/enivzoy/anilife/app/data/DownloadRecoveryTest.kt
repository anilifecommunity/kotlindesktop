package me.enivzoy.anilife.app.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import me.enivzoy.anilife.core.model.AnimeCard
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DownloadRecoveryTest {
    private val anime = AnimeCard(21, "Episode test", malId = 15, cover = "https://img.example/art?token=secret")
    private val fresh = AnimeVideoSource("Provider", "Server", "Dub", "hls", "720p",
        "https://example.test/new.m3u8", mapOf("Authorization" to "fresh"))

    @Test
    fun restartRestoresInterruptedAndQueuedEpisodesOnlyWithFreshSources(@TempDir root: Path) = runBlocking {
        val file = root.resolve("queue.properties").toFile()
        val storage = DownloadQueueStore(file)
        val parent = Job()
        val started = CompletableDeferred<Unit>()
        val history = SeriesProviderPerformanceStore(root.resolve("perf").toFile())
        val first = DownloadQueueManager(null, CoroutineScope(coroutineContext + parent), 1, runner = { _, _, _, _ ->
            started.complete(Unit)
            awaitCancellation()
        }, performance = history)
        first.restorePending(storage, allowResume = false) { _, _ -> error("unexpected") }
        val ids = (1..3).map { number ->
            first.enqueue(anime.title, number.toDouble(), "", "dub", root, anime,
                maxHeight = 720, batchSize = 3, preferredServer = "Server", audioLanguage = "es", switchServers = true, strictResolution = true,
                resolve = { fresh.copy(url = "https://example.test/old.m3u8?token=secret") })
        }
        withTimeout(5000) { started.await() }
        first.cancel(ids.last())
        first.enqueue("Direct", 4.0, "https://example.test/direct.mp4", "sub", root)
        first.enqueue("Private", 5.0, "", "dub", root, anime.copy(isAdult = true), resolve = { fresh })
        first.enqueue("Smart", 6.0, "", "dub", root, anime, resolve = { fresh }, onDownloaded = { _, _ -> })
        parent.cancelAndJoin()
        assertEquals(ids.take(2), storage.read().map { it.id })
        for (secret in listOf("secret", "Authorization", "https", "Private", "Direct", "Smart")) {
            assertFalse(file.readText().contains(secret), secret)
        }
        val attempted = mutableListOf<Double>()
        val queue = DownloadQueueManager(null, this, concurrency = 1, runner = { job, url, headers, _ ->
            assertEquals(fresh.url, url)
            assertEquals(fresh.headers, headers)
            attempted += job.episode
            LocalEpisode(anime, job.episode, job.audio, root.resolve("episode.mp4"), 100)
        }, performance = history)
        queue.restorePending(storage, false) { job, exclusions ->
            assertTrue(exclusions.forceRefresh)
            assertEquals("es", job.audioLanguage)
            assertEquals("Server", job.preferredServer)
            assertTrue(job.switchServers && job.strictResolution)
            assertEquals(720, job.maxHeight)
            assertEquals(15L, job.anime?.malId)
            fresh
        }
        assertTrue(queue.jobs.value.isEmpty())
        repeat(2) { queue.restorePending(storage, true) { _, _ -> error("already attached") } }
        withTimeout(5000) { queue.jobs.first { jobs -> jobs.size == 2 && jobs.all { it.status == DownloadStatus.Done } } }
        assertEquals(listOf(1.0, 2.0), attempted)
        assertTrue(storage.read().isEmpty())
    }

    @Test
    fun failedEpisodesWaitForManualRetryAndClearFinishedRemovesThem(@TempDir root: Path) = runBlocking {
        val storage = DownloadQueueStore(root.resolve("queue.properties").toFile())
        val queue = DownloadQueueManager(null, this, runner = { _, _, _, _ -> error("unexpected") })
        queue.restorePending(storage, true) { _, _ -> null }
        queue.enqueue(anime.title, 1.0, "", "sub", root, anime, resolve = { error("private message") })
        withTimeout(5000) { queue.jobs.first { it.single().status == DownloadStatus.Failed } }
        val reopened = DownloadQueueManager(null, this, runner = { _, _, _, _ -> error("unexpected") })
        reopened.restorePending(storage, true) { _, _ -> error("unexpected") }
        val job = reopened.jobs.value.single()
        assertEquals(DownloadStatus.Failed, job.status)
        assertFalse(job.error.orEmpty().contains("private"))
        reopened.clearFinished()
        assertTrue(storage.read().isEmpty())
    }
}
