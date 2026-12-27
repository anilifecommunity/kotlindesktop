package me.enivzoy.anilife.app.data

import java.nio.file.Path
import java.time.Duration
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import me.enivzoy.anilife.core.model.AnimeCard
import org.junit.jupiter.api.io.TempDir

class DownloadServerMemoryTest {
    private val anime = AnimeCard(id = 42, title = "Series")
    private val job = DownloadJob(title = "Series", episode = 1.0, url = "", audio = "dub",
        downloadRoot = null, anime = anime, maxHeight = 360, audioLanguage = "en")
    private val target = DownloadTarget(360, "Auto")
    private val sources = listOf("silent", "other", "working").map {
        AnimeVideoSource(it, "server", "Dub", "hls", null, "https://example.test/$it.m3u8", emptyMap())
    }
    private val priority = sources.map { ServerPreference(it.provider, it.server) }
    private val empty = DownloadSourceExclusions()

    @Test fun preferValidatedMediaWithoutOverridingPinnedDisabledOrExplicitServers() {
        val memory = DownloadServerMemory()
        memory.record(job, sources.first(), false)
        val failed = memory.hints(job, empty)
        assertEquals(sources[1], pickDownloadSource(sources, target, failed, priority))
        assertEquals(sources.first(), pickDownloadSource(sources.take(1), target, failed, priority))
        memory.record(job, sources.last(), true)
        val hints = memory.hints(job.copy(episode = 3.0), empty)
        assertEquals(sources.last(), pickDownloadSource(sources, target, hints, priority))
        assertEquals(sources[1], pickDownloadSource(sources, target, hints,
            priority.map { it.copy(enabled = it.provider != "working") }))
        assertEquals(sources.first(), pickDownloadSource(sources, target, hints,
            priority.mapIndexed { i, item -> if (i == 0) item.copy(pinnedPosition = 0) else item }))
        assertEquals(sources.first(), pickDownloadSource(sources, target.copy(server = "silent"), hints, priority))
        assertEquals(empty, memory.hints(job.copy(preferredServer = "silent"), empty))
        val exclusions = empty.copy(servers = setOf(downloadServerIdentity(sources.last())))
        assertNull(memory.hints(job, exclusions).preferredDownload)
    }

    @Test fun keepHintsPrivateScopedTemporaryAndRecoverable() {
        var now = 0L
        val memory = DownloadServerMemory { now }
        memory.record(job, sources.first(), false)
        memory.record(job.copy(anime = anime.copy(isAdult = true)), sources.last(), true)
        memory.record(job, sources.last().copy(isAdult = true), true)
        for (unrelated in listOf(job.copy(anime = anime.copy(id = 55)), job.copy(anime = anime.copy(isAdult = true)),
            job.copy(audio = "sub"), job.copy(audioLanguage = "de"), job.copy(maxHeight = 720),
            job.copy(strictResolution = true), job.copy(anime = null))) {
            assertEquals(empty, memory.hints(unrelated, empty))
        }
        now += Duration.ofMinutes(11).toNanos()
        assertEquals(empty, memory.hints(job, empty))
        memory.record(job, sources.first(), false)
        memory.record(job, sources.first(), true)
        val recovered = memory.hints(job, empty)
        assertTrue(recovered.recentlyInvalid.isEmpty())
        assertEquals(downloadServerIdentity(sources.first()), recovered.preferredDownload)
        now += Duration.ofHours(3).toNanos()
        assertEquals(empty, memory.hints(job, empty))
    }

    @Test fun aBatchSwitchesAndTheNextEpisodeUsesTheWinner(@TempDir root: Path) = runBlocking {
        val attempts = mutableListOf<String>()
        val transferring = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        val store = SeriesProviderPerformanceStore(root.resolve("history").toFile())
        val queue = DownloadQueueManager(null, this, concurrency = 1, performance = store, runner = { row, _, _, _ ->
            attempts += requireNotNull(row.provider)
            if (row.provider == "silent") throw SourceException(SourceFailure.MissingAudio)
            if (row.provider == "other") throw SourceException(SourceFailure.InvalidMedia)
            if (row.episode == 1.0) {
                transferring.complete(Unit)
                resume.await()
            }
            LocalEpisode(anime, row.episode, row.audio, root.resolve("test.mkv"), bytes = 42)
        })
        val notices = mutableListOf<DownloadSwitchReason?>()
        for (episode in 1..2) {
            queue.enqueue("Series", episode.toDouble(), "", "dub", root, anime, maxHeight = 360,
                batchSize = 2, audioLanguage = "en", resolve = { exclusions ->
                    notices += queue.jobs.value.single { it.episode == episode.toDouble() }.switchReason
                    pickDownloadSource(sources, target, exclusions, priority)
                })
        }
        try {
            withTimeout(5_000) { transferring.await() }
            assertEquals(DownloadSwitchReason.InvalidMedia, queue.jobs.value.first().switchReason)
        } finally {
            resume.complete(Unit)
        }
        val jobs = withTimeout(5_000) { queue.jobs.first { rows -> rows.all { it.status == DownloadStatus.Done } } }
        assertTrue(jobs.all { it.switchReason == null })
        assertEquals(listOf("silent", "other", "working", "working"), attempts)
        assertEquals(listOf(null, DownloadSwitchReason.MissingAudio, DownloadSwitchReason.InvalidMedia, null), notices)
        assertNull(store.get(providerAudioKey(anime.id.toString(), true, "en"), "silent"))
    }

    @Test fun learnedWinnerRunsFirstEvenWhenOtherServersWouldFillTheProbeBudget(@TempDir root: Path) = runBlocking {
        val store = SeriesProviderPerformanceStore(root.resolve("history").toFile())
        val selector = SmartProviderSelector(store, maxParallel = 1)
        val attempts = mutableListOf<String>()
        val hints = empty.copy(preferredDownload = downloadServerIdentity(sources.last()))
        selector.select("series", sources.map { it.provider }, false, ProviderSelectionMode.DOWNLOAD,
            downloadHints = hints) { provider ->
            attempts += provider
            sources.filter { it.provider == provider }
        }
        assertEquals(listOf("working"), attempts)
    }
}
