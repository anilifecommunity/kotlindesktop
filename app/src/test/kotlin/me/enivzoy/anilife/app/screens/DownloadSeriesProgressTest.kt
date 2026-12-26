package me.enivzoy.anilife.app.screens

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertNotEquals
import java.nio.file.Path
import me.enivzoy.anilife.app.data.LocalEpisode
import me.enivzoy.anilife.app.data.DownloadJob
import me.enivzoy.anilife.app.data.DownloadStatus
import me.enivzoy.anilife.core.model.AnimeCard

class DownloadSeriesProgressTest {
	@Test
	fun bulkRetryOnlyTargetsMissingFailuresForThisSeriesInEpisodeOrder() {
		val anime = AnimeCard(42, "Example")
		val failed = DownloadJob(title = anime.title, episode = 1.0, url = "", audio = "sub", downloadRoot = null,
			anime = anime, status = DownloadStatus.Failed)
		val jobs = listOf(
			failed.copy(id = "later", episode = 5.0),
			failed.copy(id = "older", episode = 2.5),
			failed.copy(id = "latest", episode = 2.5),
			failed.copy(id = "saved"),
			failed.copy(id = "replaced", episode = 3.0),
			failed.copy(id = "active", episode = 3.0, status = DownloadStatus.Running),
			failed.copy(id = "cancelled", episode = 4.0, status = DownloadStatus.Cancelled),
			failed.copy(id = "other", episode = 6.0, anime = anime.copy(id = 43)),
		)
		val saved = LocalEpisode(anime, 1.0, "sub", Path.of("episode.mp4"), 100)
		val retries = retryableSeriesFailures(seriesQueueJobs(jobs, anime), listOf(saved))
		assertEquals(listOf("latest", "later"), retries.map(DownloadJob::id))
	}

	@Test
	fun completedFilesAreVisibleBeforeIndexingAndAppearOnlyOnceAfterwards() {
		val episode = LocalEpisode(AnimeCard(42, "Example"), 1.0, "sub", Path.of("original.mp4"), 100)
		val indexed = episode.copy(episodeTitle = "From the library")
		assertEquals(listOf(episode), visibleDownloads(emptyList(), listOf(episode)))
		assertEquals(listOf(indexed), visibleDownloads(listOf(indexed), listOf(episode)))
	}

	@Test
	fun episodeSelectionsDistinguishFilesWithIdenticalEpisodeAndAudio() {
		val episode = LocalEpisode(AnimeCard(42, "Example"), 1.0, "sub", Path.of("original.mp4"), 100)
		assertNotEquals(downloadEpisodeKey(episode), downloadEpisodeKey(episode.copy(path = Path.of("upscaled.mp4"))))
		assertEquals(downloadEpisodeKey(episode), downloadEpisodeKey(episode.copy(path = Path.of("./original.mp4"))))
	}

	@Test
	fun seriesControlsShowUnfinishedWorkAndNeverTargetAnotherSeriesWithTheSameTitle() {
		val anime = AnimeCard(42, "Example")
		val job = DownloadJob(title = anime.title, episode = 1.0, url = "", audio = "sub", downloadRoot = null, anime = anime)
		val failed = job.copy(id = "failed", status = DownloadStatus.Failed, episode = 2.0)
		val direct = job.copy(id = "direct", anime = null, title = " EXAMPLE ", episode = 3.0)
		val done = job.copy(id = "done", status = DownloadStatus.Done)
		val other = job.copy(id = "other", anime = anime.copy(id = 43))
		assertEquals(listOf(job, failed, direct), seriesQueueJobs(listOf(failed, other, direct, done, job), anime))
	}

	@Test
	fun averagesPerEpisodeProgressForSeries() {
		assertEquals(0.5f, aggregateDownloadProgress(listOf(1f, 0.5f, 0f)))
	}

	@Test
	fun keepsSeriesProgressIndeterminateWhileAnyEpisodeProgressIsUnknown() {
		assertNull(aggregateDownloadProgress(listOf(1f, null)))
	}

	@Test
	fun returnsNoProgressForEmptySeries() {
		assertNull(aggregateDownloadProgress(emptyList()))
	}
}
