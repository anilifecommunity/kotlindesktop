package me.enivzoy.anilife.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.*
import me.enivzoy.anilife.core.diagnostics.ResourceTracker
import me.enivzoy.anilife.core.model.AnimeCard
import me.enivzoy.anilife.core.model.AnimeDetail
import java.net.URI
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.time.Duration

internal fun AnimeCard.asMangaDetail() = AnimeDetail(
    id = id, title = title, titleRomaji = titleRomaji, titleEnglish = titleEnglish, titleNative = titleNative,
    synonyms = aliases, format = format, isAdult = isAdult, mangaAdaptations = listOf(this),
)

internal fun completedChapter(number: Double?): Int? =
    number?.takeIf { it in 1.0..Int.MAX_VALUE.toDouble() && it % 1.0 == 0.0 }?.toInt()

/** Manga stays separate from the anime list cache, pending episodes and MAL tracking. */
internal class MangaAniList(
    private val request: suspend (String?, String, JsonObject) -> JsonObject = ::mangaRequest,
) {
    suspend fun search(query: String): List<AnimeCard> {
        val search = query.trim().take(200)
        val order = if (search.isBlank()) "TRENDING_DESC" else "SEARCH_MATCH"
        val data = request(null, """
            query (${'$'}search: String) {
              Page(page: 1, perPage: 24) {
                media(type: MANGA, format_in: [MANGA, ONE_SHOT], isAdult: false, search: ${'$'}search, sort: [$order]) {
                  id type format isAdult averageScore startDate { year } synonyms
                  title { userPreferred english romaji native }
                  coverImage { large }
                }
              }
            }
        """.trimIndent(), buildJsonObject { if (search.isNotBlank()) put("search", search) })
        val nodes = data.getValue("Page").jsonObject.getValue("media").jsonArray
        return nodes.mapNotNull { card(it as? JsonObject ?: return@mapNotNull null) }.distinctBy { it.id }
    }

    private fun card(item: JsonObject): AnimeCard? {
        if (!item.safeManga()) return null
        val id = item["id"]?.jsonPrimitive?.longOrNull?.takeIf { it > 0 } ?: return null
        val names = item["title"] as? JsonObject ?: return null
        fun title(key: String) = names[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }
        val display = title("userPreferred") ?: title("english") ?: title("romaji") ?: return null
        val image = (item["coverImage"] as? JsonObject)?.get("large")?.jsonPrimitive?.contentOrNull
        return AnimeCard(id, display, title("romaji"), title("english"), title("native"),
            cover = image?.takeIf { it.startsWith("https://") },
            format = item["format"]?.jsonPrimitive?.contentOrNull,
            score = item["averageScore"]?.jsonPrimitive?.doubleOrNull,
            year = (item["startDate"] as? JsonObject)?.get("year")?.jsonPrimitive?.intOrNull,
            aliases = (item["synonyms"] as? JsonArray).orEmpty().mapNotNull { it.jsonPrimitive.contentOrNull })
    }

    suspend fun readingList(token: String, user: Long): List<ReadingItem> {
        require(token.isNotBlank() && user > 0)
        val items = linkedMapOf<Long, ReadingItem>()
        for (page in 1..500) {
            val data = request(token, """
                query (${'$'}user: Int!, ${'$'}page: Int!) {
                  Page(page: ${'$'}page, perPage: 50) {
                    pageInfo { hasNextPage }
                    mediaList(userId: ${'$'}user, type: MANGA, sort: UPDATED_TIME_DESC) {
                      status progress
                      media {
                        id type format isAdult synonyms
                        title { userPreferred english romaji native }
                        coverImage { large }
                      }
                    }
                  }
                }
            """.trimIndent(), buildJsonObject { put("user", user); put("page", page) })
                .getValue("Page").jsonObject
            val rows = data.getValue("mediaList").jsonArray
            for (row in rows) {
                val fields = row as? JsonObject ?: continue
                val book = card(fields["media"] as? JsonObject ?: continue) ?: continue
                val status = readingStatus(fields["status"]?.jsonPrimitive?.contentOrNull) ?: continue
                items.putIfAbsent(book.id, ReadingItem(book, status, fields["progress"]?.jsonPrimitive?.intOrNull ?: 0))
            }
            if (!data.getValue("pageInfo").jsonObject.getValue("hasNextPage").jsonPrimitive.boolean) return items.values.toList()
            check(rows.isNotEmpty())
        }
        error("Too many AniList manga pages")
    }

    suspend fun sync(token: String, mangaId: Long, chapter: Int) {
        require(token.isNotBlank() && mangaId in 1..Int.MAX_VALUE.toLong() && chapter > 0)
        val media = request(token, """
            query (${'$'}id: Int!) {
              Media(id: ${'$'}id, type: MANGA, isAdult: false) {
                id type format isAdult chapters mediaListEntry { id progress status }
              }
            }
        """.trimIndent(), buildJsonObject { put("id", mangaId) }).getValue("Media").jsonObject
        check(media.safeManga() && media.getValue("id").jsonPrimitive.long == mangaId)
        val total = media["chapters"]?.jsonPrimitive?.intOrNull
        if (total != null && chapter > total) return
        val entry = media.getValue("mediaListEntry").takeUnless { it is JsonNull }?.jsonObject
        if (entry != null && entry.getValue("progress").jsonPrimitive.int >= chapter) return
        val id = if (entry == null) "" else "id: ${'$'}entry,"
        val input = buildJsonObject {
            if (entry != null) put("entry", entry.getValue("id").jsonPrimitive.int)
            put("mediaId", mangaId)
            put("progress", chapter)
            val prior = entry?.getValue("status")?.jsonPrimitive?.content
            put("status", if (prior == null || prior == "PLANNING") "CURRENT" else prior)
        }
        val entryField = if (entry == null) "" else "${'$'}entry: Int!,"
        val result = request(token, """
            mutation ($entryField ${'$'}mediaId: Int!, ${'$'}progress: Int!, ${'$'}status: MediaListStatus!) {
              SaveMediaListEntry($id mediaId: ${'$'}mediaId, progress: ${'$'}progress, status: ${'$'}status) { mediaId progress }
            }
        """.trimIndent(), input).getValue("SaveMediaListEntry").jsonObject
        check(result.getValue("mediaId").jsonPrimitive.long == mangaId && result.getValue("progress").jsonPrimitive.int >= chapter)
    }

    private fun JsonObject.safeManga() = get("type")?.jsonPrimitive?.content == "MANGA" &&
        get("format")?.jsonPrimitive?.content in setOf("MANGA", "ONE_SHOT") &&
        get("isAdult")?.jsonPrimitive?.booleanOrNull == false
}

private suspend fun mangaRequest(token: String?, query: String, variables: JsonObject): JsonObject =
    runInterruptible(Dispatchers.IO) {
        val payload = buildJsonObject { put("query", query); put("variables", variables) }
        val request = HttpRequest.newBuilder(URI.create(AniListAccountApi.ENDPOINT))
            .timeout(Duration.ofSeconds(20))
            .header("Content-Type", "application/json")
            .apply { if (token != null) header("Authorization", "Bearer $token") }
            .POST(HttpRequest.BodyPublishers.ofString(payload.toString())).build()
        ResourceTracker.networkOpened(request.uri().host).use {
            val response = AniListAccountApi.http.send(request, HttpResponse.BodyHandlers.ofInputStream())
            response.body().use { stream ->
                val limit = 2 * 1024 * 1024
                val bytes = stream.readNBytes(limit + 1)
                check(bytes.size <= limit)
                AniListAccountApi.parseGraphQlResponse(response.statusCode(), bytes.decodeToString())
            }
        }
    }
