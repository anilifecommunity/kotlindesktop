package me.enivzoy.anilife.app.data

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.*
import kotlin.test.*

class MangaAniListTest {
    private fun data(text: String) = Json.parseToJsonElement(text).jsonObject
    private val manga = """"id":5,"type":"MANGA","format":"MANGA","isAdult":false"""

    @Test
    fun publicDiscoveryUsesVariablesAndRejectsAdultNovelsAndMissingRatings() = runBlocking {
        val api = MangaAniList { token, query, variables ->
            assertNull(token)
            assertTrue("type: MANGA" in query && "isAdult: false" in query)
            assertEquals("A title", variables.getValue("search").jsonPrimitive.content)
            assertFalse("A title" in query)
            data("""{"Page":{"media":[
                {$manga,"title":{"userPreferred":"Book","english":"Story"},"synonyms":["A title"]},
                {"id":7,"type":"MANGA","format":"MANGA","isAdult":true,"title":{"romaji":"Hidden"}},
                {"id":8,"type":"MANGA","format":"NOVEL","isAdult":false,"title":{"romaji":"Novel"}},
                {"id":9,"type":"MANGA","format":"MANGA","title":{"romaji":"Unrated"}}
            ]}}""")
        }
        val result = api.search(" A title ").single()
        assertEquals("Book", result.title)
        assertEquals(listOf("A title"), result.aliases)
        assertEquals(result, result.asMangaDetail().mangaAdaptations.single())
    }

    @Test
    fun syncAdvancesOnlyAndPreservesAnExistingReadingStatusWithoutOverwritingScore() = runBlocking {
        val writes = mutableListOf<JsonObject>()
        val api = MangaAniList { token, query, variables ->
            assertEquals("fake", token)
            if ("SaveMediaListEntry" in query) {
                writes.add(variables)
                data("""{"SaveMediaListEntry":{"mediaId":5,"progress":8}}""")
            } else data("""{"Media":{$manga,"chapters":10,"mediaListEntry":{"id":18,"progress":7,"status":"PAUSED"}}}""")
        }
        api.sync("fake", 5, 6)
        api.sync("fake", 5, 7)
        api.sync("fake", 5, 8)
        api.sync("fake", 5, 11)
        assertEquals(data("""{"entry":18,"mediaId":5,"progress":8,"status":"PAUSED"}"""), writes.single())
        assertEquals(2, completedChapter(2.0))
        listOf(null, Double.NaN, -2.0, 0.0, 1.5).forEach { assertNull(completedChapter(it)) }
    }

    @Test
    fun syncDeclinesWrongMediaAndRequiresConfirmationForTheSameBook() = runBlocking {
        val api = MangaAniList { _, query, variables ->
            if ("SaveMediaListEntry" in query) {
                assertFalse("entry" in variables)
                assertEquals("CURRENT", variables.getValue("status").jsonPrimitive.content)
                data("""{"SaveMediaListEntry":{"mediaId":6,"progress":1}}""")
            } else data("""{"Media":{$manga,"chapters":null,"mediaListEntry":null}}""")
        }
        assertFailsWith<IllegalStateException> { api.sync("fake", 9, 1) }
        assertFailsWith<IllegalStateException> { api.sync("fake", 5, 1) }
        Unit
    }
}
