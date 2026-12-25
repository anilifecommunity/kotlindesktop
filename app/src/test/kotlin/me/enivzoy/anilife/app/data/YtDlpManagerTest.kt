package me.enivzoy.anilife.app.data

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeout
import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.net.URI
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Test
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.util.UUID
import kotlin.test.*

class YtDlpManagerTest {
    private val dir = Path.of("build", "ytdlp-tests", UUID.randomUUID().toString()).toAbsolutePath().also { Files.createDirectories(it) }
    private val target = dir.resolve("bin/yt-dlp.exe").toFile()
    private val old = "2024.01.01"
    private val latest = "2025.02.03"
    private val transport = FakeTransport(latest)
    private fun manager() = YtDlpManager({ listOf(target) }, transport, "Windows", "amd64", probe = { it.readText().takeIf { text -> text.matches(Regex("\\d{4}\\.\\d{2}\\.\\d{2}")) } }, now = { 100000L })
    private fun installOld() { target.parentFile.mkdirs(); target.writeText(old) }

    @AfterEach fun cleanup() { dir.toFile().deleteRecursively() }

    @Test fun platformArtifacts() {
        assertEquals("yt-dlp.exe", ytDlpAssetName("Windows 11", "amd64"))
        assertEquals("yt-dlp_x86.exe", ytDlpAssetName("Windows", "x86"))
        assertEquals("yt-dlp_arm64.exe", ytDlpAssetName("Windows", "aarch64"))
        assertEquals("yt-dlp_linux", ytDlpAssetName("Linux", "x86_64"))
        assertEquals("yt-dlp_linux_aarch64", ytDlpAssetName("Linux", "arm64"))
        assertEquals("yt-dlp_macos", ytDlpAssetName("Mac OS X", "arm64"))
        assertFailsWith<IllegalStateException> { ytDlpAssetName("Linux", "riscv64") }
    }

    @Test fun updateVerifiesAndReplacesOldFile() = runBlocking {
        installOld()
        val manager = manager()
        assertEquals(target, manager.executable(true))
        assertEquals(latest, target.readText())
        assertEquals(latest, manager.installedVersion())
        assertEquals(1, transport.downloads)
        assertEquals(listOf(target.name), target.parentFile.list()!!.toList())
    }

    @Test fun failurePreservesOldAndNormalCallCanRecover() = runBlocking {
        installOld()
        val manager = manager()
        transport.payload = "corrupt"
        assertFailsWith<IllegalStateException> { manager.executable(true) }
        assertEquals(old, target.readText())
        assertEquals(target, manager.executable())
        assertEquals(old, target.readText())
        transport.payload = latest
        assertEquals(target, manager.executable(true))
        assertEquals(latest, target.readText())
    }

    @Test fun invalidExistingIsNotTrusted() = runBlocking {
        installOld()
        target.writeText("broken")
        assertEquals(target, manager().executable())
        assertEquals(latest, target.readText())
    }

    @Test fun badDownloadedExecutableNeverReplacesOld() = runBlocking {
        installOld()
        transport.payload = "not-a-version"
        transport.checksumPayload = transport.payload
        assertFailsWith<IllegalStateException> { manager().executable(true) }
        assertEquals(old, target.readText())
        assertEquals(listOf(target.name), target.parentFile.list()!!.toList())
    }

    @Test fun cancellationReleasesLockAndPreservesOld() = runBlocking {
        installOld()
        transport.block = true
        val manager = manager()
        val first = async { manager.executable(true) }
        transport.started.await()
        val waiting = async { manager.executable(true) }
        delay(100)
        waiting.cancelAndJoin()
        first.cancelAndJoin()
        assertEquals(old, target.readText())
        assertEquals(listOf(target.name), target.parentFile.list()!!.toList())
        transport.block = false
        assertEquals(target, manager.executable(true))
        assertEquals(latest, target.readText())
    }

    @Test fun actualProcessRejectsNonYtDlpAndMissingFiles() = runBlocking {
        assertNull(ytDlpVersion(dir.resolve("missing.exe").toFile()))
        val java = File(System.getProperty("java.home"), "bin/java${if (System.getProperty("os.name").startsWith("Windows", true)) ".exe" else ""}")
        assertNull(ytDlpVersion(java))
    }

    @Test fun processReadsVersionAndCanBeCancelled() = runBlocking {
        if (!System.getProperty("os.name").startsWith("Windows", true)) return@runBlocking
        val script = dir.resolve("version.cmd").toFile()
        script.writeText("@echo off\r\necho 2025.02.03\r\n")
        assertEquals(latest, ytDlpVersion(script))
        script.writeText("@echo off\r\n:loop\r\ngoto loop\r\n")
        val running = async { ytDlpVersion(script) }
        delay(300)
        withTimeout(3000) { running.cancelAndJoin() }
    }

    @Test fun rejectsUntrustedReleaseUrl() = runBlocking {
        installOld()
        transport.badUrl = true
        assertFailsWith<IllegalArgumentException> { manager().executable(true) }
        assertEquals(old, target.readText())
        assertEquals(0, transport.downloads)
    }

    @Test fun checksumFileFallbackIsVerified() = runBlocking {
        transport.useSums = true
        assertEquals(target, manager().executable(true))
        assertEquals(latest, target.readText())
    }

    @Test fun httpTransportLimitsChunkedAndDeclaredResponses(): Unit = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/chunked") { exchange ->
            exchange.sendResponseHeaders(200, 0)
            exchange.responseBody.use { it.write(ByteArray(100)) }
        }
        server.createContext("/declared") { exchange ->
            exchange.sendResponseHeaders(200, 100)
            exchange.responseBody.use { it.write(ByteArray(100)) }
        }
        server.start()
        try {
            val base = "http://127.0.0.1:${server.address.port}"
            assertFails { HttpYtDlpTransport.bytes(URI.create("$base/chunked"), 10) }
            assertFails { HttpYtDlpTransport.download(URI.create("$base/declared"), dir.resolve("download"), 10) }
        } finally { server.stop(0) }
    }

    @Test fun streamedDownloadClosesTheFileBeforeReturning() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val payload = ByteArray(128 * 1024) { (it % 251).toByte() }
        server.createContext("/file") { exchange ->
            exchange.sendResponseHeaders(200, 0)
            exchange.responseBody.use { it.write(payload) }
        }
        server.start()
        try {
            val file = dir.resolve("staging")
            val url = URI.create("http://127.0.0.1:${server.address.port}/file")
            HttpYtDlpTransport.download(url, file, payload.size.toLong())
            assertContentEquals(payload, Files.readAllBytes(file))
            Files.delete(file)
        } finally { server.stop(0) }
    }

    @Test fun httpCancellationDuringStreaming() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val started = CompletableDeferred<Unit>()
        val release = java.util.concurrent.CountDownLatch(1)
        server.createContext("/slow") { exchange ->
            try {
                exchange.sendResponseHeaders(200, 0)
                exchange.responseBody.write(1)
                exchange.responseBody.flush()
                started.complete(Unit)
                release.await()
            } finally { exchange.close() }
        }
        server.start()
        try {
            val url = URI.create("http://127.0.0.1:${server.address.port}/slow")
            val job = async { HttpYtDlpTransport.download(url, dir.resolve("slow"), 1024) }
            withTimeout(3000) { started.await() }
            withTimeout(3000) { job.cancelAndJoin() }
        } finally { release.countDown(); server.stop(0) }
    }

    @Test fun cancelledHttpInstallPreservesOldAndRemovesStagingFile() = runBlocking {
        installOld()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        val started = CompletableDeferred<Unit>()
        val release = java.util.concurrent.CountDownLatch(1)
        server.createContext("/slow") { exchange ->
            try {
                exchange.sendResponseHeaders(200, 0)
                exchange.responseBody.write(1)
                exchange.responseBody.flush()
                started.complete(Unit)
                release.await()
            } finally { exchange.close() }
        }
        server.start()
        try {
            val http = object : YtDlpTransport {
                override suspend fun bytes(url: URI, limit: Long) = transport.bytes(url, limit)
                override suspend fun download(url: URI, destination: Path, limit: Long) {
                    HttpYtDlpTransport.download(URI.create("http://127.0.0.1:${server.address.port}/slow"), destination, limit)
                }
            }
            val manager = YtDlpManager({ listOf(target) }, http, "Windows", "amd64", probe = { it.readText().takeIf { text -> text == old } })
            val job = async { manager.executable(true) }
            withTimeout(3000) { started.await() }
            withTimeout(3000) { job.cancelAndJoin() }
            assertEquals(old, target.readText())
            assertEquals(listOf(target.name), target.parentFile.list()!!.toList())
        } finally { release.countDown(); server.stop(0) }
    }

    private class FakeTransport(private val version: String) : YtDlpTransport {
        var payload = version
        var checksumPayload = version
        var downloads = 0
        var block = false
        var badUrl = false
        var useSums = false
        val started = CompletableDeferred<Unit>()
        override suspend fun bytes(url: java.net.URI, limit: Long): ByteArray {
            val hash = MessageDigest.getInstance("SHA-256").digest(checksumPayload.toByteArray()).joinToString("") { "%02x".format(it) }
            if (url.path.endsWith("SHA2-256SUMS")) return "$hash  yt-dlp.exe\n".toByteArray()
            val host = if (badUrl) "example.com" else "github.com"
            val digest = if (useSums) "" else ",\"digest\":\"sha256:$hash\""
            val sums = if (useSums) ", {\"name\":\"SHA2-256SUMS\",\"browser_download_url\":\"https://github.com/yt-dlp/yt-dlp/releases/download/$version/SHA2-256SUMS\"}" else ""
            return """{"tag_name":"$version","assets":[{"name":"yt-dlp.exe","browser_download_url":"https://$host/yt-dlp/yt-dlp/releases/download/$version/yt-dlp.exe"$digest}$sums]}""".toByteArray()
        }
        override suspend fun download(url: java.net.URI, destination: Path, limit: Long) {
            downloads++
            Files.writeString(destination, payload)
            if (block) { started.complete(Unit); CompletableDeferred<Unit>().await() }
        }
    }
}
