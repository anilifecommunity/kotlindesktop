package me.enivzoy.anilife.app.data

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.jupiter.api.io.TempDir
import java.io.IOException
import java.net.ConnectException
import java.nio.file.Path
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.*

class SuwayomiRuntimeTest {
    private val payload = "verified release".toByteArray()

    private fun install(root: Path, bytes: () -> ByteArray) = SuwayomiInstall(
        runtime = root.toFile(),
        download = { bytes().inputStream() },
        size = payload.size.toLong(),
        hash = MessageDigest.getInstance("SHA-256").digest(payload).joinToString("") { "%02x".format(it) },
    )

    @Test
    fun verifiedFileIsKeptWhenReplacementIsCorruptOrTruncated(@TempDir root: Path) = runBlocking {
        var response = payload
        val installer = install(root) { response }
        assertFalse(installer.installed())
        installer.installAfterAcceptance {}
        assertTrue(installer.verify())
        for (bad in listOf(ByteArray(payload.size), payload.drop(1).toByteArray(), payload + byteArrayOf(1))) {
            response = bad
            assertFailsWith<InvalidSuwayomiJar> { installer.installAfterAcceptance {} }
            assertTrue(installer.verify())
            assertFalse(installer.home.listFiles().orEmpty().any { it.name.endsWith(".part") })
        }
        installer.jar.writeBytes(ByteArray(payload.size))
        assertFalse(installer.verify())
    }

    @Test
    fun autoStartNeverInstallsAndDisabledExtIndexDoesNothing(@TempDir root: Path) = runBlocking {
        val downloads = AtomicInteger()
        var enabled = false
        val probeCalls = AtomicInteger()
        SuwayomiRuntime(install(root) { downloads.incrementAndGet(); payload }, probe = {
            probeCalls.incrementAndGet()
            throw IOException(IOException(ConnectException("Connection refused")))
        }, allowed = { enabled }).use { runtime ->
            runtime.acceptAndInstall(4567)
            assertEquals(ServerPhase.Idle, runtime.status.value.phase)
            assertEquals(0, probeCalls.get())
            enabled = true
            runtime.start(4567)
            val status = withTimeout(5000) { runtime.status.first { !it.busy } }
            assertEquals(ServerPhase.Offline, status.phase)
            assertEquals(0, downloads.get())
        }
    }

    @Test
    fun detectsExistingServerAndRefusesUnrelatedPort(@TempDir root: Path) = runBlocking {
        val downloads = AtomicInteger()
        val source = MangaSource("2", "Books", "en", false)
        SuwayomiRuntime(install(root) { downloads.incrementAndGet(); payload }, probe = {
            if (it == 4567) listOf(source) else throw IOException("Not a Suwayomi endpoint")
        }, allowed = { true }).use { runtime ->
            runtime.acceptAndInstall(4567)
            val external = withTimeout(5000) { runtime.status.first { !it.busy } }
            assertEquals(ServerPhase.Connected, external.phase)
            assertEquals(listOf(source), external.sources)
            assertFalse(external.managed)
            runtime.acceptAndInstall(4568)
            assertEquals(ServerPhase.PortBusy, withTimeout(5000) { runtime.status.first { !it.busy } }.phase)
            assertEquals(0, downloads.get())
        }
    }
}
