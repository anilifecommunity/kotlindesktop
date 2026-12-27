package me.enivzoy.anilife.app.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import me.enivzoy.anilife.core.model.AnimeDetail

// The planned season length is not an aired count. A missing schedule is common on
// ongoing shows, so leave those to the catalog instead of unlocking future episodes.
internal fun AnimeDetail.knownEpisodeCount(): Int? {
    if (status == "NOT_YET_RELEASED") return null
    val total = episodes?.takeIf { it in 1..MAX_CATALOG_EPISODES }
    val next = nextAiring?.episode
    if (next != null && next in 1..(MAX_CATALOG_EPISODES + 1)) {
        return minOf(total ?: MAX_CATALOG_EPISODES, next - 1)
    }
    return total.takeIf { status == "FINISHED" }
}

internal fun numberedEpisodes(count: Int?): List<AnimeEpisode> =
    if (count != null && count in 1..MAX_CATALOG_EPISODES) List(count) { AnimeEpisode(it + 1.0, null) }
    else emptyList()

/** One per provider set. Keep only successful catalog results, never local paths or playback URLs. */
internal class EpisodeCatalog(
    private val fetch: suspend (Long) -> List<AnimeEpisode>,
    private val titles: suspend (Long, Int) -> Map<Int, String>,
    private val now: () -> Long = System::nanoTime,
) {
    private data class Entry(val at: Long, val rows: List<AnimeEpisode>)
    private val entries = LinkedHashMap<Long, Entry>(16, .75f, true)

    @Synchronized
    fun cached(id: Long): List<AnimeEpisode>? {
        val entry = entries[id] ?: return null
        if (now() - entry.at < 300_000_000_000L) return entry.rows
        entries.remove(id)
        return null
    }

    @Synchronized
    private fun store(id: Long, rows: List<AnimeEpisode>) {
        entries[id] = Entry(now(), rows)
        while (entries.size > 24) entries.remove(entries.keys.first())
    }

    suspend fun load(
        id: Long,
        fallbackCount: Int?,
        malId: Long?,
        onNumbers: (List<AnimeEpisode>) -> Unit = {},
    ): List<AnimeEpisode> {
        val catalog = cached(id) ?: try {
            withContext(Dispatchers.IO) {
                withTimeoutOrNull(10_000) { fetch(id) }.orEmpty()
                    .distinctBy(AnimeEpisode::number).sortedBy(AnimeEpisode::number)
                    .also { if (it.isNotEmpty()) store(id, it) }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            ProviderLog.warn("Episode catalog unavailable, using known episodes", failure)
            emptyList()
        }
        val rows = catalog.ifEmpty { numberedEpisodes(fallbackCount) }
        if (rows.isEmpty()) return rows
        onNumbers(rows)
        if (malId == null) return rows
        val lastMissing = rows.lastOrNull { it.title.isNullOrBlank() && it.number % 1.0 == 0.0 } ?: return rows
        val labels = try {
            titles(malId, lastMissing.number.toInt())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            ProviderLog.warn("MyAnimeList episode-title lookup failed", failure)
            return rows
        }
        if (labels.isEmpty()) return rows
        val enriched = rows.map { row ->
            if (row.title.isNullOrBlank() && row.number % 1.0 == 0.0) {
                row.copy(title = labels[row.number.toInt()])
            } else row
        }
        // A delayed title response must not overwrite a newer catalog, or extend its TTL.
        synchronized(this) {
            val entry = entries[id]
            if (entry?.rows === catalog) entries[id] = entry.copy(rows = enriched)
        }
        return enriched
    }
}
