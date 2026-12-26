package me.enivzoy.anilife.app.screens

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import me.enivzoy.anilife.core.model.BrowseCriteria
import me.enivzoy.anilife.core.model.GENRES

internal val browseCategories = listOf("TRENDING", "POPULAR", "TOP", "SEASON", "UPCOMING", "FOR_YOU", "GEMS", "RECENT")
internal val browseSorts = listOf("AUTO", "TRENDING_DESC", "POPULARITY_DESC", "SCORE_DESC", "START_DATE_DESC")

internal data class BrowseFilters(val criteria: BrowseCriteria = BrowseCriteria(), val hide: String = "NONE") {
    fun inCategory(category: String): BrowseFilters = copy(criteria = when (category) {
        "SEASON" -> criteria.copy(category = category, season = null, yearFrom = null, yearTo = null)
        "UPCOMING" -> criteria.copy(category = category, status = null)
        "RECENT" -> criteria.copy(category = category, sort = "AUTO")
        else -> criteria.copy(category = category)
    })

    fun reset() = BrowseFilters(BrowseCriteria(category = criteria.category, sort = criteria.sort))
}

// Store explicitly saved filters only, never the query or inferred preferences.
internal fun encodeBrowsePresets(presets: Map<String, BrowseFilters>): String = buildJsonObject {
    presets.entries.take(8).forEach { (name, filters) ->
        with(filters.criteria) {
            put(name, buildJsonObject {
                put("category", category)
                put("sort", sort)
                put("hide", filters.hide)
                put("include", include.joinToString("|"))
                put("exclude", exclude.joinToString("|"))
                put("tags", JsonArray(tags.map(::JsonPrimitive)))
                put("excludedTags", JsonArray(excludedTags.map(::JsonPrimitive)))
                put("studio", studio)
                yearFrom?.let { put("yearFrom", it) }
                yearTo?.let { put("yearTo", it) }
                season?.let { put("season", it) }
                format?.let { put("format", it) }
                status?.let { put("status", it) }
                score?.let { put("score", it) }
                episodesFrom?.let { put("episodesFrom", it) }
                episodesTo?.let { put("episodesTo", it) }
            })
        }
    }
}.toString()

internal fun decodeBrowsePresets(raw: String): Map<String, BrowseFilters> {
    if (raw.isBlank() || raw.length > 16_384) return emptyMap()
    val root = runCatching { Json.parseToJsonElement(raw) as? JsonObject }.getOrNull() ?: return emptyMap()
    return buildMap {
        for ((name, value) in root) {
            if (size >= 8) break
            if (name.isBlank() || name.length > 32 || value !is JsonObject) continue
            fun text(key: String) = (value[key] as? JsonPrimitive)?.content.orEmpty()
            fun number(key: String, range: IntRange) = text(key).toIntOrNull()?.takeIf { it in range }
            fun genres(key: String) = text(key).split('|').filter { it in GENRES && it != "Hentai" }.toSet()
            val category = text("category").takeIf { it in browseCategories } ?: "TRENDING"
            val years = 1900..(java.time.Year.now().value + 10)
            val included = genres("include")
            fun tags(key: String) = (value[key] as? JsonArray).orEmpty().mapNotNull {
                (it as? JsonPrimitive)?.takeIf { tag -> tag.isString }?.content?.takeIf(String::isNotBlank)
            }.toSet()
            val includedTags = tags("tags")
            val criteria = BrowseCriteria(
                category = category,
                sort = text("sort").takeIf { it in browseSorts } ?: "AUTO",
                include = included, exclude = genres("exclude") - included,
                tags = includedTags, excludedTags = tags("excludedTags") - includedTags,
                yearFrom = number("yearFrom", years), yearTo = number("yearTo", years),
                episodesFrom = number("episodesFrom", 1..99999), episodesTo = number("episodesTo", 1..99999),
                score = number("score", 1..100), studio = text("studio").take(64),
                season = text("season").takeIf { it in setOf("WINTER", "SPRING", "SUMMER", "FALL") },
                format = text("format").takeIf { it in setOf("TV", "TV_SHORT", "MOVIE", "SPECIAL", "OVA", "ONA", "MUSIC") },
                status = text("status").takeIf { it in setOf("FINISHED", "RELEASING", "NOT_YET_RELEASED", "CANCELLED", "HIATUS") },
            )
            if ((criteria.yearFrom ?: 0) > (criteria.yearTo ?: Int.MAX_VALUE) ||
                (criteria.episodesFrom ?: 0) > (criteria.episodesTo ?: Int.MAX_VALUE)) continue
            val hide = text("hide").takeIf { it == "LISTED" || it == "WATCHED" } ?: "NONE"
            put(name, BrowseFilters(criteria, hide).inCategory(category))
        }
    }
}
