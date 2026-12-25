package me.enivzoy.anilife.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

// Optional, so this is deliberately outside Dependency.entries and mandatory first-run setup.
internal const val SUWAYOMI_VERSION = "v2.4.2373"
internal const val SUWAYOMI_PROJECT = "https://github.com/Suwayomi/Suwayomi-Server"
private const val JAR_NAME = "Suwayomi-Server-$SUWAYOMI_VERSION.jar"
private const val RELEASE_SHA256 = "dd05d523cc785b7acf90c9feac0bc84c53d5fb3af5ab2a33653646e2076e5217"
internal const val SUWAYOMI_BYTES = 182957524L

internal class InvalidSuwayomiJar : IOException()

internal class SuwayomiInstall(
    private val runtime: File = dependencyDirectory(),
    private val jre: File = runtime.resolve("jre"),
    private val download: () -> InputStream = ::openServerDownload,
    private val size: Long = SUWAYOMI_BYTES,
    private val hash: String = RELEASE_SHA256,
) {
    val home = runtime.resolve("suwayomi")
    val jar = home.resolve(JAR_NAME)
    private val consent = home.resolve("accepted-$SUWAYOMI_VERSION")
    private val data = home.resolve("data")

    fun installed(): Boolean = consent.isFile && Files.isRegularFile(jar.toPath(), NOFOLLOW_LINKS) && jar.length() == size

    fun java(): File? {
        val windows = System.getProperty("os.name").startsWith("Windows", true)
        return if (windows) {
            listOf(jre.resolve("bin/javaw.exe"), jre.resolve("bin/java.exe")).firstOrNull(File::isFile)
        } else {
            listOf(jre.resolve("bin/java"), File(System.getProperty("java.home"), "bin/java")).firstOrNull(File::canExecute)
        }
    }

    suspend fun verify(): Boolean = withContext(Dispatchers.IO) {
        if (!installed()) return@withContext false
        jar.inputStream().buffered().use { input ->
            val digest = MessageDigest.getInstance("SHA-256")
            val buffer = ByteArray(64 * 1024)
            while (true) {
                currentCoroutineContext().ensureActive()
                val n = input.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
            digest.hex() == hash
        }
    }

    // Only the explicit acceptance action calls this. Never download during startup or detection.
    suspend fun installAfterAcceptance(progress: (Long) -> Unit) = withContext(Dispatchers.IO) {
        Files.createDirectories(home.toPath())
        val temporary = Files.createTempFile(home.toPath(), "download-", ".part")
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var received = 0L
            var reported = 0L
            download().use { input ->
                Files.newOutputStream(temporary).buffered().use { output ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val n = input.read(buffer)
                        if (n < 0) break
                        received += n
                        if (received > size) throw InvalidSuwayomiJar()
                        digest.update(buffer, 0, n)
                        output.write(buffer, 0, n)
                        if (received - reported >= 512 * 1024 || received == size) {
                            progress(received)
                            reported = received
                        }
                    }
                }
            }
            if (received != size || digest.hex() != hash) throw InvalidSuwayomiJar()
            currentCoroutineContext().ensureActive()
            try {
                Files.move(temporary, jar.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary, jar.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
            consent.writeText(SUWAYOMI_VERSION)
        } finally {
            Files.deleteIfExists(temporary)
        }
    }

    fun launch(executable: File, port: Int): Process {
        require(port in 1..65535)
        Files.createDirectories(data.toPath())
        // The child has its own database. Leave standalone Suwayomi settings and libraries untouched.
        val builder = ProcessBuilder(
            executable.absolutePath, "-Xmx512m", "-Duser.home=${home.absolutePath}",
            "-Dsuwayomi.tachidesk.config.server.rootDir=${data.absolutePath}",
            "-Dsuwayomi.tachidesk.config.server.ip=127.0.0.1",
            "-Dsuwayomi.tachidesk.config.server.port=$port",
            "-Dsuwayomi.tachidesk.config.server.initialOpenInBrowserEnabled=false",
            "-Dsuwayomi.tachidesk.config.server.webUIEnabled=false",
            "-Dsuwayomi.tachidesk.config.server.kcefEnabled=false",
            "-jar", jar.absolutePath,
        ).directory(home).redirectErrorStream(true)
            .redirectOutput(ProcessBuilder.Redirect.to(home.resolve("server.log")))
        builder.environment()["JAVA_HOME"] = executable.parentFile.parentFile.absolutePath
        return builder.start()
    }

    private fun MessageDigest.hex(): String = digest().joinToString("") { "%02x".format(it) }
}

private fun openServerDownload(): InputStream {
    val connection = openConnection(
        "$SUWAYOMI_PROJECT/releases/download/$SUWAYOMI_VERSION/$JAR_NAME",
        api = false, followRedirects = true, connectMs = 20_000, readMs = 45_000,
    )
    try {
        if (connection.responseCode != 200 || connection.url.protocol != "https") throw IOException("Release unavailable")
        return object : java.io.FilterInputStream(connection.inputStream) {
            override fun close() = try { super.close() } finally { connection.disconnect() }
        }
    } catch (failure: Exception) {
        connection.disconnect()
        throw failure
    }
}
