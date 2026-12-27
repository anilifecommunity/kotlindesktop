package me.enivzoy.anilife.app.screens

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.InternalComposeUiApi
import androidx.compose.ui.unit.Density
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.awaitCancellation
import java.net.InetSocketAddress
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import me.enivzoy.anilife.app.data.AnimeVideoSource
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.data.playbackBackups
import me.enivzoy.anilife.mpv.Mpv
import org.junit.jupiter.api.Assumptions.assumeTrue

@OptIn(InternalComposeUiApi::class)
class PlaybackRecoveryTest {
    @Test
    fun stalledOpenPreparesOneBackupBeforeTheFirstFrame() = runScenario(slowRecovers = false)

    @Test
    fun lateFirstFrameCancelsTheSpeculativeLookupWithoutSwitching() = runScenario(slowRecovers = true)

    private fun runScenario(slowRecovers: Boolean) {
        assumeTrue(Mpv.defaultLibraryPath()?.let { java.io.File(it).isFile } == true)
        val bytes = checkNotNull(javaClass.getResourceAsStream("/anilife-intro.mp4")).use { it.readBytes() }
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val workers = Executors.newFixedThreadPool(3)
        val release = CountDownLatch(1)
        val requested = CountDownLatch(1)
        server.executor = workers
        server.createContext("/") { request ->
            request.use {
                if (it.requestURI.path == "/slow.mp4") {
                    requested.countDown()
                    if (!release.await(25, TimeUnit.SECONDS) || !slowRecovers) return@use
                }
                val offset = it.requestHeaders.getFirst("Range")?.removePrefix("bytes=")?.substringBefore('-')?.toIntOrNull()
                val start = offset ?: 0
                it.responseHeaders.add("Accept-Ranges", "bytes")
                it.responseHeaders.add("Content-Type", "video/mp4")
                if (offset != null) it.responseHeaders.add("Content-Range", "bytes $start-${bytes.lastIndex}/${bytes.size}")
                it.sendResponseHeaders(if (offset == null) 200 else 206, (bytes.size - start).toLong())
                it.responseBody.write(bytes, start, bytes.size - start)
            }
        }
        fun source(name: String) = AnimeVideoSource(
            name, name, "Dub", "mp4", null, "http://127.0.0.1:${server.address.port}/$name.mp4", emptyMap(),
        )
        val slow = source("slow")
        val backup = source("backup")
        val sources = mutableStateOf(listOf(slow))
        val url = mutableStateOf(slow.url)
        val events = mutableListOf<String>()
        var ready = false
        server.start()
        try {
            val scene = ImageComposeScene(640, 360, Density(1f)) {
                PlayerScreen(
                    title = "Recovery", url = url.value, audioTrack = "Dub", alternatives = sources.value,
                    settings = AppSettings(volume = 0, performanceMode = true), canFindMore = true,
                    onFindMore = { background, _ ->
                        events += if (background) "prepare" else "foreground"
                        if (slowRecovers) {
                            release.countDown()
                            try {
                                awaitCancellation()
                            } finally {
                                events += "cancel"
                            }
                        }
                        Triple(listOf(backup), 0, 0)
                    },
                    onMoreSources = { found, failed ->
                        if (failed == null) {
                            sources.value += found
                            false
                        } else {
                            val next = playbackBackups(sources.value, url.value, "Dub", failed).firstOrNull()
                            if (next != null) {
                                events += "switch"
                                url.value = next.url
                            }
                            next != null
                        }
                    },
                    onFirstFrame = { ready = true }, onBack = {},
                )
            }
            try {
                val start = System.nanoTime()
                while (!ready && System.nanoTime() - start < 18_000_000_000L) {
                    scene.render().close()
                    Thread.sleep(40)
                }
                assertEquals(0L, requested.count)
                assertEquals(listOf("prepare", if (slowRecovers) "cancel" else "switch"), events)
                assertEquals(if (slowRecovers) slow.url else backup.url, url.value)
                assertTrue(ready, "Expected a video frame")
            } finally {
                scene.close()
            }
        } finally {
            release.countDown()
            server.stop(0)
            workers.shutdownNow()
        }
    }
}
