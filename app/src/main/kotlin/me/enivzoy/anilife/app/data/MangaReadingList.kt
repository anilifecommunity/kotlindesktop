package me.enivzoy.anilife.app.data

import kotlinx.serialization.json.*
import me.enivzoy.anilife.core.model.AnimeCard

internal enum class ReadingStatus { Reading, Planning, Paused, Completed, Dropped }
internal data class ReadingItem(val card: AnimeCard, val status: ReadingStatus, val progress: Int)

internal fun readingStatus(value: String?) = when (value) {
    "CURRENT", "REPEATING", "reading" -> ReadingStatus.Reading
    "PLANNING", "plan_to_read" -> ReadingStatus.Planning
    "PAUSED", "on_hold" -> ReadingStatus.Paused
    "COMPLETED", "completed" -> ReadingStatus.Completed
    "DROPPED", "dropped" -> ReadingStatus.Dropped
    else -> null
}

internal object MalManga {
    private const val fields = "list_status,media_type,alternative_titles,main_picture,nsfw"
    private fun JsonObject.text(key: String) = this[key]?.jsonPrimitive?.contentOrNull?.takeIf { it.isNotBlank() }

    suspend fun readingList(get: suspend (String) -> JsonObject): List<ReadingItem> {
        val items = linkedMapOf<Long, ReadingItem>()
        var offset = 0
        repeat(250) {
            // Rebuild the page on the API origin. Never send credentials to a server-supplied URL.
            val data = get("/users/@me/mangalist?fields=$fields&limit=100&nsfw=false&offset=$offset")
            val rows = data.getValue("data").jsonArray
            for (row in rows) {
                val node = row.jsonObject["node"] as? JsonObject ?: continue
                if (node.text("nsfw") != "white" || node.text("media_type") !in setOf("manga", "one_shot", "manhwa", "manhua")) continue
                val id = node.text("id")?.toLongOrNull()?.takeIf { it > 0 } ?: continue
                val status = row.jsonObject["list_status"] as? JsonObject ?: continue
                val state = if (status.text("is_rereading") == "true") ReadingStatus.Reading
                    else readingStatus(status.text("status")) ?: continue
                val alt = node["alternative_titles"] as? JsonObject
                val image = (node["main_picture"] as? JsonObject)?.text("medium")
                // Negative internal key keeps MAL IDs separate from AniList IDs in saved source matches.
                val card = AnimeCard(-id, node.text("title") ?: continue, titleEnglish = alt?.text("en"),
                    titleNative = alt?.text("ja"), malId = id, cover = image?.takeIf { it.startsWith("https://") },
                    format = "MANGA", aliases = (alt?.get("synonyms") as? JsonArray).orEmpty().mapNotNull { it.jsonPrimitive.contentOrNull })
                items.putIfAbsent(id, ReadingItem(card, state, status.text("num_chapters_read")?.toIntOrNull() ?: 0))
            }
            if ((data["paging"] as? JsonObject)?.text("next") == null) return items.values.toList()
            check(rows.isNotEmpty())
            offset += rows.size
        }
        error("Too many MyAnimeList manga pages")
    }

    suspend fun sync(id: Long, chapter: Int, get: suspend (String) -> JsonObject,
                     write: suspend (String, String) -> JsonObject) {
        require(id > 0 && chapter > 0)
        val book = get("/manga/$id?fields=my_list_status,num_chapters,nsfw")
        check(book.text("id") == id.toString() && book.text("nsfw") == "white")
        val entry = book["my_list_status"] as? JsonObject ?: return // Do not restore deleted entries.
        val total = book.text("num_chapters")?.toIntOrNull() ?: 0
        if (total > 0 && chapter > total || entry.getValue("num_chapters_read").jsonPrimitive.int >= chapter) return
        val body = "num_chapters_read=$chapter" + if (entry.text("status") == "plan_to_read") "&status=reading" else ""
        val updated = write("/manga/$id/my_list_status", body)
        check(updated.getValue("num_chapters_read").jsonPrimitive.int >= chapter)
    }
}
