package me.enivzoy.anilife.core.net

import com.sun.net.httpserver.HttpServer
import java.net.InetSocketAddress
import java.time.Instant
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import me.enivzoy.anilife.core.model.BrowseCriteria

class BrowseRequestTest {
    private val now = Instant.parse("2026-12-20T12:00:00Z").toEpochMilli()
    private val anime = """{"id":7,"type":"ANIME","isAdult":false,"title":{"english":"Moon"},
        "description":"A <i>short</i> story.","format":"TV","genres":["Action","Drama"],
        "seasonYear":2026,"season":"FALL","episodes":12,"averageScore":82,"popularity":45000,
        "studios":{"nodes":[{"name":"Moonlight"}]},"synonyms":["Luna"]}"""

    private fun request(filters: BrowseCriteria, text: String = "") = BrowseRequest(text, filters, 2, false, now)

    @Test
    fun filtersUseVariablesWithInclusiveBounds() {
        val query = request(
            BrowseCriteria(
                include = setOf("Drama", "Action"), exclude = setOf("Sports"), format = "TV",
                yearFrom = 2001, yearTo = 2026, episodesFrom = 1, episodesTo = 12, score = 80,
                sort = "START_DATE_DESC",
            ),
            text = "Moon",
        )
        val vars = query.variables
        assertFalse(query.query.contains("Moon"))
        assertTrue(query.query.contains("genre_not_in: \$exclude"))
        assertEquals("Moon", vars.getValue("search").jsonPrimitive.content)
        assertEquals("[\"Action\",\"Drama\"]", vars["include"].toString())
        assertEquals("[\"Sports\"]", vars["exclude"].toString())
        assertEquals("[\"START_DATE_DESC\"]", vars["sort"].toString())
        assertEquals("20001231", vars["start"].toString())
        assertEquals("20270000", vars["end"].toString())
        assertEquals("0", vars["minEpisodes"].toString())
        assertEquals("13", vars["maxEpisodes"].toString())
        assertEquals("79", vars["minScore"].toString())
        assertEquals("false", vars["isAdult"].toString())
        assertEquals("2", vars["page"].toString())
    }

    @Test
    fun tagsUseSeparateVariablesAndRequireAllIncludedAndNoExcludedAcrossRoutes() {
        val criteria = BrowseCriteria(tags = setOf("Time Travel", "School"), excludedTags = setOf("Gore"))
        val all = anime.dropLast(1) + ""","tags":[{"name":"Time Travel"},{"name":"School"}]}"""
        val partial = all.replace("Time Travel", "Mystery")
        val blocked = all.replace("""[{"name":"Time Travel"}""", """[{"name":"Gore"},{"name":"Time Travel"}""")
        val query = request(criteria)
        assertTrue(query.query.contains("tag_not_in: \$excludedTags"))
        assertEquals("""["School","Time Travel"]""", query.variables["tags"].toString())
        assertEquals("""["Gore"]""", query.variables["excludedTags"].toString())
        assertFalse(request(BrowseCriteria()).query.contains("tags { name }"))
        for (route in listOf(criteria, criteria.copy(category = "RECENT"), criteria.copy(studio = "Moonlight"))) {
            val test = request(route)
            fun page(card: String): me.enivzoy.anilife.core.model.SearchPage {
                val info = """"pageInfo":{"hasNextPage":true}"""
                val json = when {
                    route.studio.isNotBlank() -> """{"studios":[{"media":{$info,"nodes":[$card]}}]}"""
                    route.category == "RECENT" -> """{$info,"airingSchedules":[{"media":$card}]}"""
                    else -> """{$info,"media":[$card]}"""
                }
                return test.parse(Json.parseToJsonElement("""{"Page":$json}""").jsonObject, "english") { true }
            }
            assertEquals(7L, page(all).results.single().id)
            assertTrue(page(partial).results.isEmpty())
            assertTrue(page(blocked).results.isEmpty())
            assertTrue(page(blocked).hasNext)
        }
    }

    @Test
    fun seasonalBrowseUsesCurrentQuarterEvenInDecember() {
        val seasonal = request(BrowseCriteria(category = "SEASON")).variables
        assertEquals("FALL", seasonal.getValue("season").jsonPrimitive.content)
        assertEquals("2026", seasonal["seasonYear"].toString())
        val upcoming = request(BrowseCriteria(category = "UPCOMING")).variables
        assertEquals("NOT_YET_RELEASED", upcoming.getValue("status").jsonPrimitive.content)
        val gems = request(BrowseCriteria(category = "GEMS")).variables
        assertEquals("74", gems["minScore"].toString())
        assertEquals("50000", gems["maxPopularity"].toString())
        assertEquals("SCORE_DESC", gems.getValue("sort").jsonArray.single().jsonPrimitive.content)
        val search = request(BrowseCriteria(), text = "moon").variables
        assertEquals("SEARCH_MATCH", search.getValue("sort").jsonArray.single().jsonPrimitive.content)
    }

    @Test
    fun recentUsesAiringsAndKeepsPagingEvenWhenFiltered() {
        val filters = BrowseCriteria(category = "RECENT", studio = "moon", episodesTo = 12, score = 82)
        val recent = request(filters, "luna")
        assertTrue(recent.query.contains("airingSchedules"))
        assertEquals((now / 1000 - 7 * 86400).toString(), recent.variables["from"].toString())
        val data = Json.parseToJsonElement(
            """{"Page":{"pageInfo":{"hasNextPage":true},"airingSchedules":[{"media":$anime},{"media":$anime}]}}""",
        ).jsonObject
        val card = recent.parse(data, "english") { true }.results.single()
        assertEquals("Moon", card.title)
        assertEquals("A short story.", card.description)
        assertEquals(listOf("Moonlight"), card.studios)
        val dropped = request(filters.copy(score = 83)).parse(data, "english") { true }
        assertTrue(dropped.results.isEmpty())
        assertTrue(dropped.hasNext)
    }

    @Test
    fun studioCreditsFilterByGenreAndRejectNonAnime() {
        val studio = BrowseCriteria(studio = "Moonlight", include = setOf("Drama", "Action"), category = "GEMS")
        val data = Json.parseToJsonElement(
            """{"Page":{"studios":[{"media":{"pageInfo":{"hasNextPage":false},"nodes":[
               $anime,{"id":20,"type":"MANGA","isAdult":false},{"id":21,"type":"ANIME"}
            ]}}]}}""",
        ).jsonObject
        val req = request(studio)
        assertTrue(req.query.contains("isMain: true"))
        assertEquals("Moonlight", req.variables.getValue("studio").jsonPrimitive.content)
        assertEquals(7L, req.parse(data, "english") { true }.results.single().id)
        val excluding = request(studio.copy(exclude = setOf("Drama")))
        assertTrue(excluding.parse(data, "english") { true }.results.isEmpty())
        val unknown = Json.parseToJsonElement("""{"Page":{"studios":[]}}""").jsonObject
        assertTrue(req.parse(unknown, "english") { true }.results.isEmpty())
        assertFailsWith<AniListException> { req.parse(JsonObject(emptyMap()), "english") { true } }
    }

    @Test
    fun requestCacheSeparatesPagesAndModesAndRechecksRestrictions() = runBlocking {
        val hits = AtomicInteger()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/") { exchange ->
            hits.incrementAndGet()
            val payload = if ("MediaTagCollection" in exchange.requestBody.bufferedReader().readText()) {
                """{"data":{"MediaTagCollection":[
                    {"name":"School","isAdult":false,"isGeneralSpoiler":false},
                    {"name":"Adult tag","isAdult":true,"isGeneralSpoiler":false},
                    {"name":"Plot reveal","isAdult":false,"isGeneralSpoiler":true},
                    {"name":"School","isAdult":false,"isGeneralSpoiler":false}
                ]}}"""
            } else """{"data":{"Page":{"pageInfo":{"hasNextPage":true},"media":[
                $anime,{"id":8,"isAdult":true,"type":"ANIME"},{"id":9,"isAdult":false,"type":"ANIME","genres":["Ecchi"]}
            ]}}}"""
            val bytes = payload.toByteArray()
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val cache = object : ResponseCache {
                val entries = mutableMapOf<String, CachedResponse>()
                override fun get(key: String) = entries[key]
                override fun put(key: String, data: JsonObject) {
                    entries[key] = CachedResponse(data, now)
                }
            }
            val client = AniListClient(endpoint = "http://127.0.0.1:${server.address.port}/", cache = cache, clock = { now })
            val first = BrowseCriteria()
            assertEquals(listOf(7L, 9L), client.browse("", first, 1).results.map { it.id })
            client.strictFilter = true
            assertEquals(7L, client.browse("", first, 1).results.single().id)
            assertEquals(1, hits.get())
            assertEquals(8L, client.browse("", first, 1, showAdult = true).results.single().id)
            client.browse("", first, 2)
            client.browse("", first.copy(category = "TOP"), 1)
            assertEquals(4, hits.get())
            assertEquals(listOf("School"), client.browseTags(showAdult = false, hideSpoilers = true))
            assertEquals(listOf("Plot reveal", "School"), client.browseTags(showAdult = false, hideSpoilers = false))
            assertEquals(listOf("Adult tag", "School"), client.browseTags(showAdult = true, hideSpoilers = true))
            assertEquals(5, hits.get())
        } finally {
            server.stop(0)
        }
    }
}
