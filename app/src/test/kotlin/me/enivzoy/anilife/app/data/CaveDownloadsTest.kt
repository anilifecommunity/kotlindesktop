package me.enivzoy.anilife.app.data

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import me.enivzoy.anilife.core.model.AnimeCard
import java.net.InetSocketAddress
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class CaveDownloadsTest {
	private val adult = AnimeCard(id = 7, title = "Cave title", isAdult = true)

	private fun source() = AnimeVideoSource(
		provider = "provider", server = "server", audio = "Sub", format = "mp4",
		quality = "1080p", url = "https://example.test/video.mp4", headers = emptyMap(),
	)

	@Test
	fun caveQueuePersistsExactMetadataInItsOwnStore() = runBlocking {
		val root = Files.createTempDirectory("cave-downloads")
		try {
			val mainFile = root.resolve("main.properties").toFile()
			val caveFile = root.resolve("cave.properties").toFile()
			val main = LocalDownloadsStore(mainFile)
			val cave = LocalDownloadsStore(caveFile)
			val mainQueue = DownloadQueueManager(repository = null, scope = this)
			val started = CompletableDeferred<Unit>()
			val finish = CompletableDeferred<Unit>()
			val downloads = CaveDownloads(this, cave, DownloadRunner { job, _, _, _ ->
				started.complete(Unit)
				finish.await()
				LocalEpisode(AnimeCard(99, "Incorrect match"), job.episode, job.audio, job.downloadRoot!!.resolve("title").resolve("episode.mp4"), 42)
			})
			val id = downloads.enqueue(adult, 1.0, "sub", root.resolve("videos"), 1080, { source() })
			started.await()
			assertTrue(main.entries.value.isEmpty())
			assertTrue(mainQueue.jobs.value.isEmpty())
			assertTrue(cave.entries.value.isEmpty())
			finish.complete(Unit)
			val completed = withTimeout(5_000) { downloads.queue.jobs.first { jobs -> jobs.any { it.id == id && it.status == DownloadStatus.Done } } }.single()
			assertEquals(root.resolve("videos").resolve("Anime Collection"), completed.downloadRoot)
			assertEquals(adult, completed.localEpisode!!.anime)
			assertEquals(listOf(adult), LocalDownloadsStore(caveFile).entries.value.map { it.anime })
			assertTrue(LocalDownloadsStore(mainFile).entries.value.isEmpty())
		} finally {
			root.toFile().deleteRecursively()
		}
	}

	@Test
	fun normalDiscoveryAndManualScanningDoNotReturnCaveFiles() = runBlocking {
		val root = Files.createTempDirectory("cave-scan")
		try {
			val caveRoot = CaveDownloadArea.prepare(root)
			val series = Files.createDirectories(caveRoot.resolve("Cave title"))
			Files.write(series.resolve("Cave title - E01.mp4"), byteArrayOf(1))
			val resources = Files.createDirectories(series.resolve("Resources"))
			Files.writeString(resources.resolve("info.json"), """{"animeId":7,"title":"Cave title"}""")
			assertTrue(LocalDownloadDiscovery.scan(root).isEmpty())
			assertTrue(LocalDownloadDiscovery.scan(caveRoot).isEmpty())
			var searches = 0
			val result = MediaAutoDetector.scan(caveRoot, "sub", { searches++; emptyList() })
			assertTrue(result.folders.isEmpty())
			assertEquals(0, searches)
			val renamed = Files.move(caveRoot, root.resolve("Renamed collection"))
			assertTrue(CaveDownloadArea.contains(renamed.resolve("Cave title")))
			assertTrue(LocalDownloadDiscovery.scan(renamed).isEmpty())
		} finally {
			root.toFile().deleteRecursively()
		}
	}

	@Test
	fun existingUnmarkedCollectionIsNotClaimed() {
		val root = Files.createTempDirectory("cave-existing")
		try {
			val existing = Files.createDirectories(root.resolve("Anime Collection"))
			Files.writeString(existing.resolve("existing.txt"), "keep")
			assertFailsWith<IllegalArgumentException> { CaveDownloadArea.prepare(root) }
			assertEquals("keep", Files.readString(existing.resolve("existing.txt")))
		} finally {
			root.toFile().deleteRecursively()
		}
	}

	@Test
	fun realDownloadUsesCaveFolderAndIndex() = runBlocking {
		val root = Files.createTempDirectory("cave-download-http")
		val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
		val bytes = checkNotNull(javaClass.getResourceAsStream("/anilife-intro.mp4")).use { it.readBytes() }
		server.createContext("/video.mp4") { exchange ->
			exchange.sendResponseHeaders(200, bytes.size.toLong())
			exchange.responseBody.use { it.write(bytes) }
		}
		server.start()
		try {
			val index = root.resolve("cave.properties").toFile()
			val downloads = CaveDownloads(this, LocalDownloadsStore(index))
			val id = downloads.enqueue(adult, 1.0, "sub", root.resolve("videos"), 1080, {
				source().copy(url = "http://127.0.0.1:${server.address.port}/video.mp4")
			})
			val job = withTimeout(10_000) {
				downloads.queue.jobs.first { jobs -> jobs.any { it.id == id && it.status in setOf(DownloadStatus.Done, DownloadStatus.Failed) } }
			}.single()
			assertEquals(DownloadStatus.Done, job.status, job.error)
			val saved = LocalDownloadsStore(index).entries.value.single()
			assertEquals(adult, saved.anime)
			assertTrue(saved.path.startsWith(root.resolve("videos").resolve("Anime Collection")))
			assertContentEquals(bytes, Files.readAllBytes(saved.path))
		} finally {
			server.stop(0)
			root.toFile().deleteRecursively()
		}
	}

	@Test
	fun indexWriteFailureFailsTheQueueJob() = runBlocking {
		val root = Files.createTempDirectory("cave-download-write-error")
		try {
			val blockedParent = root.resolve("not-a-directory")
			Files.writeString(blockedParent, "blocked")
			val store = LocalDownloadsStore(blockedParent.resolve("cave.properties").toFile())
			val downloads = CaveDownloads(this, store, DownloadRunner { job, _, _, _ ->
				LocalEpisode(adult, job.episode, job.audio, job.downloadRoot!!.resolve("episode.mp4"), 42)
			})
			val id = downloads.enqueue(adult, 1.0, "sub", root, 1080, { source() })
			val job = withTimeout(5_000) { downloads.queue.jobs.first { jobs -> jobs.any { it.id == id && it.status == DownloadStatus.Failed } } }.single()
			assertTrue(job.error.orEmpty().isNotBlank())
			assertTrue(store.entries.value.isEmpty())
		} finally {
			root.toFile().deleteRecursively()
		}
	}

	@Test
	fun nonCaveTitlesAndOutOfFolderResultsAreRejected() = runBlocking {
		val root = Files.createTempDirectory("cave-download-boundary")
		try {
			val store = LocalDownloadsStore(root.resolve("cave.properties").toFile())
			val downloads = CaveDownloads(this, store, DownloadRunner { job, _, _, _ ->
				LocalEpisode(adult, job.episode, job.audio, root.resolve("outside.mp4"), 42)
			})
			assertFailsWith<IllegalArgumentException> {
				downloads.enqueue(AnimeCard(1, "Normal"), 1.0, "sub", root, 1080, { source() })
			}
			val id = downloads.enqueue(adult, 1.0, "sub", root, 1080, { source() })
			val job = withTimeout(5_000) { downloads.queue.jobs.first { jobs -> jobs.any { it.id == id && it.status == DownloadStatus.Failed } } }.single()
			assertTrue(job.error.orEmpty().contains("outside"))
			assertTrue(store.entries.value.isEmpty())
		} finally {
			root.toFile().deleteRecursively()
		}
	}
}
