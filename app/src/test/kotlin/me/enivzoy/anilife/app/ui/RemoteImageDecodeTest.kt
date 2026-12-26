package me.enivzoy.anilife.app.ui

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.io.TempDir
import java.awt.image.BufferedImage
import java.net.InetSocketAddress
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicInteger
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class RemoteImageDecodeTest {
    @TempDir
    lateinit var root: Path

    private fun writeImage(name: String, width: Int, height: Int): String {
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until height) {
            for (x in 0 until width) {
                image.setRGB(x, y, if ((x / 16 + y / 16) % 2 == 0) 0x3366CC else 0xCC8844)
            }
        }
        val file = root.resolve(name).toFile()
        ImageIO.write(image, "png", file)
        return file.toURI().toString()
    }

    @Test
    fun oversizedArtworkIsDownscaledAndKeepsItsColours() = runBlocking {
        val url = writeImage("banner.png", 3_840, 2_160)
        val bitmap = RemoteImages.load(url)
        assertTrue(bitmap != null)
        assertEquals(1_280, maxOf(bitmap!!.width, bitmap.height))
        assertEquals(720, minOf(bitmap.width, bitmap.height))
    }

    @Test
    fun posterSizedArtworkIsNotResampled() = runBlocking {
        val url = writeImage("cover.png", 460, 690)
        val bitmap = RemoteImages.load(url)
        assertTrue(bitmap != null)
        assertEquals(460, bitmap!!.width)
        assertEquals(690, bitmap.height)
    }

    @Test
    fun decodedPixelsRemainDistinctInsteadOfBecomingBlocksOfOneColour() = runBlocking {
        val url = writeImage("stripes.png", 1_920, 1_080)
        val bitmap = RemoteImages.load(url)!!
        val pixels = IntArray(bitmap.width * bitmap.height)
        bitmap.readPixels(pixels)
        val colours = pixels.toHashSet()
        assertTrue(colours.size in 2..64, "expected the two source colours, got ${colours.size}")
        assertTrue(pixels.any { (it and 0xFFFFFF) == 0x3366CC })
        assertTrue(pixels.any { (it and 0xFFFFFF) == 0xCC8844 })
    }

    @Test
    fun cacheReturnsTheSameBoundedBitmapOnRepeatedLoads() = runBlocking {
        val url = writeImage("repeat.png", 2_560, 1_440)
        val first = RemoteImages.load(url)
        val second = RemoteImages.load(url)
        assertTrue(first === second)
    }

    @Test
    fun concurrentCardsShareOneDownloadAndCorruptDiskEntriesRecover() = runBlocking {
        val bytes = Files.readAllBytes(Path.of(URI.create(writeImage("source.png", 48, 72))))
        val cache = Files.createDirectory(root.resolve("artwork")).toFile()
        val requests = AtomicInteger()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/poster") { exchange ->
            requests.incrementAndGet()
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val url = "http://127.0.0.1:${server.address.port}/poster"
            val loader = ArtworkLoader { cache }
            val results = List(24) { async { loader.load(url) } }.awaitAll()
            val first = assertNotNull(results.first())
            results.forEach { assertSame(first, it) }
            assertEquals(1, requests.get())

            cache.listFiles().orEmpty().single().writeText("truncated")
            assertNotNull(ArtworkLoader { cache }.load(url))
            assertEquals(2, requests.get())
            assertNotNull(ArtworkLoader { cache }.load(url))
            assertEquals(2, requests.get())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun decodedPixelBudgetEvictsTheLeastRecentlyUsedImage() = runBlocking {
        val loader = ArtworkLoader(maxDecodedBytes = 2L * 32 * 32 * 4) { null }
        val first = writeImage("first.png", 32, 32)
        val second = writeImage("second.png", 32, 32)
        val third = writeImage("third.png", 32, 32)
        val retained = assertNotNull(loader.load(first))
        assertNotNull(loader.load(second))
        assertSame(retained, loader.load(first))
        assertNotNull(loader.load(third))
        assertSame(retained, loader.cached(first))
        assertNull(loader.cached(second))
        assertNotNull(loader.cached(third))
        loader.setBudget(32L * 32 * 4)
        assertNull(loader.cached(first))
        assertNotNull(loader.cached(third))
        Unit
    }

    @Test
    fun unavailableLocalArtworkDoesNotCrashComposition() = runBlocking {
        assertNull(RemoteImages.load("file:bad path"))
        assertNull(RemoteImages.load(root.resolve("missing.png").toUri().toString()))
    }
}
