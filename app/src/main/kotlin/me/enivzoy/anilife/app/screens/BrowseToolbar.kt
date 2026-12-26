package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Casino
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.enivzoy.anilife.app.ui.AniLifeColors
import me.enivzoy.anilife.app.ui.AppDropdownMenu
import me.enivzoy.anilife.app.ui.GlassButton
import me.enivzoy.anilife.app.ui.GlassChoiceRow
import me.enivzoy.anilife.app.ui.GlassIconButton
import me.enivzoy.anilife.app.ui.LocalUiLanguage
import me.enivzoy.anilife.app.ui.UiLanguage
import me.enivzoy.anilife.app.ui.UiText
import me.enivzoy.anilife.app.ui.genreText
import me.enivzoy.anilife.app.ui.uiText

private fun UiLanguage.nameOf(key: String): String {
    val zh = this == UiLanguage.SIMPLIFIED_CHINESE
    return when (key) {
        "TRENDING" -> if (zh) "趋势" else "Trending"
        "POPULAR" -> if (zh) "热门" else "Popular"
        "TOP" -> if (zh) "高分" else "Top rated"
        "SEASON" -> if (zh) "本季" else "This season"
        "UPCOMING" -> if (zh) "即将播出" else "Upcoming"
        "FOR_YOU" -> if (zh) "为你推荐" else "For you"
        "GEMS" -> if (zh) "冷门佳作" else "Hidden gems"
        "RECENT" -> if (zh) "最近播出" else "Just aired"
        "TRENDING_DESC" -> if (zh) "趋势" else "Trending"
        "POPULARITY_DESC" -> if (zh) "人气" else "Popularity"
        "SCORE_DESC" -> if (zh) "评分" else "Highest score"
        "START_DATE_DESC" -> if (zh) "首播时间" else "Newest first"
        "SMALL" -> if (zh) "小海报" else "Small posters"
        "MEDIUM" -> if (zh) "中海报" else "Medium posters"
        "LARGE" -> if (zh) "大海报" else "Large posters"
        "LIST" -> if (zh) "列表" else "Compact list"
        "SPRING" -> if (zh) "春季" else "Spring"
        "SUMMER" -> if (zh) "夏季" else "Summer"
        "FALL" -> if (zh) "秋季" else "Fall"
        "WINTER" -> if (zh) "冬季" else "Winter"
        "FINISHED" -> if (zh) "已完结" else "Finished"
        "RELEASING" -> if (zh) "播出中" else "Airing"
        "NOT_YET_RELEASED" -> if (zh) "未播出" else "Upcoming"
        "CANCELLED" -> if (zh) "已取消" else "Cancelled"
        "HIATUS" -> if (zh) "暂停" else "Hiatus"
        "TV_SHORT" -> if (zh) "短篇动画" else "TV short"
        "MOVIE" -> if (zh) "电影" else "Movie"
        "SPECIAL" -> if (zh) "特别篇" else "Special"
        "MUSIC" -> if (zh) "音乐" else "Music"
        "TV", "OVA", "ONA" -> key
        else -> if (zh) "默认排序" else "Default sort"
    }
}

@Composable
internal fun BrowseToolbar(
    filters: BrowseFilters, onChange: (BrowseFilters) -> Unit, onFilters: () -> Unit,
    query: String, onQuery: (String) -> Unit, view: String, onView: (String) -> Unit,
    favourite: String?, count: Int?, refreshing: Boolean, canPick: Boolean, onPick: () -> Unit,
) {
    val language = LocalUiLanguage.current
    val zh = language == UiLanguage.SIMPLIFIED_CHINESE
    val criteria = filters.criteria
    val category = criteria.category
    val chips = remember(filters, language) { activeFilters(filters, language) }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 32.dp)) {
        val narrow = maxWidth < 710.dp
        val showHeading = maxWidth >= 480.dp
        val capacity = ((maxWidth.value - 158) / 160).toInt().coerceIn(1, 8)
        val tight = maxHeight < 560.dp
        val visible = when {
            maxWidth >= 920.dp -> browseCategories
            maxWidth >= 690.dp -> browseCategories.take(5)
            maxWidth >= 490.dp -> browseCategories.take(3)
            else -> emptyList()
        }
        val pick = if (zh) "随机推荐" else "Surprise me"
        val filtersText = (if (zh) "筛选" else "Filters") + if (chips.isEmpty()) "" else " · ${chips.size}"
        Column(Modifier.padding(top = if (tight) 10.dp else 24.dp, bottom = if (tight) 6.dp else 12.dp),
            verticalArrangement = Arrangement.spacedBy(if (tight) 6.dp else 12.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(if (narrow) 8.dp else 14.dp)) {
                if (showHeading) {
                    Text(uiText(UiText.BROWSE), color = AniLifeColors.Foreground, fontSize = if (narrow) 23.sp else 30.sp,
                        fontWeight = FontWeight.Bold, modifier = Modifier.padding(end = if (narrow) 4.dp else 14.dp))
                }
                Box(Modifier.weight(1f)) { CatalogueSearchField(query, onQuery, uiText(UiText.SEARCH_ANIME)) }
                GlassButton(onClick = onFilters, leadingIcon = Icons.Rounded.Tune, accent = chips.isNotEmpty()) {
                    Text(filtersText, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                }
                if (narrow) GlassIconButton(onPick, Icons.Rounded.Casino, pick, enabled = canPick)
                else GlassButton(onClick = onPick, leadingIcon = Icons.Rounded.Casino, enabled = canPick) {
                    Text(pick, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (visible.isNotEmpty()) {
                    Box(Modifier.weight(1f)) {
                        GlassChoiceRow(visible.size, visible.indexOf(category), 32.dp,
                            onSelect = { onChange(filters.inCategory(visible[it])) }) { i, selected ->
                            Text(language.nameOf(visible[i]), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                color = if (selected) AniLifeColors.Foreground else AniLifeColors.MutedForeground,
                                fontSize = 13.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
                        }
                    }
                }
                if (visible.size < browseCategories.size) {
                    val label = if (category !in visible) language.nameOf(category) else if (zh) "更多" else "More"
                    BrowseMenu(label, Icons.Rounded.ExpandMore, browseCategories.drop(visible.size), category) {
                        onChange(filters.inCategory(it))
                    }
                }
            }
            if (chips.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    chips.take(capacity).forEach { (text, removed) ->
                        GlassButton({ onChange(removed) }, modifier = Modifier.widthIn(max = 152.dp),
                            leadingIcon = Icons.Rounded.Close, compact = true) {
                            Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp)
                        }
                    }
                    if (chips.size > capacity) GlassButton(onFilters, compact = true) {
                        Text("+${chips.size - capacity}", fontSize = 12.sp)
                    }
                    GlassButton({ onChange(filters.reset()) }, compact = true) {
                        Text(if (zh) "全部清除" else "Clear all", fontSize = 12.sp)
                    }
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val title = when {
                    query.isNotBlank() -> uiText(UiText.RESULTS_FOR, query.trim())
                    category == "FOR_YOU" && favourite != null ->
                        (if (zh) "根据观看记录推荐 · " else "Based on your history · ") + genreText(favourite, language)
                    category == "FOR_YOU" && criteria.include.isEmpty() -> if (zh) "热门推荐" else "Popular picks"
                    category == "RECENT" -> if (zh) "过去 7 天播出" else "Aired in the last 7 days"
                    category == "GEMS" -> if (zh) "评分至少 75% 的冷门佳作" else "Lesser-known titles rated 75% or higher"
                    else -> language.nameOf(category)
                }
                Text(title + if (count == null) "" else "  " + uiText(UiText.TITLE_COUNT, count),
                    Modifier.weight(1f), fontSize = 13.sp, fontWeight = FontWeight.Medium,
                    color = AniLifeColors.MutedForeground, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (refreshing) CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = AniLifeColors.Primary)
                if (category != "RECENT") {
                    BrowseMenu(language.nameOf(criteria.sort), Icons.AutoMirrored.Rounded.Sort, browseSorts, criteria.sort) {
                        onChange(filters.copy(criteria = criteria.copy(sort = it)))
                    }
                }
                BrowseMenu(if (zh) "海报大小" else "Poster size", Icons.Rounded.GridView,
                    listOf("SMALL", "MEDIUM", "LARGE"), view, iconOnly = true, onSelect = onView)
                GlassIconButton({ onView(if (view == "LIST") "MEDIUM" else "LIST") }, Icons.AutoMirrored.Rounded.ViewList,
                    language.nameOf("LIST"), selected = view == "LIST", size = 34.dp)
            }
        }
    }
}

@Composable
private fun BrowseMenu(
    label: String, icon: ImageVector, options: List<String>, selected: String,
    iconOnly: Boolean = false, onSelect: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val language = LocalUiLanguage.current
    Box {
        if (iconOnly) GlassIconButton({ open = true }, icon, label, selected = selected in options, size = 34.dp)
        else GlassButton({ open = true }, leadingIcon = icon, compact = true, modifier = Modifier.height(34.dp)) {
            Text(label, fontSize = 13.sp, maxLines = 1)
        }
        AppDropdownMenu(open, { open = false }) {
            options.forEach { option ->
                DropdownMenuItem(
                    text = { Text(language.nameOf(option), color = AniLifeColors.Foreground) },
                    trailingIcon = { if (selected == option) Icon(Icons.Rounded.Check, null, tint = AniLifeColors.Primary) },
                    onClick = { open = false; onSelect(option) },
                )
            }
        }
    }
}

private fun activeFilters(filters: BrowseFilters, language: UiLanguage): List<Pair<String, BrowseFilters>> = buildList {
    val zh = language == UiLanguage.SIMPLIFIED_CHINESE
    fun range(a: Int?, b: Int?) = when {
        a == null -> "≤ $b"
        b == null -> "$a+"
        a == b -> "$a"
        else -> "$a–$b"
    }
    with(filters.criteria) {
        include.forEach { add(genreText(it, language) to filters.copy(criteria = copy(include = include - it))) }
        exclude.forEach { add("− " + genreText(it, language) to filters.copy(criteria = copy(exclude = exclude - it))) }
        tags.forEach { add(it to filters.copy(criteria = copy(tags = tags - it))) }
        excludedTags.forEach { add("− $it" to filters.copy(criteria = copy(excludedTags = excludedTags - it))) }
        if (yearFrom != null || yearTo != null) add(range(yearFrom, yearTo) to filters.copy(criteria = copy(yearFrom = null, yearTo = null)))
        season?.let { add(language.nameOf(it) to filters.copy(criteria = copy(season = null))) }
        format?.let { add(language.nameOf(it) to filters.copy(criteria = copy(format = null))) }
        status?.let { add(language.nameOf(it) to filters.copy(criteria = copy(status = null))) }
        score?.let { add("≥ $it%" to filters.copy(criteria = copy(score = null))) }
        if (episodesFrom != null || episodesTo != null) {
            add(range(episodesFrom, episodesTo) + (if (zh) " 集" else " eps") to filters.copy(criteria = copy(episodesFrom = null, episodesTo = null)))
        }
        if (studio.isNotBlank()) add(studio to filters.copy(criteria = copy(studio = "")))
    }
    when (filters.hide) {
        "WATCHED" -> add((if (zh) "隐藏已看" else "Hide watched") to filters.copy(hide = "NONE"))
        "LISTED" -> add((if (zh) "隐藏已收藏" else "Hide listed") to filters.copy(hide = "NONE"))
    }
}
