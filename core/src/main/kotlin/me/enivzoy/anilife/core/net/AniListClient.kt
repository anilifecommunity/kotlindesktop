package me.enivzoy.anilife.core.net

import me.enivzoy.anilife.core.model.AiringEntry
import me.enivzoy.anilife.core.model.AnimeCard
import me.enivzoy.anilife.core.model.AnimeDetail
import me.enivzoy.anilife.core.model.BrowseCriteria
import me.enivzoy.anilife.core.model.Episode
import me.enivzoy.anilife.core.model.Home
import me.enivzoy.anilife.core.model.HomeCategory
import me.enivzoy.anilife.core.model.HomeRowPage
import me.enivzoy.anilife.core.model.NextAiring
import me.enivzoy.anilife.core.model.SearchPage
import me.enivzoy.anilife.core.model.plainDescription
import me.enivzoy.anilife.core.model.seasonOf
import me.enivzoy.anilife.core.model.seasonYearOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.put
import io.github.oshai.kotlinlogging.KotlinLogging
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.security.MessageDigest
import java.time.Duration
import java.util.HexFormat
import kotlin.coroutines.cancellation.CancellationException
import kotlin.random.Random

private val logger = KotlinLogging.logger {}

private const val ENDPOINT = "https://graphql.anilist.co"
private const val USER_AGENT = "AniLife/1.0 (+https://github.com/sAniLife)"

 
private const val NEWEST_AIRED_BUFFER_SECONDS = 15 * 60L
private const val HOME_BUCKET_SECONDS = 15 * 60L
private val EPISODE_TITLE_PATTERN = Regex("""(?:episode|ep\.?)\s*#?\s*(\d+)\s*[:\--.]?\s*(.*)""", RegexOption.IGNORE_CASE)

// Streaming entries can be in reverse order, span seasons, or include specials.
// Only accept explicit whole episode numbers for this season, never a list index.
private val STREAMING_EPISODE = Regex("""(?:episode|ep\.?)\s*#?\s*(\d+)(?:\s*[:–—-]\s*(.*))?""", RegexOption.IGNORE_CASE)

private fun streamingMetadata(media: JsonObject, count: Int?): Map<Int, Episode> {
    val entries = media["streamingEpisodes"] as? JsonArray ?: return emptyMap()
    val rows = entries.mapNotNull { item ->
        val row = item as? JsonObject ?: return@mapNotNull null
        val label = (row["title"] as? JsonPrimitive)?.contentOrNull?.trim() ?: return@mapNotNull null
        val match = STREAMING_EPISODE.matchEntire(label) ?: return@mapNotNull null
        val number = match.groupValues[1].toIntOrNull() ?: return@mapNotNull null
        if (number <= 0 || (count != null && number > count)) return@mapNotNull null
        val image = (row["thumbnail"] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { url ->
            val uri = runCatching { URI(url) }.getOrNull()
            uri != null && uri.scheme.equals("https", true) && uri.host != null && uri.userInfo == null
        }
        Episode(number, title = match.groupValues[2].trim().ifBlank { null }, thumbnail = image)
    }
    return rows.groupBy(Episode::number).filterValues { it.size == 1 }.mapValues { it.value.single() }
}

/** AniList caps a page at 50 items, which is also the most a by-id lookup can carry. */
const val MAX_LOOKUP_BATCH = 50

 
internal const val CARD_FIELDS = """
  id idMal isAdult format status episodes averageScore season seasonYear genres
  title { romaji english native userPreferred }
  coverImage { extraLarge large color }
  bannerImage
  nextAiringEpisode { episode airingAt }
  studios(isMain: true) { nodes { name } }
"""

 
class AniListException(override val message: String) : RuntimeException(message)

 




class AniListClient(
    private val http: HttpClient = defaultHttpClient(),
    private val endpoint: String = ENDPOINT,
    private val cache: ResponseCache? = null,
    private val clock: () -> Long = System::currentTimeMillis,
) {
    @Volatile
    var titleLanguage: String = "english"

    @Volatile
    var strictFilter: Boolean = false

    private fun AnimeCard.allowed(showAdult: Boolean): Boolean =
        if (showAdult) isAdult else !isAdult && !(strictFilter && genres.any { it.equals("Ecchi", ignoreCase = true) })

    suspend fun home(
        showAdult: Boolean = false,
        season: String = seasonOf(),
        year: Int = seasonYearOf(),
    ): Home {
        val adult = if (showAdult) ", isAdult: true" else ", isAdult: false"
        val query = """
            query (${'$'}season: MediaSeason, ${'$'}year: Int, ${'$'}airedBefore: Int) {
              trending: Page(perPage: 20) { media(type: ANIME, sort: TRENDING_DESC$adult) { $CARD_FIELDS } }
              seasonal: Page(perPage: 20) { media(type: ANIME, season: ${'$'}season, seasonYear: ${'$'}year, sort: POPULARITY_DESC$adult) { $CARD_FIELDS } }
              popular: Page(perPage: 20) { media(type: ANIME, sort: POPULARITY_DESC$adult) { $CARD_FIELDS } }
              topRated: Page(perPage: 20) { media(type: ANIME, sort: SCORE_DESC$adult) { $CARD_FIELDS } }
              upcoming: Page(perPage: 20) { media(type: ANIME, status: NOT_YET_RELEASED, sort: POPULARITY_DESC$adult) { $CARD_FIELDS } }
              movies: Page(perPage: 20) { media(type: ANIME, format: MOVIE, sort: POPULARITY_DESC$adult) { $CARD_FIELDS } }
              newest: Page(perPage: 50) { airingSchedules(airingAt_lesser: ${'$'}airedBefore, sort: TIME_DESC) { media { $CARD_FIELDS } } }
            }
        """.trimIndent()

        val now = clock() / 1_000L
        val windowStart = now - now % HOME_BUCKET_SECONDS
        val variables = buildJsonObject {
            put("season", season)
            put("year", year)
            put("airedBefore", windowStart - NEWEST_AIRED_BUFFER_SECONDS)
        }
        val data = execute(
            query,
            variables,
            maxAgeSeconds = 600,
            // Refresh at each airing boundary but retain the last successful page for offline use.
            cacheVariables = JsonObject(variables - "airedBefore"),
            freshSinceMillis = windowStart * 1_000L,
        )

        fun pageCards(key: String): List<AnimeCard> =
            (data[key] as? JsonObject)
                ?.get("media")
                .asArray()
                ?.mapNotNull { (it as? JsonObject)?.let { media -> parseCard(media, titleLanguage) } }
                ?.filter { it.allowed(showAdult) }
                .orEmpty()

        val newest = (data["newest"] as? JsonObject)
            ?.get("airingSchedules")
            .asArray()
            ?.mapNotNull { schedule ->
                ((schedule as? JsonObject)?.get("media") as? JsonObject)?.let { media -> parseCard(media, titleLanguage) }
            }
            ?.filter { it.allowed(showAdult) }
            ?.distinctBy { it.id }
            ?.take(20)
            .orEmpty()

        return Home(
            trending = pageCards("trending"),
            seasonal = pageCards("seasonal"),
            popular = pageCards("popular"),
            topRated = pageCards("topRated"),
            upcoming = pageCards("upcoming"),
            movies = pageCards("movies"),
            newest = newest,
        )
    }

     



    suspend fun homeCategory(
        category: HomeCategory,
        page: Int,
        airedBefore: Long,
        showAdult: Boolean = false,
        season: String = seasonOf(),
        year: Int = seasonYearOf(),
        seedId: Long? = null,
    ): HomeRowPage {
        require(page > 0) { "Page must be positive" }
        if (category == HomeCategory.RECOMMENDED) {
            requireNotNull(seedId) { "A recommendation seed is required" }
            val query = """
                query (${'$'}id: Int, ${'$'}page: Int) {
                  Media(id: ${'$'}id, type: ANIME) {
                    recommendations(page: ${'$'}page, perPage: 50, sort: RATING_DESC) {
                      pageInfo { hasNextPage }
                      nodes { mediaRecommendation { type $CARD_FIELDS } }
                    }
                  }
                }
            """.trimIndent()
            val data = execute(query, buildJsonObject { put("id", seedId); put("page", page) }, maxAgeSeconds = 600)
            val result = ((data["Media"] as? JsonObject)?.get("recommendations") as? JsonObject)
                ?: throw AniListException("Missing recommendations page")
            val nodes = result["nodes"].asArray() ?: throw AniListException("Missing recommendations")
            val cards = nodes.mapNotNull { item ->
                val media = (item as? JsonObject)?.get("mediaRecommendation") as? JsonObject ?: return@mapNotNull null
                if (media.string("type") != "ANIME") return@mapNotNull null
                parseCard(media, titleLanguage)
            }.filter { it.allowed(showAdult) }.distinctBy { it.id }
            val hasMore = ((result["pageInfo"] as? JsonObject)?.get("hasNextPage") as? JsonPrimitive)?.booleanOrNull
                ?: throw AniListException("Missing recommendations page information")
            return HomeRowPage(cards, hasMore)
        }
        val adult = if (showAdult) "true" else "false"
        val fields = when (category) {
            HomeCategory.NEWEST -> "airingSchedules(airingAt_lesser: ${'$'}airedBefore, sort: TIME_DESC) { media { $CARD_FIELDS } }"
            else -> {
                val filter = when (category) {
                    HomeCategory.TRENDING -> "sort: TRENDING_DESC"
                    HomeCategory.SEASONAL -> "season: ${'$'}season, seasonYear: ${'$'}year, sort: POPULARITY_DESC"
                    HomeCategory.POPULAR -> "sort: POPULARITY_DESC"
                    HomeCategory.TOP_RATED -> "sort: SCORE_DESC"
                    HomeCategory.MOVIES -> "format: MOVIE, sort: POPULARITY_DESC"
                    HomeCategory.UPCOMING -> "status: NOT_YET_RELEASED, sort: POPULARITY_DESC"
                    HomeCategory.NEWEST, HomeCategory.RECOMMENDED -> error("Handled above")
                }
                "media(type: ANIME, isAdult: $adult, $filter) { $CARD_FIELDS }"
            }
        }
        val extraVariables = when (category) {
            HomeCategory.NEWEST -> ", ${'$'}airedBefore: Int"
            HomeCategory.SEASONAL -> ", ${'$'}season: MediaSeason, ${'$'}year: Int"
            else -> ""
        }
        val query = """
            query (${'$'}page: Int$extraVariables) {
              Page(page: ${'$'}page, perPage: 50) { pageInfo { hasNextPage } $fields }
            }
        """.trimIndent()
        val data = execute(query, buildJsonObject {
            put("page", page)
            if (category == HomeCategory.NEWEST) put("airedBefore", airedBefore)
            if (category == HomeCategory.SEASONAL) {
                put("season", season)
                put("year", year)
            }
        }, maxAgeSeconds = 600)
        val result = data["Page"] as? JsonObject ?: throw AniListException("Missing homepage category page")
        val values = result[if (category == HomeCategory.NEWEST) "airingSchedules" else "media"].asArray()
            ?: throw AniListException("Missing homepage category results")
        val cards = values.mapNotNull { item ->
            val entry = item as? JsonObject ?: return@mapNotNull null
            val media = if (category == HomeCategory.NEWEST) entry["media"] as? JsonObject else entry
            media?.let { parseCard(it, titleLanguage) }
        }.filter { it.allowed(showAdult) }.distinctBy { it.id }
        val hasMore = ((result["pageInfo"] as? JsonObject)?.get("hasNextPage") as? JsonPrimitive)?.booleanOrNull
            ?: throw AniListException("Missing homepage category page information")
        return HomeRowPage(cards, hasMore)
    }

    suspend fun browseTags(showAdult: Boolean, hideSpoilers: Boolean): List<String> = withContext(Dispatchers.Default) {
        val data = execute(
            "query { MediaTagCollection { name isAdult isGeneralSpoiler } }",
            maxAgeSeconds = 86_400,
        )
        val tags = data["MediaTagCollection"] as? JsonArray ?: throw AniListException("Missing AniList tags")
        tags.mapNotNull { entry ->
            val tag = entry as? JsonObject ?: return@mapNotNull null
            if (!showAdult && tag.bool("isAdult") != false) return@mapNotNull null
            if (hideSpoilers && tag.bool("isGeneralSpoiler") != false) return@mapNotNull null
            tag.string("name")?.trim()?.takeIf { it.isNotEmpty() }
        }.distinct().sortedWith(String.CASE_INSENSITIVE_ORDER)
    }

    suspend fun browse(query: String, criteria: BrowseCriteria, page: Int, showAdult: Boolean = false): SearchPage =
        withContext(Dispatchers.Default) {
            val request = BrowseRequest(query.trim(), criteria, page, showAdult, clock())
            val data = execute(request.query, request.variables, maxAgeSeconds = 300)
            request.parse(data, titleLanguage) { it.allowed(showAdult) }
        }

    suspend fun search(
        query: String,
        genre: String? = null,
        page: Int = 1,
        perPage: Int = 30,
        showAdult: Boolean = false,
    ): SearchPage {
        val gql = """
            query (${'$'}page: Int, ${'$'}search: String, ${'$'}genre: String, ${'$'}sort: [MediaSort], ${'$'}isAdult: Boolean) {
              Page(page: ${'$'}page, perPage: $perPage) {
                pageInfo { hasNextPage }
                media(type: ANIME, search: ${'$'}search, genre: ${'$'}genre, sort: ${'$'}sort, isAdult: ${'$'}isAdult) {
                  $CARD_FIELDS
                  title { native }
                  synonyms
                }
              }
            }
        """.trimIndent()

        val sort = when {
            !genre.isNullOrBlank() && query.isBlank() -> "POPULARITY_DESC"
            query.isNotBlank() -> "SEARCH_MATCH"
            else -> "TRENDING_DESC"
        }

        val data = execute(
            gql,
            buildJsonObject {
                put("page", page)
                put("search", query.takeIf { it.isNotBlank() }?.let(::JsonPrimitive) ?: JsonNull)
                put("genre", genre?.let(::JsonPrimitive) ?: JsonNull)
                put("sort", buildJsonArray { add(JsonPrimitive(sort)) })
                put("isAdult", JsonPrimitive(showAdult))
            },
            maxAgeSeconds = 300,
        )

        val pageObj = data["Page"] as? JsonObject
        val results = pageObj?.get("media").asArray()
            ?.mapNotNull { (it as? JsonObject)?.let { media -> parseCard(media, titleLanguage) } }
            ?.filter { it.allowed(showAdult) }
            .orEmpty()
        val hasNext = (pageObj?.get("pageInfo") as? JsonObject)?.bool("hasNextPage") ?: false
        return SearchPage(results = results, hasNext = hasNext)
    }

     
    suspend fun detail(id: Long): AnimeDetail {
        val query = """
            query (${'$'}id: Int) {
              Media(id: ${'$'}id, type: ANIME) {
                $CARD_FIELDS
                idMal duration source synonyms description(asHtml: false)
                streamingEpisodes { title thumbnail }
                title { native }
                startDate { year month day }
                endDate { year month day }
                trailer { site id }
                tags { name rank isMediaSpoiler }
                relations { edges { relationType(version: 2) node { type synonyms $CARD_FIELDS } } }
                recommendations(perPage: 12, sort: RATING_DESC) { nodes { mediaRecommendation { type $CARD_FIELDS } } }
                characters(perPage: 14, sort: [ROLE, RELEVANCE]) {
                  edges {
                    role
                    node { name { userPreferred } image { large } }
                    voiceActors(language: JAPANESE) { name { userPreferred } }
                  }
                }
              }
            }
        """.trimIndent()

        val data = execute(query, buildJsonObject { put("id", id) }, maxAgeSeconds = 1_800)
        val media = data["Media"] as? JsonObject ?: throw AniListException("AniList has no title $id")
        val card = parseCard(media, titleLanguage) ?: throw AniListException("AniList returned a title without an id")

        val title = media["title"] as? JsonObject
        val studios = (media["studios"] as? JsonObject)
            ?.get("nodes")
            .asArray()
            ?.mapNotNull { (it as? JsonObject)?.string("name") }
            .orEmpty()

        val manga = mutableListOf<AnimeCard>()
        val relations = (media["relations"] as? JsonObject)
            ?.get("edges")
            .asArray()
            ?.mapNotNull { element ->
                val edge = element as? JsonObject ?: return@mapNotNull null
                val node = edge["node"] as? JsonObject ?: return@mapNotNull null
                if (node.string("type") == "MANGA" && node.string("format") in setOf("MANGA", "ONE_SHOT")) {
                    val book = parseCard(node, titleLanguage) ?: return@mapNotNull null
                    val kind = edge.string("relationType")
                    // A related spin-off or side story must never become the automatic reader match.
                    if (book.isAdult == card.isAdult && (kind == "ADAPTATION" || kind == "SOURCE")) manga += book
                }
                if (node.string("type") != "ANIME") return@mapNotNull null
                val anime = parseCard(node, titleLanguage) ?: return@mapNotNull null
                AnimeDetail.Relation(edge.string("relationType") ?: "RELATED", anime)
            }
            .orEmpty()

        val recommendations = (media["recommendations"] as? JsonObject)
            ?.get("nodes")
            .asArray()
            ?.mapNotNull { element ->
                val node = (element as? JsonObject)?.get("mediaRecommendation") as? JsonObject
                    ?: return@mapNotNull null
                if (node.string("type") != null && node.string("type") != "ANIME") return@mapNotNull null
                parseCard(node, titleLanguage)
            }
            ?.filter { it.id != card.id }
            .orEmpty()

        val characters = (media["characters"] as? JsonObject)
            ?.get("edges")
            .asArray()
            ?.mapNotNull { element ->
                val edge = element as? JsonObject ?: return@mapNotNull null
                val node = edge["node"] as? JsonObject ?: return@mapNotNull null
                val name = (node["name"] as? JsonObject)?.string("userPreferred") ?: return@mapNotNull null
                val image = (node["image"] as? JsonObject)?.string("large")
                val voiceActor = (edge["voiceActors"].asArray()?.firstOrNull() as? JsonObject)
                    ?.get("name")
                    ?.let { (it as? JsonObject)?.string("userPreferred") }
                AnimeDetail.Character(
                    name = name,
                    image = image,
                    role = edge.string("role"),
                    voiceActor = voiceActor,
                )
            }
            .orEmpty()

        val tags = media["tags"].asArray().orEmpty().filterIsInstance<JsonObject>()

        val trailer = (media["trailer"] as? JsonObject)?.let { t ->
            val site = t.string("site") ?: return@let null
            val videoId = t.string("id") ?: return@let null
            AnimeDetail.Trailer(site = site, id = videoId)
        }

        return AnimeDetail(
            id = card.id,
            streamingEpisodes = streamingMetadata(media, card.episodes),
            malId = media.long("idMal"),
            titleNative = title?.string("native"),
            synonyms = media["synonyms"].asArray()?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty(),
            description = plainDescription(media.string("description")),
            duration = media.int("duration"),
            source = media.string("source"),
            studios = studios,
            startDate = fuzzyDate(media["startDate"] as? JsonObject),
            endDate = fuzzyDate(media["endDate"] as? JsonObject),
            trailer = trailer,
            relations = relations,
            mangaAdaptations = manga,
            mangaTitles = manga.flatMap { book ->
                listOfNotNull(book.title, book.titleEnglish, book.titleRomaji, book.titleNative) + book.aliases
            }.filter { it.isNotBlank() && it != "Untitled" }.distinct(),
            recommendations = recommendations,
            characters = characters,
            tags = tags.mapNotNull { it.string("name") },
            spoilerTags = tags.filter { it.bool("isMediaSpoiler") == true }.mapNotNull { it.string("name") }.toSet(),
            logo = null,
            title = card.title,
            titleRomaji = card.titleRomaji,
            titleEnglish = card.titleEnglish,
            cover = card.cover,
            color = card.color,
            banner = card.banner,
            format = card.format,
            status = card.status,
            episodes = card.episodes,
            score = card.score,
            year = card.year,
            season = card.season,
            genres = card.genres,
            nextAiring = card.nextAiring,
            isAdult = card.isAdult,
        )
    }

    suspend fun episodeTitles(id: Long): Map<Int, String> {
        val query = """
            query (${'$'}id: Int) {
              Media(id: ${'$'}id, type: ANIME) {
                streamingEpisodes { title }
              }
            }
        """.trimIndent()
        val media = execute(query, buildJsonObject { put("id", id) }, maxAgeSeconds = 1_800)["Media"] as? JsonObject
            ?: return emptyMap()
        val episodeTitlePattern = EPISODE_TITLE_PATTERN
        return media["streamingEpisodes"].asArray()?.mapNotNull { item ->
            val title = (item as? JsonObject)?.string("title")?.trim().orEmpty()
            val match = episodeTitlePattern.matchEntire(title) ?: return@mapNotNull null
            val number = match.groupValues[1].toIntOrNull() ?: return@mapNotNull null
            val episodeTitle = match.groupValues[2].trim().takeIf(String::isNotBlank) ?: return@mapNotNull null
            number to episodeTitle
        }?.toMap().orEmpty()
    }

     



    /**
     * The airing schedule between now and [days] ahead. [since] moves the lower bound back, so a
     * caller can ask what has already aired in the last hours.
     */
    suspend fun schedule(days: Int = 7, showAdult: Boolean = false, since: Long? = null): List<AiringEntry> {
        val from = since ?: (nowSeconds() / HOME_BUCKET_SECONDS) * HOME_BUCKET_SECONDS
        val to = if (since == null) from + days * 86_400L else nowSeconds() + days * 86_400L
        return scheduleRange(from, to, showAdult, maxAgeSeconds = if (since == null) 900 else 0)
    }

    suspend fun scheduleRange(
        from: Long,
        until: Long,
        showAdult: Boolean = false,
        maxAgeSeconds: Long = 900,
    ): List<AiringEntry> {
        require(from >= 0 && until > from && until <= Int.MAX_VALUE) { "Invalid airing schedule date range." }
        val query = """
            query (${'$'}page: Int, ${'$'}from: Int, ${'$'}to: Int) {
              Page(page: ${'$'}page, perPage: 50) {
                pageInfo { hasNextPage }
                airingSchedules(airingAt_greater: ${'$'}from, airingAt_lesser: ${'$'}to, sort: TIME) {
                  airingAt episode media { $CARD_FIELDS }
                }
              }
            }
        """.trimIndent()

        val entries = mutableListOf<AiringEntry>()
        var page = 1
        while (true) {
            check(page <= 200) { "AniList returned too many schedule pages. Choose a shorter date range." }
            val data = execute(
                query,
                buildJsonObject {
                    put("page", page)
                    put("from", from - 1)
                    put("to", until)
                },
                maxAgeSeconds = maxAgeSeconds,
            )
            val pageObj = data["Page"] as? JsonObject ?: throw AniListException("Missing airing schedule page")
            val schedules = pageObj["airingSchedules"].asArray() ?: throw AniListException("Missing airing schedules")
            schedules.forEach { element ->
                val schedule = element as? JsonObject ?: return@forEach
                val anime = (schedule["media"] as? JsonObject)?.let { media -> parseCard(media, titleLanguage) } ?: return@forEach
                if (!anime.allowed(showAdult)) return@forEach
                val airingAt = schedule.long("airingAt") ?: return@forEach
                val episode = schedule.int("episode") ?: return@forEach
                entries += AiringEntry(airingAt = airingAt, episode = episode, anime = anime)
            }
            val hasNext = (pageObj["pageInfo"] as? JsonObject)?.bool("hasNextPage")
                ?: throw AniListException("Missing airing schedule page information")
            if (!hasNext) break
            page++
        }

        return entries
            .distinctBy { it.anime.id to it.airingAt }
            .sortedBy { it.airingAt }
    }

     
    suspend fun random(showAdult: Boolean = false): AnimeCard? {        val page = Random.nextInt(1, 61)
        val query = """
            query (${'$'}page: Int, ${'$'}isAdult: Boolean) {
              Page(page: ${'$'}page, perPage: 1) {
                media(type: ANIME, sort: POPULARITY_DESC, popularity_greater: 10000, isAdult: ${'$'}isAdult) { $CARD_FIELDS }
              }
            }
        """.trimIndent()
        val data = execute(
            query,
            buildJsonObject {
                put("page", page)
                put("isAdult", JsonPrimitive(showAdult))
            },
        )
        return (data["Page"] as? JsonObject)
            ?.get("media")
            .asArray()
            ?.mapNotNull { (it as? JsonObject)?.let { media -> parseCard(media, titleLanguage) } }
            ?.firstOrNull { it.allowed(showAdult) }
    }

    /** Fetch a bounded, non-adult country selection without the response cache. */
    suspend fun eventCountryCards(country: String, limit: Int): List<AnimeCard> {
        require(country.matches(Regex("[A-Z]{2}")) && limit in 1..MAX_LOOKUP_BATCH)
        val query = """
            query (${'$'}country: CountryCode, ${'$'}limit: Int) {
              Page(page: 1, perPage: ${'$'}limit) {
                media(type: ANIME, countryOfOrigin: ${'$'}country, isAdult: false, sort: POPULARITY_DESC) { $CARD_FIELDS }
              }
            }
        """.trimIndent()
        val data = execute(query, buildJsonObject { put("country", country); put("limit", limit) })
        return eventCards(data).take(limit)
    }

    /** Event lookups deliberately bypass cached and adult results. */
    suspend fun eventCardsByIds(ids: List<Long>): List<AnimeCard> {
        require(ids.size <= MAX_LOOKUP_BATCH && ids.all { it in 1..Int.MAX_VALUE.toLong() })
        if (ids.isEmpty()) return emptyList()
        val query = """
            query (${'$'}ids: [Int]) {
              Page(page: 1, perPage: $MAX_LOOKUP_BATCH) {
                media(id_in: ${'$'}ids, type: ANIME, isAdult: false) { $CARD_FIELDS }
              }
            }
        """.trimIndent()
        return eventCards(execute(query, buildJsonObject { put("ids", JsonArray(ids.map { JsonPrimitive(it) })) }))
    }

    private fun eventCards(data: JsonObject): List<AnimeCard> {
        val media = (data["Page"] as? JsonObject)?.get("media").asArray()
            ?: throw AniListException("Missing event results")
        return media.mapNotNull { item ->
            val card = item as? JsonObject ?: return@mapNotNull null
            val adult = (card["isAdult"] as? JsonPrimitive)?.takeUnless { it.isString }?.booleanOrNull
            val genres = card["genres"] as? JsonArray
            if (adult != false || genres == null || genres.any { it !is JsonPrimitive || !it.isString }) return@mapNotNull null
            parseCard(card, titleLanguage)
        }
    }

    /** Up to [MAX_LOOKUP_BATCH] titles by AniList id, in no particular order. Unknown ids are simply absent. */
    suspend fun cardsByIds(ids: List<Long>): List<AnimeCard> = lookupCards("id_in", ids)

    /** Up to [MAX_LOOKUP_BATCH] titles by MyAnimeList id, in no particular order. Unknown ids are simply absent. */
    suspend fun cardsByMalIds(malIds: List<Long>): List<AnimeCard> = lookupCards("idMal_in", malIds)

    private suspend fun lookupCards(filter: String, ids: List<Long>): List<AnimeCard> {
        val batch = ids.distinct()
        if (batch.isEmpty()) return emptyList()
        require(batch.size <= MAX_LOOKUP_BATCH) { "At most $MAX_LOOKUP_BATCH titles can be looked up at once." }
        val query = """
            query (${'$'}ids: [Int]) {
              Page(page: 1, perPage: $MAX_LOOKUP_BATCH) {
                media($filter: ${'$'}ids, type: ANIME) { $CARD_FIELDS }
              }
            }
        """.trimIndent()
        val data = execute(
            query,
            buildJsonObject { put("ids", JsonArray(batch.map { JsonPrimitive(it) })) },
            maxAgeSeconds = 600,
        )
        return (data["Page"] as? JsonObject)
            ?.get("media")
            .asArray()
            ?.mapNotNull { (it as? JsonObject)?.let { media -> parseCard(media, titleLanguage) } }
            .orEmpty()
    }

    // A manual refresh should revalidate subsequent requests, while retaining
    // the last good response for the existing network failure fallback.
    @Volatile private var refreshSinceMillis = 0L

    fun refreshCatalog() {
        refreshSinceMillis = clock()
    }

    private suspend fun execute(
        query: String,
        variables: JsonObject = buildJsonObject { },
        maxAgeSeconds: Long = 0,
        cacheVariables: JsonObject = variables,
        freshSinceMillis: Long = 0,
    ): JsonObject = withContext(Dispatchers.IO) {
        // Bypass cache reads and key generation entirely for live-only requests.
        if (cache == null || maxAgeSeconds <= 0) return@withContext fetch(query, variables)
        val key = cacheKey(query, cacheVariables)
        val cached = cache.get(key)
        if (cached != null && cached.savedAtMillis >= maxOf(freshSinceMillis, refreshSinceMillis) &&
            clock() - cached.savedAtMillis in 0L..(maxAgeSeconds * 1_000L)
        ) {
            return@withContext cached.data
        }

        val data = try {
            fetch(query, variables)
        } catch (failure: Exception) {
            if (failure is CancellationException) throw failure
            // Stale data is a network/API fallback, not a blanket catch for programming errors.
            if (cached != null && (failure is java.io.IOException || failure is AniListException)) {
                logger.warn { "anilist request failed; serving stale cache: ${failure.message}" }
                return@withContext cached.data
            }
            throw failure
        }

        cache.put(key, data)
        data
    }

    private fun cacheKey(query: String, variables: JsonObject): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest("$endpoint$query$variables".toByteArray(Charsets.UTF_8))
        return HexFormat.of().formatHex(digest)
    }

    private suspend fun fetch(query: String, variables: JsonObject): JsonObject {
        val payload = buildJsonObject {
            put("query", query)
            put("variables", variables)
        }.toString()

        val request = HttpRequest.newBuilder(URI.create(endpoint))
            .timeout(Duration.ofSeconds(25))
            .header("Content-Type", "application/json")
            .header("Accept", "application/json")
            .header("User-Agent", USER_AGENT)
            .POST(HttpRequest.BodyPublishers.ofString(payload))
            .build()

        val response = http.sendCancellable(request, HttpResponse.BodyHandlers.ofString())

        if (response.statusCode() == 429) {
            throw AniListException("AniList rate limit reached — try again in a minute.")
        }

        val root = runCatching { Json.parseToJsonElement(response.body()) as? JsonObject }
            .getOrNull()
            ?: throw AniListException("AniList sent an unreadable response (HTTP ${response.statusCode()}).")

        val errors = root["errors"].asArray()
        if (errors != null && errors.isNotEmpty()) {
            val first = errors.firstOrNull() as? JsonObject
            val message = first?.string("message") ?: "AniList rejected the request."
            throw AniListException(message)
        }

        if (response.statusCode() >= 400) {
            throw AniListException("AniList request failed (HTTP ${response.statusCode()}).")
        }

        return root["data"] as? JsonObject ?: throw AniListException("AniList returned no data.")
    }
}

private fun defaultHttpClient(): HttpClient = HttpClient.newBuilder()
    .connectTimeout(Duration.ofSeconds(15))
    .followRedirects(HttpClient.Redirect.NORMAL)
    .build()

private fun nowSeconds(): Long = System.currentTimeMillis() / 1000

 
internal fun parseCard(json: JsonObject, titleLanguage: String = "english"): AnimeCard? {
    val id = json.long("id") ?: return null
    val title = json["title"] as? JsonObject
    val englishTitle = title?.string("english")
    val romajiTitle = title?.string("romaji")
    val nativeTitle = title?.string("native")
    val userPreferred = title?.string("userPreferred")
    val chosenTitle = when (titleLanguage) {
        "romaji" -> romajiTitle ?: userPreferred ?: englishTitle ?: nativeTitle
        "native" -> nativeTitle ?: romajiTitle ?: userPreferred ?: englishTitle
        else -> englishTitle ?: userPreferred ?: romajiTitle ?: nativeTitle
    } ?: "Untitled"
    val coverImage = json["coverImage"] as? JsonObject
    val nextAiring = (json["nextAiringEpisode"] as? JsonObject)?.let { episode ->
        val number = episode.int("episode") ?: return@let null
        val at = episode.long("airingAt") ?: return@let null
        NextAiring(episode = number, airingAt = at)
    }

    return AnimeCard(
        id = id,
        title = chosenTitle,
        titleRomaji = romajiTitle,
        titleEnglish = englishTitle,
        titleNative = nativeTitle,
        malId = json.long("idMal"),
        cover = coverImage?.string("extraLarge") ?: coverImage?.string("large"),
        color = coverImage?.string("color"),
        banner = json.string("bannerImage"),
        format = json.string("format"),
        status = json.string("status"),
        episodes = json.int("episodes"),
        score = json.int("averageScore")?.toDouble(),
        year = json.int("seasonYear"),
        season = json.string("season"),
        genres = json["genres"].asArray()?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.orEmpty(),
        nextAiring = nextAiring,
        isAdult = json.bool("isAdult") ?: false,
        aliases = buildList {
            title?.string("native")?.let(::add)
            json["synonyms"].asArray()?.forEach { (it as? JsonPrimitive)?.contentOrNull?.let(::add) }
        }.distinct(),
        studios = (json["studios"] as? JsonObject)
            ?.get("nodes")
            .asArray()
            ?.mapNotNull { (it as? JsonObject)?.string("name") }
            .orEmpty(),
        description = json.string("description")?.let { plainDescription(it, limit = 400) },
    )
}

private fun fuzzyDate(date: JsonObject?): String? {
    if (date == null) return null
    val year = date.int("year") ?: return null
    val month = date.int("month")
    val day = date.int("day")
    return buildString {
        append(year)
        if (month != null) {
            append('-')
            append(month.toString().padStart(2, '0'))
            if (day != null) {
                append('-')
                append(day.toString().padStart(2, '0'))
            }
        }
    }
}

private fun JsonElement?.asArray(): JsonArray? = this as? JsonArray

private fun JsonObject.string(key: String): String? = (this[key] as? JsonPrimitive)?.contentOrNull

private fun JsonObject.int(key: String): Int? = (this[key] as? JsonPrimitive)?.intOrNull

private fun JsonObject.long(key: String): Long? = (this[key] as? JsonPrimitive)?.let { it.contentOrNull?.toLongOrNull() }

private fun JsonObject.bool(key: String): Boolean? = (this[key] as? JsonPrimitive)?.booleanOrNull

