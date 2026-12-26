package me.enivzoy.anilife.app.data

import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assumptions.assumeTrue
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertTrue

// opt in with ANILIFE_LIVE_TEST=1; it talks to the real providers and is not hermetic
class HlsLiveDownloadTest {
    @Test
    fun downloadsARealEpisodeFromARealProvider() = runBlocking {
        assumeTrue(System.getenv("ANILIFE_LIVE_TEST") == "1", "set ANILIFE_LIVE_TEST=1 to run")
        System.getenv("ANILIFE_TEST_FFMPEG")?.let {
            System.setProperty("AniLife.ffmpeg.dir", Path.of(it).parent.toString())
        }
        val providers = AnimeVideoProviders()
        val titles = listOf("Sousou no Frieren", "Frieren: Beyond Journey's End")
        val sources = providers.sources(
            anilistId = 154587,
            malId = 52991,
            titles = titles,
            episode = 1.0,
            dub = false,
        )
        assumeTrue(sources.isNotEmpty(), "no provider returned a source")
        println("resolved ${sources.size} sources")
        sources.take(5).forEach { println("  ${it.provider} / ${it.server} / ${it.format} / ${it.quality} / headers=${it.headers.keys} / ${redactUrl(it.url)}") }

        val target = DownloadTarget(resolution = 1080, server = "Auto")
        var lastError: Throwable? = null
        for (source in listOfNotNull(pickDownloadSource(sources, target))) {
            val root = Files.createTempDirectory("live-download")
            try {
                val result = DirectMediaDownloader.download(
                    url = source.url,
                    animeTitle = "Live Fixture",
                    episode = 1.0,
                    audio = "sub",
                    downloadRoot = root,
                    headers = source.headers,
                    maxHeight = 1080,
                ) { bytes, total, _ -> if (bytes % (4L * 1024 * 1024) < 64L * 1024) println("  progress $bytes / $total") }
                println("downloaded ${result.path} bytes=${result.bytes} from ${source.provider}/${source.server}")
                assertTrue(result.bytes > 0L)
                assertTrue(Files.exists(result.path))
                val leftovers = Files.walk(root).use { stream ->
                    stream.filter { Files.isRegularFile(it) && it.fileName.toString().contains(".part") }.count()
                }
                assertTrue(leftovers == 0L, "partial files left behind")
                return@runBlocking
            } catch (failure: Throwable) {
                println("failed with ${source.provider}/${source.server}: ${failure::class.simpleName} ${failure.message}")
                lastError = failure
            } finally {
                root.toFile().deleteRecursively()
            }
        }
        throw AssertionError("every source failed", lastError)
    }
}