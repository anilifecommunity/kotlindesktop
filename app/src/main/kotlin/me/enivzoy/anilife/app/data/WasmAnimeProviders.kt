package me.enivzoy.anilife.app.data

import ai.tegmentum.wasmtime4j.WasmRuntime
import ai.tegmentum.wasmtime4j.component.Component
import ai.tegmentum.wasmtime4j.component.ComponentEngine
import ai.tegmentum.wasmtime4j.component.ComponentHostFunction
import ai.tegmentum.wasmtime4j.component.ComponentInstance
import ai.tegmentum.wasmtime4j.component.ComponentLinker
import ai.tegmentum.wasmtime4j.component.ComponentVal
import ai.tegmentum.wasmtime4j.config.EngineConfig
import ai.tegmentum.wasmtime4j.factory.WasmRuntimeFactory
import ai.tegmentum.wasmtime4j.jni.ProviderInstanceCleanup
import ai.tegmentum.wasmtime4j.wasi.WasiPreview2Config
import ai.tegmentum.wasmtime4j.wit.WitBool
import ai.tegmentum.wasmtime4j.wit.WitFloat64
import ai.tegmentum.wasmtime4j.wit.WitList
import ai.tegmentum.wasmtime4j.wit.WitOption
import ai.tegmentum.wasmtime4j.wit.WitRecord
import ai.tegmentum.wasmtime4j.wit.WitString
import ai.tegmentum.wasmtime4j.wit.WitType
import ai.tegmentum.wasmtime4j.wit.WitU32
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.concurrent.ConcurrentHashMap
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.GZIPInputStream
import me.enivzoy.anilife.core.diagnostics.ResourceTracker

internal data class WasmAnimeTitle(
    val anilistId: Long,
    val malId: Long?,
    val titles: List<String>,
)

internal data class WasmProviderLimits(
    val fuel: Long = 100_000_000L,
    val memoryBytes: Long = 64L * 1024 * 1024,
    val timeoutMillis: Long = 15_000L,
)

internal class UnsupportedProviderException(message: String) : Exception(message)

internal data class ProviderValidation(
    val state: ImportedProviderState,
    val reason: String? = null,
)

private const val UINT32_MAX = 4_294_967_295L

internal fun wasmServerQuery(title: WasmAnimeTitle, episode: Double, dub: Boolean): WitRecord {
    val malId = title.malId?.let { WitU32.ofUnsigned(it.coerceIn(0, UINT32_MAX)) }
    val malType = WitType.option(WitType.createU32())
    val titles = title.titles.distinct().map { WitString.of(it) }
    return WitRecord.of(linkedMapOf(
        "anilist-id" to WitU32.ofUnsigned(title.anilistId.coerceIn(0, UINT32_MAX)),
        "mal-id" to if (malId != null) WitOption.some(malType, malId) else WitOption.none(malType),
        "titles" to if (titles.isEmpty()) WitList.empty(WitType.createString()) else WitList.of(titles),
        "episode" to WitFloat64.of(episode),
        "dub" to WitBool.of(dub),
    ))
}

internal fun wasmServerQueryV2(
    title: WasmAnimeTitle,
    episode: Double,
    dub: Boolean,
    language: String? = null,
    fallbackLanguage: String? = null,
): WitRecord {
    val malId = title.malId?.let { WitU32.ofUnsigned(it.coerceIn(0, UINT32_MAX)) }
    val malType = WitType.option(WitType.createU32())
    val titles = title.titles.distinct().map { WitString.of(it) }
    val stringType = WitType.option(WitType.createString())
    fun optional(value: String?): WitOption =
        if (value.isNullOrBlank()) WitOption.none(stringType)
        else WitOption.some(stringType, WitString.of(value.trim().lowercase()))
    return WitRecord.of(linkedMapOf(
        "anilist-id" to WitU32.ofUnsigned(title.anilistId.coerceIn(0, UINT32_MAX)),
        "mal-id" to if (malId != null) WitOption.some(malType, malId) else WitOption.none(malType),
        "titles" to if (titles.isEmpty()) WitList.empty(WitType.createString()) else WitList.of(titles),
        "episode" to WitFloat64.of(episode),
        "dub" to WitBool.of(dub),
        "language" to optional(language),
        "fallback-language" to optional(fallbackLanguage),
    ))
}

internal class WasmAnimeProviders(
    private val files: WasmProviderFileStore = WasmProviderFileStore(),
    private val limits: WasmProviderLimits = WasmProviderLimits(),
    private val providerPriority: () -> List<String> = { emptyList() },
    private val maxSources: Int = Int.MAX_VALUE,
    private val maxLookupMillis: Long = Long.MAX_VALUE,
) {
    private val engine: ComponentEngine by lazy { runtime.createComponentEngine() }

    // One directory snapshot per search. Only recheck the selected file when its probe starts.
    internal fun providerIndex(includeAdult: Boolean): Map<String, Path> = synchronized(COMPONENT_LOCK) {
        val priority = providerPriority().map { it.lowercase() }
        importedProviders(includeAdult)
            .filter { includeAdult || !isAdultProvider(it) }
            .distinctBy { it.name.lowercase() }
            .sortedBy { provider -> priority.indexOf(provider.name.lowercase()).let { if (it < 0) Int.MAX_VALUE else it } }
            .associate { it.name to it.path }
    }

    internal fun sourcesFor(
        providerName: String,
        path: Path,
        probe: Job,
        title: WasmAnimeTitle,
        episode: Double,
        dub: Boolean,
        refresh: Boolean,
        language: String? = null,
        fallbackLanguage: String? = null,
        resultSink: ProviderProbe? = null,
    ): List<AnimeVideoSource> {
        val provider = synchronized(COMPONENT_LOCK) {
            probe.ensureActive()
            if (!ExtensionIndexer.isProviderSystemEnabled || path.parent != files.directory() ||
                !Files.isRegularFile(path)) return emptyList()
            loadImported(path)?.takeIf { it.name == providerName }
        } ?: return emptyList()
        ResourceTracker.webViewCreated("video provider")
        try {
            return provider.sources(title, episode, dub, refresh, language, fallbackLanguage, probe, resultSink)
        } finally {
            ResourceTracker.webViewDestroyed()
        }
    }

    fun sources(
        title: WasmAnimeTitle,
        episode: Double,
        dub: Boolean,
        refresh: Boolean = false,
        adult: Boolean = false,
        language: String? = null,
        fallbackLanguage: String? = null,
    ): List<AnimeVideoSource> = synchronized(COMPONENT_LOCK) {
        val owner = "video provider"
        // wasm provider stores are browser sandboxes; close them after each lookup
        ResourceTracker.webViewCreated(owner)
        try {
            val providers = try {
                importedProviders(includeAdult = adult)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                ProviderLog.warn("Could not load imported video providers", failure)
                emptyList()
            }
            val priority = providerPriority().map { it.lowercase() }
            val ranked = if (priority.isEmpty()) {
                providers
            } else {
                providers.sortedBy { provider ->
                    priority.indexOf(provider.name.lowercase()).let { if (it < 0) Int.MAX_VALUE else it }
                }
            }
            val ordered = if (adult) ranked else ranked.filterNot(::isAdultProvider)
            val collected = mutableListOf<AnimeVideoSource>()
            val deadline = if (maxLookupMillis == Long.MAX_VALUE) {
                Long.MAX_VALUE
            } else {
                System.nanoTime() + maxLookupMillis * 1_000_000L
            }
            for (provider in ordered) {
                if (collected.size >= maxSources || System.nanoTime() >= deadline) break
                try {
                    collected += provider.sources(title, episode, dub, refresh, language, fallbackLanguage)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    ProviderLog.warn("Provider ${provider.name} failed resolving episode=$episode dub=$dub", failure)
                }
            }
            collected
        } finally {
            ResourceTracker.webViewDestroyed()
        }
    }

    private fun loadModule(path: Path): LoadedProvider {
        val label = path.fileName.toString()
        val bytes = Files.readAllBytes(path)
        require(bytes.size.toLong() in 8..MAX_PROVIDER_MODULE_BYTES)
        val component = engine.compileComponent(bytes, label)
        try {
            // Validate the exact compiled component that will run, before any guest export.
            rejectUnsafeImports(label, component)
            val info = invokeInfo(component)
            return LoadedProvider(path, component, info.first, info.second)
        } catch (failure: Throwable) {
            component.close()
            throw failure
        }
    }

    private fun rejectUnsafeImports(label: String, component: Component) {
        val forbidden = component.componentType().imports().firstOrNull {
            it.startsWith("wasi:http/") || it.startsWith("wasi:sockets/")
        } ?: return
        // These runtimes can allocate unbounded native memory during instantiation.
        throw UnsupportedProviderException(
            "$label imports $forbidden; providers that bundle a JS/WASI-HTTP runtime are not supported",
        )
    }

    private val importedCache = ConcurrentHashMap<String, Pair<Long, LoadedProvider?>>()
    private val validationCache = ConcurrentHashMap<String, Pair<Long, ProviderValidation>>()

    internal fun validateImportedProviders(paths: List<Path>): List<ProviderValidation> = synchronized(COMPONENT_LOCK) {
        if (!ExtensionIndexer.isProviderSystemEnabled) return emptyList()
        pruneImported(paths)
        paths.map(::validateImported)
    }

    internal fun validateImported(path: Path): ProviderValidation = synchronized(COMPONENT_LOCK) {
        if (!ExtensionIndexer.isProviderSystemEnabled) {
            return ProviderValidation(ImportedProviderState.Invalid, "Provider system disabled by check.status.")
        }
        val key = path.toString()
        val stamp = runCatching { Files.getLastModifiedTime(path).toMillis() * 31 + Files.size(path) }.getOrNull()
            ?: return ProviderValidation(ImportedProviderState.Invalid, "The provider file is missing.")
        validationCache[key]?.takeIf { it.first == stamp }?.let { return it.second }
        val result = validateImportedUncached(path)
        validationCache[key] = stamp to result
        result
    }

    internal fun validateCandidate(path: Path) = synchronized(COMPONENT_LOCK) {
        check(ExtensionIndexer.isProviderSystemEnabled) { "ExtIndex access unavailable" }
        val result = validateImportedUncached(path)
        require(result.state == ImportedProviderState.Ready) { result.reason ?: "Invalid provider" }
    }

    private fun validateImportedUncached(path: Path): ProviderValidation {
        if (!Files.isRegularFile(path)) return ProviderValidation(ImportedProviderState.Invalid, "The provider file is missing.")
        val size = runCatching { Files.size(path) }.getOrElse {
            return ProviderValidation(ImportedProviderState.Invalid, it.message ?: "The provider file could not be read.")
        }
        if (size !in 8..MAX_PROVIDER_MODULE_BYTES) {
            return ProviderValidation(ImportedProviderState.Invalid, "The WebAssembly file must be between 8 bytes and 4 MiB.")
        }
        val component = try {
            engine.compileComponent(Files.readAllBytes(path), path.fileName.toString())
        } catch (failure: Throwable) {
            return ProviderValidation(ImportedProviderState.Invalid, failure.message ?: "The provider could not be compiled.")
        }
        return try {
            rejectUnsafeImports(path.fileName.toString(), component)
            ProviderValidation(ImportedProviderState.Ready)
        } catch (failure: UnsupportedProviderException) {
            ProviderValidation(ImportedProviderState.Unsupported, failure.message)
        } catch (failure: Throwable) {
            ProviderValidation(ImportedProviderState.Invalid, failure.message ?: "The provider could not be validated.")
        } finally {
            component.close()
        }
    }

    internal fun importedProviderStatus(path: Path): Boolean = validateImported(path).state == ImportedProviderState.Ready

    internal fun activeInstanceCount(): Int = synchronized(COMPONENT_LOCK) { ProviderInstanceCleanup.activeInstances(engine) }

    private fun loadImported(path: Path): LoadedProvider? {
        val key = path.toString()
        val stamp = runCatching { Files.getLastModifiedTime(path).toMillis() * 31 + Files.size(path) }.getOrNull()
            ?: return null
        val cached = importedCache[key]
        if (cached != null && cached.first == stamp) return cached.second
        val size = runCatching { Files.size(path) }.getOrNull()
        if (size == null || size !in 8..MAX_PROVIDER_MODULE_BYTES) {
            ProviderLog.warn("Could not initialize imported provider ${path.fileName}: file must be at most 4 MiB")
            importedCache.put(key, stamp to null)?.second?.close()
            return null
        }
        val validation = validationCache[key]?.takeIf { it.first == stamp }?.second
        if (validation != null && validation.state != ImportedProviderState.Ready) {
            ProviderLog.warn("Could not initialize imported provider ${path.fileName}: ${validation.reason}")
            importedCache.put(key, stamp to null)?.second?.close()
            return null
        }
        val loaded = runCatching { loadModule(path) }
            .onFailure { ProviderLog.warn("Could not initialize imported provider ${path.fileName}", it) }
            .getOrNull()
        if (loaded != null) {
            validationCache[key] = stamp to ProviderValidation(ImportedProviderState.Ready)
            ProviderLog.info("Initialized imported provider ${path.fileName} as ${loaded.name}")
        }
        importedCache.put(key, stamp to loaded)?.second?.close()
        return loaded
    }

    private fun pruneImported(paths: List<Path>) {
        val retained = paths.map { it.toString() }.toSet()
        importedCache.keys.filterNot { it in retained }.forEach { importedCache.remove(it)?.second?.close() }
        validationCache.keys.filterNot { it in retained }.forEach(validationCache::remove)
    }

    /** Adult-only modules are never queried for a title that is not 18+/Ecchi. */
    private fun isAdultProvider(provider: LoadedProvider): Boolean =
        isAdultModuleName(provider.name)

    private fun isAdultModuleName(name: String): Boolean = isNsfwProviderName(name)

    private fun importedProviders(includeAdult: Boolean = true): List<LoadedProvider> {
        if (!ExtensionIndexer.isProviderSystemEnabled) {
            pruneImported(emptyList())
            return emptyList()
        }
        val directory = files.directory()
        if (!Files.isDirectory(directory)) {
            pruneImported(emptyList())
            return emptyList()
        }
        val modules: List<Path> = Files.list(directory).use { paths ->
            paths.filter { path ->
                val name = path.fileName.toString()
                Files.isRegularFile(path) && name.endsWith(".wasm", ignoreCase = true) && !name.startsWith(".")
            }.sorted(compareBy(String.CASE_INSENSITIVE_ORDER) { it.fileName.toString() }).toList()
        }
        synchronized(COMPONENT_LOCK) {
            pruneImported(modules)
            val visible = if (includeAdult) modules else modules.filterNot { isAdultModuleName(it.fileName.toString()) }
            return visible.mapNotNull(::loadImported)
        }
    }

    private fun invokeInfo(component: Component): Pair<String, Set<String>> =
        withInstance(component, emptySet(), ConcurrentHashMap()) { instance ->
            val info = instance.invoke("info") as? Map<*, *> ?: error("Provider info was not a record.")
            val name = info["name"] as? String ?: info["id"] as? String ?: "Video provider"
            val hosts = (info["hosts"] as? List<*>)?.mapNotNull { it as? String }?.toSet().orEmpty()
            name to hosts
        }

    internal fun <T> withInstance(
        component: Component,
        hosts: Set<String>,
        cache: ConcurrentHashMap<String, CacheValue>,
        probe: Job? = null,
        block: (ComponentInstance) -> T,
    ): T {
        try {
            PROVIDER_GATE.acquire()
        } catch (interrupted: InterruptedException) {
            Thread.currentThread().interrupt()
            throw IllegalStateException("Provider lookup was interrupted.", interrupted)
        }
        val previous = CURRENT_CALL.get()
        try {
            probe?.ensureActive()
            CURRENT_CALL.set(ProviderCall(this, hosts, cache, probe))
            return runtime.createStore(storeEngine, limits.fuel, limits.memoryBytes, limits.timeoutMillis / 1000).use { store ->
                check(store.fuel == limits.fuel) { "Could not set provider fuel limit." }
                val linker = acquireLinker()
                try {
                    val instance = synchronized(LINKER_LOCK) {
                        probe?.ensureActive()
                        linker.setComponentResourceLimits(limits.memoryBytes, limits.timeoutMillis)
                        linker.instantiate(store, component)
                    }
                    try {
                        block(instance)
                    } finally {
                        ProviderInstanceCleanup.close(instance)
                    }
                } finally {
                    releaseLinker(linker)
                }
            }
        } finally {
            if (previous == null) CURRENT_CALL.remove() else CURRENT_CALL.set(previous)
            PROVIDER_GATE.release()
        }
    }

    private inner class LoadedProvider(
        val path: Path,
        private val component: Component,
        val name: String,
        private val hosts: Set<String>,
    ) {
        private val cache = ConcurrentHashMap<String, CacheValue>()
        private val supportsV2 = runCatching { component.componentType().hasExport("servers-v2") }
            .getOrDefault(false)

        fun close() = component.close()

        fun sources(
            title: WasmAnimeTitle,
            episode: Double,
            dub: Boolean,
            refresh: Boolean,
            language: String? = null,
            fallbackLanguage: String? = null,
            probe: Job? = null,
            resultSink: ProviderProbe? = null,
        ): List<AnimeVideoSource> {
            if (refresh) cache.clear()
            return withInstance(component, hosts, cache, probe) { instance ->
                probe?.ensureActive()
                val v2 = if (supportsV2) {
                    runCatching {
                        instance.invoke(
                            "servers-v2",
                            wasmServerQueryV2(title, episode, dub, language, fallbackLanguage),
                        ) as? Map<*, *>
                    }.onFailure {
                        ProviderLog.warn("Provider $name servers-v2 failed; falling back to servers", it)
                    }.getOrNull()
                } else {
                    null
                }
                probe?.ensureActive()
                val result = v2 ?: (instance.invoke("servers", wasmServerQuery(title, episode, dub)) as? Map<*, *>)
                    ?: error("Provider servers response was not a result record.")
                if (result["isOk"] != true) {
                    ProviderLog.warn("Provider $name returned an error for episode=$episode dub=$dub: ${result["err"]}")
                    // The guest ABI returns an error string, losing the transport exception.
                    // A guest can recover internally, so only surface a timeout on final failure.
                    if (resultSink != null && currentCall().lastRequestTimedOut) throw ProviderLookupTimeout()
                    return@withInstance emptyList()
                }
                val servers = result["ok"] as? List<*> ?: error("Provider servers response did not contain a server list.")
                val sources = servers.flatMap { value -> ProviderServerParser.parse(value, name, dub) }
                // Some guests return Ok([]) after a transport timeout. Treat this as a
                // timeout for backoff, but never discard a guest's successful fallback.
                if (resultSink != null && sources.isEmpty() && currentCall().lastRequestTimedOut)
                    throw ProviderLookupTimeout()
                probe?.ensureActive()
                resultSink?.resolved(sources)
                ProviderLog.info("Provider $name resolved episode=$episode dub=$dub servers=${servers.size} streams=${sources.size}")
                sources
            }
        }
    }

    internal data class CacheValue(val value: String, val expiresAt: Long)

    // Wasmtime4j can replay another live linker's callback for the same import name.
    // Synchronous guest calls stay on their invoking thread, so always look up the
    // active call there. Never grant the registering linker's hosts or cache.
    private class ProviderCall(
        val owner: WasmAnimeProviders,
        val hosts: Set<String>,
        val cache: ConcurrentHashMap<String, CacheValue>,
        val probe: Job?,
        var lastRequestTimedOut: Boolean = false,
    )

    // JNI registers host imports process-wide. Closing a linker while another guest
    // uses its callbacks breaks that guest. Share one registration for overlapping
    // calls, keeping each store independent and guest/network work outside the lock.
    private fun acquireLinker(): ComponentLinker<Any> = synchronized(LINKER_LOCK) {
        val linker = activeLinker ?: runtime.createComponentLinker<Any>(storeEngine).also {
            try {
                configureLinker(it)
                activeLinker = it
            } catch (failure: Throwable) {
                it.close()
                throw failure
            }
        }
        linkerUsers++
        linker
    }

    private fun releaseLinker(linker: ComponentLinker<Any>) = synchronized(LINKER_LOCK) {
        if (--linkerUsers == 0) {
            activeLinker = null
            linker.close()
        }
    }

    private fun configureLinker(linker: ComponentLinker<Any>) {
        linker.enableWasiPreview2(WasiPreview2Config.minimal())
        for (hostName in WIT_HOSTS) {
            linker.defineFunction("$hostName#http", ComponentHostFunction.create { args ->
                val request = args[0].asRecord()
                val call = currentCall()
                val response = call.owner.providerRequest(request, call.hosts, call.probe)
                listOf(response.fold(
                    onSuccess = { ComponentVal.ok(responseValue(it)) },
                    onFailure = { ComponentVal.err(ComponentVal.string(it.message ?: "HTTP request failed")) },
                ))
            })
            linker.defineFunction("$hostName#browser-fetch", ComponentHostFunction.create { args ->
                val origin = args[0].asString()
                val call = currentCall()
                listOf(call.owner.providerRequest(args[1].asRecord(), call.hosts, call.probe, origin).fold(
                    onSuccess = { ComponentVal.ok(responseValue(it)) },
                    onFailure = { ComponentVal.err(ComponentVal.string("HTTP fallback for browser fetch failed: ${it.message}")) },
                ))
            })
            linker.defineFunction("$hostName#log", ComponentHostFunction.create { args ->
                ProviderLog.info("Module: ${args.firstOrNull()?.asString().orEmpty()}")
                emptyList()
            })
            linker.defineFunction("$hostName#cache-get", ComponentHostFunction.create { args ->
                val cached = currentCall().cache[args[0].asString()]?.takeIf { it.expiresAt > System.currentTimeMillis() }
                listOf(if (cached == null) ComponentVal.none() else ComponentVal.some(ComponentVal.string(cached.value)))
            })
            linker.defineFunction("$hostName#cache-set", ComponentHostFunction.create { args ->
                val cache = currentCall().cache
                val ttl = args[2].asU32().coerceAtMost(MAX_CACHE_TTL_SECONDS)
                val key = args[0].asString()
                val value = args[1].asString()
                require(key.length <= MAX_CACHE_KEY_CHARS && value.length <= MAX_CACHE_VALUE_CHARS) { "Provider cache entry exceeds its size limit." }
                if (cache.containsKey(key) || cache.size < MAX_CACHE_ENTRIES) {
                    cache[key] = CacheValue(value, System.currentTimeMillis() + ttl * 1000L)
                }
                emptyList()
            })
        }
    }

    private fun providerRequest(
        request: Map<String, ComponentVal>,
        hosts: Set<String>,
        probe: Job?,
        browserOrigin: String? = null,
    ): Result<ProviderHttpResponse> = runCatching {
        // A guest may retry after an interrupted send clears the thread's interrupt flag.
        // Return an error through the host ABI without starting another HTTP request.
        probe?.ensureActive()
        val method = request.getValue("method").asString().uppercase()
        var uri = URI(request.getValue("url").asString())
        val headers = request.getValue("headers").asList().mapNotNull { tuple ->
            tuple.asTuple().takeIf { it.size == 2 }?.let { it[0].asString() to it[1].asString() }
        }.toMutableList().apply {
            browserOrigin?.let { origin ->
                val originHost = URI(origin).host?.lowercase() ?: error("Browser origin has no host.")
                require(hosts.any { allowed -> originHost == allowed.lowercase() || originHost.endsWith(".${allowed.lowercase()}") }) {
                    "Provider is not allowed to use browser origin $originHost."
                }
                if (none { it.first.equals("referer", true) }) add("Referer" to origin.trimEnd('/') + "/")
            }
        }
        val body = request.getValue("body").asSome().orElse(null)?.asByteArray()
        for (hop in 0..MAX_REDIRECTS) {
            probe?.ensureActive()
            require(uri.scheme == "https" || uri.scheme == "http") { "Provider requests must use HTTP or HTTPS." }
            val host = uri.host?.lowercase() ?: error("The provider URL has no host.")
            require(hosts.any { allowed -> host == allowed.lowercase() || host.endsWith(".${allowed.lowercase()}") }) {
                "Provider is not allowed to access $host."
            }
            val builder = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(20))
                .header("User-Agent", DEFAULT_USER_AGENT)
            headers.forEach { (key, value) ->
                if (!key.equals("host", true) && !key.equals("content-length", true) && !key.equals("user-agent", true)) builder.header(key, value)
            }
            val publisher = body?.let(HttpRequest.BodyPublishers::ofByteArray) ?: HttpRequest.BodyPublishers.noBody()
            val httpRequest = builder.method(method, publisher).build()
            val lease = ResourceTracker.networkOpened("provider ${uri.host}")
            val response = try {
                providerRead(method, probe) {
                    http.send(httpRequest, HttpResponse.BodyHandlers.ofInputStream())
                }
            } catch (failure: Throwable) {
                lease.close()
                throw failure
            }
            val streamBody = lease.track(response.body())
            try {
                if (response.statusCode() in 300..399) {
                    val location = response.headers().firstValue("location").orElse(null)
                        ?: error("Provider redirect response omitted its location.")
                    require(hop < MAX_REDIRECTS) { "Provider request exceeded the redirect limit." }
                    uri = uri.resolve(location)
                } else {
                    if (response.statusCode() !in 200..299) ProviderLog.warn("Provider HTTP request returned status=${response.statusCode()}")
                    val responseBytes = readCapped(streamBody, MAX_HTTP_BODY_BYTES, "Provider response exceeded the size limit.")
                    val responseBody = if (response.headers().firstValue("content-encoding").orElse("").equals("gzip", true)) {
                        GZIPInputStream(ByteArrayInputStream(responseBytes)).use { input ->
                            readCapped(input, MAX_HTTP_BODY_BYTES, "Decompressed provider response exceeded the size limit.")
                        }
                    } else responseBytes
                    return@runCatching ProviderHttpResponse(
                        response.statusCode(),
                        response.headers().map().flatMap { (key, values) -> values.map { key to it } },
                        responseBody,
                    )
                }
            } finally {
                streamBody.close()
            }
        }
        error("Provider request exceeded the redirect limit.")
    }.also { result ->
        currentCall().lastRequestTimedOut = result.exceptionOrNull()?.isProviderTransportTimeout() == true
    }.onFailure { if (probe?.isActive != false) ProviderLog.warn("Provider HTTP request failed", it) }

    private fun readCapped(input: InputStream, limit: Int, message: String): ByteArray {
        val output = ByteArrayOutputStream(minOf(limit, 64 * 1024))
        val buffer = ByteArray(8192)
        var total = 0
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            total += read
            require(total <= limit) { message }
            output.write(buffer, 0, read)
        }
        return output.toByteArray()
    }

    private fun responseValue(response: ProviderHttpResponse): ComponentVal = ComponentVal.record(
        mapOf(
            "status" to ComponentVal.u16(response.status),
            "headers" to ComponentVal.list(response.headers.map { (key, value) -> ComponentVal.tuple(ComponentVal.string(key), ComponentVal.string(value)) }),
            "body" to ComponentVal.listU8(response.body),
        ),
    )

    private data class ProviderHttpResponse(val status: Int, val headers: List<Pair<String, String>>, val body: ByteArray)

    private val http = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NEVER).connectTimeout(Duration.ofSeconds(10)).build()

    private companion object {
        val runtime: WasmRuntime by lazy { WasmRuntimeFactory.create() }
        val storeEngine by lazy { runtime.createEngine(EngineConfig().consumeFuel(true).wasmComponentModel(true)) }
        val LINKER_LOCK = Any()
        var activeLinker: ComponentLinker<Any>? = null
        var linkerUsers = 0
        val COMPONENT_LOCK = Any()
        val CURRENT_CALL = ThreadLocal<ProviderCall>()
        fun currentCall(): ProviderCall = checkNotNull(CURRENT_CALL.get()) { "No active provider call." }
        val PROVIDER_GATE = java.util.concurrent.Semaphore(MAX_PROVIDER_PROBES)
        val WIT_HOSTS = listOf("anilili:provider/host@1.0.0", "AniLife:provider/host@1.0.0")
        const val MAX_CACHE_TTL_SECONDS = 2_592_000L
        const val MAX_CACHE_ENTRIES = 4096
        const val MAX_CACHE_KEY_CHARS = 512
        const val MAX_CACHE_VALUE_CHARS = 262_144
        const val MAX_REDIRECTS = 6
        const val MAX_HTTP_BODY_BYTES = 16 * 1024 * 1024
        const val DEFAULT_USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
    }
}
