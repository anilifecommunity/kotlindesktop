package me.enivzoy.anilife.app.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import me.enivzoy.anilife.core.model.AnimeCard
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DownloadQueueNotificationTest {
    private val episode = LocalEpisode(
        anime = AnimeCard(id = 1, title = "Test"),
        episode = 1.0,
        audio = "sub",
        path = Path.of("C:/anime/Test.mkv"),
        bytes = 42,
    )

    private fun enqueue(queue: DownloadQueueManager, title: String = "Test"): String = queue.enqueue(
        title = title, episode = 1.0, url = "https://example.test/video?token=secret",
        audio = "sub", downloadRoot = Path.of("C:/anime"),
        headers = mapOf("Authorization" to "secret"),
    )

    @Test
    fun successEmitsOnceAfterProgressAndDuplicateEnqueue() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val events = mutableListOf<DownloadTerminalEvent>()
        val queue = DownloadQueueManager(null, this, runner = { _, _, _, progress ->
            progress(1, 42, null)
            progress(21, 42, null)
            started.complete(Unit)
            finish.await()
            progress(42, 42, null)
            episode
        }, onTerminalEvent = { events += it })
        assertTrue(events.isEmpty())
        val id = enqueue(queue)
        started.await()
        assertEquals(id, enqueue(queue))
        assertTrue(events.isEmpty())
        finish.complete(Unit)
        awaitStatus(queue, id, DownloadStatus.Done)
        assertEquals(listOf(DownloadTerminalEvent(id, "Test", 1.0, "sub", DownloadEventOutcome.Success)), events)
        queue.clearFinished()
        assertEquals(1, events.size)
    }

    @Test
    fun eventIncludesAvailableSeriesMetadataWithoutCoverUrlsOrPaths() = runBlocking {
        val events = mutableListOf<DownloadTerminalEvent>()
        val queue = DownloadQueueManager(null, this, runner = { _, _, _, _ -> episode }, onTerminalEvent = { events += it })
        val first = queue.enqueue(
            title = "First", episode = 1.0, url = "https://example.test/video", audio = "sub",
            downloadRoot = Path.of("C:/anime"), anime = AnimeCard(id = 123, title = "First", cover = "cover-id"),
        )
        val second = queue.enqueue(
            title = "Second", episode = 1.0, url = "https://example.test/video", audio = "sub",
            downloadRoot = Path.of("C:/anime"), anime = AnimeCard(id = 456, title = "Second", cover = "https://example.test/cover.jpg"),
        )
        awaitStatus(queue, first, DownloadStatus.Done)
        awaitStatus(queue, second, DownloadStatus.Done)
        assertEquals(123L, events.single { it.jobId == first }.animeId)
        assertEquals("cover-id", events.single { it.jobId == first }.cover)
        assertEquals(456L, events.single { it.jobId == second }.animeId)
        assertEquals(null, events.single { it.jobId == second }.cover)
    }

    @Test
    fun failureContainsNoExceptionOrSourceDetailsAndRetryEmitsNewOutcome() = runBlocking {
        val events = mutableListOf<DownloadTerminalEvent>()
        var attempts = 0
        val queue = DownloadQueueManager(null, this, runner = { _, _, _, _ ->
            attempts++
            if (attempts == 1) error("secret token and private path")
            episode
        }, onTerminalEvent = { events += it })
        val id = enqueue(queue)
        awaitStatus(queue, id, DownloadStatus.Failed)
        assertEquals(listOf(DownloadTerminalEvent(id, "Test", 1.0, "sub", DownloadEventOutcome.Failure)), events)
        assertFalse(events.single().toString().contains("secret"))
        queue.retry(id)
        awaitStatus(queue, id, DownloadStatus.Done)
        assertEquals(listOf(DownloadEventOutcome.Failure, DownloadEventOutcome.Success), events.map { it.outcome })
        assertEquals(listOf(id, id), events.map { it.jobId })
    }

    @Test
    fun cancellationOfRunningAndQueuedJobsDoesNotEmit() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val events = mutableListOf<DownloadTerminalEvent>()
        val queue = DownloadQueueManager(null, this, concurrency = 1, runner = { _, _, _, _ ->
            started.complete(Unit)
            try {
                awaitCancellation()
            } catch (_: CancellationException) {
                throw IllegalStateException("failure after cancellation")
            }
        }, onTerminalEvent = { events += it })
        val running = enqueue(queue)
        started.await()
        val queued = enqueue(queue, "Other")
        queue.cancel(queued)
        queue.cancel(running)
        delay(50)
        assertEquals(DownloadStatus.Cancelled, queue.jobs.value.single { it.id == running }.status)
        assertEquals(DownloadStatus.Cancelled, queue.jobs.value.single { it.id == queued }.status)
        assertTrue(events.isEmpty())
    }

    @Test
    fun cancellingParentCancelsJobsWaitingForPermits() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val parent = Job()
        val queue = DownloadQueueManager(null, CoroutineScope(coroutineContext + parent), concurrency = 1, runner = { _, _, _, _ ->
            started.complete(Unit)
            awaitCancellation()
        })
        enqueue(queue)
        started.await()
        enqueue(queue, "Queued")
        parent.cancelAndJoin()
        assertEquals(listOf(DownloadStatus.Cancelled, DownloadStatus.Cancelled), queue.jobs.value.map { it.status })
    }

    @Test
    fun parentCancellationDoesNotBecomeFailureWhenRunnerWrapsCancellation() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val parent = Job()
        val events = mutableListOf<DownloadTerminalEvent>()
        val queue = DownloadQueueManager(null, CoroutineScope(coroutineContext + parent), runner = { _, _, _, _ ->
            started.complete(Unit)
            try {
                awaitCancellation()
            } catch (_: CancellationException) {
                error("wrapped cancellation")
            }
        }, onTerminalEvent = { events += it })
        val id = enqueue(queue)
        started.await()
        parent.cancelAndJoin()
        assertEquals(DownloadStatus.Cancelled, queue.jobs.value.single { it.id == id }.status)
        assertTrue(events.isEmpty())
    }

    @Test
    fun automaticSourceRetriesEmitOnlyTheFinalOutcome() = runBlocking {
        val events = mutableListOf<DownloadTerminalEvent>()
        var attempts = 0
        val queue = DownloadQueueManager(null, this, runner = { _, _, _, _ ->
            attempts++
            if (attempts == 1) throw SourceException(SourceFailure.Forbidden, 403)
            episode
        }, onTerminalEvent = { events += it })
        val id = queue.enqueue(
            title = "Test", episode = 1.0, url = "", audio = "sub", downloadRoot = Path.of("C:/anime"),
            resolve = { exclusions ->
                val server = if (exclusions.urls.isEmpty()) "first" else "second"
                AnimeVideoSource(provider = "Imported", server = server, audio = "Sub", format = "hls",
                    quality = "1080p", url = "https://example.test/$server", headers = emptyMap())
            },
        )
        awaitStatus(queue, id, DownloadStatus.Done)
        assertEquals(2, attempts)
        assertEquals(listOf(DownloadEventOutcome.Success), events.map { it.outcome })
    }

    @Test
    fun failureCallbackExceptionDoesNotChangeFailureOrStopQueue() = runBlocking {
        var notifications = 0
        val queue = DownloadQueueManager(null, this, concurrency = 1, runner = { job, _, _, _ ->
            if (job.title == "Test") error("private failure")
            episode
        }, onTerminalEvent = {
            notifications++
            error("private notification failure")
        })
        val first = enqueue(queue)
        val second = enqueue(queue, "Other")
        awaitStatus(queue, first, DownloadStatus.Failed)
        awaitStatus(queue, second, DownloadStatus.Done)
        assertEquals(2, notifications)
        assertEquals(DownloadStatus.Failed, queue.jobs.value.single { it.id == first }.status)
    }

    @Test
    fun notificationFailuresCannotFailDownloadsOrBlockFollowUp() = runBlocking {
        var followUps = 0
        var notifications = 0
        val queue = DownloadQueueManager(null, this, runner = { _, _, _, _ -> episode }, onTerminalEvent = {
            notifications++
            throw CancellationException("sensitive callback details")
        })
        val first = queue.enqueue(
            title = "Test", episode = 1.0, url = "https://example.test/video", audio = "sub",
            downloadRoot = Path.of("C:/anime"), onDownloaded = { _, _ -> followUps++ },
        )
        awaitStatus(queue, first, DownloadStatus.Done)
        val second = enqueue(queue, "Other")
        awaitStatus(queue, second, DownloadStatus.Done)
        assertEquals(2, notifications)
        assertEquals(1, followUps)
        assertEquals(DownloadStatus.Done, queue.jobs.value.single { it.id == first }.status)
    }

    @Test
    fun cancellingFollowUpDoesNotUndoCompletedDownload() = runBlocking {
        val events = mutableListOf<DownloadTerminalEvent>()
        val queue = DownloadQueueManager(null, this, runner = { _, _, _, _ -> episode }, onTerminalEvent = { events += it })
        val id = queue.enqueue(
            title = "Test", episode = 1.0, url = "https://example.test/video", audio = "sub",
            downloadRoot = Path.of("C:/anime"), onDownloaded = { _, _ -> throw CancellationException() },
        )
        awaitStatus(queue, id, DownloadStatus.Done)
        assertEquals(DownloadStatus.Done, queue.jobs.value.single { it.id == id }.status)
        assertEquals(listOf(DownloadEventOutcome.Success), events.map { it.outcome })
    }

    private suspend fun awaitStatus(queue: DownloadQueueManager, id: String, status: DownloadStatus) {
        withTimeout(10_000) {
            while (queue.jobs.value.single { it.id == id }.status != status) delay(10)
        }
    }
}
