package me.enivzoy.anilife.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import me.enivzoy.anilife.core.model.AnimeCard
import java.io.File
import java.io.IOException
import java.net.URI
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.Properties

internal fun AppSettings.allowRecentAnime(caveMode: Boolean): Boolean =
    rememberRecentAnime && historySuggestions && !caveMode && !caveIncognito

private const val LIMIT = 12
private fun AnimeCard.canRemember() = id > 0 && title.isNotBlank() && !adultProviderLookup(isAdult, genres) &&
    genres.none { it.equals("Hentai", ignoreCase = true) }

// Only a public poster URL belongs in history. Never persist provider links or signed query strings.
private fun publicCover(value: String?): String? = value?.takeIf {
    runCatching {
        val uri = URI(it)
        uri.scheme == "https" && uri.host == "s4.anilist.co" && uri.userInfo == null &&
            uri.query == null && uri.fragment == null && uri.port == -1
    }.getOrDefault(false)
}

internal class RecentAnimeStore(private val file: File) {
    private val mutex = Mutex()

    suspend fun list(settings: AppSettings, caveMode: Boolean): List<AnimeCard> {
        if (!settings.allowRecentAnime(caveMode)) return emptyList()
        return mutex.withLock {
            withContext(Dispatchers.IO) { read().map { it.withTitlePreference(settings.titleLanguage) } }
        }
    }

    suspend fun record(card: AnimeCard, settings: AppSettings, caveMode: Boolean) {
        if (!settings.allowRecentAnime(caveMode) || !card.canRemember()) return
        mutex.withLock {
            withContext(Dispatchers.IO) {
                val previous = read()
                if (previous.firstOrNull()?.id == card.id) return@withContext
                try {
                    write((listOf(card) + previous.filterNot { it.id == card.id }).take(LIMIT))
                } catch (_: IOException) {
                    // Optional history must never interrupt detail navigation.
                } catch (_: SecurityException) {
                    // Read-only installs can still open anime pages.
                }
            }
        }
    }

    suspend fun clear(): Boolean = mutex.withLock {
        withContext(Dispatchers.IO) { runCatching { Files.deleteIfExists(file.toPath()) }.isSuccess }
    }

    private fun read(): List<AnimeCard> = runCatching {
        if (!file.isFile || file.length() > 256 * 1024) return emptyList()
        val data = Properties()
        file.inputStream().use { data.load(it) }
        (0 until LIMIT).mapNotNull { i ->
            fun get(key: String): String? = data.getProperty("$i.$key")
            AnimeCard(
                id = get("id")?.toLongOrNull() ?: return@mapNotNull null,
                title = get("title") ?: return@mapNotNull null,
                titleRomaji = get("romaji"),
                titleEnglish = get("english"),
                titleNative = get("native"),
                cover = publicCover(get("cover")),
                format = get("format"),
                year = get("year")?.toIntOrNull(),
                episodes = get("episodes")?.toIntOrNull(),
                score = get("score")?.toDoubleOrNull(),
            ).takeIf { it.canRemember() }
        }.distinctBy { it.id }
    }.getOrDefault(emptyList())

    private fun write(cards: List<AnimeCard>) {
        val data = Properties()
        cards.forEachIndexed { i, card ->
            fun put(key: String, value: Any?) {
                if (value != null) data.setProperty("$i.$key", value.toString().take(512))
            }
            put("id", card.id)
            put("title", card.title)
            put("romaji", card.titleRomaji)
            put("english", card.titleEnglish)
            put("native", card.titleNative)
            put("cover", publicCover(card.cover))
            put("format", card.format)
            put("year", card.year)
            put("episodes", card.episodes)
            put("score", card.score)
        }
        val target = file.toPath().toAbsolutePath()
        Files.createDirectories(target.parent)
        val temp = Files.createTempFile(target.parent, "recent-", ".tmp")
        try {
            Files.newOutputStream(temp).use { data.store(it, null) }
            try {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            Files.deleteIfExists(temp)
        }
    }
}

internal val recentAnimeStore by lazy { RecentAnimeStore(File(portableUserDataDirectory(), "recent-anime.properties")) }
