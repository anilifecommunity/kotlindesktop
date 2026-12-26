package me.enivzoy.anilife.app.data

import java.io.EOFException
import java.net.InetSocketAddress
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlin.test.*

class RecoveryAndProviderTest {
    @Test fun recoveryPreservesDesktopChoicesWithoutChangingSync() {
        val settings = AppSettings(autoSkipIntro = true, autoSkipOutro = false, homeReading = false,
            homeSectionOrder = HomeSection.entries.reversed(), playerButtonOrder = "audio,skip",
            playerControlsTimeoutSeconds = 6, ambientCinema = true, syncSavedToAccount = true)
        val values = BackupSettings.forRecovery(settings)
        val (restored, count) = BackupSettings.applyTo(AppSettings(syncSavedToAccount = false), values)
        assertEquals(values.size, count)
        assertFalse(restored.syncSavedToAccount)
        assertFalse(restored.homeReading)
        assertTrue(restored.autoSkipIntro && !restored.autoSkipOutro && restored.ambientCinema)
        assertEquals(settings.homeSectionOrder, restored.homeSectionOrder)
        assertEquals(settings.playerButtonOrder, restored.playerButtonOrder)
        assertEquals(6, restored.playerControlsTimeoutSeconds)
    }

    @Test fun backupsRotateSeparatelyAndManualExportsStayUntouched() {
        val dir = Files.createTempDirectory("recovery").toFile()
        try {
            val copies = LocalRecovery { dir }
            val manual = dir.resolve("manual.json").apply { writeText("leave me") }
            val base = 1_800_000_000_000L
            repeat(5) { i ->
                val now = base + i * 86_400_000L
                copies.save(false, now) { BackupDocument(createdAt = now) }
                copies.save(false, now + 1) { error("daily copy already exists") }
                copies.save(true, now) { BackupDocument(createdAt = now) }
            }
            val points = copies.list()
            assertEquals(3, points.count { !it.beforeUpdate })
            assertEquals(2, points.count { it.beforeUpdate })
            assertEquals(base + 4 * 86_400_000L, copies.read(points.first()).createdAt)
            assertFailsWith<UpdateException> { copies.save(true, base + 1) { error("unavailable") } }
            assertEquals(points.toSet(), copies.list().toSet())
            assertEquals("leave me", manual.readText())
            points.first().file.writeText("broken")
            assertFailsWith<BackupFormatException> { copies.read(points.first()) }
            assertTrue(copies.read(points.last()).createdAt > 0)
        } finally { dir.deleteRecursively() }
    }

    @Test fun finishedAndCancelledLookupsReleaseTheirKeys() = runBlocking {
        val requests = ProviderRequests()
        val hold = CompletableDeferred<Unit>()
        val first = launch(start = CoroutineStart.UNDISPATCHED) { requests.withLock("1") { hold.await() } }
        val second = launch(start = CoroutineStart.UNDISPATCHED) { requests.withLock("1") { error("cancelled") } }
        second.cancelAndJoin()
        requests.withLock("2") { assertEquals(2, requests.size) }
        assertEquals(1, requests.size)
        hold.complete(Unit)
        first.join()
        assertEquals(0, requests.size)
        assertFailsWith<IllegalStateException> { requests.withLock("1") { error("provider failed") } }
        assertEquals(0, requests.size)
    }

    @Test fun replayOnlyQuickIdempotentReadsAndRespectBackoffAndCancellation() {
        var calls = 0
        assertFailsWith<EOFException> { providerRead("POST", null) { calls++; throw EOFException() } }
        assertEquals(1, calls)
        assertFailsWith<EOFException> { providerRead("GET", null) { calls++; throw EOFException() } }
        assertEquals(3, calls)
        val cancelled = Job().apply { cancel() }
        assertFailsWith<kotlinx.coroutines.CancellationException> { providerRead("GET", cancelled) { error("sent") } }
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            if (exchange.requestURI.path == "/wait") exchange.responseHeaders.add("Retry-After", "15")
            exchange.sendResponseHeaders(if (exchange.requestURI.path == "/ok") 200 else 503, -1)
            exchange.close()
        }
        server.start()
        try {
            HttpClient.newHttpClient().use { client ->
                fun send(path: String) = client.send(
                    HttpRequest.newBuilder(URI("http://127.0.0.1:${server.address.port}/$path")).build(),
                    HttpResponse.BodyHandlers.ofInputStream(),
                )
                var attempt = 0
                val recovered = providerRead("GET", null) { send(if (++attempt == 1) "failed" else "ok") }
                recovered.body().use { assertEquals(200, recovered.statusCode()) }
                assertEquals(2, attempt)
                providerRead("GET", null) { attempt++; send("wait") }.body().close()
                assertEquals(3, attempt)
            }
        } finally { server.stop(0) }
    }
}
