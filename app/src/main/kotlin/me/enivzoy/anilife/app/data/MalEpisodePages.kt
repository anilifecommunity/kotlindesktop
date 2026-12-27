package me.enivzoy.anilife.app.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import java.io.IOException
import java.util.Collections

/** Reuse title lookups for filler metadata, including episodes without a title. */
internal class MalEpisodePages(private val fetch: (Long, Int) -> JsonObject) {
    private data class Page(
        val titles: Map<Int, String>,
        val fillers: Set<Double>,
        val hasNext: Boolean,
        val fetchedAt: Long = System.nanoTime(),
    )

    private val requests = ProviderRequests()
    private val cache = Collections.synchronizedMap(
        object : LinkedHashMap<String, Page>(128, .75f, true) {
            override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Page>?) = size > 128
        },
    )

    suspend fun titles(malId: Long, through: Int): Map<Int, String> {
        if (malId <= 0 || through !in 1..MAX_CATALOG_EPISODES) return emptyMap()
        val result = mutableMapOf<Int, String>()
        for (page in 1..pageOf(through)) {
            val metadata = load(malId, page)
            result.putAll(metadata.titles)
            if (!metadata.hasNext) break
        }
        return result
    }

    /** Stop at the first unavailable page. Partial results are safe because only explicit flags are excluded. */
    suspend fun downloadFillers(malId: Long, through: Int): Set<Int> {
        if (malId <= 0 || through !in 1..MAX_CATALOG_EPISODES) return emptySet()
        val result = mutableSetOf<Int>()
        try {
            withTimeoutOrNull(12_000L) {
                for (page in 1..pageOf(through)) {
                    val metadata = load(malId, page)
                    metadata.fillers.filter { it <= through }.mapTo(result) { it.toInt() }
                    if (!metadata.hasNext || page == pageOf(through)) break
                    if (cache["$malId/${page + 1}"] == null) delay(350L)
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            ProviderLog.warn("Download filler metadata unavailable (${failure.javaClass.simpleName})")
        }
        return result
    }

    suspend fun fillers(malId: Long, episode: Int): Set<Double> {
        if (malId <= 0 || episode !in 1..MAX_CATALOG_EPISODES) return emptySet()
        val page = pageOf(episode)
        val result = mutableSetOf<Double>()
        try {
            val metadata = load(malId, page)
            result += metadata.fillers
            // Only cross a page boundary when the next non-filler could lie beyond it.
            if (metadata.hasNext && page < pageOf(MAX_CATALOG_EPISODES) &&
                (episode + 1..page * PAGE_SIZE).all { it.toDouble() in result }) {
                result += load(malId, page + 1).fillers
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            ProviderLog.warn("Filler metadata unavailable (${failure.javaClass.simpleName})")
        }
        return result
    }

    private fun pageOf(number: Int) = (number - 1) / PAGE_SIZE + 1

    private suspend fun load(malId: Long, page: Int): Page {
        val key = "$malId/$page"
        return requests.withLock(key) {
            cache[key]?.takeIf { System.nanoTime() - it.fetchedAt < TTL_NANOS } ?: runInterruptible(Dispatchers.IO) {
                val data = fetch(malId, page)
                val titles = mutableMapOf<Int, String>()
                val fillers = mutableSetOf<Double>()
                val entries = data["data"] as? JsonArray ?: throw IOException("Missing episode list.")
                for (entry in entries) {
                    val episode = entry as? JsonObject ?: continue
                    val number = (episode["mal_id"] as? JsonPrimitive)?.intOrNull ?: continue
                    if (number !in 1..MAX_CATALOG_EPISODES || pageOf(number) != page) continue
                    sequenceOf("title", "title_romanji", "title_japanese")
                        .mapNotNull { (episode[it] as? JsonPrimitive)?.contentOrNull }
                        .firstOrNull(String::isNotBlank)?.let { titles[number] = it }
                    val filler = episode["filler"] as? JsonPrimitive
                    if (filler != null && !filler.isString && filler.booleanOrNull == true) fillers += number.toDouble()
                }
                val next = (data["pagination"] as? JsonObject)?.get("has_next_page") as? JsonPrimitive
                Page(titles, fillers, next?.booleanOrNull == true)
            }.also { cache[key] = it }
        }
    }

    private companion object {
        const val PAGE_SIZE = 100
        const val TTL_NANOS = 30L * 60 * 1_000_000_000
    }
}
