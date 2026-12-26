package me.enivzoy.anilife.app.ui

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.io.TempDir
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.nio.file.Path
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class ArtworkCacheTest {
    @TempDir lateinit var root: Path

    @Test
    fun diskCleanupEnforcesBothBudgetsAndPreservesForeignFiles() {
        fun entry(key: String, age: Long) = root.resolve(key.repeat(64)).toFile().apply {
            writeBytes(ByteArray(4))
            setLastModified(age)
        }
        val old = entry("a", 1_000)
        val middle = entry("b", 2_000)
        val recent = entry("c", 3_000)
        val foreign = root.resolve("other.png").toFile().apply { writeText("keep") }
        val directory = root.resolve("d".repeat(64)).toFile().apply { mkdir() }
        val budget = ArtworkDiskBudget(maxBytes = 10, maxFiles = 2)
        budget.access(old)
        assertTrue(old.exists())
        assertFalse(middle.exists())
        assertTrue(recent.exists())
        val extra = entry("e", 4_000).apply { writeBytes(ByteArray(1)) }
        budget.access(extra)
        assertFalse(recent.exists())
        assertTrue(old.exists())
        extra.writeBytes(ByteArray(8))
        budget.access(extra)
        assertTrue(extra.exists())
        assertFalse(old.exists())
        assertEquals("keep", foreign.readText())
        assertTrue(directory.isDirectory)
    }

    @Test
    fun visibleCardCanFinishAfterTheFirstRequesterNavigatesAway() = runBlocking {
        val requestStarted = CompletableDeferred<Unit>()
        val release = CountDownLatch(1)
        val attempts = AtomicInteger()
        val png = ByteArrayOutputStream().apply {
            ImageIO.write(BufferedImage(4, 6, BufferedImage.TYPE_INT_RGB), "png", this)
        }.toByteArray()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/image") { exchange ->
            exchange.use {
                if (attempts.incrementAndGet() == 1) {
                    requestStarted.complete(Unit)
                    release.await(5, TimeUnit.SECONDS)
                } else {
                    exchange.sendResponseHeaders(200, png.size.toLong())
                    exchange.responseBody.use { it.write(png) }
                }
            }
        }
        server.start()
        try {
            withTimeout(10_000) {
                val loader = ArtworkLoader { null }
                val url = "http://127.0.0.1:${server.address.port}/image"
                val first = async { loader.load(url) }
                requestStarted.await()
                val visible = async(start = kotlinx.coroutines.CoroutineStart.UNDISPATCHED) { loader.load(url) }
                first.cancelAndJoin()
                release.countDown()
                assertNotNull(visible.await())
                assertEquals(2, attempts.get())
            }
        } finally {
            release.countDown()
            server.stop(0)
        }
    }
}
