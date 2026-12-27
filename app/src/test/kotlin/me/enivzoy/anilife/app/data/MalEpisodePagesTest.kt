package me.enivzoy.anilife.app.data

import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class MalEpisodePagesTest {
    @Test
    fun titlesAndFillersReuseTheSamePageAndRespectExplicitFlags() = runBlocking {
        val calls = mutableListOf<Int>()
        val pages = MalEpisodePages { _, page ->
            calls += page
            Json.parseToJsonElement("""{"data":[
                {"mal_id":1,"title":"Opening","filler":false},
                {"mal_id":2,"filler":true},{"mal_id":3,"filler":"true"},{"mal_id":4}
            ],"pagination":{"has_next_page":true}}""").jsonObject
        }
        assertEquals(mapOf(1 to "Opening"), pages.titles(42, 4))
        assertEquals(setOf(2.0), pages.fillers(42, 1))
        assertEquals(setOf(2), pages.downloadFillers(42, 4))
        assertEquals(listOf(1), calls)
    }

    @Test
    fun downloadsSkipOnlyConfirmedEpisodesAcrossPagesAndKeepUnknowns() = runBlocking {
        val calls = mutableListOf<Int>()
        val pages = MalEpisodePages { _, page ->
            calls += page
            val number = 100 * (page - 1) + 1
            Json.parseToJsonElement("""{"data":[{"mal_id":$number,"filler":true},
                {"mal_id":103,"filler":true},{"mal_id":102,"filler":"true"}],
                "pagination":{"has_next_page":true}}""").jsonObject
        }
        assertTrue(pages.downloadFillers(-1, 102).isEmpty())
        assertTrue(pages.downloadFillers(42, 0).isEmpty())
        assertEquals(setOf(1, 101), pages.downloadFillers(42, 102))
        assertEquals(listOf(1, 2), calls)
        assertTrue(MalEpisodePages { _, _ -> error("No metadata") }.downloadFillers(42, 10).isEmpty())
    }

    @Test
    fun lateEpisodeUsesOnlyTheCurrentAndFollowingPageWhenNeeded() = runBlocking {
        val calls = mutableListOf<Int>()
        val pages = MalEpisodePages { _, page ->
            calls += page
            val episode = if (page == 7) 700 else 701
            Json.parseToJsonElement("""{"data":[{"mal_id":$episode,"filler":true}],
                "pagination":{"has_next_page":true}}""").jsonObject
        }
        assertEquals(setOf(700.0, 701.0), pages.fillers(42, 699))
        assertEquals(listOf(7, 8), calls)
        assertTrue(pages.fillers(-1, 1).isEmpty())
        assertTrue(pages.fillers(42, 0).isEmpty())
        assertEquals(listOf(7, 8), calls)
    }
}
