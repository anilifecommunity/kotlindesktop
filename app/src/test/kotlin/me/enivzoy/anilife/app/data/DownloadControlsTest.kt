package me.enivzoy.anilife.app.data

import java.nio.file.Path
import java.util.concurrent.atomic.AtomicLong
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import me.enivzoy.anilife.core.model.AnimeCard
import org.junit.jupiter.api.io.TempDir

class DownloadControlsTest {
    private val anime = AnimeCard(21L, "Example")
    private val sample = LocalEpisode(anime, 1.0, "sub", Path.of("example.mp4"), 42)

    private fun DownloadQueueManager.add(index: Int) =
        enqueue(anime.title, index.toDouble(), "https://example.test/$index.mp4", "sub", Path.of("local"))

    private suspend fun DownloadQueueManager.awaitDone() {
        withTimeout(5_000) { jobs.first { rows -> rows.all { it.status == DownloadStatus.Done } } }
    }

    @Test
    fun leavingAnEpisodeReleasesOnlyItsOwnLookupHold() = runBlocking {
        val queue = DownloadQueueManager(null, this, concurrency = 1, runner = { _, _, _, _ -> sample })
        val first = launch(start = CoroutineStart.UNDISPATCHED) { queue.prioritizePlaybackLookup() }
        val next = launch(start = CoroutineStart.UNDISPATCHED) { queue.prioritizePlaybackLookup() }
        queue.add(1)
        first.cancelAndJoin()
        assertEquals(DownloadStatus.Queued, queue.jobs.value.single().status)
        next.cancelAndJoin()
        queue.awaitDone()
    }

    @Test
    fun providerPriorityLeavesTheActiveWriterAndManualPausesAlone() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val starts = mutableListOf<Double>()
        val queue = DownloadQueueManager(null, this, concurrency = 1, runner = { job, _, _, _ ->
            starts += job.episode
            started.complete(Unit)
            finish.await()
            sample
        })
        queue.add(1)
        withTimeout(5_000) { started.await() }
        val lookup = launch(start = CoroutineStart.UNDISPATCHED) { queue.prioritizePlaybackLookup() }
        queue.add(2)
        val manual = queue.add(3)
        queue.pause(manual)
        finish.complete(Unit)
        withTimeout(5_000) { queue.jobs.first { it.first().status == DownloadStatus.Done } }
        assertEquals(listOf(1.0), starts)
        queue.setPlaybackBuffering(true)
        lookup.cancelAndJoin()
        assertEquals(DownloadStatus.Queued, queue.jobs.value[1].status)
        queue.setPlaybackBuffering(false)
        withTimeout(5_000) { queue.jobs.first { it[1].status == DownloadStatus.Done } }
        assertEquals(listOf(1.0, 2.0), starts)
        assertEquals(DownloadPause.User, queue.jobs.value.last().pauseReason)
        queue.resumeAll()
        queue.awaitDone()
        assertEquals(listOf(1.0, 2.0, 3.0), starts)
    }

    @Test
    fun reorderChangesExecutionOrderWithoutInterruptingTheCurrentWriter() = runBlocking {
        val starts = mutableListOf<Double>()
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val queue = DownloadQueueManager(null, this, concurrency = 1, runner = { job, _, _, _ ->
            starts.add(job.episode)
            started.complete(Unit)
            finish.await()
            sample
        })
        queue.add(1)
        withTimeout(5_000) { started.await() }
        val second = queue.add(2)
        val third = queue.add(3)
        queue.moveQueued(third, second)
        queue.moveQueued(second, "removed")
        finish.complete(Unit)
        queue.awaitDone()
        assertEquals(listOf(1.0, 3.0, 2.0), starts)
    }

    @Test
    fun rapidPauseResumeWaitsForCleanupAndDoesNotDuplicateEvents() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val settling = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        val events = mutableListOf<DownloadEventOutcome>()
        var starts = 0
        val queue = DownloadQueueManager(null, this, runner = { _, _, _, progress ->
            if (++starts == 1) {
                progress(5, 42, null)
                started.complete(Unit)
                try {
                    awaitCancellation()
                } finally {
                    withContext(NonCancellable) {
                        settling.complete(Unit)
                        release.await()
                    }
                }
            }
            sample
        }, onTerminalEvent = { events += it.outcome })
        val id = queue.add(1)
        withTimeout(5_000) { started.await() }
        try {
            queue.pause(id)
            assertEquals(DownloadPause.User, queue.jobs.value.single().pauseReason)
            assertEquals(id, queue.add(1))
            repeat(5) { queue.resume(id) }
            withTimeout(5_000) { settling.await() }
            assertEquals(1, starts)
            assertTrue(events.isEmpty())
        } finally {
            release.complete(Unit)
        }
        queue.awaitDone()
        assertEquals(2, starts)
        assertEquals(listOf(DownloadEventOutcome.Success), events)
    }

    @Test
    fun manualPauseSurvivesPlaybackRecoveryWhileTheRestResumes() = runBlocking {
        val first = CompletableDeferred<Unit>()
        val starts = mutableListOf<Double>()
        val queue = DownloadQueueManager(null, this, concurrency = 1, runner = { job, _, _, _ ->
            starts.add(job.episode)
            if (starts.size == 1) {
                first.complete(Unit)
                awaitCancellation()
            }
            sample
        })
        val episode = queue.add(1)
        withTimeout(5_000) { first.await() }
        queue.setPlaybackBuffering(true)
        val manual = queue.add(2)
        queue.pause(manual)
        withTimeout(5_000) { queue.jobs.first { rows -> rows.first { it.id == episode }.pauseReason == DownloadPause.Playback } }
        queue.setPlaybackBuffering(false)
        withTimeout(5_000) { queue.jobs.first { rows -> rows.first { it.id == episode }.status == DownloadStatus.Done } }
        assertEquals(DownloadPause.User, queue.jobs.value.last().pauseReason)
        assertEquals(listOf(1.0, 1.0), starts)
        queue.resumeAll()
        queue.awaitDone()
        assertEquals(listOf(1.0, 1.0, 2.0), starts)
    }

    @Test
    fun bufferingDoesNotCancelAStreamThatMustRestartFromScratch() = runBlocking {
        val started = CompletableDeferred<Unit>()
        val finish = CompletableDeferred<Unit>()
        val queue = DownloadQueueManager(null, this, runner = { job, _, _, _ ->
            if (job.episode == 1.0) {
                started.complete(Unit)
                finish.await()
            } else awaitCancellation()
            sample
        })
        queue.enqueue("Example", 1.0, "https://example.test/a.m3u8", "sub", Path.of("local"))
        val direct = queue.add(2)
        try {
            withTimeout(5_000) { started.await() }
            queue.setPlaybackBuffering(true)
            withTimeout(5_000) { queue.jobs.first { rows -> rows.last().pauseReason == DownloadPause.Playback } }
            assertEquals(DownloadStatus.Running, queue.jobs.value.first().status)
        } finally {
            queue.cancel(direct)
            queue.setPlaybackBuffering(false)
            finish.complete(Unit)
        }
        withTimeout(5_000) { queue.jobs.first { rows -> rows.first().status == DownloadStatus.Done } }
        Unit
    }

    @Test
    fun diskReserveIsCheckedBeforeStartingAndWhileRunning() = runBlocking {
        val free = AtomicLong(0)
        var starts = 0
        val running = CompletableDeferred<Unit>()
        val queue = DownloadQueueManager(null, this, freeBytes = { free.get() }, runner = { _, _, _, _ ->
            if (++starts == 1) {
                running.complete(Unit)
                awaitCancellation()
            }
            sample
        })
        val id = queue.add(1)
        withTimeout(5_000) { queue.jobs.first { it.single().pauseReason == DownloadPause.LowStorage } }
        assertEquals(0, starts)
        free.set(1L shl 30)
        queue.resume(id)
        withTimeout(5_000) { running.await() }
        free.set(0)
        withTimeout(5_000) { queue.jobs.first { it.single().pauseReason == DownloadPause.LowStorage } }
        free.set(1L shl 30)
        queue.resume(id)
        queue.awaitDone()
        assertEquals(2, starts)
    }

    @Test
    fun manualPausesAndQueueOrderSurviveRestartButBufferingDoesNot(@TempDir root: Path) = runBlocking {
        val store = DownloadQueueStore(root.resolve("queue").toFile())
        val queue = DownloadQueueManager(null, this, concurrency = 1, runner = { _, _, _, _ -> sample })
        queue.restorePending(store, true) { _, _ -> error("unexpected") }
        queue.setPlaybackBuffering(true)
        val ids = (1..2).map {
            queue.enqueue(anime.title, it.toDouble(), "", "sub", root, anime, resolve = { error("should not resolve") })
        }
        queue.pauseAll()
        queue.moveQueued(ids.last(), ids.first())
        queue.setPlaybackBuffering(false)
        val reopened = DownloadQueueManager(null, this, runner = { _, _, _, _ -> sample })
        reopened.restorePending(store, true) { _, _ -> error("paused transfers should never start") }
        assertEquals(ids.reversed(), reopened.jobs.value.map { it.id })
        assertTrue(reopened.jobs.value.all { it.pauseReason == DownloadPause.User })
        reopened.setPlaybackBuffering(true)
        reopened.resumeAll()
        assertTrue(store.read().all { it.pauseReason == null })
        ids.forEach(reopened::cancel)
        reopened.setPlaybackBuffering(false)
        assertTrue(store.read().isEmpty())
    }
}
