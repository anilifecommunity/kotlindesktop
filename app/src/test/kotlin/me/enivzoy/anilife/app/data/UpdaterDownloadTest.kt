package me.enivzoy.anilife.app.data

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withTimeout
import me.enivzoy.anilife.core.model.Update
import java.net.InetSocketAddress
import java.net.http.HttpClient
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class UpdaterDownloadTest {
    private val payload = ByteArray(12 * 1024 * 1024) { (it * 31 % 251).toByte() }
    private val hash = MessageDigest.getInstance("SHA-256").digest(payload)
        .joinToString("") { "%02x".format(it) }

    @Test
    fun parallelRangesReassembleTheInstallerExactly() {
        withServer(::serveRange) { port ->
            val destination = Files.createTempDirectory("updater-ranges").resolve("anilife.msi")
            val progress = mutableListOf<Float>()
            val ok = Updater(HttpClient.newHttpClient()).download(
                Update("1.1.4-RELEASE", "", "http://127.0.0.1:$port/anilife.msi", payload.size.toLong(), hash),
                destination,
            ) { bytes, total -> progress += bytes * 100f / total!! }
            assertTrue(ok)
            assertContentEquals(payload, Files.readAllBytes(destination))
            assertTrue(progress.isNotEmpty())
            assertEquals(progress.sorted(), progress)
            assertEquals(100f, progress.last())
        }
    }

    @Test
    fun serversThatIgnoreRangesStillProduceTheInstaller() {
        withServer(
            handler = { exchange ->
                exchange.sendResponseHeaders(200, payload.size.toLong())
                exchange.responseBody.use { it.write(payload) }
            },
        ) { port ->
            val destination = Files.createTempDirectory("updater-no-ranges").resolve("anilife.msi")
            val ok = Updater(HttpClient.newHttpClient()).download(
                Update("1.1.4-RELEASE", "", "http://127.0.0.1:$port/anilife.msi", payload.size.toLong(), hash),
                destination,
            )
            assertTrue(ok)
            assertContentEquals(payload, Files.readAllBytes(destination))
        }
    }

    @Test
    fun checksumStillBlocksAParallelDownloadFromBeingInstalled() {
        withServer(::serveRange) { port ->
            val root = Files.createTempDirectory("updater-bad-hash")
            val destination = root.resolve("anilife.msi")
            assertFailsWith<ChecksumException> {
                Updater(HttpClient.newHttpClient()).download(
                    Update("1.1.4-RELEASE", "", "http://127.0.0.1:$port/anilife.msi", payload.size.toLong(), "0000"),
                    destination,
                )
            }
            assertTrue(Files.notExists(destination))
            assertEquals(
                emptyList(),
                Files.list(root).use { stream -> stream.map { it.fileName.toString() }.toList() },
            )
        }
    }

    @Test
    fun pausedRangesResumeAndHandOffExactlyOnce() {
        val requested = CompletableDeferred<Unit>()
        val resumeServer = CountDownLatch(1)
        val installs = AtomicInteger()
        val root = Files.createTempDirectory("update-pause")
        try {
            withServer({ exchange ->
                requested.complete(Unit)
                resumeServer.await(12, TimeUnit.SECONDS)
                serveRange(exchange)
            }) { port ->
                withTimeout(15_000) {
                    val update = Update("1.2.0-HOTFIX", "", "http://127.0.0.1:$port/anilife.msi", payload.size.toLong(), hash)
                    val backups = AtomicInteger()
                    val session = UpdateSession(Updater(), this, { root }, beforeInstall = { backups.incrementAndGet() }) { path ->
                        assertEquals(1, backups.get())
                        assertContentEquals(payload, Files.readAllBytes(path))
                        installs.incrementAndGet()
                    }
                    val handedOff = CompletableDeferred<Unit>()
                    session.start(update) { handedOff.complete(Unit) }
                    requested.await()
                    session.setPaused(true)
                    session.start(update) { error("duplicate start") }
                    resumeServer.countDown()
                    delay(200)
                    assertEquals(UpdateState.Downloading(0, payload.size.toLong(), paused = true), session.state.value)
                    assertEquals(0, backups.get())
                    assertEquals(0, installs.get())
                    session.setPaused(false)
                    handedOff.await()
                    session.cancel()
                    assertEquals(UpdateState.Installing, session.state.value)
                    assertEquals(1, installs.get())
                }
            }
        } finally {
            resumeServer.countDown()
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun failedRecoveryCopyPreventsInstallerHandoff() {
        val root = Files.createTempDirectory("update-recovery")
        try {
            withServer(::serveRange) { port ->
                withTimeout(15_000) {
                    val update = Update("1.2.0-HOTFIX", "", "http://127.0.0.1:$port/anilife.msi", payload.size.toLong(), hash)
                    val session = UpdateSession(Updater(), this, { root }, beforeInstall = { throw UpdateException("storage full") }) {
                        error("installer must wait for a backup")
                    }
                    session.start(update) { error("should not exit") }
                    assertEquals(UpdateState.Failed("storage full"), session.state.first { it is UpdateState.Failed })
                }
            }
        } finally { root.toFile().deleteRecursively() }
    }

    @Test
    fun cancelInterruptsStalledStreamAndParallelReadsWithoutInstallingOrFallingBack() {
        for (parallel in listOf(false, true)) {
            val root = Files.createTempDirectory("update-cancel")
            val stopServer = CountDownLatch(1)
            val sent = CompletableDeferred<Unit>()
            val singleRequests = AtomicInteger()
            val installs = AtomicInteger()
            try {
                withServer({ exchange ->
                    val ranged = exchange.requestHeaders.getFirst("Range") != null
                    if (!ranged) singleRequests.incrementAndGet()
                    exchange.sendResponseHeaders(if (ranged) 206 else 200, 0)
                    exchange.responseBody.use { output ->
                        output.write(payload, 0, 4096)
                        output.flush()
                        sent.complete(Unit)
                        stopServer.await(12, TimeUnit.SECONDS)
                    }
                }) { port ->
                    withTimeout(6_000) {
                        val session = UpdateSession(Updater(), this, { root }) { installs.incrementAndGet() }
                        val size = if (parallel) payload.size.toLong() else 0L
                        val update = Update("1.2.0-HOTFIX", "", "http://127.0.0.1:$port/anilife.msi", size, hash)
                        session.start(update) { error("cancelled transfer reached installer") }
                        sent.await()
                        delay(150)
                        if (parallel) session.setPaused(true)
                        session.cancel()
                        session.state.first { !it.busy }
                        assertEquals(UpdateState.Idle, session.state.value)
                        assertEquals(0, installs.get())
                        assertEquals(if (parallel) 0 else 1, singleRequests.get())
                        assertEquals(0L, Files.list(root).use { it.count() })
                        stopServer.countDown()
                    }
                }
            } finally {
                stopServer.countDown()
                root.toFile().deleteRecursively()
            }
        }
    }

    private fun serveRange(exchange: HttpExchange) {
        val header = exchange.requestHeaders.getFirst("Range")
        if (header == null) {
            exchange.sendResponseHeaders(200, payload.size.toLong())
            exchange.responseBody.use { it.write(payload) }
            return
        }
        val (start, end) = header.removePrefix("bytes=").split('-').map(String::toLong)
        val length = (end - start + 1).toInt()
        exchange.responseHeaders.set("Content-Range", "bytes $start-$end/${payload.size}")
        exchange.sendResponseHeaders(206, length.toLong())
        exchange.responseBody.use { it.write(payload, start.toInt(), length) }
    }

    private fun withServer(handler: (HttpExchange) -> Unit, block: suspend (Int) -> Unit) = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val workers = Executors.newFixedThreadPool(8)
        server.executor = workers
        server.createContext("/anilife.msi", handler)
        server.start()
        try {
            block(server.address.port)
        } finally {
            server.stop(0)
            workers.shutdownNow()
        }
    }
}
