package me.enivzoy.anilife.app.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonPrimitive
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.io.IOException
import java.lang.module.ModuleFinder
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.time.Duration
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicBoolean

internal data class IndexAsset(
    val name: String,
    val url: String,
    val sha256: String? = null,
    val previous: Set<String> = emptySet(),
    val gitBlob: String? = null,
)

internal enum class ProviderAccess { ENABLED, DISABLED, UNAVAILABLE }

internal fun isIndexStatusOk(body: String): Boolean = body.trim() == "OK"

// The packaged image includes jdk.compiler. The separate setup JRE may have
// java.compiler (the API) without jdk.compiler (the source-file launcher).
internal fun extensionJavaLauncher(
    installDir: File?,
    currentHome: File,
    javaName: String,
    currentHasCompiler: Boolean,
): File? {
    val bundled = installDir?.resolve("runtime/bin/$javaName")
    val current = currentHome.resolve("bin/$javaName")
    if (bundled != null && bundled != current && bundled.isFile) return bundled
    return current.takeIf { currentHasCompiler && it.isFile }
}

// Both paths read the same file on main. Only a transport failure permits another
// attempt. A response other than OK is authoritative, including an empty file.
internal fun readIndexStatus(raw: () -> String, api: () -> String): Boolean {
    val body = try {
        raw()
    } catch (failure: IOException) {
        ProviderLog.warn("ExtIndex status connection failed, retrying via GitHub API", failure)
        api()
    }
    return isIndexStatusOk(body)
}

internal fun parseIndexAssets(body: String): List<IndexAsset> {
    val root = runCatching { Json.parseToJsonElement(body) as? JsonArray }.getOrNull() ?: return emptyList()
    val allowedName = Regex("[A-Za-z0-9._-]+\\.(wasm|json|pb)")
    return root.mapNotNull { element ->
        val item = element as? JsonObject ?: return@mapNotNull null
        val name = (item["name"] as? JsonPrimitive)?.contentOrNull ?: return@mapNotNull null
        if (!allowedName.matches(name)) return@mapNotNull null
        val url = (item["download_url"] as? JsonPrimitive)?.contentOrNull?.takeIf { it.startsWith("https://") }
            ?: return@mapNotNull null
        if (url != "${INDEX_ROOT}data/$name" &&
            url != "https://raw.githubusercontent.com/Enivzoy/extindex/refs/heads/main/data/$name") return@mapNotNull null
        IndexAsset(name, url, gitBlob = item["sha"]?.jsonPrimitive?.contentOrNull)
    }
}

/**
 * Keeps the remote extension index in sync: kill switch, bootstrap script, and wasm modules.
 * Fails closed: until check.status answers exactly OK, nothing loads.
 */
object ExtensionIndexer {
    internal const val STATUS_URL = "https://raw.githubusercontent.com/Enivzoy/extindex/refs/heads/main/check.status"
    private const val STATUS_API_URL = "https://api.github.com/repos/Enivzoy/extindex/contents/check.status?ref=main"
    private const val SCRIPT_URL = "https://raw.githubusercontent.com/Enivzoy/extindex/refs/heads/main/run.java"
    private const val INDEX_URL = "https://api.github.com/repos/Enivzoy/extindex/contents/data"
    private const val MANIFEST_URL = "${INDEX_ROOT}manifest.json"
    private const val MANIFEST_API = "https://api.github.com/repos/Enivzoy/extindex/contents/manifest.json?ref=main"
    private const val USER_AGENT = "AniLife-ExtensionIndex"
    private const val MAX_STATUS_BYTES = 64L * 1024
    private const val MAX_SCRIPT_BYTES = 1L * 1024 * 1024
    private const val MAX_INDEX_BYTES = 4L * 1024 * 1024
    private const val SCRIPT_TIMEOUT_SECONDS = 60L
    // Build the first HTTP client (including TLS initialization) on the sync worker.
    private val http = lazy {
        HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(15))
            .followRedirects(HttpClient.Redirect.NORMAL)
            .build()
    }
    internal val connectionProbeClient: HttpClient get() = http.value
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lifecycle = Any()
    private var scriptProcess: Process? = null
    private var closed = false
    private val mutableSyncing = MutableStateFlow(false)
    private val waitingForModules = MutableStateFlow(false)
    val syncing = mutableSyncing.asStateFlow()
    private val mutableEnabled = MutableStateFlow(false)
    val enabled = mutableEnabled.asStateFlow()
    private val mutableChecked = MutableStateFlow(false)
    val checked = mutableChecked.asStateFlow()
    private val unavailable = MutableStateFlow(false)
    internal val statusUnavailable = unavailable.asStateFlow()
    private val validator by lazy { WasmAnimeProviders() }
    private val mutableMangaIndexes = MutableStateFlow<List<IndexAsset>>(emptyList())
    internal val mangaIndexes = mutableMangaIndexes.asStateFlow()

    @Volatile
    var isProviderSystemEnabled: Boolean = false
        private set

    fun start() {
        if (beginSync()) scope.launch { syncClaimed(null) }
    }

    private fun beginSync(): Boolean {
        if (!mutableSyncing.compareAndSet(false, true)) return false
        waitingForModules.value = true
        mutableChecked.value = false
        return true
    }

    // On a fresh install check.status may return before the first module reaches disk.
    internal suspend fun awaitModulesIfEmpty(files: WasmProviderFileStore) {
        if (waitingForModules.value && !files.hasModules()) {
            kotlinx.coroutines.withTimeoutOrNull(25_000L) { waitingForModules.first { !it } }
        }
    }

    // Join the startup check without waiting for the bootstrap script or module downloads.
    // A new playback request after a network failure can retry without restarting AniLife.
    internal suspend fun awaitPlaybackAccess(): ProviderAccess {
        if (isProviderSystemEnabled) return ProviderAccess.ENABLED
        if (!checked.value || statusUnavailable.value) start()
        return kotlinx.coroutines.withTimeoutOrNull(9_000L) {
            checked.first { it }
            when {
                isProviderSystemEnabled -> ProviderAccess.ENABLED
                statusUnavailable.value -> ProviderAccess.UNAVAILABLE
                else -> ProviderAccess.DISABLED
            }
        } ?: ProviderAccess.UNAVAILABLE
    }

    /** Process exit only. Hiding the window must leave the indexer and its helper running. */
    internal fun shutdown() {
        val process = synchronized(lifecycle) {
            if (closed) return
            closed = true
            scriptProcess
        }
        scope.cancel()
        try {
            if (process != null && process.isAlive) {
                process.destroyForcibly()
                process.waitFor(1, TimeUnit.SECONDS)
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } finally {
            if (http.isInitialized()) http.value.shutdownNow()
        }
    }

    private fun checkRunning() {
        scope.ensureActive()
        if (Thread.currentThread().isInterrupted) throw InterruptedException()
    }

    private inline fun <T> attempt(message: String, block: () -> T): T? {
        checkRunning()
        return try {
            block()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (interrupted: InterruptedException) {
            throw interrupted
        } catch (failure: Exception) {
            checkRunning()
            ProviderLog.warn(message, failure)
            null
        }
    }

    internal fun setProviderSystemEnabledForTests(enabled: Boolean) {
        setEnabled(enabled)
    }

    suspend fun sync(statusBodyOverride: String? = null) {
        if (beginSync()) syncClaimed(statusBodyOverride)
    }

    private suspend fun syncClaimed(statusBodyOverride: String?) {
        try {
            runInterruptible(Dispatchers.IO) {
                checkRunning()
                val ok = if (statusBodyOverride != null) {
                    isIndexStatusOk(statusBodyOverride)
                } else {
                    attempt("Provider status check failed") {
                        readIndexStatus(
                            raw = { getText(STATUS_URL, MAX_STATUS_BYTES) },
                            api = { getText(STATUS_API_URL, MAX_STATUS_BYTES) },
                        )
                    }
                }
                unavailable.value = ok == null
                setEnabled(ok == true)
                mutableChecked.value = true
                if (ok != true) {
                    // check.status is the documented kill switch: when it does not return
                    // exactly OK, no remote script or module may be fetched or executed.
                    ProviderLog.warn(if (ok == null) "ExtIndex status unavailable; skipping extension sync"
                        else "Provider system disabled by check.status; skipping extension sync")
                    return@runInterruptible
                }
            }
            if (!isProviderSystemEnabled) return
            // The helper does not supply the catalog. Don't hold up the first playable module.
            coroutineScope {
                launch {
                    runInterruptible(Dispatchers.IO) {
                        if (attempt("Extension bootstrap script failed") { installScript() } == null) {
                            RuntimeDiagnostics.extensionFailed()
                        }
                    }
                }
                val assets = runInterruptible(Dispatchers.IO) {
                    attempt("Extension index sync failed") { fetchCatalog() }
                }
                if (assets != null) downloadProviders(assets)
            }
        } finally {
            waitingForModules.value = false
            mutableSyncing.value = false
        }
    }

    private fun setEnabled(value: Boolean) {
        isProviderSystemEnabled = value
        if (!value) mutableMangaIndexes.value = emptyList()
        mutableEnabled.value = value
    }

    private fun installScript() {
        val executable = checkNotNull(installedJava()) {
            "Extension script needs a Java launcher with jdk.compiler"
        }
        val directory = portableUserDataDirectory()
        Files.createDirectories(directory.toPath())
        val script = directory.toPath().resolve("run.java")
        val bytes = getBytes(SCRIPT_URL, MAX_SCRIPT_BYTES)
        require(bytes.isNotEmpty()) { "Extension script is empty." }
        val temporary = Files.createTempFile(directory.toPath(), ".run-", ".java")
        try {
            Files.write(temporary, bytes)
            Files.move(temporary, script, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temporary)
        }
        runScript(script, executable)
    }

    private fun runScript(script: Path, executable: File) {
        val classpath = System.getProperty("java.class.path").orEmpty()
        val log = portableUserDataDirectory().toPath().resolve("extension-script.log")
        val command = buildList {
            add(executable.absolutePath)
            if (classpath.isNotBlank()) {
                add("-cp")
                add(classpath)
            }
            add(script.toAbsolutePath().toString())
        }
        val builder = ProcessBuilder(command)
            .directory(portableUserDataDirectory())
            .redirectOutput(ProcessBuilder.Redirect.appendTo(log.toFile()))
            .redirectError(ProcessBuilder.Redirect.appendTo(log.toFile()))
        val process = synchronized(lifecycle) {
            if (closed) throw CancellationException("Indexer stopped")
            checkRunning()
            builder.start().also { scriptProcess = it }
        }
        try {
            check(process.waitFor(SCRIPT_TIMEOUT_SECONDS, TimeUnit.SECONDS)) { "Extension script timed out" }
            checkRunning()
            check(process.exitValue() == 0) { "Extension script exited with ${process.exitValue()}" }
        } finally {
            if (process.isAlive) process.destroyForcibly()
            synchronized(lifecycle) { if (scriptProcess === process) scriptProcess = null }
        }
    }

    private fun installedJava(): File? {
        val install = System.getProperty("AniLife.install.dir")?.takeIf(String::isNotBlank)
            ?: System.getProperty("jpackage.app-path")?.takeIf(String::isNotBlank)?.let {
                File(it).parentFile.absolutePath
            }
        return extensionJavaLauncher(
            install?.let(::File),
            File(System.getProperty("java.home")),
            javaName(),
            ModuleFinder.ofSystem().find("jdk.compiler").isPresent,
        )
    }

    private fun javaName(): String =
        if (System.getProperty("os.name").startsWith("Windows", ignoreCase = true)) "java.exe" else "java"

    private fun fetchCatalog(): List<IndexAsset> {
        val text = try {
            getText(MANIFEST_URL, MAX_INDEX_BYTES)
        } catch (_: IOException) {
            try {
                getText(MANIFEST_API, MAX_INDEX_BYTES)
            } catch (second: IndexHttpError) {
                // During rollout an older ExtIndex can still bootstrap a fresh installation.
                if (second.status != 404) throw second
                return parseIndexAssets(getText(INDEX_URL, MAX_INDEX_BYTES))
            }
        }
        return parseProviderManifest(text)
    }

    private suspend fun downloadProviders(catalog: List<IndexAsset>) {
        val (indexes, assets) = catalog.partition { it.name.endsWith(".pb") }
        mutableMangaIndexes.value = indexes
        val store = WasmProviderFileStore()
        val preferMirror = AtomicBoolean()
        val installer = ProviderUpdates(store, validator::validateCandidate) { asset ->
            fetchProvider(asset, store, mirrorFirst = preferMirror.get()) { url, limit ->
                try {
                    getBytes(url, limit)
                } catch (failure: IOException) {
                    if (url == asset.url) preferMirror.set(true)
                    throw failure
                }
            }
        }
        val installed = AtomicInteger()
        val remaining = java.util.concurrent.ConcurrentLinkedQueue(assets)
        coroutineScope {
            repeat(minOf(3, assets.size)) {
                launch(Dispatchers.IO) {
                    while (true) {
                        ensureActive()
                        val asset = remaining.poll() ?: break
                        runInterruptible {
                            attempt("Could not update extension ${asset.name}") {
                                if (installer.install(asset)) {
                                    installed.incrementAndGet()
                                    waitingForModules.value = false
                                }
                            }
                        }
                    }
                }
            }
        }
        if (installed.get() > 0) ProviderLog.info("Installed or updated ${installed.get()} extension module(s)")
    }

    private fun getText(url: String, limit: Long): String =
        getBytes(url, limit).toString(Charsets.UTF_8)

    private fun getBytes(url: String, limit: Long): ByteArray {
        val uri = URI.create(url)
        require(uri.scheme == "https") { "Extension index requests must use HTTPS." }
        val host = uri.host?.lowercase() ?: error("Extension index URL has no host.")
        when (host) {
            "api.github.com" -> require(url == INDEX_URL || url == STATUS_API_URL || url == MANIFEST_API) {
                "Extension index request has an unexpected API path."
            }
            "raw.githubusercontent.com" -> require(uri.path.orEmpty().startsWith("/Enivzoy/extindex/")) {
                "Extension index request has an unexpected repository path."
            }
            "cdn.jsdelivr.net" -> require(url.startsWith(INDEX_CDN)) { "Unexpected extension mirror path." }
            else -> error("Extension index host is not allowed: $host")
        }
        val request = HttpRequest.newBuilder(uri)
            .timeout(Duration.ofSeconds(when (url) {
                STATUS_URL, STATUS_API_URL -> 4
                MANIFEST_URL, MANIFEST_API, SCRIPT_URL -> 8
                else -> 15
            }))
            .header("User-Agent", USER_AGENT)
            .header("Accept", if (url == STATUS_API_URL || url == MANIFEST_API) "application/vnd.github.raw+json" else "application/vnd.github+json, text/plain, */*")
            .header("X-GitHub-Api-Version", "2022-11-28")
            .GET()
            .build()
        val client = synchronized(lifecycle) {
            if (closed) throw CancellationException("Indexer stopped")
            http.value
        }
        val response = client.send(request, HttpResponse.BodyHandlers.ofInputStream())
        val body = response.body()
        try {
            if (response.statusCode() !in 200..299) {
                throw IndexHttpError(response.statusCode())
            }
            return readCapped(body, limit)
        } finally {
            body.close()
        }
    }

    private fun readCapped(input: InputStream, limit: Long): ByteArray {
        val output = ByteArrayOutputStream(minOf(limit, 64L * 1024).toInt())
        val buffer = ByteArray(16 * 1024)
        var total = 0L
        while (true) {
            checkRunning()
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            require(total <= limit) { "Extension index response exceeded its size limit." }
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }

}

internal class IndexHttpError(val status: Int) : IOException("Extension index request failed (HTTP $status).")

/** Retry a transient failure on a separate host, always verifying against GitHub's catalog. */
internal fun fetchProvider(
    asset: IndexAsset,
    store: WasmProviderFileStore,
    pause: (Long) -> Unit = Thread::sleep,
    mirrorFirst: Boolean = false,
    request: (String, Long) -> ByteArray,
): ByteArray {
    val json = asset.name.endsWith(".json")
    val limit = if (json) MAX_PROVIDER_JSON_BYTES else MAX_PROVIDER_MODULE_BYTES
    var last: Exception? = null
    val mirror = INDEX_CDN + asset.name
    val urls = if (mirrorFirst) listOf(mirror, asset.url, mirror) else listOf(asset.url, mirror, asset.url)
    var throttled: String? = null
    for ((attempt, url) in urls.withIndex()) {
        if (url == throttled) break
        if (attempt > 0) pause(250L shl (attempt - 1))
        try {
            val raw = request(url, limit)
            val bytes = if (json) store.decodeProviderPayload(raw.toString(Charsets.UTF_8)) else raw
            if (asset.sha256 != null) {
                require(providerSha256(bytes) == asset.sha256) { "Provider checksum mismatch" }
            } else {
                // GitHub's legacy contents endpoint identifies the file by its Git blob ID.
                val git = java.security.MessageDigest.getInstance("SHA-1")
                git.update("blob ${raw.size}\u0000".toByteArray())
                require(java.util.HexFormat.of().formatHex(git.digest(raw)) == asset.gitBlob) { "Git blob mismatch" }
            }
            return bytes
        } catch (failure: IOException) {
            if (failure is IndexHttpError && failure.status in listOf(403, 429)) throttled = url
            last = failure
        } catch (failure: IllegalArgumentException) {
            last = failure
        }
    }
    throw IOException("Provider download failed after retries", last)
}
