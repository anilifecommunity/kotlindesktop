package me.enivzoy.anilife.core.net

import java.time.Instant
import java.time.ZoneId
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.put
import me.enivzoy.anilife.core.model.AnimeCard
import me.enivzoy.anilife.core.model.BrowseCriteria
import me.enivzoy.anilife.core.model.SearchPage
import me.enivzoy.anilife.core.model.seasonOf

private const val BROWSE_FIELDS = "$CARD_FIELDS type description synonyms popularity"
private const val GEM_MAX_POPULARITY = 50_000
private const val GEM_MIN_SCORE = 75

// One request per page. Studio credits and airings have their own pagination and
// cannot accept media arguments, so those pages share a local filtering pass.
internal class BrowseRequest(
    private val search: String,
    private val filters: BrowseCriteria,
    page: Int,
    showAdult: Boolean,
    nowMillis: Long,
) {
    private val recent = filters.category == "RECENT"
    private val filterTags = filters.tags.isNotEmpty() || filters.excludedTags.isNotEmpty()
    private val fields = if (filterTags) "$BROWSE_FIELDS tags { name }" else BROWSE_FIELDS
    private val studio = !recent && filters.studio.isNotBlank()
    private val date = Instant.ofEpochMilli(nowMillis).atZone(ZoneId.systemDefault()).toLocalDate()
    private val seasonal = filters.category == "SEASON"
    private val gems = filters.category == "GEMS"
    private val minimum = if (gems) maxOf(filters.score ?: 0, GEM_MIN_SCORE) else filters.score
    private val status = if (filters.category == "UPCOMING") "NOT_YET_RELEASED" else filters.status
    private val season = if (seasonal) seasonOf(date) else filters.season
    private val sort = when {
        filters.sort in setOf("TRENDING_DESC", "POPULARITY_DESC", "SCORE_DESC", "START_DATE_DESC") -> filters.sort
        search.isNotBlank() && !studio -> "SEARCH_MATCH"
        filters.category == "TOP" || gems -> "SCORE_DESC"
        filters.category == "TRENDING" -> "TRENDING_DESC"
        else -> "POPULARITY_DESC"
    }

    init {
        require(page > 0) { "Page must be positive" }
    }

    val query = when {
        recent -> """
            query (${'$'}page: Int, ${'$'}from: Int, ${'$'}before: Int) {
              Page(page: ${'$'}page, perPage: 50) {
                pageInfo { hasNextPage }
                airingSchedules(airingAt_greater: ${'$'}from, airingAt_lesser: ${'$'}before, sort: TIME_DESC) {
                  media { $fields }
                }
              }
            }
        """
        studio -> """
            query (${'$'}page: Int, ${'$'}studio: String, ${'$'}sort: [MediaSort]) {
              Page(page: 1, perPage: 1) {
                studios(search: ${'$'}studio) {
                  media(page: ${'$'}page, perPage: 25, isMain: true, sort: ${'$'}sort) {
                    pageInfo { hasNextPage }
                    nodes { $fields }
                  }
                }
              }
            }
        """
        else -> """
            query (${'$'}page: Int, ${'$'}search: String, ${'$'}sort: [MediaSort], ${'$'}isAdult: Boolean,
                   ${'$'}include: [String], ${'$'}exclude: [String], ${'$'}season: MediaSeason, ${'$'}seasonYear: Int,
                   ${'$'}tags: [String], ${'$'}excludedTags: [String],
                   ${'$'}start: FuzzyDateInt, ${'$'}end: FuzzyDateInt, ${'$'}format: MediaFormat, ${'$'}status: MediaStatus,
                   ${'$'}minScore: Int, ${'$'}maxPopularity: Int, ${'$'}minEpisodes: Int, ${'$'}maxEpisodes: Int) {
              Page(page: ${'$'}page, perPage: 30) {
                pageInfo { hasNextPage }
                media(type: ANIME, search: ${'$'}search, isAdult: ${'$'}isAdult, sort: ${'$'}sort,
                      genre_in: ${'$'}include, genre_not_in: ${'$'}exclude, season: ${'$'}season, seasonYear: ${'$'}seasonYear,
                      tag_in: ${'$'}tags, tag_not_in: ${'$'}excludedTags,
                      startDate_greater: ${'$'}start, startDate_lesser: ${'$'}end, format: ${'$'}format, status: ${'$'}status,
                      averageScore_greater: ${'$'}minScore, popularity_lesser: ${'$'}maxPopularity,
                      episodes_greater: ${'$'}minEpisodes, episodes_lesser: ${'$'}maxEpisodes) {
                  $fields
                }
              }
            }
        """
    }.trimIndent()

    val variables = buildJsonObject {
        put("page", page)
        if (recent) {
            // Keep the cache key stable for five minutes while navigating between pages.
            val before = nowMillis / 300_000L * 300L
            put("before", before)
            put("from", before - 7L * 86_400)
            return@buildJsonObject
        }
        put("sort", JsonArray(listOf(JsonPrimitive(sort))))
        if (studio) {
            put("studio", filters.studio.trim())
            return@buildJsonObject
        }
        put("isAdult", showAdult)
        if (search.isNotBlank()) put("search", search)
        if (filters.include.isNotEmpty()) put("include", JsonArray(filters.include.sorted().map(::JsonPrimitive)))
        if (filters.exclude.isNotEmpty()) put("exclude", JsonArray(filters.exclude.sorted().map(::JsonPrimitive)))
        if (filters.tags.isNotEmpty()) put("tags", JsonArray(filters.tags.sorted().map(::JsonPrimitive)))
        if (filters.excludedTags.isNotEmpty()) put("excludedTags", JsonArray(filters.excludedTags.sorted().map(::JsonPrimitive)))
        if (seasonal) put("seasonYear", date.year)
        season?.let { put("season", it) }
        status?.let { put("status", it) }
        filters.format?.let { put("format", it) }
        // AniList's greater/lesser bounds are exclusive, the controls are inclusive.
        // The previous December 31 also includes fuzzy dates whose month/day are unknown.
        filters.yearFrom?.let { put("start", (it - 1) * 10_000 + 1231) }
        filters.yearTo?.let { put("end", (it + 1) * 10_000) }
        filters.episodesFrom?.let { put("minEpisodes", it - 1) }
        filters.episodesTo?.let { put("maxEpisodes", it + 1) }
        minimum?.let { put("minScore", it - 1) }
        if (gems) put("maxPopularity", GEM_MAX_POPULARITY)
    }

    fun parse(data: JsonObject, language: String, allowed: (AnimeCard) -> Boolean): SearchPage {
        val page = data["Page"] as? JsonObject ?: throw AniListException("Missing browse page")
        val connection = if (studio) {
            val results = page["studios"] as? JsonArray ?: throw AniListException("Missing studios")
            if (results.isEmpty()) return SearchPage()
            (results.first() as? JsonObject)?.get("media") as? JsonObject
                ?: throw AniListException("Missing studio credits")
        } else page
        val key = when {
            studio -> "nodes"
            recent -> "airingSchedules"
            else -> "media"
        }
        val items = connection[key] as? JsonArray ?: throw AniListException("Missing browse results")
        val more = ((connection["pageInfo"] as? JsonObject)?.get("hasNextPage") as? JsonPrimitive)?.booleanOrNull
            ?: throw AniListException("Missing browse page information")
        val cards = items.mapNotNull { raw ->
            val node = raw as? JsonObject ?: return@mapNotNull null
            val media = if (recent) (node["media"] as? JsonObject ?: return@mapNotNull null) else node
            if ((media["type"] as? JsonPrimitive)?.content != "ANIME") return@mapNotNull null
            if ((media["isAdult"] as? JsonPrimitive)?.booleanOrNull == null) return@mapNotNull null
            val card = parseCard(media, language) ?: return@mapNotNull null
            if (!allowed(card)) return@mapNotNull null
            // Require every included tag on every route, including airings and studio credits.
            if (filterTags) {
                val tags = media["tags"] as? JsonArray ?: return@mapNotNull null
                val names = tags.mapNotNull { ((it as? JsonObject)?.get("name") as? JsonPrimitive)?.content }.toSet()
                if (!names.containsAll(filters.tags) || filters.excludedTags.any { it in names }) return@mapNotNull null
            }
            if (!card.genres.containsAll(filters.include) || card.genres.any { it in filters.exclude }) return@mapNotNull null
            if ((recent || studio) && !matches(card, media["popularity"])) return@mapNotNull null
            card
        }.distinctBy { it.id }
        return SearchPage(cards, more)
    }

    private fun matches(card: AnimeCard, popularity: JsonElement?): Boolean {
        if (seasonal && date.year != card.year) return false
        if (season != null && season != card.season) return false
        if (status != null && status != card.status) return false
        if (filters.format != null && filters.format != card.format) return false
        if (filters.yearFrom != null && (card.year ?: return false) < filters.yearFrom) return false
        if (filters.yearTo != null && (card.year ?: return false) > filters.yearTo) return false
        if (filters.episodesFrom != null && (card.episodes ?: return false) < filters.episodesFrom) return false
        if (filters.episodesTo != null && (card.episodes ?: return false) > filters.episodesTo) return false
        if (minimum != null && (card.score ?: return false) < minimum) return false
        if (gems && ((popularity as? JsonPrimitive)?.intOrNull ?: return false) >= GEM_MAX_POPULARITY) return false
        if (recent && filters.studio.isNotBlank() && card.studios.none { it.contains(filters.studio.trim(), true) }) return false
        if (search.isBlank()) return true
        return (listOfNotNull(card.title, card.titleEnglish, card.titleRomaji) + card.aliases)
            .any { it.contains(search, ignoreCase = true) }
    }
}
