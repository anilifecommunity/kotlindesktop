package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import me.enivzoy.anilife.app.ui.CoverArtwork
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import me.enivzoy.anilife.app.data.AniListConnection
import me.enivzoy.anilife.app.data.AniListRepository
import me.enivzoy.anilife.app.data.AniListSync
import me.enivzoy.anilife.app.data.MyAnimeListSync
import me.enivzoy.anilife.app.ui.AniLifeColors
import me.enivzoy.anilife.app.ui.ErrorPanel
import me.enivzoy.anilife.app.ui.GlassButton
import me.enivzoy.anilife.app.ui.GlassChoiceRow
import me.enivzoy.anilife.app.ui.LoadState
import me.enivzoy.anilife.app.ui.LocalUiLanguage
import me.enivzoy.anilife.app.ui.PageScrollbar
import me.enivzoy.anilife.app.ui.RemoteImage
import me.enivzoy.anilife.app.ui.UiLanguage
import me.enivzoy.anilife.app.ui.UiText
import me.enivzoy.anilife.app.ui.hoverScale
import me.enivzoy.anilife.app.ui.isGlassTheme
import me.enivzoy.anilife.app.ui.liquidGlass
import me.enivzoy.anilife.app.ui.loadState
import me.enivzoy.anilife.app.ui.parseAnimeColor
import me.enivzoy.anilife.app.ui.uiText
import me.enivzoy.anilife.core.model.AiringEntry

private val scheduleFormatters = java.util.concurrent.ConcurrentHashMap<Pair<String, Locale>, DateTimeFormatter>()
private fun scheduleFormatter(pattern: String, locale: Locale): DateTimeFormatter =
    scheduleFormatters.computeIfAbsent(pattern to locale) { DateTimeFormatter.ofPattern(it.first, it.second) }

@Composable
fun ScheduleScreen(
    repository: AniListRepository,
    onOpen: (Long) -> Unit,
    caveLibrary: me.enivzoy.anilife.app.data.LocalLibraryStore? = null,
) {
    val caveEntries by (caveLibrary?.entries ?: repository.libraryEntries).collectAsState()
    var attempt by remember { mutableIntStateOf(0) }
    var state by remember { mutableStateOf<LoadState<List<AiringEntry>>>(LoadState.Loading) }
    val zone = remember { ZoneId.systemDefault() }
    var now by remember { mutableStateOf(Instant.now().epochSecond) }
    val today = Instant.ofEpochSecond(now).atZone(zone).toLocalDate()
    var selectedDate by remember(today) { mutableStateOf(today) }
    var windowAnchor by remember(today) { mutableStateOf(today) }
    val aniListUser by AniListSync.user.collectAsState()
    val aniListEntries by AniListSync.entries.collectAsState()
    val aniListStatus by AniListSync.status.collectAsState()
    val malUser by MyAnimeListSync.user.collectAsState()
    val malEntries by MyAnimeListSync.entries.collectAsState()
    var malLoading by remember { mutableStateOf(false) }
    var malError by remember { mutableStateOf<ScheduleRefreshError?>(null) }
    var aniListError by remember { mutableStateOf<ScheduleRefreshError?>(null) }
    var listAttempt by remember { mutableIntStateOf(0) }

    LaunchedEffect(Unit) {
        while (isActive) {
            delay(30_000)
            now = Instant.now().epochSecond
        }
    }
    LaunchedEffect(repository, windowAnchor, zone, attempt, me.enivzoy.anilife.app.ui.LocalCoverRefresh.current) {
        state = LoadState.Loading
        val (from, until) = scheduleRangeBounds(windowAnchor, zone)
        state = loadState { repository.schedule(from, until) }
    }
    LaunchedEffect(malUser?.id, listAttempt) {
        malError = null
        if (caveLibrary != null || malUser == null) return@LaunchedEffect
        malLoading = true
        try {
            MyAnimeListSync.list()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            malError = ScheduleRefreshError(UiText.SCHEDULE_MAL_REFRESH_ERROR, failure.message.orEmpty())
        } finally {
            malLoading = false
        }
    }
    LaunchedEffect(aniListUser?.id, listAttempt) {
        aniListError = null
        if (caveLibrary != null || aniListUser == null || listAttempt == 0) return@LaunchedEffect
        try {
            AniListSync.refreshList()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            aniListError = ScheduleRefreshError(UiText.SCHEDULE_ANILIST_REFRESH_ERROR, failure.message.orEmpty())
        }
    }
    val libraryIds = remember(aniListUser, aniListEntries, caveLibrary, caveEntries) {
        if (caveLibrary != null) caveEntries.filter { it.isAdult }.mapTo(mutableSetOf()) { it.id }
        else if (aniListUser == null) emptySet() else aniListEntries.filterNot { it.anime.isAdult }.mapTo(mutableSetOf()) { it.anime.id }
    }
    val malIds = remember(malUser, malEntries, caveLibrary) {
        if (caveLibrary != null || malUser == null) emptySet() else malEntries.mapTo(mutableSetOf()) { it.id }
    }
    val language = LocalUiLanguage.current
    ScheduleContent(
        entries = scheduleEntriesForArea((state as? LoadState.Ready)?.value.orEmpty(), caveLibrary != null),
        libraryIds = libraryIds,
        malIds = malIds,
        today = today,
        selectedDate = selectedDate,
        windowAnchor = windowAnchor,
        zone = zone,
        now = now,
        loading = state == LoadState.Loading,
        error = (state as? LoadState.Failed)?.message,
        onRetry = { attempt++ },
        listLoading = caveLibrary == null && (malLoading || aniListStatus.syncing || aniListStatus.connection == AniListConnection.RESTORING),
        listMessage = if (caveLibrary != null) null else listOfNotNull(malError?.render(language), aniListError?.render(language) ?: aniListStatus.message).joinToString(" · ").takeIf(String::isNotBlank),
        accountsConnected = caveLibrary != null || aniListUser != null || malUser != null,
        caveMode = caveLibrary != null,
        onRetryLists = { listAttempt++ },
        onSelectDate = { date ->
            selectedDate = date
            if (date !in scheduleDateWindow(windowAnchor)) windowAnchor = date
        },
        onOpen = onOpen,
    )
}

@Composable
internal fun ScheduleContent(
    entries: List<AiringEntry>,
    libraryIds: Set<Long>,
    malIds: Set<Long>,
    today: LocalDate,
    selectedDate: LocalDate,
    windowAnchor: LocalDate,
    zone: ZoneId,
    now: Long,
    loading: Boolean,
    error: String?,
    onRetry: () -> Unit,
    listLoading: Boolean,
    listMessage: String?,
    accountsConnected: Boolean,
    caveMode: Boolean,
    onRetryLists: () -> Unit,
    onSelectDate: (LocalDate) -> Unit,
    onOpen: (Long) -> Unit,
) {
    var onlyMyList by remember { mutableStateOf(true) }
    var formatFilters by remember { mutableStateOf(emptySet<String>()) }
    val visibleEntries = remember(entries, formatFilters, onlyMyList, libraryIds, malIds) {
        filterScheduleEntries(entries, formatFilters, libraryIds, onlyMyList, malIds)
    }
    val selectedEntries = remember(visibleEntries, selectedDate, zone) {
        visibleEntries.filter { airingDate(it, zone) == selectedDate }.sortedBy { it.airingAt }
    }
    val dayCounts = remember(visibleEntries, zone) {
        visibleEntries.groupingBy { airingDate(it, zone) }.eachCount()
    }
    val matchedLibraryIds = remember(entries, libraryIds, malIds) {
        filterScheduleEntries(entries, emptySet(), libraryIds, true, malIds).mapTo(mutableSetOf()) { it.anime.id }
    }

    BoxWithConstraints(
        Modifier.fillMaxSize()
            .padding(horizontal = 24.dp, vertical = 18.dp),
        contentAlignment = Alignment.TopCenter,
    ) {
        val sidebarWidth = (maxWidth * 0.27f).coerceIn(228.dp, 348.dp)
        Column(Modifier.widthIn(max = 1660.dp).fillMaxSize()) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    uiText(UiText.SCHEDULE),
                    color = AniLifeColors.Foreground,
                    fontSize = 28.sp,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(Modifier.weight(1f))
                if (selectedDate != today) {
                    GlassButton({ onSelectDate(today) }, shape = CircleShape, leadingIcon = Icons.Rounded.CalendarToday) {
                        Text(uiText(UiText.SCHEDULE_TODAY), fontWeight = FontWeight.SemiBold, fontSize = 13.sp)
                    }
                    Spacer(Modifier.width(10.dp))
                }
                GlassButton(
                    onClick = { onlyMyList = !onlyMyList },
                    modifier = Modifier.semantics { selected = onlyMyList },
                    shape = CircleShape,
                    accent = onlyMyList,
                    leadingIcon = if (onlyMyList) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                ) {
                    Text(uiText(if (caveMode) UiText.SCHEDULE_MY_CAVE else UiText.SCHEDULE_MY_LIST),
                        fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            Text(
                uiText(when {
                    caveMode && onlyMyList -> UiText.SCHEDULE_CAVE_HELP
                    onlyMyList && listLoading -> UiText.SCHEDULE_LOADING_LISTS
                    onlyMyList && !accountsConnected -> UiText.SCHEDULE_CONNECT_LISTS
                    onlyMyList -> UiText.SCHEDULE_LIST_HELP
                    else -> UiText.SCHEDULE_ALL_HELP
                }),
                color = AniLifeColors.MutedForeground,
                fontSize = 12.sp,
                modifier = Modifier.padding(top = 4.dp),
            )
            if (listMessage != null && onlyMyList) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(listMessage, color = AniLifeColors.Warning, fontSize = 11.sp, modifier = Modifier.weight(1f))
                    TextButton(onClick = onRetryLists) { Text(uiText(UiText.SCHEDULE_RETRY_LISTS), fontSize = 11.sp) }
                }
            }

            ScheduleDayStrip(
                today = today,
                anchor = windowAnchor,
                selected = selectedDate,
                counts = dayCounts,
                onSelect = onSelectDate,
                modifier = Modifier.padding(top = 14.dp),
            )

            Row(
                Modifier.weight(1f).fillMaxWidth().padding(top = 20.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                ScheduleTimeline(
                    date = selectedDate,
                    zone = zone,
                    entries = selectedEntries,
                    now = now,
                    loading = loading || (onlyMyList && listLoading),
                    error = error,
                    onRetry = onRetry,
                    onlyMyList = onlyMyList,
                    onOpen = onOpen,
                    modifier = Modifier.weight(1f).fillMaxHeight(),
                )
                ScheduleSidebar(
                    entries = visibleEntries,
                    zone = zone,
                    libraryIds = matchedLibraryIds,
                    counts = dayCounts,
                    selectedDate = selectedDate,
                    month = YearMonth.from(selectedDate),
                    now = now,
                    formatFilters = formatFilters,
                    sidebarWidth = sidebarWidth,
                    onSelectDate = onSelectDate,
                    onToggleFormat = { format ->
                        formatFilters = if (format in formatFilters) formatFilters - format else formatFilters + format
                    },
                    onOpen = onOpen,
                )
            }
        }
    }
}

@Composable
private fun ScheduleDayStrip(
    today: LocalDate,
    anchor: LocalDate,
    selected: LocalDate,
    counts: Map<LocalDate, Int>,
    onSelect: (LocalDate) -> Unit,
    modifier: Modifier = Modifier,
) {
    val dates = remember(anchor) { scheduleDateWindow(anchor) }
    val language = LocalUiLanguage.current
    val locale = scheduleLocale(language)
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val compact = maxWidth < 880.dp
        GlassChoiceRow(
            count = dates.size,
            selected = dates.indexOf(selected),
            height = if (compact) 66.dp else 74.dp,
            onSelect = { onSelect(dates[it]) },
            shape = RoundedCornerShape(22.dp),
            itemShape = RoundedCornerShape(17.dp),
        ) { index, active ->
            val date = dates[index]
            val count = counts[date] ?: 0
            val label = if (compact && date != today) date.dayOfWeek.getDisplayName(TextStyle.SHORT, locale)
                else scheduleDateLabel(date, today, language)
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text(label, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    color = if (active || date == today) AniLifeColors.Primary else AniLifeColors.MutedForeground,
                    fontSize = if (compact) 11.sp else 12.sp)
                Text(date.format(scheduleFormatter("d MMM", locale)),
                    color = AniLifeColors.Foreground, fontSize = if (compact) 14.sp else 17.sp,
                    maxLines = 1, fontWeight = FontWeight.Bold)
                Text(uiText(if (count == 1) UiText.SCHEDULE_ONE_EPISODE else UiText.SCHEDULE_EPISODE_COUNT, count),
                    color = if (count > 0) AniLifeColors.Foreground else AniLifeColors.MutedForeground,
                    fontSize = 11.sp, maxLines = 1)
            }
        }
    }
}

@Composable
private fun ScheduleTimeline(
    date: LocalDate,
    zone: ZoneId,
    entries: List<AiringEntry>,
    now: Long,
    loading: Boolean,
    error: String?,
    onRetry: () -> Unit,
    onlyMyList: Boolean,
    onOpen: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val listState = rememberLazyListState()
    LaunchedEffect(date, onlyMyList) { listState.scrollToItem(0) }
    val groups = remember(entries) { entries.groupBy { it.airingAt / 60 }.toList() }
    BoxWithConstraints(modifier) {
        val compact = maxWidth < 570.dp
        val columns = scheduleColumnCount(maxWidth)
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(end = 6.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(13.dp),
        ) {
            item(key = "schedule-date-heading") {
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = date.format(scheduleFormatter("EEEE d MMMM", scheduleLocale(LocalUiLanguage.current))),
                        color = AniLifeColors.Foreground,
                        fontSize = if (compact) 16.sp else 19.sp,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        uiText(if (entries.size == 1) UiText.SCHEDULE_TIMELINE_ONE else UiText.SCHEDULE_TIMELINE_COUNTS,
                            entries.size, entries.count { it.airingAt < now }),
                        color = AniLifeColors.MutedForeground,
                        fontSize = 12.sp,
                    )
                }
            }
            if (loading) {
                item(key = "schedule-loading") {
                    Box(Modifier.fillMaxWidth().padding(top = 60.dp), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = AniLifeColors.Primary, modifier = Modifier.size(28.dp))
                    }
                }
            } else if (error != null) {
                item(key = "schedule-error") { ErrorPanel(error, onRetry = onRetry) }
            } else if (groups.isEmpty()) {
                item(key = "schedule-empty") {
                    Column(
                        Modifier.fillMaxWidth().liquidGlass(RoundedCornerShape(20.dp), alpha = 0.32f)
                            .padding(horizontal = 20.dp, vertical = 42.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        Icon(Icons.Rounded.CalendarToday, null, Modifier.size(32.dp), tint = AniLifeColors.MutedForeground)
                        Text(
                            uiText(if (onlyMyList) UiText.SCHEDULE_EMPTY_LIST else UiText.SCHEDULE_EMPTY_ALL),
                            color = AniLifeColors.MutedForeground,
                            fontSize = 14.sp,
                        )
                    }
                }
            } else {
                items(groups, key = { it.first }) { (_, groupEntries) ->
                    ScheduleTimeGroup(
                        zone = zone,
                        compact = compact,
                        columns = columns,
                        entries = groupEntries,
                        now = now,
                        onOpen = onOpen,
                    )
                }
            }
        }
        PageScrollbar(rememberScrollbarAdapter(listState), Modifier.align(Alignment.CenterEnd))
    }
}

internal fun scheduleColumnCount(width: Dp): Int = when {
    width >= 1200.dp -> 3
    width >= 830.dp -> 2
    else -> 1
}

@Composable
private fun ScheduleTimeGroup(
    zone: ZoneId,
    compact: Boolean,
    columns: Int,
    entries: List<AiringEntry>,
    now: Long,
    onOpen: (Long) -> Unit,
) {
    val instant = entries.first().airingAt
    val upcoming = instant >= now
    val language = LocalUiLanguage.current
    val time = Instant.ofEpochSecond(instant).atZone(zone).format(scheduleFormatter("HH:mm", scheduleLocale(language)))
    val relative = relativeAiring(instant, now, language)
    val accent = if (upcoming) AniLifeColors.Primary else AniLifeColors.MutedForeground
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        if (!compact) {
            Column(Modifier.width(88.dp).padding(top = 14.dp), horizontalAlignment = Alignment.End) {
                Text(time, color = AniLifeColors.Foreground, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(relative, color = accent, fontSize = 12.sp, maxLines = 1)
            }
            Box(Modifier.padding(top = 22.dp).size(10.dp).background(accent.copy(alpha = 0.2f), CircleShape)
                .border(2.dp, accent, CircleShape))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (compact) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(time, color = AniLifeColors.Foreground, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    Text(relative, color = accent, fontSize = 12.sp)
                }
            }
            // Weight only the actual episodes. A single airing gets a full-width banner.
            entries.chunked(columns).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    row.forEach { entry ->
                        ScheduleEpisodeCard(entry, Modifier.weight(1f)) { onOpen(entry.anime.id) }
                    }
                }
            }
        }
    }
}

@Composable
private fun ScheduleEpisodeCard(entry: AiringEntry, modifier: Modifier, onClick: () -> Unit) {
    val anime = entry.anime
    val shape = RoundedCornerShape(19.dp)
    val tint = remember(anime.color) { parseAnimeColor(anime.color) }
    val language = LocalUiLanguage.current
    val meta = listOfNotNull(formatLabel(anime.format)?.let { scheduleFormatDisplay(it, language) }, anime.genres.firstOrNull())
        .joinToString("  ·  ")
    BoxWithConstraints(
        modifier.hoverScale(1.006f).clip(shape)
            .background(AniLifeColors.Card.copy(alpha = if (isGlassTheme) 0.74f else 1f))
            .background(Brush.horizontalGradient(listOf(tint.copy(alpha = 0.22f), tint.copy(alpha = 0f))))
            .border(1.dp, AniLifeColors.Foreground.copy(alpha = 0.12f), shape)
            .clickable(onClickLabel = uiText(UiText.SCHEDULE_OPEN, anime.title), onClick = onClick),
    ) {
        val wide = maxWidth >= 540.dp
        val height = if (wide) 130.dp else 112.dp
        if (wide && (anime.banner != null || anime.cover != null)) {
            RemoteImage(
                anime.banner ?: anime.cover, null,
                Modifier.align(Alignment.CenterEnd).fillMaxWidth(0.53f).height(height)
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithCache {
                        val fade = Brush.horizontalGradient(
                            0f to Color.White.copy(alpha = 0f), 0.26f to Color.White.copy(alpha = 0.06f),
                            0.78f to Color.White.copy(alpha = 0.62f), 1f to Color.White.copy(alpha = 0.8f),
                        )
                        onDrawWithContent {
                            drawContent()
                            drawRect(fade, blendMode = BlendMode.DstIn)
                        }
                    },
                placeholderColor = tint,
            )
        }
        Row(
            Modifier.fillMaxWidth().height(height).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(if (wide) 18.dp else 12.dp),
        ) {
            CoverArtwork(anime, onClick, Modifier.width(if (wide) 74.dp else 60.dp).fillMaxHeight()) {
                RemoteImage(anime.cover, null, Modifier.fillMaxSize().clip(RoundedCornerShape(11.dp)), placeholderColor = tint)
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(uiText(UiText.PLAYER_EPISODE, entry.episode) + anime.episodes?.let { " / $it" }.orEmpty(),
                    color = AniLifeColors.Primary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                Text(anime.title, color = AniLifeColors.Foreground, fontSize = if (wide) 19.sp else 15.sp,
                    fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (meta.isNotEmpty()) Text(meta, color = AniLifeColors.MutedForeground,
                    fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (wide) Spacer(Modifier.width(this@BoxWithConstraints.maxWidth * 0.25f))
            Icon(Icons.Rounded.ChevronRight, null,
                Modifier.size(if (wide) 38.dp else 30.dp)
                    .background(AniLifeColors.Card.copy(alpha = 0.78f), CircleShape)
                    .border(1.dp, AniLifeColors.Foreground.copy(alpha = 0.20f), CircleShape).padding(6.dp),
                tint = AniLifeColors.Foreground)
        }
    }
}

@Composable
private fun ScheduleSidebar(
    entries: List<AiringEntry>,
    zone: ZoneId,
    libraryIds: Set<Long>,
    counts: Map<LocalDate, Int>,
    selectedDate: LocalDate,
    month: YearMonth,
    now: Long,
    formatFilters: Set<String>,
    sidebarWidth: Dp,
    onSelectDate: (LocalDate) -> Unit,
    onToggleFormat: (String) -> Unit,
    onOpen: (Long) -> Unit,
) {
    var calendarMonth by remember(selectedDate) { mutableStateOf(month) }
    val upcoming = remember(entries, now) { entries.asSequence().filter { it.airingAt >= now }.minByOrNull { it.airingAt } }
    val fromLibrary = remember(entries, now, libraryIds) {
        entries.filter { it.airingAt >= now && it.anime.id in libraryIds }.sortedBy { it.airingAt }.take(4)
    }

    val scrollState = rememberScrollState()
    Box(Modifier.width(sidebarWidth).fillMaxHeight()) {
        Column(
            Modifier.fillMaxSize().verticalScroll(scrollState),
            verticalArrangement = Arrangement.spacedBy(13.dp),
        ) {
            upcoming?.let { UpcomingCard(it, now, onOpen) }
            FromLibraryCard(fromLibrary, zone, onOpen)
            CalendarCard(
                month = calendarMonth,
                counts = counts,
                selectedDate = selectedDate,
                onPrevious = { calendarMonth = calendarMonth.minusMonths(1) },
                onNext = { calendarMonth = calendarMonth.plusMonths(1) },
                onSelectDate = { date ->
                    calendarMonth = YearMonth.from(date)
                    onSelectDate(date)
                },
            )
            FormatFilters(formatFilters, onToggleFormat)
        }
        PageScrollbar(scrollState, Modifier.align(Alignment.CenterEnd))
    }
}

@Composable
private fun UpcomingCard(entry: AiringEntry, now: Long, onOpen: (Long) -> Unit) {
    val shape = RoundedCornerShape(22.dp)
    val tint = remember(entry.anime.color) { parseAnimeColor(entry.anime.color) }
    Box(
        Modifier.fillMaxWidth().height(178.dp).hoverScale(1.008f)
            .clip(shape)
            .background(AniLifeColors.Card)
            .border(1.dp, AniLifeColors.Border, shape)
            .clickable { onOpen(entry.anime.id) }
            .pointerHoverIcon(PointerIcon.Hand),
    ) {
        RemoteImage(
            url = entry.anime.banner ?: entry.anime.cover,
            contentDescription = null,
            modifier = Modifier.matchParentSize().alpha(0.90f),
            placeholderColor = tint,
        )
        Box(
            Modifier.matchParentSize().background(
                Brush.verticalGradient(
                    listOf(AniLifeColors.Background.copy(alpha = 0f), AniLifeColors.Background.copy(alpha = 0.55f),
                        AniLifeColors.Background.copy(alpha = 0.92f), AniLifeColors.Background),
                ),
            ),
        )
        Column(
            Modifier.fillMaxSize().padding(13.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                Modifier.background(AniLifeColors.Card.copy(alpha = 0.88f), CircleShape).padding(horizontal = 10.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Schedule, null, Modifier.size(14.dp), tint = AniLifeColors.Primary)
                Text(uiText(UiText.SCHEDULE_UP_NEXT), fontSize = 10.sp, fontWeight = FontWeight.Bold, color = AniLifeColors.Foreground)
            }
            Column {
                Text(
                    entry.anime.title,
                    color = AniLifeColors.Foreground,
                    fontSize = 17.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(uiText(UiText.PLAYER_EPISODE, entry.episode), color = AniLifeColors.MutedForeground, fontSize = 11.sp)
                Spacer(Modifier.height(8.dp))
                Text(
                    relativeAiring(entry.airingAt, now, LocalUiLanguage.current),
                    color = AniLifeColors.Primary,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
        }
    }
}

@Composable
private fun FromLibraryCard(entries: List<AiringEntry>, zone: ZoneId, onOpen: (Long) -> Unit) {
    SchedulePanel {
        Text(uiText(UiText.SCHEDULE_FROM_LISTS), color = AniLifeColors.Foreground, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        if (entries.isEmpty()) {
            Text(
                uiText(UiText.SCHEDULE_NO_UPCOMING),
                color = AniLifeColors.MutedForeground,
                fontSize = 11.sp,
                modifier = Modifier.padding(top = 8.dp),
            )
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 8.dp)) {
                entries.forEach { entry ->
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(7.dp))
                            .clickable { onOpen(entry.anime.id) }
                            .pointerHoverIcon(PointerIcon.Hand)
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        CoverArtwork(entry.anime, { onOpen(entry.anime.id) }, Modifier.width(34.dp).height(48.dp)) {
                            RemoteImage(entry.anime.cover, entry.anime.title, Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)),
                                placeholderColor = AniLifeColors.CardHover)
                        }
                        Column(Modifier.weight(1f)) {
                            Text(
                                entry.anime.title,
                                color = AniLifeColors.Foreground,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(uiText(UiText.PLAYER_EPISODE, entry.episode), color = AniLifeColors.MutedForeground, fontSize = 10.sp)
                        }
                        Text(
                            Instant.ofEpochSecond(entry.airingAt).atZone(zone)
                                .format(scheduleFormatter("EEE HH:mm", scheduleLocale(LocalUiLanguage.current))),
                            color = AniLifeColors.MutedForeground,
                            fontSize = 10.sp,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun CalendarCard(
    month: YearMonth,
    counts: Map<LocalDate, Int>,
    selectedDate: LocalDate,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onSelectDate: (LocalDate) -> Unit,
) {
    val locale = scheduleLocale(LocalUiLanguage.current)
    val first = month.atDay(1)
    val daysBeforeMonth = first.dayOfWeek.value % 7
    val dates = remember(month) {
        val rows = (daysBeforeMonth + month.lengthOfMonth() + 6) / 7
        List(rows * 7) { first.plusDays((it - daysBeforeMonth).toLong()) }
    }

    SchedulePanel {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onPrevious, modifier = Modifier.size(26.dp)) {
                Icon(Icons.Rounded.ChevronLeft, uiText(UiText.SCHEDULE_PREVIOUS_MONTH), tint = AniLifeColors.MutedForeground, modifier = Modifier.size(17.dp))
            }
            Text(
                month.format(scheduleFormatter("MMMM yyyy", locale)),
                Modifier.weight(1f),
                color = AniLifeColors.Foreground,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            )
            IconButton(onClick = onNext, modifier = Modifier.size(26.dp)) {
                Icon(Icons.Rounded.ChevronRight, uiText(UiText.SCHEDULE_NEXT_MONTH), tint = AniLifeColors.MutedForeground, modifier = Modifier.size(17.dp))
            }
        }
        Text(
            uiText(UiText.SCHEDULE_CALENDAR_HELP),
            color = AniLifeColors.MutedForeground,
            fontSize = 10.sp,
        )
        Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp)) {
            listOf(
                UiText.SCHEDULE_SUNDAY, UiText.SCHEDULE_MONDAY, UiText.SCHEDULE_TUESDAY,
                UiText.SCHEDULE_WEDNESDAY, UiText.SCHEDULE_THURSDAY, UiText.SCHEDULE_FRIDAY,
                UiText.SCHEDULE_SATURDAY,
            ).forEach { day ->
                Text(
                    uiText(day),
                    Modifier.weight(1f),
                    color = AniLifeColors.MutedForeground,
                    fontSize = 10.sp,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                )
            }
        }
        dates.chunked(7).forEach { week ->
            Row(Modifier.fillMaxWidth()) {
                week.forEach { date ->
                    val selected = date == selectedDate
                    val inMonth = YearMonth.from(date) == month
                    Column(
                        Modifier.weight(1f)
                            .height(36.dp)
                            .semantics { this.selected = selected }
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) AniLifeColors.Primary else AniLifeColors.Background.copy(alpha = 0f))
                            .clickable { onSelectDate(date) }
                            .pointerHoverIcon(PointerIcon.Hand),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(
                            date.dayOfMonth.toString(),
                            color = when {
                                selected -> AniLifeColors.PrimaryForeground
                                inMonth -> AniLifeColors.Foreground
                                else -> AniLifeColors.MutedForeground.copy(alpha = 0.45f)
                            },
                            fontSize = 11.sp,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                        )
                        val count = counts[date] ?: 0
                        if (count > 0) {
                            Text(
                                count.toString(),
                                color = if (selected) AniLifeColors.PrimaryForeground else AniLifeColors.MutedForeground,
                                fontSize = 8.sp,
                                lineHeight = 8.sp,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun FormatFilters(selected: Set<String>, onToggle: (String) -> Unit) {
    val formats = listOf("TV", "TV Short", "ONA", "Special", "Movie")
    SchedulePanel {
        Text(uiText(UiText.SCHEDULE_FILTERS), color = AniLifeColors.Foreground, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
        Row(
            Modifier.fillMaxWidth().padding(top = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            formats.take(3).forEach { format ->
                FormatChip(format, format in selected, onToggle)
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            formats.drop(3).forEach { format ->
                FormatChip(format, format in selected, onToggle)
            }
        }
    }
}

@Composable
private fun FormatChip(text: String, selected: Boolean, onToggle: (String) -> Unit) {
    val shape = RoundedCornerShape(100.dp)
    Text(
        scheduleFormatDisplay(text, LocalUiLanguage.current),
        Modifier.clip(shape)
            .background(if (selected) AniLifeColors.Primary else AniLifeColors.Background.copy(alpha = 0f))
            .border(1.dp, if (selected) AniLifeColors.Primary else AniLifeColors.Border, shape)
            .clickable { onToggle(text) }
            .pointerHoverIcon(PointerIcon.Hand)
            .padding(horizontal = 9.dp, vertical = 6.dp),
        color = if (selected) AniLifeColors.PrimaryForeground else AniLifeColors.Foreground,
        fontSize = 10.sp,
        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
        maxLines = 1,
    )
}

@Composable
private fun SchedulePanel(content: @Composable () -> Unit) {
    Column(
        Modifier.fillMaxWidth().liquidGlass(RoundedCornerShape(20.dp), alpha = 0.40f)
            .padding(12.dp),
        content = { content() },
    )
}

internal fun scheduleDateWindow(today: LocalDate): List<LocalDate> =
    (-2L..6L).map(today::plusDays)

internal fun scheduleRangeBounds(anchor: LocalDate, zone: ZoneId): Pair<Long, Long> {
    val dates = scheduleDateWindow(anchor)
    return dates.first().atStartOfDay(zone).toEpochSecond() to
        dates.last().plusDays(1).atStartOfDay(zone).toEpochSecond()
}

internal fun scheduleEntriesForArea(entries: List<AiringEntry>, caveMode: Boolean): List<AiringEntry> =
    entries.filter { it.anime.isAdult == caveMode }

internal fun filterScheduleEntries(
    entries: List<AiringEntry>,
    formatFilters: Set<String>,
    libraryIds: Set<Long>,
    onlyMyList: Boolean,
    malIds: Set<Long> = emptySet(),
): List<AiringEntry> = entries.filter { entry ->
    (!onlyMyList || entry.anime.id in libraryIds || entry.anime.malId in malIds) &&
        (formatFilters.isEmpty() || formatLabel(entry.anime.format) in formatFilters)
}

private fun airingDate(entry: AiringEntry, zone: ZoneId): LocalDate =
    Instant.ofEpochSecond(entry.airingAt).atZone(zone).toLocalDate()

internal data class ScheduleRefreshError(val key: UiText, val detail: String) {
    fun render(language: UiLanguage): String = String.format(Locale.ROOT, key.inLanguage(language), detail)
}

internal fun scheduleLocale(language: UiLanguage): Locale =
    if (language == UiLanguage.SIMPLIFIED_CHINESE) Locale.SIMPLIFIED_CHINESE else Locale.getDefault()

internal fun scheduleDateLabel(date: LocalDate, today: LocalDate, language: UiLanguage): String = when (date) {
    today -> UiText.SCHEDULE_TODAY.inLanguage(language)
    today.minusDays(1) -> UiText.SCHEDULE_YESTERDAY.inLanguage(language)
    today.plusDays(1) -> UiText.SCHEDULE_TOMORROW.inLanguage(language)
    else -> date.dayOfWeek.getDisplayName(TextStyle.SHORT, scheduleLocale(language))
}

internal fun scheduleFormatDisplay(format: String, language: UiLanguage): String = when (format) {
    "TV Short" -> UiText.SCHEDULE_TV_SHORT.inLanguage(language)
    "Special" -> UiText.SCHEDULE_SPECIAL.inLanguage(language)
    "Movie" -> UiText.SCHEDULE_MOVIE.inLanguage(language)
    else -> format
}

private fun formatLabel(format: String?): String? = when (format?.uppercase()) {
    "TV" -> "TV"
    "TV_SHORT" -> "TV Short"
    "ONA" -> "ONA"
    "SPECIAL" -> "Special"
    "MOVIE" -> "Movie"
    else -> format?.replace('_', ' ')?.lowercase()?.replaceFirstChar(Char::uppercase)
}

internal fun relativeAiring(airingAt: Long, now: Long, language: UiLanguage): String {
    val delta = airingAt - now
    val minutes = kotlin.math.abs(delta) / 60
    val value = when {
        minutes >= 1_440 -> String.format(Locale.ROOT, UiText.SCHEDULE_DURATION_DAYS.inLanguage(language), minutes / 1_440, minutes % 1_440 / 60)
        minutes >= 60 -> String.format(Locale.ROOT, UiText.SCHEDULE_DURATION_HOURS.inLanguage(language), minutes / 60, minutes % 60)
        else -> String.format(Locale.ROOT, UiText.SCHEDULE_DURATION_MINUTES.inLanguage(language), minutes.coerceAtLeast(1))
    }
    val key = if (delta >= 0) UiText.SCHEDULE_IN else UiText.SCHEDULE_AGO
    return String.format(Locale.ROOT, key.inLanguage(language), value)
}
