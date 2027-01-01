package me.enivzoy.anilife.app.data

import me.enivzoy.anilife.core.model.AnimeCard
import me.enivzoy.anilife.core.model.AnimeDetail
import me.enivzoy.anilife.core.model.BrowseCriteria
import me.enivzoy.anilife.core.model.Home
import me.enivzoy.anilife.core.model.SearchPage
import me.enivzoy.anilife.core.net.AniListClient
import me.enivzoy.anilife.core.net.AniListException
import me.enivzoy.anilife.core.net.MAX_LOOKUP_BATCH
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

 



/** Titles found by a bulk lookup, and how many batches could not be fetched at all. */
data class CardLookup(val cards: List<AnimeCard>, val failedBatches: Int)

class AniListRepository internal constructor(
    private val client: AniListClient,
    titleLanguage: String,
    private val videoProviders: AnimeVideoProviders,
    val library: LocalLibraryStore,
    private val homeSnapshot: HomeSnapshotStore,
    private val downloads: LocalDownloadsStore,
) {
    constructor(
        client: AniListClient = AniListClient(cache = FileResponseCache()),
        titleLanguage: String = "english",
        videoProviders: AnimeVideoProviders = AnimeVideoProviders(),
        library: LocalLibraryStore = LocalLibraryStore(),
    ) : this(client, titleLanguage, videoProviders, library, HomeSnapshotStore(), LocalDownloadsStore())

    private val homeMutex = Mutex()

    val libraryEntries: StateFlow<List<AnimeCard>> = library.entries
    val localEpisodes: StateFlow<List<LocalEpisode>> = downloads.entries

    @Volatile
    private var titleLanguage = titleLanguage

    @Volatile
    private var onlyAdult = false

    @Volatile
    private var strictRequested = false

    private val homeModeLock = Any()
    private var homeModeGeneration = 0L

    fun setContentFilter(disco: Boolean, strict: Boolean) = synchronized(homeModeLock) {
        strictRequested = strict
        val hideEcchi = strict && !disco
        if (onlyAdult == disco && client.strictFilter == hideEcchi) return@synchronized
        onlyAdult = disco
        client.strictFilter = hideEcchi
        homeModeGeneration++
        homeCache = null
    }

    fun setOnlyAdult(enabled: Boolean) = setContentFilter(enabled, strictRequested)

    @Volatile
    private var homeCache: Home? = null

    private var snapshotLoaded = false

    // Disk snapshots belong to normal mode only. Serialize reads with refreshes so a slow
    // disk read cannot overwrite a newer network response.
    internal suspend fun loadCachedHome(): Home? = homeCache ?: homeMutex.withLock {
        homeCache?.let { return@withLock it }
        val generation = synchronized(homeModeLock) {
            if (snapshotLoaded || onlyAdult) return@withLock null
            homeModeGeneration
        }
        val snapshot = withContext(Dispatchers.IO) { homeSnapshot.read() }
        synchronized(homeModeLock) {
            if (generation != homeModeGeneration) return@withLock null
            snapshotLoaded = true
            homeCache = snapshot?.withTitlePreference(titleLanguage, filterSnapshot = true)
            homeCache
        }
    }

    init {
        client.titleLanguage = titleLanguage
    }

    fun setTitleLanguage(language: String) {
        synchronized(homeModeLock) {
            if (titleLanguage == language) return
            titleLanguage = language
            client.titleLanguage = language
            homeCache = homeCache?.withTitlePreference(language)
        }
        library.setTitleLanguage(language)
        downloads.setTitleLanguage(language)
    }

    fun setPreferEnglishTitles(preferEnglish: Boolean) = setTitleLanguage(if (preferEnglish) "english" else "romaji")

    internal fun refreshCatalog() = client.refreshCatalog()

    fun cachedHome(): Home? = homeCache

    internal fun cachedHomeFor(disco: Boolean, strict: Boolean): Home? = synchronized(homeModeLock) {
        if (onlyAdult == disco && strictRequested == strict) homeCache else null
    }

    suspend fun home(force: Boolean = false): Home {
        if (!force) loadCachedHome()?.let { return it }
        return homeMutex.withLock {
            if (!force) {
                homeCache?.let { return@withLock it }
            }
            val (adult, generation, language) = synchronized(homeModeLock) {
                Triple(onlyAdult, homeModeGeneration, titleLanguage)
            }
            val result = client.home(showAdult = adult)
            synchronized(homeModeLock) {
                if (homeModeGeneration != generation) throw CancellationException("Home content filter changed")
                if (!adult) snapshotLoaded = true
                homeCache = if (language == titleLanguage) result else result.withTitlePreference(titleLanguage)
            }
            if (!adult) withContext(Dispatchers.IO) { homeSnapshot.write(result) }
            cachedHome() ?: throw CancellationException("Home content filter changed")
        }
    }

    suspend fun search(query: String, genre: String? = null, page: Int = 1): SearchPage =
        client.search(query = query, genre = genre, page = page, showAdult = onlyAdult)

    suspend fun browseTags(hideSpoilers: Boolean): List<String> {
        val (adult, generation) = synchronized(homeModeLock) { onlyAdult to homeModeGeneration }
        val tags = client.browseTags(adult, hideSpoilers)
        synchronized(homeModeLock) {
            if (generation != homeModeGeneration) throw CancellationException("Browse content filter changed")
        }
        return tags
    }

    suspend fun browse(query: String, criteria: BrowseCriteria, page: Int): SearchPage {
        val (adult, generation) = synchronized(homeModeLock) { onlyAdult to homeModeGeneration }
        val result = client.browse(query, criteria, page, showAdult = adult)
        synchronized(homeModeLock) {
            if (generation != homeModeGeneration) throw CancellationException("Browse content filter changed")
        }
        return result
    }

    internal suspend fun searchNormal(query: String): SearchPage = client.search(query = query, showAdult = false)

    suspend fun homeCategory(category: me.enivzoy.anilife.core.model.HomeCategory, page: Int, airedBefore: Long, seedId: Long? = null) =
        client.homeCategory(category, page, airedBefore, showAdult = onlyAdult, seedId = seedId)

    suspend fun detail(id: Long): AnimeDetail {
        val detail = client.detail(id)
        val hideEcchi = client.strictFilter
        val blocked = detail.genres.any { it.equals("Ecchi", ignoreCase = true) }
        if (!onlyAdult && detail.isAdult) {
            throw AniListException("This title is hidden in normal mode.")
        }
        if (!onlyAdult && hideEcchi && blocked) {
            throw AniListException("This title is blocked by the Strict Filter.")
        }
        fun AnimeCard.visible(): Boolean =
            if (onlyAdult) isAdult else !isAdult && !(hideEcchi && genres.any { it.equals("Ecchi", ignoreCase = true) })
        return detail.copy(
            relations = detail.relations.filter { it.anime.visible() },
            recommendations = detail.recommendations.filter { it.visible() },
        )
    }

    suspend fun schedule(): List<me.enivzoy.anilife.core.model.AiringEntry> =
        client.schedule(days = 7, since = System.currentTimeMillis() / 1000 - 2 * 86_400L)

    suspend fun schedule(from: Long, until: Long): List<me.enivzoy.anilife.core.model.AiringEntry> =
        client.scheduleRange(from, until, showAdult = onlyAdult)

    /** What has aired in the last [hours], used to announce new episodes of library titles. */
    suspend fun recentlyAired(hours: Int): List<me.enivzoy.anilife.core.model.AiringEntry> {
        require(hours in 1..48) { "Airing lookback must be between 1 and 48 hours." }
        val now = System.currentTimeMillis() / 1000
        return client.scheduleRange(now - hours * 3600L, now + 1, maxAgeSeconds = 0)
    }

    suspend fun random(): AnimeCard? = client.random(showAdult = onlyAdult)

    suspend fun eventCountryCards(country: String, limit: Int): List<AnimeCard> =
        client.eventCountryCards(country, limit)

    suspend fun eventCardsByIds(ids: List<Long>): List<AnimeCard> =
        client.eventCardsByIds(ids)

    suspend fun discoverDownloadedMedia(root: java.nio.file.Path): Int = withContext(Dispatchers.IO) {
        val discovered = LocalDownloadDiscovery.scan(root)
        downloads.addMissing(discovered)
        discovered.size
    }

    suspend fun detectLocalMedia(root: java.nio.file.Path, audio: String, onProgress: (String, String) -> Unit = { _, _ -> }): AutoDetectResult {
        val result = MediaAutoDetector.scan(root, audio, { query -> search(query).results }, onProgress)
        return result.copy(
            folders = result.folders.map { folder ->
                val anime = folder.matches.firstOrNull()
                val titles = anime?.let { episodeTitles(it, folder.episodes.map(LocalEpisode::episode)) }.orEmpty()
                folder.copy(episodes = folder.episodes.map { episode ->
                    episode.copy(episodeTitle = titles[episode.episode])
                })
            },
        )
    }

    suspend fun episodeTitles(anime: AnimeCard, episodes: Collection<Double>): Map<Double, String> {
        val wholeNumbers = episodes.asSequence().filter { it > 0 && it <= MAX_CATALOG_EPISODES && it % 1.0 == 0.0 }
            .map(Double::toInt).toSet()
        if (wholeNumbers.isEmpty()) return emptyMap()
        val titles = mutableMapOf<Int, String>()
        try {
            titles += client.episodeTitles(anime.id).filterKeys { it in wholeNumbers }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            System.err.println("AniList episode-title lookup failed; trying MyAnimeList: ${failure.message}")
        }
        val malId = anime.malId
        val missing = wholeNumbers - titles.keys
        if (malId != null && missing.isNotEmpty()) {
            try {
                titles += videoProviders.episodeTitles(malId, missing.max()).filterKeys { it in missing }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                System.err.println("MyAnimeList episode-title lookup failed: ${failure.message}")
            }
        }
        return titles.mapKeys { it.key.toDouble() }
    }

    /**
     * Full details for many titles at once, by AniList id or by MyAnimeList id, 50 to a request.
     *
     * With [failFast] a batch that cannot be fetched throws and nothing is returned, so a caller
     * that must not half-finish (an import) can leave its data untouched. Without it the batch is
     * counted in [CardLookup.failedBatches] and the rest carry on, for callers that can fall back to
     * what they already know (a restore, which must still work offline).
     */
    suspend fun lookupCards(
        ids: Collection<Long>,
        byMalId: Boolean = false,
        failFast: Boolean = true,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
    ): CardLookup {
        val batches = ids.distinct().chunked(MAX_LOOKUP_BATCH)
        val found = mutableListOf<AnimeCard>()
        var failed = 0
        batches.forEachIndexed { index, batch ->
            onProgress(index, batches.size)
            try {
                found += withRateLimitRetry {
                    if (byMalId) client.cardsByMalIds(batch) else client.cardsByIds(batch)
                }
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (failFast) throw failure
                System.err.println("Bulk title lookup failed for ${batch.size} titles: ${failure.message}")
                failed++
            }
        }
        onProgress(batches.size, batches.size)
        return CardLookup(found, failed)
    }

    private suspend fun <T> withRateLimitRetry(block: suspend () -> T): T {
        var attempt = 0
        while (true) {
            try {
                return block()
            } catch (failure: AniListException) {
                // AniList allows about 90 requests a minute; a long list can brush against that.
                if (!failure.message.contains("rate limit", ignoreCase = true) || attempt >= 2) throw failure
                attempt++
                delay(30_000)
            }
        }
    }

    fun addToLibrary(anime: AnimeCard) = library.add(anime)

    fun addToLibrary(anime: List<AnimeCard>) = library.addAll(anime)

    fun removeFromLibrary(id: Long) = library.remove(id)

    fun addLocalEpisodes(episodes: List<LocalEpisode>) = downloads.addAll(episodes)

    suspend fun downloadDirect(
        url: String,
        animeTitle: String,
        episode: Double,
        audio: String,
        downloadRoot: java.nio.file.Path? = null,
        headers: Map<String, String> = emptyMap(),
        maxHeight: Int = Int.MAX_VALUE,
        sourceFormat: String? = null,
        onProgress: ((Long, Long?, Float?) -> Unit)? = null,
    ): LocalEpisode {
        // Reject invalid links before starting any network lookup for the title.
        DirectMediaDownloader.validatedDownloadUri(url)
        val matchedAnime = try {
            search(animeTitle).results
                .maxByOrNull { MediaAutoDetector.matchScore(animeTitle, it) }
                ?.takeIf { MediaAutoDetector.matchScore(animeTitle, it) >= 0.55 }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            System.err.println("AniList title match for direct download failed: ${failure.message}")
            null
        }
        val episodeTitle = matchedAnime?.let { episodeTitles(it, listOf(episode))[episode] }
        return DirectMediaDownloader.download(
            url = url,
            animeTitle = matchedAnime?.title ?: animeTitle,
            episode = episode,
            audio = audio,
            downloadRoot = downloadRoot ?: DirectMediaDownloader.defaultDownloadDirectory(),
            anime = matchedAnime,
            episodeTitle = episodeTitle,
            headers = headers,
            maxHeight = maxHeight,
            sourceFormat = sourceFormat,
            onProgress = onProgress,
        ).also { downloads.addAll(listOf(it)) }
    }

    fun removeLocalEpisode(episode: LocalEpisode) = downloads.remove(episode)

    fun importPortableLibrary(json: java.nio.file.Path, media: java.nio.file.Path): PortableImportResult =
        PortableLibraryImporter.read(json, media).also { result ->
            require(!CaveDownloadArea.contains(media) && result.episodes.none { CaveDownloadArea.contains(it.path) } && result.anime.none { it.isAdult }) {
                "This library contains Cave content and cannot be imported into the main area."
            }
            addToLibrary(result.anime)
            addLocalEpisodes(result.episodes)
        }

    private fun Home.withTitlePreference(language: String, filterSnapshot: Boolean = false): Home {
        fun List<AnimeCard>.cards() = mapNotNull { card ->
            if (filterSnapshot && (card.isAdult || (client.strictFilter && card.genres.any { it.equals("Ecchi", true) }))) null
            else card.withTitlePreference(language)
        }
        return copy(
            trending = trending.cards(), seasonal = seasonal.cards(), popular = popular.cards(),
            topRated = topRated.cards(), upcoming = upcoming.cards(), newest = newest.cards(), movies = movies.cards(),
        )
    }
}

