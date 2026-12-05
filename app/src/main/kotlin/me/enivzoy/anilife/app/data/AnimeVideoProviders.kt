package me.enivzoy.anilife.app.data

import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import me.enivzoy.anilife.core.diagnostics.ActionBreadcrumbs
import me.enivzoy.anilife.core.diagnostics.ResourceTracker
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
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
) {
    val label: String get() = listOfNotNull(provider, server, quality, format.uppercase()).joinToString(" · ")
    val audioLanguage: AudioLanguage get() = AudioLanguages.forSource(language, audio)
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
                subtitles = duplicates.flatMap(AnimeVideoSource::subtitles).distinctBy(AnimeSubtitleSource::url),
            )
        }
        .sortedByDescending { resolutionOf(it.quality) }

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

internal fun nextPlayableSource(
    sources: List<AnimeVideoSource>,
    failedUrl: String,
    failedUrls: Set<String>,
): AnimeVideoSource? = sources.firstOrNull { source ->
    source.url != failedUrl &&
        source.url !in failedUrls &&
        isLikelyPlayableStream(source)
}

private fun resolutionOf(quality: String?): Int =
    Regex("(\\d{3,4})\\s*p", RegexOption.IGNORE_CASE).find(quality.orEmpty())
        ?.groupValues?.getOrNull(1)?.toIntOrNull() ?: 0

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
    return value.takeIf { Regex("^[a-z]{2,3}$").matches(it) }
}

/** Miruro's public catalog API, following the same AniList-id → episode → provider flow as AniLife. */
class AnimeVideoProviders(
    private val http: HttpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).followRedirects(HttpClient.Redirect.NORMAL).build(),
    private val onSourcesDiscovered: (List<AnimeVideoSource>) -> Unit = {},
    private val manualOnly: Boolean = false,
    private val files: WasmProviderFileStore = WasmProviderFileStore(),
    private val providerPriority: () -> List<String> = { emptyList() },
    private val maxSources: Int = Int.MAX_VALUE,
    private val maxLookupMillis: Long = Long.MAX_VALUE,
) {
    private val json = Json { ignoreUnknownKeys = true }
    private val titleIds = ConcurrentHashMap<Long, String>()
    private val malEpisodeTitleCache = ConcurrentHashMap<Long, Map<Int, String>>()
    private data class CachedSources(val sources: List<AnimeVideoSource>, val expiresAt: Long)
    private val sourceCache = ConcurrentHashMap<String, CachedSources>()
    private val requestMutexes = ConcurrentHashMap<String, Mutex>()
    private val selector = SmartProviderSelector()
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

    suspend fun episodes(
        anilistId: Long,
        expectedCount: Int? = null,
        malId: Long? = null,
    ): List<AnimeEpisode> = withContext(Dispatchers.IO) {
        if (manualOnly) return@withContext (1..(expectedCount ?: 1).coerceIn(1, MAX_FALLBACK_EPISODES)).map { AnimeEpisode(it.toDouble(), null) }
        val catalogEpisodes = runCatching {
            val title = title(anilistId) ?: return@runCatching emptyList()
            val root = json.parseToJsonElement(get("v1/anime/${path(title)}/episodes", mapOf("limit" to "10000"))) as? JsonObject
                ?: return@runCatching emptyList()
            parseAnimeEpisodes(root)
        }.getOrDefault(emptyList())
        val episodes = catalogEpisodes.ifEmpty {
            (1..expectedCount.orZero().coerceIn(0, MAX_FALLBACK_EPISODES)).map { AnimeEpisode(it.toDouble(), null) }
        }
        val missingTitleNumbers = episodes
            .filter { it.title.isNullOrBlank() && it.number % 1.0 == 0.0 }
            .map { it.number.toInt() }
            .toSet()
        if (malId == null || missingTitleNumbers.isEmpty()) return@withContext episodes

        val titles = runCatching { episodeTitles(malId, missingTitleNumbers.maxOrNull() ?: return@runCatching emptyMap()) }
            .onFailure { System.err.println("MyAnimeList episode-title lookup failed: ${it.message}") }
            .getOrDefault(emptyMap())
        episodes.map { episode ->
            if (episode.title.isNullOrBlank() && episode.number % 1.0 == 0.0) {
                episode.copy(title = titles[episode.number.toInt()])
            } else {
                episode
            }
        }
    }

    suspend fun episodeTitles(malId: Long, throughEpisode: Int): Map<Int, String> = withContext(Dispatchers.IO) {
        malEpisodeTitles(malId, throughEpisode)
    }

    private fun malEpisodeTitles(malId: Long, throughEpisode: Int): Map<Int, String> {
        if (throughEpisode < 1) return emptyMap()
        val cached = malEpisodeTitleCache[malId].orEmpty()
        if ((1..throughEpisode).all(cached::containsKey)) return cached

        val titles = cached.toMutableMap()
        var page = 1
        var hasNextPage: Boolean
        do {
            val root = json.parseToJsonElement(getExternalJson(
                "https://api.jikan.moe/v4/anime/$malId/episodes?page=$page",
            )) as? JsonObject ?: break
            root.array("data").orEmpty().forEach { item ->
                val episode = item as? JsonObject ?: return@forEach
                val number = episode["mal_id"].asInt() ?: return@forEach
                val title = sequenceOf("title", "title_romanji", "title_japanese")
                    .mapNotNull { episode.string(it) }
                    .firstOrNull(String::isNotBlank)
                if (title != null) titles[number] = title
            }
            hasNextPage = (root.obj("pagination")?.get("has_next_page") as? JsonPrimitive)
                ?.booleanOrNull ?: false
            page++
        } while (hasNextPage && page <= (throughEpisode - 1) / MAL_EPISODES_PER_PAGE + 1)

        malEpisodeTitleCache[malId] = titles
        return titles
    }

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
            Thread.currentThread().interrupt()
            throw IOException("MyAnimeList episode lookup was interrupted.", error)
        }
    }

    internal fun parseAnimeEpisodes(root: JsonObject): List<AnimeEpisode> =
        (root["data"] as? JsonArray).orEmpty().mapNotNull { item ->
            val episode = item as? JsonObject ?: return@mapNotNull null
            val kind = (episode["kind"] as? JsonPrimitive)?.contentOrNull
            if (kind?.equals("regular", ignoreCase = true) == false) return@mapNotNull null
            val number = (episode["episode_number"] as? JsonPrimitive)?.contentOrNull?.toDoubleOrNull()
                ?: return@mapNotNull null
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
    ): List<AnimeVideoSource> = withContext(Dispatchers.IO) {
        val cacheKey = "$anilistId|$episode|$dub|$adult|${language.orEmpty()}|${fallbackLanguage.orEmpty()}|${malId ?: 0}|${titles.distinct().joinToString("\u0001")}"
        val mutex = requestMutexes.computeIfAbsent("$anilistId|$episode|$dub|$adult|${malId ?: 0}") { Mutex() }
        mutex.withLock {
            if (refresh) sourceCache.remove(cacheKey)
            else sourceCache[cacheKey]?.takeIf { it.expiresAt > System.currentTimeMillis() }?.let {
                return@withLock it.sources
            }
            val startedAt = System.nanoTime()
            ActionBreadcrumbs.record("Resolving stream URL for episode: $episode")
            val title = WasmAnimeTitle(anilistId, malId, titles.filter(String::isNotBlank).distinct())
            val names = try {
                wasmProviders.providerNames(adult)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                ProviderLog.warn("Could not list WebAssembly providers episode=$episode dub=$dub", failure)
                emptyList()
            }
            val selected = try {
                selector.select(
                    seriesId = anilistId.toString(),
                    providers = names,
                    isNsfw = adult,
                    mode = mode,
                    onProgress = onProgress,
                    onSource = onPlayable,
                ) { provider ->
                    wasmProviders.sourcesFor(
                        providerName = provider,
                        title = title,
                        episode = episode,
                        dub = dub,
                        refresh = refresh,
                        language = language,
                        fallbackLanguage = fallbackLanguage,
                    )
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                ProviderLog.warn("WebAssembly provider lookup failed episode=$episode dub=$dub", failure)
                emptyList()
            }
            val combined = mergeVideoSources(prioritizeAudioLanguage(selected, language, fallbackLanguage))
                .filter(::isLikelyPlayableStream)
            onSourcesDiscovered(combined)
            val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L
            logger.info { "stream lookup completed episode=$episode dub=$dub servers=${combined.size} elapsedMs=$elapsedMs" }
            ProviderLog.info("Lookup completed episode=$episode dub=$dub merged=${combined.size} elapsedMs=$elapsedMs")
            ServerLog.info("Resolved episode=$episode dub=$dub streams=${combined.size} servers=${combined.map { it.provider to it.server }.distinct().size}")
            if (combined.isEmpty()) ServerLog.warn("No servers found episode=$episode dub=$dub; see providers.log for lookup errors")
            if (combined.isNotEmpty()) {
                if (sourceCache.size >= MAX_SOURCE_CACHE_ENTRIES) {
                    val now = System.currentTimeMillis()
                    sourceCache.entries.removeIf { it.value.expiresAt <= now }
                    if (sourceCache.size >= MAX_SOURCE_CACHE_ENTRIES) {
                        sourceCache.entries.minByOrNull { it.value.expiresAt }?.let { sourceCache.remove(it.key) }
                    }
                }
                sourceCache[cacheKey] = CachedSources(combined, System.currentTimeMillis() + SOURCE_CACHE_TTL_MS)
            }
            combined
        }
    }

    private suspend fun title(anilistId: Long): String? {
        titleIds[anilistId]?.let { return it }
        val root = json.parseToJsonElement(get("v1/anime", mapOf("anilist_id_in" to anilistId.toString(), "limit" to "100"))) as? JsonObject
            ?: return null
        return (root.array("data")?.firstOrNull() as? JsonObject)?.string("id")?.also { titleIds[anilistId] = it }
    }

    private fun get(path: String, query: Map<String, String> = emptyMap()): String {
        var last: Throwable? = null
        for (origin in MIRURO_ORIGINS) {
            try {
                val suffix = query.entries.joinToString("&") { "${encode(it.key)}=${encode(it.value)}" }.let { if (it.isEmpty()) "" else "?$it" }
                val request = HttpRequest.newBuilder(URI.create("$origin/api/$path$suffix"))
                    .timeout(Duration.ofSeconds(22))
                    .header("User-Agent", USER_AGENT)
                    .header("Referer", "$origin/")
                    .header("Sec-Fetch-Site", "same-origin")
                    .header("Sec-Fetch-Mode", "cors")
                    .header("Sec-Fetch-Dest", "empty")
                    .header("Accept", "application/json, application/octet-stream;q=0.9, */*;q=0.8")
                    .GET().build()
                val response = ResourceTracker.networkOpened(request.uri().host).use {
                    http.send(request, HttpResponse.BodyHandlers.ofByteArray())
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
            } catch (error: InterruptedException) {
                Thread.currentThread().interrupt()
                throw IOException("Provider lookup was interrupted.", error)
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

    private fun Int?.orZero() = this ?: 0

    private fun JsonObject.string(name: String): String? = (this[name] as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.obj(name: String): JsonObject? = this[name] as? JsonObject
    private fun JsonObject.array(name: String): JsonArray? = this[name] as? JsonArray
    private fun JsonElement?.asInt(): Int? = (this as? JsonPrimitive)?.contentOrNull?.toIntOrNull()

    private companion object {
        val MIRURO_ORIGINS = listOf("https://www.miruro.to", "https://www.miruro.tv", "https://www.miruro.bz", "https://www.miruro.ru", "https://www.miruro.cx")
        val CATALOG_KEY = "miruro/catalog".toByteArray(Charsets.US_ASCII)
        const val USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36"
        const val MAX_FALLBACK_EPISODES = 300
        const val MAL_EPISODES_PER_PAGE = 100
        const val SOURCE_CACHE_TTL_MS = 60_000L
        const val MAX_SOURCE_CACHE_ENTRIES = 40
    }
}

