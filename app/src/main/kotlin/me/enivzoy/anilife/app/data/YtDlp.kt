package me.enivzoy.anilife.app.data

import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import java.io.File
import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.ByteBuffer
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.security.MessageDigest
import java.time.Duration
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CompletionStage
import java.util.concurrent.Flow
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

private val ytDlpLogger = KotlinLogging.logger {}
private const val RELEASE_API = "https://api.github.com/repos/yt-dlp/yt-dlp/releases/latest"
private const val MAX_DOWNLOAD_BYTES = 100L * 1024 * 1024
private const val MAX_METADATA_BYTES = 1024L * 1024
private const val CHECK_INTERVAL_MS = 24 * 60 * 60_000L
private val versionPattern = Regex("\\d{4}\\.\\d{2}\\.\\d{2}(?:\\.\\d+)?")
private val WHITESPACE_SPLIT = Regex("\\s+")
private val SHA256_HEX = Regex("[0-9a-fA-F]{64}")

internal object YtDlp {
    private val manager = YtDlpManager(::candidates)
    suspend fun executable(forceRefresh: Boolean = false): File = try {
        manager.executable(forceRefresh)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        throw IOException("Could not install or update yt-dlp. Check your connection and try again.")
    }
    suspend fun prepareLinuxRuntime() {
        if (!linuxHost() || !linuxX64() || candidates().any { it.isFile && it.canExecute() }) return
        try {
            executable()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: IOException) {
            ytDlpLogger.warn { "Initial yt-dlp setup failed. Will retry on demand." }
        }
    }

    suspend fun update(): File = executable(true)
    suspend fun installedVersion(): String? = manager.installedVersion()

    internal fun candidates(): List<File> {
        val name = if (System.getProperty("os.name").startsWith("Windows", true)) "yt-dlp.exe" else "yt-dlp"
        val roots = buildList {
            if (linuxHost()) add(dependencyDirectory())
            runCatching { portableUserDataDirectory() }.getOrNull()?.let(::add)
            System.getenv("LOCALAPPDATA")?.takeIf(String::isNotBlank)?.let { add(File(it, "AniLife")) }
            System.getenv("APPDATA")?.takeIf(String::isNotBlank)?.let { add(File(it, "AniLife")) }
            add(File(System.getProperty("user.home"), ".anilife"))
            add(File(System.getProperty("user.home"), "AniLife"))
        }
        return roots.distinctBy { it.absoluteFile.normalize().path.lowercase() }.map { File(File(it, "bin"), name) }
    }
}

/** Serializes installation with a cancellable coroutine mutex, not a blocking JVM monitor. */
internal class YtDlpManager(
    private val candidates: () -> List<File>,
    private val transport: YtDlpTransport = HttpYtDlpTransport,
    private val os: String = System.getProperty("os.name"),
    private val arch: String = System.getProperty("os.arch"),
    private val probe: suspend (File) -> String? = ::ytDlpVersion,
    private val now: () -> Long = System::currentTimeMillis,
) {
    private val lock = Mutex()
    private var lastCheckedAt = 0L

    suspend fun executable(forceRefresh: Boolean = false): File = lock.withLock {
        val existing = candidates().firstOrNull { it.isFile && it.length() > 0 && probe(it) != null }
        if (!forceRefresh && existing != null && lastCheckedAt != 0L && now() - lastCheckedAt < CHECK_INTERVAL_MS) return@withLock existing
        val release = try { latestRelease() } catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) {
            if (!forceRefresh && existing != null) {
                ytDlpLogger.warn { "yt-dlp update check failed; using the installed binary." }
                lastCheckedAt = now()
                return@withLock existing
            }
            throw failure
        }
        if (!forceRefresh && existing != null && probe(existing) == release.version) {
            lastCheckedAt = now()
            return@withLock existing
        }
        val target = existing ?: candidates().first()
        try {
            install(release, target)
        } catch (cancelled: CancellationException) { throw cancelled } catch (failure: Exception) {
            if (!forceRefresh && existing != null) {
                ytDlpLogger.warn { "yt-dlp update failed; using the installed binary." }
                lastCheckedAt = now()
                return@withLock existing
            }
            throw failure
        }
        lastCheckedAt = now()
        target
    }

    suspend fun installedVersion(): String? = lock.withLock {
        candidates().firstNotNullOfOrNull { if (it.isFile && it.length() > 0) probe(it) else null }
    }

    private data class Release(val url: URI, val sha256: String, val version: String)

    private suspend fun latestRelease(): Release {
        val name = ytDlpAssetName(os, arch)
        val release = Json.parseToJsonElement(transport.bytes(URI.create(RELEASE_API), MAX_METADATA_BYTES).toString(Charsets.UTF_8)).jsonObject
        val version = release["tag_name"]?.jsonPrimitive?.content ?: error("yt-dlp release has no version")
        check(versionPattern.matches(version)) { "Invalid yt-dlp release version" }
        val assets = release["assets"]?.jsonArray?.map { it.jsonObject } ?: error("yt-dlp release has no assets")
        val asset = assets.firstOrNull { it["name"]?.jsonPrimitive?.content == name } ?: error("yt-dlp binary is missing from the release")
        val url = checkedAssetUrl(asset["browser_download_url"]?.jsonPrimitive?.content ?: error("yt-dlp URL missing"), version, name)
        val digest = asset["digest"]?.jsonPrimitive?.contentOrNull
        val expected = if (digest != null) {
            check(digest.startsWith("sha256:")) { "Invalid yt-dlp checksum" }
            digest.removePrefix("sha256:")
        } else {
            val sums = assets.firstOrNull { it["name"]?.jsonPrimitive?.content == "SHA2-256SUMS" } ?: error("yt-dlp checksum unavailable")
            val sumsUrl = checkedAssetUrl(sums["browser_download_url"]?.jsonPrimitive?.content ?: error("yt-dlp checksum URL missing"), version, "SHA2-256SUMS")
            val text = transport.bytes(sumsUrl, MAX_METADATA_BYTES).toString(Charsets.UTF_8)
            text.lineSequence().map { it.trim().split(WHITESPACE_SPLIT) }
                .firstOrNull { it.size == 2 && it[1].removePrefix("*") == name }?.first()
                ?: error("yt-dlp checksum missing")
        }
        check(SHA256_HEX.matches(expected)) { "Invalid yt-dlp checksum" }
        return Release(url, expected, version)
    }

    private suspend fun install(release: Release, target: File) = withContext(Dispatchers.IO) {
        val parent = target.parentFile ?: error("yt-dlp has no install directory")
        Files.createDirectories(parent.toPath())
        // Keep the staging file on the same filesystem as the destination for an atomic move.
        val temporary = Files.createTempFile(parent.toPath(), "yt-dlp-", if (os.startsWith("Windows", true)) ".exe" else ".part")
        try {
            transport.download(release.url, temporary, MAX_DOWNLOAD_BYTES)
            ensureActive()
            val digest = MessageDigest.getInstance("SHA-256")
            Files.newInputStream(temporary).use { input ->
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    digest.update(buffer, 0, count)
                }
            }
            val actual = digest.digest().joinToString("") { "%02x".format(it) }
            check(actual.equals(release.sha256, true)) { "yt-dlp checksum mismatch" }
            if (!os.startsWith("Windows", true)) check(temporary.toFile().setExecutable(true, true)) { "Could not make yt-dlp executable" }
            check(probe(temporary.toFile()) == release.version) { "Downloaded yt-dlp failed validation" }
            ensureActive()
            // Fail rather than fall back to a non-atomic replacement that could destroy a working install.
            Files.move(temporary, target.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temporary)
        }
    }
}

internal fun ytDlpAssetName(os: String, arch: String): String {
    val cpu = arch.lowercase()
    return when {
        os.startsWith("Windows", true) && cpu in setOf("amd64", "x86_64") -> "yt-dlp.exe"
        os.startsWith("Windows", true) && cpu in setOf("x86", "i386", "i686") -> "yt-dlp_x86.exe"
        os.startsWith("Windows", true) && cpu in setOf("aarch64", "arm64") -> "yt-dlp_arm64.exe"
        os.startsWith("Linux", true) && cpu in setOf("amd64", "x86_64") -> "yt-dlp_linux"
        os.startsWith("Linux", true) && cpu in setOf("aarch64", "arm64") -> "yt-dlp_linux_aarch64"
        os.startsWith("Mac", true) && cpu in setOf("amd64", "x86_64", "aarch64", "arm64") -> "yt-dlp_macos"
        else -> error("No supported yt-dlp binary for this platform")
    }
}

private fun checkedAssetUrl(value: String, version: String, name: String): URI {
    val uri = URI.create(value)
    require(uri.scheme == "https" && uri.host == "github.com" && uri.userInfo == null && uri.port == -1 &&
        uri.query == null && uri.fragment == null && uri.rawPath == "/yt-dlp/yt-dlp/releases/download/$version/$name") { "Invalid yt-dlp release URL" }
    return uri
}

internal suspend fun ytDlpVersion(file: File): String? = runInterruptible(Dispatchers.IO) {
    val process = try { ProcessBuilder(file.absolutePath, "--version").redirectErrorStream(true).start() } catch (_: IOException) { return@runInterruptible null }
    val bytes = java.io.ByteArrayOutputStream()
    var overflow = false
    val reader = thread(name = "yt-dlp-version", isDaemon = true) {
        try {
            process.inputStream.use { input ->
                val buffer = ByteArray(1024)
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    if (bytes.size() + count > 1024) overflow = true
                    if (bytes.size() < 1024) bytes.write(buffer, 0, minOf(count, 1024 - bytes.size()))
                }
            }
        } catch (_: IOException) { }
    }
    try {
        if (!process.waitFor(10, TimeUnit.SECONDS)) return@runInterruptible null
        reader.join(1000)
        if (reader.isAlive || overflow || process.exitValue() != 0) return@runInterruptible null
        bytes.toString(Charsets.UTF_8).trim().takeIf(versionPattern::matches)
    } finally {
        if (process.isAlive) process.destroyForcibly()
        runCatching { process.inputStream.close() }
    }
}

internal interface YtDlpTransport {
    suspend fun bytes(url: URI, limit: Long): ByteArray
    suspend fun download(url: URI, destination: Path, limit: Long)
}

internal object HttpYtDlpTransport : YtDlpTransport {
    private val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(20)).followRedirects(HttpClient.Redirect.NORMAL).build()
    private fun request(url: URI) = HttpRequest.newBuilder(url).timeout(Duration.ofMinutes(5)).header("User-Agent", "AniLife").GET().build()
    override suspend fun bytes(url: URI, limit: Long): ByteArray = send(url, limit, HttpResponse.BodyHandlers.ofByteArray())
    override suspend fun download(url: URI, destination: Path, limit: Long) {
        // Cancelling sendAsync can race ofFile opening the staging path. Own the handle here
        // so the installer can safely delete the file as soon as this coroutine exits.
        withContext(Dispatchers.IO) {
            Files.newOutputStream(destination).use { output ->
                send(url, limit, HttpResponse.BodyHandlers.ofByteArrayConsumer { chunk ->
                    chunk.ifPresent { output.write(it) }
                })
            }
        }
    }

    private suspend fun <T> send(url: URI, limit: Long, handler: HttpResponse.BodyHandler<T>): T {
        val bounded = HttpResponse.BodyHandler<T> { info ->
            check(info.statusCode() == 200) { "yt-dlp request failed (HTTP ${info.statusCode()})" }
            val length = info.headers().firstValueAsLong("Content-Length")
            check(!length.isPresent || length.asLong <= limit) { "yt-dlp response is too large" }
            LimitedSubscriber(handler.apply(info), limit)
        }
        return client.sendAsync(request(url), bounded).awaitCancellable().body()
    }
}

private class LimitedSubscriber<T>(private val delegate: HttpResponse.BodySubscriber<T>, private val limit: Long) : HttpResponse.BodySubscriber<T> {
    private lateinit var subscription: Flow.Subscription
    private var size = 0L
    override fun getBody(): CompletionStage<T> = delegate.body
    override fun onSubscribe(subscription: Flow.Subscription) { this.subscription = subscription; delegate.onSubscribe(subscription) }
    override fun onNext(item: List<ByteBuffer>) {
        size += item.sumOf { it.remaining().toLong() }
        if (size > limit) { subscription.cancel(); delegate.onError(IOException("yt-dlp response is too large")) }
        else delegate.onNext(item)
    }
    override fun onError(error: Throwable) = delegate.onError(error)
    override fun onComplete() = delegate.onComplete()
}

private suspend fun <T> CompletableFuture<T>.awaitCancellable(): T = suspendCancellableCoroutine { continuation ->
    whenComplete { value, error -> if (error != null) continuation.resumeWithException(error) else continuation.resume(value) }
    continuation.invokeOnCancellation { cancel(true) }
}
