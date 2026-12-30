package me.enivzoy.anilife.app.data

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import kotlin.test.*

class MangaReadingListTest {
    private fun json(s: String) = Json.parseToJsonElement(s).jsonObject

    @Test
    fun aniListFetchesAllPagesAndIgnoresNovelsAndAdultEntries() = runBlocking {
        val api = MangaAniList { token, query, vars ->
            assertEquals("token", token)
            assertTrue("type: MANGA" in query && "mediaList(" in query && "mutation" !in query)
            assertEquals(45L, vars.getValue("user").jsonPrimitive.long)
            val page = vars.getValue("page").jsonPrimitive.int
            json("""{"Page":{"pageInfo":{"hasNextPage":${page == 1}},"mediaList":[
              {"status":"CURRENT","progress":7,"media":{"id":$page,"type":"MANGA","format":"MANGA","isAdult":false,"title":{"english":"Series $page"}}},
              {"status":"CURRENT","progress":7,"media":{"id":$page,"type":"MANGA","format":"MANGA","isAdult":false,"title":{"english":"Duplicate"}}},
              {"status":"CURRENT","media":{"id":4,"type":"MANGA","format":"NOVEL","isAdult":false,"title":{"english":"Novel"}}},
              {"status":"DROPPED","media":{"id":5,"type":"MANGA","format":"MANGA","isAdult":true,"title":{"english":"Hidden"}}}
            ]}}""")
        }
        val items = api.readingList("token", 45)
        assertEquals(listOf("Series 1", "Series 2"), items.map { it.card.title })
        assertTrue(items.all { it.status == ReadingStatus.Reading && it.progress == 7 })
    }

    @Test
    fun malUsesOnlyLocalPagingParametersAndKeepsItsOwnIds() = runBlocking {
        var requests = 0
        val items = MalManga.readingList { path ->
            assertTrue(path.startsWith("/users/@me/mangalist?"))
            assertTrue(path.endsWith("offset=$requests"))
            val next = if (requests++ == 0) """{"next":"https://example.invalid/other"}""" else "{}"
            json("""{"paging":$next,"data":[{"node":{"id":$requests,"media_type":"manga","nsfw":"white",
                "title":"Book","alternative_titles":{"en":"English","synonyms":["Alt"]}},
                "list_status":{"status":"on_hold","num_chapters_read":12}}]}""")
        }
        assertEquals(listOf(-1L, -2L), items.map { it.card.id })
        assertEquals(listOf(1L, 2L), items.map { it.card.malId })
        assertTrue(items.all { it.progress == 12 && it.status == ReadingStatus.Paused })
        assertEquals(listOf("Alt"), items.first().card.aliases)
        assertEquals(ReadingStatus.Reading, readingStatus("REPEATING"))
        assertEquals(ReadingStatus.Planning, readingStatus("plan_to_read"))
        assertEquals(ReadingStatus.Completed, readingStatus("COMPLETED"))
        assertEquals(ReadingStatus.Dropped, readingStatus("dropped"))
    }

    @Test
    fun malNeverRewindsOrRecreatesRemovedEntries() = runBlocking {
        val writes = mutableListOf<String>()
        for (chapter in listOf(3, 4, 5, 8, 9)) {
            MalManga.sync(6, chapter, { path ->
                assertTrue(path.startsWith("/manga/6?"))
                val status = if (chapter == 8) "null" else """{"status":"on_hold","num_chapters_read":4}"""
                json("""{"id":6,"nsfw":"white","num_chapters":8,"my_list_status":$status}""")
            }, { path, body ->
                assertEquals("/manga/6/my_list_status", path)
                writes += body
                json("""{"num_chapters_read":5}""")
            })
        }
        assertEquals(listOf("num_chapters_read=5"), writes)
    }
}
