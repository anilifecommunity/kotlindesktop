package me.enivzoy.anilife.app.data

import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.job
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import me.enivzoy.anilife.core.diagnostics.ActionBreadcrumbs
import me.enivzoy.anilife.core.diagnostics.ResourceTracker
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import java.io.ByteArrayInputStream
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration
import java.util.zip.GZIPInputStream
import java.util.concurrent.ConcurrentHashMap

private val logger = KotlinLogging.logger {}

data class AnimeEpisode(
    val number: Double,
    val title: String?,
    val thumbnail: String? = null,
    val airedOn: String? = null,
) {
    val label: String get() = "Episode ${if (number % 1.0 == 0.0) number.toLong() else number}"
}

data class AnimeSubtitleSource(
    val url: String,
    val label: String,
    val language: String,
    val headers: Map<String, String> = emptyMap(),
)

data class AnimeVideoSource(
    val provider: String,
    val server: String,
    val audio: String,
    val format: String,
    val quality: String?,
    val url: String,
    val headers: Map<String, String>,
    val subtitles: List<AnimeSubtitleSource> = emptyList(),
    val language: String = "",
    val isAdult: Boolean = false,
    val audioKind: String? = null,
    val trackLanguages: List<String> = emptyList(),
) {
    val label: String get() = listOfNotNull(provider, server, quality, format.uppercase()).joinToString(" · ")
    val audioLanguage: AudioLanguage get() = AudioLanguages.forSource(language, audio)
    val playbackAudioLanguage: AudioLanguage?
        get() = audioLanguage.takeUnless {
            audioKind.equals("multi", true) &&
                ((audio.equals("dub", true) && it.code == "ja") || (!audio.equals("dub", true) && it.code != "ja"))
        }
    val resolvedLanguage: String get() = AudioLanguages.displayName(audioLanguage)
    val audioKindLabel: String
        get() = when (audioKind?.lowercase()) {
            "dub" -> "Dub"
            "multi" -> "Sub + Dub"
            "original" -> "Sub"
            else -> if (audio.equals("Dub", true)) "Dub" else "Sub"
        }
}

// Same URL can arrive twice with different metadata. Keep audio variants apart so a dub cannot
// borrow the language of the original stream (or collapse into it).
internal fun mergeVideoSources(sources: List<AnimeVideoSource>): List<AnimeVideoSource> =
    sources.groupBy { "${it.url}\u0000${it.audio.lowercase()}" }.values
        .map { duplicates ->
            val best = duplicates.maxWith(
                compareBy<AnimeVideoSource> { resolutionOf(it.quality) }
                    .thenBy { it.subtitles.size },
            )
            best.copy(
                language = duplicates.firstOrNull { it.language.isNotBlank() }?.language ?: best.language,
                trackLanguages = duplicates.map { it.trackLanguages }.maxByOrNull { it.size }.orEmpty(),
                subtitles = duplicates.flatMap(AnimeVideoSource::subtitles).distinctBy(AnimeSubtitleSource::url)
                    .filter { subtitleOriginAllowed(best.url, it.url, best.headers) },
            )
        }
        .sortedByDescending { resolutionOf(it.quality) }

internal fun subtitleOriginAllowed(streamUrl: String, subtitleUrl: String, headers: Map<String, String>): Boolean {
    if (headers.isEmpty()) return true
    return try {
        val stream = URI(streamUrl)
        val subtitle = URI(subtitleUrl)
        stream.scheme.equals(subtitle.scheme, true) && stream.host != null && stream.host.equals(subtitle.host, true) && stream.port == subtitle.port
    } catch (_: java.net.URISyntaxException) {
        false
    }
}

private val streamMediaPath = Regex("\\.(?:m3u8|mpd|mp4|mkv|webm|ts|m4v|mov|avi)$", RegexOption.IGNORE_CASE)
private val streamPagePath = Regex("^/(?:title|watch|anime|series|show|movie)/[^/]+/?$", RegexOption.IGNORE_CASE)

internal fun isPlayableStreamUrl(url: String): Boolean {
    val uri = runCatching { URI(url.trim()) }.getOrNull() ?: return false
    if (!uri.scheme.equals("http", true) && !uri.scheme.equals("https", true)) return false
    if (uri.host.isNullOrBlank()) return false
    val path = uri.path.orEmpty()
    if (streamMediaPath.containsMatchIn(path)) return true
    if (streamPagePath.matches(path)) return false
    return true
}

internal fun isLikelyPlayableStream(source: AnimeVideoSource): Boolean =
    isPlayableStreamUrl(source.url)

internal fun matchesRequestedAudio(source: AnimeVideoSource, dub: Boolean): Boolean =
    source.audioKind.equals("multi", true) || source.audio.equals(if (dub) "dub" else "sub", true)

internal fun nextPlayableSource(
    sources: List<AnimeVideoSource>,
    failedUrl: String,
    failedUrls: Set<String>,
): AnimeVideoSource? = sources.firstOrNull { source ->
    source.url != failedUrl &&
        source.url !in failedUrls &&
        isLikelyPlayableStream(source)
}

/** Match the current track before considering an automatic server switch. */
internal fun playbackBackups(
    sources: List<AnimeVideoSource>,
    currentUrl: String,
    audio: String,
    failedUrls: Set<String>,
): List<AnimeVideoSource> {
    val current = sources.firstOrNull { it.url == currentUrl && it.audio.equals(audio, true) }
    val language = current?.playbackAudioLanguage?.code
    return sources.filter { candidate ->
        candidate.url != currentUrl && candidate.url !in failedUrls &&
            candidate.audio.equals(audio, true) && isLikelyPlayableStream(candidate) &&
            (language == null || candidate.playbackAudioLanguage?.code == null ||
                candidate.playbackAudioLanguage?.code == language)
    }.sortedBy { language != null && it.playbackAudioLanguage?.code == null }
}

private val resolutionPattern = Regex("(\\d{3,4})\\s*p", RegexOption.IGNORE_CASE)
private val primaryLanguagePattern = Regex("^[a-z]{2,3}$")

private fun resolutionOf(quality: String?): Int =
    resolutionPattern.find(quality.orEmpty())
        ?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0

internal class ProviderLookupTimeout : IllegalStateException("The provider search timed out. Try again.")

/** Hentai modules are only queried for 18+ or Ecchi titles. */
internal fun adultProviderLookup(isAdult: Boolean, genres: List<String>): Boolean =
    isAdult || genres.any { it.equals("Ecchi", ignoreCase = true) }

internal fun prioritizeAudioLanguage(
    sources: List<AnimeVideoSource>,
    requested: String?,
    fallback: String?,
): List<AnimeVideoSource> {
    val wanted = requested?.let(::primaryLanguageCode) ?: return sources
    val fallbackCode = fallback?.let(::primaryLanguageCode)
    fun rank(source: AnimeVideoSource): Int {
        val code = source.audioLanguage.code ?: primaryLanguageCode(source.language)
        return when {
            code == wanted -> 0
            fallbackCode != null && code == fallbackCode -> 1
            source.audioKind == "original" || source.audio.equals("Sub", true) -> 2
            code == null -> 4
            else -> 3
        }
    }
    return sources.sortedWith(
        compareBy<AnimeVideoSource> { rank(it) }.thenByDescending { resolutionOf(it.quality) },
    )
}

private fun primaryLanguageCode(raw: String): String? {
    val value = raw.trim().substringBefore('-').lowercase()
    return value.takeIf { primaryLanguagePattern.matches(it) }
}

/** Miruro's public catalog API, following the same AniList-id → episode → provider flow as AniLife. */
class AnimeVideoProviders(
    http: HttpClient? = null,
    private val onSourcesDiscovered: (List<AnimeVideoSource>) -> Unit = {},
    private val manualOnly: Boolean = false,
    private val files: WasmProviderFileStore = WasmProviderFileStore(),
    private val providerPriority: () -> List<String> = { emptyList() },
    private val serverPreferences: () -> List<ServerPreference> = { emptyList() },
    private val maxSources: Int = Int.MAX_VALUE,
    private val maxLookupMillis: Long = Long.MAX_VALUE,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val http by lazy {
        http ?: HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10))
            .followRedirects(HttpClient.Redirect.NORMAL).build()
    }
    private fun <V> catalogCache(limit: Int) = java.util.Collections.synchronizedMap(
        object : LinkedHashMap<Long, V>(limit, .75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Long, V>?) = size > limit
        },
    )
    private val titleIds = catalogCache<String>(256)
    private val episodePages = MalEpisodePages { malId, page ->
        json.parseToJsonElement(getExternalJson(
            "https://api.jikan.moe/v4/anime/$malId/episodes?page=$page",
        )) as? JsonObject ?: throw IOException("Invalid episode metadata.")
    }
    private data class CachedSources(
        val sources: List<AnimeVideoSource>,
        val expiresAt: Long,
        val attempted: Set<String>,
        val preloaded: Boolean,
    )
    private val sourceCache = ConcurrentHashMap<String, CachedSources>()
    private val requests = ProviderRequests()
    private val selector by lazy { SmartProviderSelector() }
    private val wasmProviders by lazy {
        WasmAnimeProviders(
            files = files,
            providerPriority = providerPriority,
            maxSources = maxSources,
            maxLookupMillis = maxLookupMillis,
        )
    }

    suspend fun hasProviders(): Boolean =
        ExtensionIndexer.isProviderSystemEnabled && files.hasModules()

    internal fun recordPlayback(
        seriesId: Long, source: AnimeVideoSource, succeeded: Boolean, dub: Boolean, language: String?,
    ) {
        if (!manualOnly) SeriesProviderPerformanceStoreInstance.recordPlayback(
            seriesId, source, succeeded, dub = dub, language = language,
        )
    }

    internal fun orderForPlayback(
        seriesId: Long, dub: Boolean, language: String?, enabled: List<AnimeVideoSource>,
        playback: Boolean = true,
    ): List<AnimeVideoSource> {
        if (manualOnly || enabled.size < 2) return enabled
        val pinned = serverPreferences().filter { it.pinnedPosition != null }
        val key = providerAudioKey(seriesId.toString(), dub, language)
        fun fixed(source: AnimeVideoSource) = pinned.any { it.matches(source) }
        val store = SeriesProviderPerformanceStoreInstance
        val deferred = if (playback) store.recentPlaybackFailures(key, System.currentTimeMillis()) else emptySet()
        val free = store.orderServers(
            key, enabled.filterNot(::fixed), deferredProviders = deferred, useMediaTimings = playback,
        ).iterator()
        return enabled.map { if (fixed(it)) it else free.next() }
    }

    private val episodeCatalog = EpisodeCatalog(::fetchCatalog, ::episodeTitles)

    internal fun episodeCount(detail: me.enivzoy.anilife.core.model.AnimeDetail): Int? =
        if (manualOnly) detail.episodes else detail.knownEpisodeCount()

    internal fun initialEpisodes(anilistId: Long, knownCount: Int?): List<AnimeEpisode> =
        if (manualOnly) numberedEpisodes((knownCount ?: 1).coerceIn(1, MAX_FALLBACK_EPISODES))
        else episodeCatalog.cached(anilistId) ?: numberedEpisodes(knownCount)

    private suspend fun fetchCatalog(anilistId: Long): List<AnimeEpisode> = withContext(Dispatchers.IO) {
        val title = title(anilistId) ?: return@withContext emptyList()
        val root = json.parseToJsonElement(
            get("v1/anime/${path(title)}/episodes", mapOf("limit" to MAX_CATALOG_EPISODES.toString())),
        ) as? JsonObject ?: return@withContext emptyList()
        parseAnimeEpisodes(root)
    }

    suspend fun episodes(
        anilistId: Long,
        expectedCount: Int? = null,
        malId: Long? = null,
        onNumbers: (List<AnimeEpisode>) -> Unit = {},
    ): List<AnimeEpisode> {
        if (manualOnly) return initialEpisodes(anilistId, expectedCount)
        return episodeCatalog.load(anilistId, expectedCount, malId, onNumbers)
    }

    suspend fun episodeTitles(malId: Long, throughEpisode: Int): Map<Int, String> =
        episodePages.titles(malId, throughEpisode)

    suspend fun fillerEpisodes(malId: Long, episode: Int): Set<Double> =
        if (manualOnly) emptySet() else episodePages.fillers(malId, episode)

    internal suspend fun downloadFillers(malId: Long, through: Int): Set<Int> =
        if (manualOnly) emptySet() else episodePages.downloadFillers(malId, through)

    private fun getExternalJson(url: String): String {
        try {
            val request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(15))
                .header("User-Agent", USER_AGENT)
                .header("Accept", "application/json")
                .GET().build()
            val response = ResourceTracker.networkOpened(request.uri().host).use {
                http.send(request, HttpResponse.BodyHandlers.ofString())
            }
            if (response.statusCode() !in 200..299) {
                throw IOException("MyAnimeList episode API returned HTTP ${response.statusCode()}.")
            }
            return response.body()
        } catch (error: InterruptedException) {
            throw CancellationException("MyAnimeList episode lookup was interrupted.", error)
        }
    }

    internal fun parseAnimeEpisodes(root: JsonObject): List<AnimeEpisode> =
        (root["data"] as? JsonArray).orEmpty().mapNotNull { item ->
            val episode = item as? JsonObject ?: return@mapNotNull null
            val kind = (episode["kind"] as? JsonPrimitive)?.contentOrNull
            if (kind?.equals("regular", ignoreCase = true) == false) return@mapNotNull null
            val number = (episode["episode_number"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()
                ?: return@mapNotNull null
            if (!number.isFinite() || number <= 0 || number > MAX_CATALOG_EPISODES) return@mapNotNull null
            fun value(name: String) = (episode[name] as? JsonPrimitive)?.contentOrNull
            AnimeEpisode(
                number = number,
                title = value("title"),
                thumbnail = sequenceOf("thumbnail_url", "thumbnail", "image", "cover")
                    .mapNotNull(::value)
                    .firstOrNull(String::isNotBlank),
                airedOn = value("aired_on")?.takeIf(String::isNotBlank),
            )
        }

    suspend fun sources(
        anilistId: Long,
        malId: Long?,
        titles: List<String>,
        episode: Double,
        dub: Boolean,
        refresh: Boolean = false,
        adult: Boolean = false,
        mode: ProviderSelectionMode = ProviderSelectionMode.PLAYBACK,
        language: String? = null,
        fallbackLanguage: String? = null,
        onProgress: (attempt: Int, total: Int) -> Unit = { _, _ -> },
        onPlayable: (AnimeVideoSource) -> Unit = {},
        earlyMatch: (AnimeVideoSource) -> Boolean = { true },
        findMore: Boolean = false,
        onRemaining: (Int) -> Unit = {},
        onProviderFailures: (Int) -> Unit = {},
        preferAdultProviders: Boolean = adult,
        downloadExclusions: DownloadSourceExclusions = DownloadSourceExclusions(),
        resumeFallback: ((AnimeVideoSource) -> Boolean)? = null,
    ): List<AnimeVideoSource> = withContext(Dispatchers.IO) {
        val reload = refresh || (mode == ProviderSelectionMode.DOWNLOAD && downloadExclusions.needsRefresh)
        val historyKey = providerAudioKey(anilistId.toString(), dub, language)
        val rememberHistory = !manualOnly && !adult
        val hasPins = serverPreferences().any { it.enabled && it.pinnedPosition != null }
        val downloadHints = downloadExclusions.takeIf {
            mode == ProviderSelectionMode.DOWNLOAD && rememberHistory && !hasPins &&
                (it.preferredDownload != null || it.recentlyInvalid.isNotEmpty())
        }
        // Find More must continue from the providers already tried by autoplay.
        val cacheMode = if (mode == ProviderSelectionMode.DOWNLOAD) mode else ProviderSelectionMode.PLAYBACK
        val cacheKey = "$anilistId|$episode|$dub|$adult|$preferAdultProviders|$cacheMode|${language.orEmpty()}|${fallbackLanguage.orEmpty()}|${malId ?: 0}|${titles.distinct().joinToString("\u0001")}"
        // Only coalesce lookups that can reuse the same result. A download must never
        // hold Continue Watching behind its full provider budget for the same episode.
        requests.withLock(cacheKey) {
            if (!ExtensionIndexer.isProviderSystemEnabled) {
                onRemaining(0)
                return@withLock emptyList()
            }
            val cached = sourceCache[cacheKey]
            val fresh = cached?.takeIf { it.expiresAt > System.currentTimeMillis() }
            fun enabled(source: AnimeVideoSource): Boolean =
                isLikelyPlayableStream(source) &&
                    matchesRequestedAudio(source, dub) &&
                    serverPreferences().none { !it.enabled && it.matches(source) }
            // Keep looking if only an incompatible rendition is cached. The selector keeps all
            // safe alternatives, so the final picker can fall back when no preference matches.
            fun eligible(source: AnimeVideoSource): Boolean =
                enabled(source) && (mode != ProviderSelectionMode.DOWNLOAD ||
                    (downloadExclusions.accepts(source) && earlyMatch(source) &&
                        (downloadHints == null || downloadServerIdentity(source) !in downloadHints.recentlyInvalid)))
            val playback = mode == ProviderSelectionMode.PLAYBACK || mode == ProviderSelectionMode.AUTOPLAY
            val history = if (fresh != null && playback && rememberHistory && !hasPins) SeriesProviderPerformanceStoreInstance else null
            val now = System.currentTimeMillis()
            val deferred = history?.recentPlaybackFailures(historyKey, now).orEmpty()
            // A cached URL may be reachable but unable to start. Keep it as a last resort
            // while looking for a healthy alternative from an untried provider.
            val cachedEnabled = fresh?.sources?.any {
                eligible(it) && it.provider.lowercase() !in deferred &&
                    history?.coolingDown("confirmed:$historyKey", it.provider, now) != true
            } == true
            // A provider refresh may time out or return fewer servers. Use still-valid,
            // untried sources from this episode and audio track before discarding them.
            if (reload && !refresh && !findMore && !downloadExclusions.forceRefresh && cachedEnabled) {
                val installed = wasmProviders.providerIndex(adult).keys
                val remaining = downloadExclusions.untriedCachedSources(fresh.sources, installed, ::enabled)
                if (remaining.isNotEmpty()) {
                    return@withLock if (rememberHistory) orderForPlayback(anilistId, dub, language, remaining, playback = false) else remaining
                }
            }
            if (reload) sourceCache.remove(cacheKey)
            if (!reload && !findMore && fresh != null && cachedEnabled) {
                if (fresh.preloaded && mode != ProviderSelectionMode.PRELOAD) {
                    onSourcesDiscovered(fresh.sources)
                    sourceCache.replace(cacheKey, fresh, fresh.copy(preloaded = false))
                }
                return@withLock if (rememberHistory) orderForPlayback(anilistId, dub, language, fresh.sources, playback)
                    else fresh.sources
            }
            val continueSearch = !reload && (findMore || (fresh != null && fresh.sources.isNotEmpty() && !cachedEnabled))
            val attempted = if (continueSearch) fresh?.attempted.orEmpty().toMutableSet() else mutableSetOf()
            val previousSources = if (continueSearch) fresh?.sources.orEmpty() else emptyList()
            fun combine(selected: List<AnimeVideoSource>) = prioritizeAudioLanguage(
                mergeVideoSources(previousSources + selected).filter {
                    isLikelyPlayableStream(it) && (mode != ProviderSelectionMode.DOWNLOAD || matchesRequestedAudio(it, dub))
                }, language, fallbackLanguage,
            )
            val startedAt = System.nanoTime()
            ActionBreadcrumbs.record("Resolving stream URL for episode: $episode")
            val title = WasmAnimeTitle(anilistId, malId, titles.filter(String::isNotBlank).distinct())
            ExtensionIndexer.awaitModulesIfEmpty(files)
            val index = try {
                wasmProviders.providerIndex(adult)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                ProviderLog.warn("Could not list WebAssembly providers episode=$episode dub=$dub", failure)
                throw IllegalStateException("Could not list video providers.", failure)
            }
            val names = index.keys.toList()
            var completed = 0
            var failed = 0
            var timeouts = 0
            var budgetExhausted = false
            val selected = try {
                selector.select(
                    seriesId = historyKey,
                    rememberHistory = rememberHistory,
                    downloadHints = downloadHints,
                    allowTimeoutBackoff = !hasPins && !findMore,
                    resumeFallback = resumeFallback.takeIf { !hasPins && !findMore && rememberHistory },
                    onResumeReady = { results ->
                        // Use the same language, server and playback history ordering as the
                        // final picker. Only a set of compatible, unlabelled renditions qualifies.
                        val preferences = serverPreferences()
                        if (resumeFallback != null && preferences.none { it.enabled && it.pinnedPosition != null }) {
                            val enabled = prioritizeServers(combine(results), preferences).filter(::eligible)
                            if (enabled.isNotEmpty() && enabled.all(resumeFallback)) {
                                onPlayable(orderForPlayback(anilistId, dub, language, enabled).first())
                            }
                        }
                    },
                    providers = names.filterNot { it.lowercase() in attempted },
                    isNsfw = adult,
                    preferAdultProviders = preferAdultProviders,
                    mode = if (hasPins && mode == ProviderSelectionMode.AUTOPLAY) ProviderSelectionMode.PLAYBACK else mode,
                    onProgress = onProgress,
                    onSource = { source ->
                        // Let the final selection apply explicit pins before opening a player.
                        if (!hasPins) onPlayable(source)
                    },
                    acceptSource = ::eligible,
                    earlyMatch = earlyMatch,
                    onAttempt = { attempted += it.lowercase(); completed++ },
                    onFailure = { failure ->
                        failed++
                        if (failure is ProviderLookupTimeout) timeouts++
                    },
                    onBudgetExhausted = { budgetExhausted = true },
                    maxProviders = if (findMore) 4 else Int.MAX_VALUE,
                    lookupTimeoutMs = maxLookupMillis.coerceAtMost(45_000L),
                ) { provider ->
                    val sink = this
                    val probe = currentCoroutineContext().job
                    runInterruptible(Dispatchers.IO) {
                        wasmProviders.sourcesFor(
                            providerName = provider,
                            resultSink = sink,
                            path = index.getValue(provider),
                            probe = probe,
                            title = title,
                            episode = episode,
                            dub = dub,
                            refresh = reload,
                            language = language,
                            fallbackLanguage = fallbackLanguage,
                        )
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                ProviderLog.warn("WebAssembly provider lookup failed episode=$episode dub=$dub", failure)
                throw IllegalStateException("Could not search video providers.", failure)
            }
            if (rememberHistory) RuntimeDiagnostics.providerLookup(completed, failed)
            // With few installed providers every probe can time out before the overall budget.
            val cachedFallback = playback && previousSources.any(::enabled)
            if (!cachedFallback && (budgetExhausted || timeouts > 0) && selected.isEmpty() && (!findMore || completed == 0)) {
                if (rememberHistory) RuntimeDiagnostics.providerTimeout()
                ProviderLog.warn("No streams before deadline mode=$mode completed=$completed providers=${index.size} failed=$failed timeouts=$timeouts")
                throw ProviderLookupTimeout()
            }
            if (!cachedFallback && !findMore && completed > 0 && failed == completed && selected.isEmpty()) {
                throw IllegalStateException("The provider search failed. Check your connection and try again.")
            }
            onProviderFailures(failed)
            val combined = combine(selected)
            onRemaining(names.count { (adult || !isNsfwProviderName(it)) && it.lowercase() !in attempted })
            val preloading = mode == ProviderSelectionMode.PRELOAD
            if (preloading && combined.none(::eligible)) return@withLock emptyList()
            if (!preloading) onSourcesDiscovered(combined)
            val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L
            logger.info { "stream lookup completed episode=$episode dub=$dub servers=${combined.size} elapsedMs=$elapsedMs" }
            ProviderLog.info("Lookup completed episode=$episode dub=$dub merged=${combined.size} elapsedMs=$elapsedMs")
            ServerLog.info("Resolved episode=$episode dub=$dub streams=${combined.size} servers=${combined.map { it.provider to it.server }.distinct().size}")
            if (combined.isEmpty()) ServerLog.warn("No servers found episode=$episode dub=$dub; see providers.log for lookup errors")
            if (sourceCache.size >= MAX_SOURCE_CACHE_ENTRIES && !sourceCache.containsKey(cacheKey)) {
                sourceCache.entries.minByOrNull { it.value.expiresAt }?.let { sourceCache.remove(it.key) }
            }
            sourceCache[cacheKey] = CachedSources(combined, System.currentTimeMillis() + SOURCE_CACHE_TTL_MS, attempted, preloading)
            combined
        }
    }

    private suspend fun title(anilistId: Long): String? {
        titleIds[anilistId]?.let { return it }
        val root = json.parseToJsonElement(get("v1/anime", mapOf("anilist_id_in" to anilistId.toString(), "limit" to "100"))) as? JsonObject
            ?: return null
        return (root.array("data")?.firstOrNull() as? JsonObject)?.string("id")?.also { titleIds[anilistId] = it }
    }

    private suspend fun get(path: String, query: Map<String, String> = emptyMap()): String {
        var last: Throwable? = null
        for (origin in MIRURO_ORIGINS) {
            try {
                val suffix = query.entries.joinToString("&") { "${encode(it.key)}=${encode(it.value)}" }.let { if (it.isEmpty()) "" else "?$it" }
                val request = HttpRequest.newBuilder(URI.create("$origin/api/$path$suffix"))
                    .timeout(Duration.ofSeconds(4))
                    .header("User-Agent", USER_AGENT)
                    .header("Referer", "$origin/")
                    .header("Sec-Fetch-Site", "same-origin")
                    .header("Sec-Fetch-Mode", "cors")
                    .header("Sec-Fetch-Dest", "empty")
                    .header("Accept", "application/json, application/octet-stream;q=0.9, */*;q=0.8")
                    .GET().build()
                val response = ResourceTracker.networkOpened(request.uri().host).use {
                    runInterruptible { http.send(request, HttpResponse.BodyHandlers.ofByteArray()) }
                }
                if (response.statusCode() !in 200..299) {
                    val detail = response.body().toString(Charsets.UTF_8).take(180)
                    if (response.statusCode() in 400..499) throw IOException("Provider catalog rejected the request (${response.statusCode()}): $detail")
                    throw IOException("Provider catalog returned HTTP ${response.statusCode()}.")
                }
                val bytes = response.body()
                return if (response.headers().firstValue("Content-Type").orElse("").startsWith("application/octet-stream")) decodeCatalogBody(bytes)
                else bytes.toString(Charsets.UTF_8)
            } catch (error: IOException) {
                if (error.message?.startsWith("Provider catalog rejected") == true) throw error
                last = error
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                last = error
            }
        }
        throw IOException("Couldn't reach the video provider catalog.", last)
    }

    private fun decodeCatalogBody(bytes: ByteArray): String {
        val plain = ByteArray(bytes.size) { index -> (bytes[index].toInt() xor CATALOG_KEY[index % CATALOG_KEY.size].toInt()).toByte() }
        return GZIPInputStream(ByteArrayInputStream(plain)).use { it.readBytes().toString(Charsets.UTF_8) }
    }

    private fun encode(value: String) = URLEncoder.encode(value, Charsets.UTF_8)
    private fun path(value: String) = value.split('/').joinToString("/") { encode(it) }
    private fun number(value: Double) = if (value % 1.0 == 0.0) value.toLong().toString() else value.toString()
    private fun inferFormat(url: String) = when {
        ".m3u8" in url.lowercase() -> "hls"
        ".mpd" in url.lowercase() -> "dash"
        else -> "mp4"
    }

    private fun JsonObject.string(name: String): String? = (this[name] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.obj(name: String): JsonObject? = this[name] as? JsonObject
    private fun JsonObject.array(name: String): JsonArray? = this[name] as? JsonArray
    private fun JsonElement?.asInt(): Int? = (this as? JsonPrimitive)?.contentOrNull?.toIntOrNull()

    private companion object {
        val MIRURO_ORIGINS = listOf("https://www.miruro.to", "https://www.miruro.tv", "https://www.miruro.bz", "https://www.miruro.ru", "https://www.miruro.cx")
        val CATALOG_KEY = "miruro/catalog".toByteArray(Charsets.US_ASCII)
        const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        const val MAX_FALLBACK_EPISODES = 300
        const val SOURCE_CACHE_TTL_MS = 60_000L
        const val MAX_SOURCE_CACHE_ENTRIES = 40
    }
}

