package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Bookmarks
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import java.time.Year
import me.enivzoy.anilife.app.ui.AniLifeColors
import me.enivzoy.anilife.app.ui.AppDropdownMenu
import me.enivzoy.anilife.app.ui.GlassButton
import me.enivzoy.anilife.app.ui.GlassIconButton
import me.enivzoy.anilife.app.ui.GlassShapes
import me.enivzoy.anilife.app.ui.LocalUiLanguage
import me.enivzoy.anilife.app.ui.LoadState
import me.enivzoy.anilife.app.ui.loadState
import me.enivzoy.anilife.app.ui.PageScrollbar
import me.enivzoy.anilife.app.ui.UiLanguage
import me.enivzoy.anilife.app.ui.UiText
import me.enivzoy.anilife.app.ui.adaptiveGlass
import me.enivzoy.anilife.app.ui.appEnter
import me.enivzoy.anilife.app.ui.genreText
import me.enivzoy.anilife.app.ui.uiText
import me.enivzoy.anilife.core.model.BrowseCriteria
import me.enivzoy.anilife.core.model.GENRES

private fun UiLanguage.filterLabel(en: String, zh: String) = if (this == UiLanguage.SIMPLIFIED_CHINESE) zh else en

@Composable
internal fun BrowseFiltersDialog(
    initial: BrowseFilters,
    presets: Map<String, BrowseFilters>,
    onSave: (String, BrowseFilters) -> Unit,
    onDelete: (String) -> Unit,
    onApply: (BrowseFilters) -> Unit,
    onDismiss: () -> Unit,
    loadTags: suspend () -> List<String>,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
            BrowseFilterPanel(initial, presets, onSave, onDelete, onApply, onDismiss, loadTags)
        }
    }
}

// Only Apply commits this draft to the search. Editing fields should never restart pagination.
@Composable
internal fun BrowseFilterPanel(
    initial: BrowseFilters,
    presets: Map<String, BrowseFilters>,
    onSave: (String, BrowseFilters) -> Unit,
    onDelete: (String) -> Unit,
    onApply: (BrowseFilters) -> Unit,
    onDismiss: () -> Unit,
    loadTags: suspend () -> List<String> = { emptyList() },
) {
    val label = LocalUiLanguage.current::filterLabel
    var draft by remember(initial) { mutableStateOf(initial) }
    val filters = draft.criteria
    val normalized = draft.copy(criteria = filters.copy(studio = filters.studio.trim()))
    val error = filters.validationError(LocalUiLanguage.current)
    val scroll = rememberScrollState()
    val shape = GlassShapes.panel
    Column(
        Modifier.widthIn(max = 732.dp).fillMaxWidth().heightIn(max = 760.dp)
            .clip(shape).background(AniLifeColors.Card).adaptiveGlass(shape).appEnter()
            .border(1.dp, AniLifeColors.Border, shape).padding(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Icon(Icons.Rounded.Tune, null, Modifier.size(20.dp), tint = AniLifeColors.Primary)
            Text(label("Browse filters", "浏览筛选"), Modifier.weight(1f), color = AniLifeColors.Foreground,
                style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            GlassIconButton(onDismiss, Icons.Rounded.Close, uiText(UiText.CLOSE), size = 34.dp)
        }
        HorizontalDivider(color = AniLifeColors.Border)
        Box(Modifier.weight(1f, fill = false)) {
            Column(
                Modifier.fillMaxWidth().verticalScroll(scroll).padding(end = 10.dp, top = 2.dp, bottom = 8.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                FilterPresets(presets, normalized, error == null, onSave, onDelete) { draft = it }
                GenreFilters(filters) { draft = draft.copy(criteria = it) }
                TagFilters(filters, loadTags) { draft = draft.copy(criteria = it) }
                CatalogueFilters(filters) { draft = draft.copy(criteria = it) }
                FilterMenu(
                    label("Library", "媒体库"), draft.hide,
                    mapOf(
                        "NONE" to label("Show all titles", "显示所有作品"),
                        "WATCHED" to label("Hide watched", "隐藏已看过的作品"),
                        "LISTED" to label("Hide titles in my library", "隐藏媒体库中的作品"),
                    ),
                ) { draft = draft.copy(hide = it) }
            }
            PageScrollbar(scroll, Modifier.align(Alignment.CenterEnd))
        }
        HorizontalDivider(color = AniLifeColors.Border)
        if (error != null) Text(error, color = AniLifeColors.Destructive, style = MaterialTheme.typography.bodySmall)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TextButton(onClick = { draft = draft.reset() }) { Text(label("Clear filters", "清除筛选")) }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onDismiss) { Text(uiText(UiText.CANCEL), color = AniLifeColors.Foreground) }
            GlassButton(
                onClick = { onApply(normalized) }, enabled = error == null, accent = true,
                containerColor = AniLifeColors.Primary, foregroundColor = AniLifeColors.PrimaryForeground,
            ) { Text(label("Apply", "应用"), style = MaterialTheme.typography.labelLarge) }
        }
    }
}

private fun BrowseCriteria.validationError(language: UiLanguage): String? {
    val label = language::filterLabel
    val lastYear = Year.now().value + 10
    return when {
        listOfNotNull(yearFrom, yearTo).any { it !in 1900..lastYear } ->
            label("Enter a year between 1900 and $lastYear.", "请输入 1900 至 ${lastYear} 年之间的年份。")
        (yearFrom ?: 1900) > (yearTo ?: lastYear) -> label("Start year must be before or equal to end year.", "起始年份不能晚于结束年份。")
        listOfNotNull(episodesFrom, episodesTo).any { it !in 1..99999 } ->
            label("Enter an episode count from 1 to 99,999.", "请输入 1 至 99,999 之间的集数。")
        (episodesFrom ?: 1) > (episodesTo ?: 99999) ->
            label("Minimum episodes cannot exceed maximum episodes.", "最少集数不能大于最多集数。")
        (score ?: 100) !in 1..100 -> label("Enter a score from 1 to 100.", "请输入 1 至 100 之间的评分。")
        else -> null
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GenreFilters(filters: BrowseCriteria, onChange: (BrowseCriteria) -> Unit) {
    val language = LocalUiLanguage.current
    val label = language::filterLabel
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label("Genres", "类型"), color = AniLifeColors.Foreground, style = MaterialTheme.typography.titleSmall)
        FilterHint(label("Click once to include, twice to exclude, and again to clear.", "点击一次包括该类型，两次排除，再次点击清除。"))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            GENRES.filterNot { it == "Hentai" }.forEach { genre ->
                val include = genre in filters.include
                val exclude = genre in filters.exclude
                FilterChip(genreText(genre, language), include, exclude) {
                    onChange(when {
                        include -> filters.copy(include = filters.include - genre, exclude = filters.exclude + genre)
                        exclude -> filters.copy(exclude = filters.exclude - genre)
                        else -> filters.copy(include = filters.include + genre)
                    })
                }
            }
        }
    }
}

@Composable
private fun FilterChip(
    title: String,
    include: Boolean,
    exclude: Boolean,
    onClick: () -> Unit,
) {
    val label = LocalUiLanguage.current::filterLabel
    val state = when {
        include -> label("Included", "已包括")
        exclude -> label("Excluded", "已排除")
        else -> label("Any", "不限")
    }
    GlassButton(
        modifier = Modifier.heightIn(min = 32.dp).semantics { stateDescription = state },
        onClick = onClick, compact = true, shape = GlassShapes.pill, accent = include, danger = exclude,
        leadingIcon = when {
            include -> Icons.Rounded.Check
            exclude -> Icons.Rounded.Remove
            else -> Icons.Rounded.Add
        },
        containerColor = when {
            include -> AniLifeColors.Primary
            exclude -> AniLifeColors.Destructive.copy(alpha = 0.12f)
            else -> AniLifeColors.Muted
        },
        foregroundColor = if (include) AniLifeColors.PrimaryForeground else null,
    ) { Text(title, style = MaterialTheme.typography.labelMedium) }
}

private const val TAG_PAGE_SIZE = 12

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagFilters(filters: BrowseCriteria, loadTags: suspend () -> List<String>, onChange: (BrowseCriteria) -> Unit) {
    val label = LocalUiLanguage.current::filterLabel
    var expanded by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var page by remember(query) { mutableIntStateOf(0) }
    var attempt by remember { mutableIntStateOf(0) }
    var catalogue by remember { mutableStateOf<LoadState<List<String>>>(LoadState.Loading) }
    val selected = filters.tags + filters.excludedTags
    val focus = remember { FocusRequester() }
    if (expanded) {
        LaunchedEffect(Unit) { focus.requestFocus() }
        LaunchedEffect(attempt) {
            if (catalogue !is LoadState.Ready) {
                catalogue = LoadState.Loading
                catalogue = loadState { loadTags() }
            }
        }
    }
    val matches = remember(query, catalogue) {
        val names = (catalogue as? LoadState.Ready)?.value.orEmpty()
        val words = query.trim().split(Regex("\\s+"))
        if (query.isBlank()) names else names.filter { name -> words.all { name.contains(it, ignoreCase = true) } }
    }
    val visible = if (expanded) matches.drop(page * TAG_PAGE_SIZE).take(TAG_PAGE_SIZE) else emptyList()
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        GlassButton(
            onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth(),
            leadingIcon = Icons.Rounded.Search, containerColor = AniLifeColors.Muted,
        ) {
            Text(label("Search AniList tags", "搜索 AniList 标签"), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
            if (selected.isNotEmpty()) FilterHint(label("${selected.size} selected", "已选 ${selected.size} 项"))
            Icon(if (expanded) Icons.Rounded.Remove else Icons.Rounded.ExpandMore, null, Modifier.size(16.dp))
        }
        if (expanded) {
            OutlinedTextField(
                query, { query = it }, Modifier.fillMaxWidth().focusRequester(focus), singleLine = true,
                shape = GlassShapes.control, label = { Text(label("Find a tag", "查找标签")) },
                placeholder = { Text(label("Try Time Travel or Found Family", "例如 Time Travel 或 Found Family")) },
                trailingIcon = {
                    if (query.isNotEmpty()) GlassIconButton(
                        { query = ""; focus.requestFocus() }, Icons.Rounded.Close, uiText(UiText.CLEAR_SEARCH), size = 32.dp,
                    )
                },
            )
            when (catalogue) {
                LoadState.Loading -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                is LoadState.Failed -> Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(label("Couldn’t load AniList tags.", "无法加载 AniList 标签。"), Modifier.weight(1f))
                    TextButton(onClick = { attempt++ }) { Text(uiText(UiText.ERROR_TRY_AGAIN)) }
                }
                is LoadState.Ready -> if (matches.isEmpty()) {
                    FilterHint(label("No matching tags. Try another name.", "没有匹配的标签，请尝试其他名称。"))
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) {
                            FilterHint(label("Click to include, twice to exclude, again to clear. All included tags must match.",
                                "点击包含，再次点击排除，第三次点击清除。必须匹配所有包含的标签。"))
                        }
                        if (matches.size > TAG_PAGE_SIZE) {
                            GlassIconButton({ page-- }, Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                                uiText(UiText.PREVIOUS), enabled = page > 0, size = 32.dp)
                            FilterHint("${page + 1} / ${(matches.size - 1) / TAG_PAGE_SIZE + 1}")
                            GlassIconButton({ page++ }, Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                                uiText(UiText.NEXT), enabled = (page + 1) * TAG_PAGE_SIZE < matches.size, size = 32.dp)
                        }
                    }
                }
            }
        }
        // Keep the visible page stable through all three clicks. Selected tags stay
        // accessible when searching for another tag, even without a connection.
        val pinned = selected - visible.toSet()
        if (visible.isNotEmpty() || pinned.isNotEmpty()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                (visible + pinned).forEach { tag ->
                    val include = tag in filters.tags
                    val exclude = tag in filters.excludedTags
                    FilterChip(tag, include, exclude) {
                        onChange(when {
                            include -> filters.copy(tags = filters.tags - tag, excludedTags = filters.excludedTags + tag)
                            exclude -> filters.copy(excludedTags = filters.excludedTags - tag)
                            else -> filters.copy(tags = filters.tags + tag)
                        })
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CatalogueFilters(filters: BrowseCriteria, onChange: (BrowseCriteria) -> Unit) {
    val label = LocalUiLanguage.current::filterLabel
    val any = label("Any", "不限")
    val thisSeason = filters.category == "SEASON"
    val upcoming = filters.category == "UPCOMING"
    when {
        thisSeason -> FilterHint(label("This Season sets the year and season automatically.", "本季分类会自动设置年份和季节。"))
        upcoming -> FilterHint(label("Upcoming only shows unreleased titles.", "即将上映分类仅显示未播作品。"))
        filters.category == "GEMS" -> FilterHint(label("Hidden Gems always requires a score of at least 75%.", "冷门佳作分类仅显示评分至少为 75% 的作品。"))
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val columns = when {
            maxWidth >= 510.dp -> 3
            maxWidth >= 310.dp -> 2
            else -> 1
        }
        // Text fields ask for a wider intrinsic size than menus. Give each cell
        // the same whole-pixel width so resizing cannot wrap just one field.
        val cell = with(LocalDensity.current) {
            val available = constraints.maxWidth - 10.dp.roundToPx() * (columns - 1)
            Modifier.width((available / columns).toDp())
        }
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp),
            maxItemsInEachRow = columns,
        ) {
            FilterMenu(label("Format", "形式"), filters.format.orEmpty(), mapOf(
                "" to any, "TV" to "TV", "TV_SHORT" to label("TV short", "短篇动画"), "MOVIE" to label("Movie", "电影"),
                "SPECIAL" to label("Special", "特别篇"), "OVA" to "OVA", "ONA" to "ONA", "MUSIC" to label("Music", "音乐"),
            ), cell) { onChange(filters.copy(format = it.ifEmpty { null })) }
            FilterMenu(label("Airing status", "播出状态"), if (upcoming) "NOT_YET_RELEASED" else filters.status.orEmpty(), mapOf(
                "" to any, "RELEASING" to label("Airing", "播出中"), "FINISHED" to label("Finished", "已完结"),
                "NOT_YET_RELEASED" to label("Upcoming", "未播出"), "CANCELLED" to label("Cancelled", "已取消"),
                "HIATUS" to label("On hiatus", "暂停中"),
            ), cell, enabled = !upcoming) { onChange(filters.copy(status = it.ifEmpty { null })) }
            FilterMenu(label("Season", "季节"), if (thisSeason) "AUTO" else filters.season.orEmpty(),
                if (thisSeason) mapOf("AUTO" to label("This season", "本季")) else mapOf(
                    "" to any, "WINTER" to label("Winter", "冬季"), "SPRING" to label("Spring", "春季"),
                    "SUMMER" to label("Summer", "夏季"), "FALL" to label("Fall", "秋季"),
                ), cell, enabled = !thisSeason,
            ) { onChange(filters.copy(season = it.ifEmpty { null })) }
            RangeInput(cell, label("Year from", "起始年份"), filters.yearFrom, 4, !thisSeason) {
                onChange(filters.copy(yearFrom = it))
            }
            RangeInput(cell, label("Year to", "结束年份"), filters.yearTo, 4, !thisSeason) {
                onChange(filters.copy(yearTo = it))
            }
            RangeInput(cell, label("Min. score (%)", "最低评分 (%)"), filters.score, 3) {
                onChange(filters.copy(score = it))
            }
            RangeInput(cell, label("Min. episodes", "最少集数"), filters.episodesFrom, 5) {
                onChange(filters.copy(episodesFrom = it))
            }
            RangeInput(cell, label("Max. episodes", "最多集数"), filters.episodesTo, 5) {
                onChange(filters.copy(episodesTo = it))
            }
            OutlinedTextField(
                filters.studio, { if (it.length <= 64) onChange(filters.copy(studio = it)) },
                modifier = cell, singleLine = true, shape = GlassShapes.control,
                label = { Text(label("Studio", "动画制作公司")) }, placeholder = { Text("MAPPA") },
            )
        }
    }
}

@Composable
private fun RangeInput(modifier: Modifier, label: String, value: Int?, digits: Int, enabled: Boolean = true, onChange: (Int?) -> Unit) {
    OutlinedTextField(
        value = value?.toString().orEmpty(),
        onValueChange = { if (it.length <= digits && it.all { c -> c in '0'..'9' }) onChange(it.toIntOrNull()) },
        modifier = modifier, label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        singleLine = true, enabled = enabled, shape = GlassShapes.control,
    )
}

@Composable
private fun FilterMenu(
    label: String, value: String, choices: Map<String, String>, modifier: Modifier = Modifier,
    enabled: Boolean = true, onChange: (String) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(5.dp)) {
        FilterHint(label)
        Box {
            GlassButton(
                onClick = { open = true }, modifier = Modifier.fillMaxWidth(),
                containerColor = AniLifeColors.Muted, enabled = enabled,
            ) {
                Text(choices[value].orEmpty(), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Icon(Icons.Rounded.ExpandMore, null, Modifier.size(16.dp))
            }
            AppDropdownMenu(open, onDismissRequest = { open = false }) {
                choices.forEach { (key, title) ->
                    DropdownMenuItem(
                        text = { Text(title) }, onClick = {
                            open = false
                            onChange(key)
                        },
                        trailingIcon = { if (key == value) Icon(Icons.Rounded.Check, null, Modifier.size(16.dp)) },
                    )
                }
            }
        }
    }
}

@Composable
private fun FilterHint(text: String) {
    Text(text, color = AniLifeColors.MutedForeground, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun FilterPresets(
    presets: Map<String, BrowseFilters>, draft: BrowseFilters, valid: Boolean,
    onSave: (String, BrowseFilters) -> Unit, onDelete: (String) -> Unit, onLoad: (BrowseFilters) -> Unit,
) {
    val label = LocalUiLanguage.current::filterLabel
    var name by remember { mutableStateOf("") }
    var expand by remember { mutableStateOf(false) }
    val key = name.trim()
    val existing = presets[key]
    val full = presets.size >= 8 && existing == null
    val tooLarge = remember(key, presets, draft) {
        key.isNotEmpty() && !full && encodeBrowsePresets(presets + (key to draft)).length > 16_384
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        GlassButton(
            onClick = { expand = !expand }, modifier = Modifier.fillMaxWidth(),
            leadingIcon = Icons.Rounded.Bookmarks, containerColor = AniLifeColors.Muted,
        ) {
            Text(label("Filter presets", "筛选预设"), Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
            FilterHint("${presets.size} / 8")
            Icon(if (expand) Icons.Rounded.Remove else Icons.Rounded.ExpandMore, null, Modifier.size(16.dp))
        }
        if (!expand) return@Column
        if (presets.isNotEmpty()) {
            FilterMenu(label("Load preset", "载入预设"), if (existing != null) key else "",
                mapOf("" to label("New preset", "新预设")) + presets.keys.associateWith { it }) { selected ->
                name = selected
                presets[selected]?.let(onLoad)
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                name, { if (it.length <= 32 && it.none(Char::isISOControl)) name = it },
                Modifier.weight(1f), singleLine = true, shape = GlassShapes.control,
                label = { Text(label("Preset name", "预设名称")) },
            )
            GlassButton(
                onClick = { onSave(key, draft) }, enabled = key.isNotEmpty() && !full && !tooLarge && valid && existing != draft,
                compact = true, containerColor = AniLifeColors.Muted,
            ) {
                Text(if (existing == null) uiText(UiText.EDITOR_SAVE) else label("Update", "更新"))
            }
            if (existing != null) GlassIconButton(
                onClick = {
                    onDelete(key)
                    name = ""
                }, icon = Icons.Rounded.Delete,
                contentDescription = label("Delete preset", "删除预设"), size = 34.dp,
            )
        }
        if (full) FilterHint(label("Update or delete a preset to make room.", "预设已满，请更新或删除现有预设。"))
        if (tooLarge) FilterHint(label("Remove some tags or a saved preset to make room.", "请减少标签或删除一个预设。"))
    }
}
