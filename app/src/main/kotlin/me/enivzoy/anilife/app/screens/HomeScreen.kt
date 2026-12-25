package me.enivzoy.anilife.app.screens

import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import me.enivzoy.anilife.app.data.AniListRepository
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.data.AniListListStatus
import me.enivzoy.anilife.app.data.ContinueEntry
import me.enivzoy.anilife.app.data.ContinueStore
import me.enivzoy.anilife.app.data.ContinueStoreInstance
import me.enivzoy.anilife.app.data.HomeEvent
import me.enivzoy.anilife.app.data.HomeSection
import me.enivzoy.anilife.app.data.LocalLibraryStore
import me.enivzoy.anilife.app.data.TrackingAccount
import me.enivzoy.anilife.app.data.isUpscaled
import me.enivzoy.anilife.app.ui.AniLifeColors
import me.enivzoy.anilife.app.ui.AnimePosterCard
import me.enivzoy.anilife.app.ui.adaptiveGlass
import me.enivzoy.anilife.app.ui.appEnter
import me.enivzoy.anilife.app.ui.appTween
import me.enivzoy.anilife.app.ui.ContinueCard
import me.enivzoy.anilife.app.ui.ErrorPanel
import me.enivzoy.anilife.app.ui.Hero
import me.enivzoy.anilife.app.ui.LoadState
import me.enivzoy.anilife.app.ui.PageScrollbar
import me.enivzoy.anilife.app.ui.PosterSkeleton
import me.enivzoy.anilife.app.ui.Shimmer
import me.enivzoy.anilife.app.ui.loadState
import me.enivzoy.anilife.app.ui.UiText
import me.enivzoy.anilife.app.ui.homeSectionKey
import me.enivzoy.anilife.app.ui.uiText
import me.enivzoy.anilife.core.model.AnimeCard
import me.enivzoy.anilife.core.model.AnimeDetail
import me.enivzoy.anilife.core.model.Home
import me.enivzoy.anilife.core.model.HomeCategory
import me.enivzoy.anilife.app.data.EventRow
import me.enivzoy.anilife.app.data.HomeEventService
import me.enivzoy.anilife.app.ui.HomeCarousel
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

private val eventLogger = KotlinLogging.logger {}

@Composable
fun HomeScreen(
    repository: AniListRepository,
    settings: AppSettings,
    onSettingsChange: ((AppSettings) -> AppSettings) -> Unit,
    onOpen: (Long) -> Unit,
    onContinue: (ContinueEntry) -> Unit = { entry -> onOpen(entry.anime.id) },
    onContentReady: () -> Unit = {},
    caveMode: Boolean = false,
    continueStore: ContinueStore = ContinueStoreInstance,
    caveLibrary: LocalLibraryStore? = null,
) {
    var attempt by remember(repository, settings.strictFilter, caveMode) { mutableStateOf(0) }
    var state by remember(repository, settings.strictFilter, caveMode) {
        mutableStateOf<LoadState<Home>>(LoadState.Loading)
    }

    LaunchedEffect(repository, attempt, settings.strictFilter, caveMode) {
        repository.setContentFilter(disco = caveMode, strict = settings.strictFilter)
        if (attempt == 0) {
            repository.loadCachedHome()?.let { state = LoadState.Ready(it) }
        } else {
            state = LoadState.Loading
        }
        when (val result = loadState { repository.home(force = true) }) {
            is LoadState.Ready -> state = result
            is LoadState.Failed -> if (state !is LoadState.Ready) state = result
            LoadState.Loading -> Unit
        }
    }

    LaunchedEffect(state) {
        if (state is LoadState.Ready || state is LoadState.Failed) onContentReady()
    }

    when (val current = state) {
        LoadState.Loading -> HomeSkeleton()
        is LoadState.Failed -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            ErrorPanel(message = current.message, onRetry = { attempt++ })
        }
        is LoadState.Ready -> HomeContent(current.value, repository, settings, onSettingsChange, onOpen, onContinue, caveMode, continueStore, caveLibrary)
    }
}

@Composable
private fun rememberEventRow(
    repository: AniListRepository,
    caveMode: Boolean,
    strict: Boolean,
    titleLanguage: String,
): EventRow? {
    var row by remember(caveMode, strict, titleLanguage) { mutableStateOf<EventRow?>(null) }
    LaunchedEffect(repository, caveMode, strict, titleLanguage) {
        if (caveMode) return@LaunchedEffect
        val service = HomeEventService(
            countryCards = repository::eventCountryCards,
            idCards = repository::eventCardsByIds,
        )
        coroutineScope {
            val refresh = Channel<Unit>(Channel.CONFLATED)
            var events = emptyList<HomeEvent>()
            var selected: HomeEvent? = null
            var backoffMs = 0L
            var retryJob: Job? = null
            fun scheduleRetry() {
                retryJob?.cancel()
                backoffMs = if (backoffMs == 0L) 30_000L else (backoffMs * 2).coerceAtMost(15 * 60_000L)
                retryJob = launch {
                    delay(backoffMs)
                    refresh.trySend(Unit)
                }
            }
            fun activeNow() = events.firstOrNull { it.active(LocalDate.now()) }
            refresh.trySend(Unit)
            launch {
                while (true) {
                    delay(60_000)
                    val now = LocalDate.now()
                    if (row?.event?.active(now) != true) row = null
                    val active = activeNow()
                    if (active != selected) {
                        selected = active
                        refresh.trySend(Unit)
                    }
                }
            }
            launch {
                while (true) {
                    delay(15 * 60_000L)
                    refresh.trySend(Unit)
                }
            }
            for (ignored in refresh) {
                retryJob?.cancel()
                retryJob = null
                try {
                    val index = withContext(Dispatchers.Default) { service.index() }
                    val active = index.firstOrNull { it.active(LocalDate.now()) }
                    val result = if (active == null) null else withContext(Dispatchers.Default) { service.row(active, strict) }
                    events = index
                    selected = active
                    row = result?.takeIf { it.event.active(LocalDate.now()) && index.firstOrNull { event -> event.active(LocalDate.now()) } == it.event }
                    backoffMs = 0
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    eventLogger.warn(failure) { "Event home refresh failed; keeping the last good row and retrying." }
                    val now = LocalDate.now()
                    if (row?.event?.active(now) != true) row = null
                    scheduleRetry()
                }
            }
        }
    }
    return if (caveMode) null else row
}

@Composable
private fun HomeContent(
    home: Home,
    repository: AniListRepository,
    settings: AppSettings,
    onSettingsChange: ((AppSettings) -> AppSettings) -> Unit,
    onOpen: (Long) -> Unit,
    onContinue: (ContinueEntry) -> Unit,
    caveMode: Boolean,
    continueStore: ContinueStore,
    caveLibrary: LocalLibraryStore?,
) {
    val eventRow = rememberEventRow(repository, caveMode, settings.strictFilter, settings.titleLanguage)
    val storedEntries by continueStore.entries.collectAsState()
    val continueEntries = remember(storedEntries, caveMode, settings.strictFilter, settings.caveIncognito) {
        if (caveMode && settings.caveIncognito) emptyList() else storedEntries.filter {
            it.anime.isAdult == caveMode &&
                (caveMode || !settings.strictFilter || it.anime.genres.none { genre -> genre.equals("Ecchi", ignoreCase = true) })
        }
    }
    val storedLibraryEntries by (caveLibrary?.entries ?: repository.library.entries).collectAsState()
    val libraryEntries = remember(storedLibraryEntries, caveMode, settings.strictFilter) {
        storedLibraryEntries.filter {
            it.isAdult == caveMode &&
                (caveMode || !settings.strictFilter || it.genres.none { genre -> genre.equals("Ecchi", ignoreCase = true) })
        }
    }
    val localEpisodes by repository.localEpisodes.collectAsState()
    val upscaledIds = remember(localEpisodes, caveMode) {
        if (caveMode) emptySet() else localEpisodes.filter { it.isUpscaled() }.mapTo(mutableSetOf()) { it.anime.id }
    }
    val aniListEntries by TrackingAccount.entries.collectAsState()
    LaunchedEffect(aniListEntries, caveMode) {
        if (!caveMode) aniListEntries.filter { it.status == AniListListStatus.CURRENT && !it.anime.isAdult }.forEach { entry ->
            continueStore.upsertFromAniList(entry.anime, entry.progress)
        }
    }
    val featured = remember(home) {
        home.trending.filter { !it.banner.isNullOrBlank() }
            .ifEmpty { home.trending }
            .take(6)
    }
    val spotlightItems = remember(home) { home.trending.ifEmpty { home.newest } }
    var heroAnime by remember { mutableStateOf<AnimeCard?>(spotlightItems.firstOrNull() ?: featured.firstOrNull()) }

    var heroDetail by remember(heroAnime?.id) { mutableStateOf<AnimeDetail?>(null) }
    LaunchedEffect(heroAnime?.id) {
        val anime = heroAnime ?: return@LaunchedEffect
        val result = loadState { repository.detail(anime.id) }
        if (result is LoadState.Ready) heroDetail = result.value
    }

    val becauseSeed = libraryEntries.firstOrNull()
    var becauseItems by remember(becauseSeed?.id, caveMode) { mutableStateOf<List<AnimeCard>>(emptyList()) }
    LaunchedEffect(becauseSeed?.id, caveMode) {
        val seed = becauseSeed ?: return@LaunchedEffect
        val result = loadState { repository.detail(seed.id) }
        if (result is LoadState.Ready) {
            becauseItems = result.value.recommendations.asSequence().filter { it.isAdult == caveMode }.take(12).toList()
        }
    }

    val listState = rememberLazyListState()
    // Hoisted out of the lazy item so the event row keeps its scroll position when it leaves the viewport.
    val eventListState = rememberLazyListState()
    val drag = rememberHomeDragState(listState)
    var showArrangementDialog by remember { mutableStateOf(false) }

    Box(Modifier.fillMaxSize().clipToBounds()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize().homeReorderInput(drag) { from, to ->
                if (from != to) onSettingsChange { it.copy(homeSectionOrder = moveHomeSection(it.homeSectionOrder, from, to)) }
            },
            contentPadding = PaddingValues(bottom = 48.dp),
        ) {
            if (!caveMode && eventRow != null) {
                item(key = "automatic-event") {
                    HomeCarousel(eventRow.event.title, eventRow.cards, { it.id }, eventListState,
                        infinite = settings.expInfiniteHome, page = 1, availablePages = 1, onPage = {}, showHandle = false) { anime ->
                        AnimePosterCard(anime = anime, onClick = { onOpen(anime.id) }, upscaled = anime.id in upscaledIds)
                    }
                    Spacer(Modifier.height(38.dp))
                }
            }
            val heroItems = heroAnime?.let { listOf(it) } ?: featured.take(1)
            if (heroItems.isNotEmpty()) {
                item(key = "featured") {
                    Hero(
                        items = heroItems,
                        loading = false,
                        onOpen = onOpen,
                        synopsis = heroDetail?.description?.replace(remember { Regex("<[^>]*>") }, "")?.trim(),
                    )
                    Spacer(Modifier.height(16.dp))
                }
            }

            settings.homeSectionOrder.forEach { section ->
                if (section in settings.hiddenHomeSections) return@forEach
                when (section) {
                    HomeSection.CONTINUE_WATCHING -> if (continueEntries.isNotEmpty()) {
                        item(key = section.name) {
                            LocalHomeRow(uiText(homeSectionKey(section)), continueEntries, { "${it.anime.id}-${it.updatedAt}" }, settings.expInfiniteHome, section, drag) { entry ->
                                ContinueCard(
                                    entry = entry,
                                    onResume = { e -> onContinue(e) },
                                    onDetails = onOpen,
                                    onRemove = { id -> continueStore.remove(id) },
                                    upscaled = entry.anime.id in upscaledIds,
                                )
                            }
                            Spacer(Modifier.height(38.dp))
                        }
                    }

                    HomeSection.BECAUSE_YOU_WATCHED -> if (becauseSeed != null && becauseItems.isNotEmpty()) {
                        item(key = section.name) {
                            HomeCategoryRow(
                                title = uiText(UiText.BECAUSE_YOU_WATCHED_TITLE, becauseSeed.title), initial = becauseItems,
                                category = HomeCategory.RECOMMENDED, repository = repository,
                                infinite = settings.expInfiniteHome, upscaledIds = upscaledIds,
                                onOpen = onOpen, section = section, drag = drag, seedId = becauseSeed.id,
                            )
                            Spacer(Modifier.height(38.dp))
                        }
                    }

                    HomeSection.NEW_EPISODES -> addHomeRow(section, HomeCategory.NEWEST, home.newest, repository, settings.expInfiniteHome, onOpen, upscaledIds, drag)
                    HomeSection.TRENDING_NOW -> addHomeRow(section, HomeCategory.TRENDING, spotlightItems, repository, settings.expInfiniteHome, onOpen, upscaledIds, drag) { heroAnime = it }
                    HomeSection.THIS_SEASON -> addHomeRow(section, HomeCategory.SEASONAL, home.seasonal, repository, settings.expInfiniteHome, onOpen, upscaledIds, drag)
                    HomeSection.ALL_TIME_POPULAR -> addHomeRow(section, HomeCategory.POPULAR, home.popular, repository, settings.expInfiniteHome, onOpen, upscaledIds, drag)
                    HomeSection.TOP_RATED -> addHomeRow(section, HomeCategory.TOP_RATED, home.topRated, repository, settings.expInfiniteHome, onOpen, upscaledIds, drag)
                    HomeSection.MOVIES -> addHomeRow(section, HomeCategory.MOVIES, home.movies, repository, settings.expInfiniteHome, onOpen, upscaledIds, drag)
                    HomeSection.COMING_SOON -> addHomeRow(section, HomeCategory.UPCOMING, home.upcoming, repository, settings.expInfiniteHome, onOpen, upscaledIds, drag)
                    HomeSection.MY_LIBRARY -> if (libraryEntries.isNotEmpty()) {
                        item(key = section.name) {
                            LocalHomeRow(uiText(homeSectionKey(section)), libraryEntries, { it.id }, settings.expInfiniteHome, section, drag) { anime ->
                                AnimePosterCard(anime = anime, onClick = { onOpen(anime.id) }, upscaled = anime.id in upscaledIds)
                            }
                            Spacer(Modifier.height(38.dp))
                        }
                    }
                }
            }

            item(key = "footer") {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.Center,
                ) {
                    OutlinedButton(onClick = { showArrangementDialog = true }) {
                        Icon(
                            Icons.Rounded.DragHandle,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(uiText(UiText.ARRANGE_HOME), fontSize = 13.sp)
                    }
                }
            }
        }
        PageScrollbar(rememberScrollbarAdapter(listState), Modifier.align(Alignment.CenterEnd))
        if (!caveMode) SpotifyShortcut(reader = false, modifier = Modifier.align(Alignment.TopEnd).padding(20.dp))
        val source = drag.source
        val target = drag.target
        if (source != null && target != null && source != target) {
            val targetItem = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == target.name }
            val sourceIndex = settings.homeSectionOrder.indexOf(source)
            val targetIndex = settings.homeSectionOrder.indexOf(target)
            if (targetItem != null && sourceIndex >= 0 && targetIndex >= 0) {
                val lineY = homeInsertionOffset(sourceIndex, targetIndex, targetItem.offset, targetItem.size)
                val lineColor = AniLifeColors.Primary
                Canvas(Modifier.fillMaxSize()) {
                    drawLine(lineColor.copy(alpha = 0.75f), Offset(32.dp.toPx(), lineY), Offset(size.width - 32.dp.toPx(), lineY), strokeWidth = 2.dp.toPx())
                }
            }
        }
        drag.preview?.let { image ->
            Image(
                bitmap = image,
                contentDescription = null,
                modifier = Modifier.graphicsLayer {
                    translationY = drag.pointerY - drag.listBounds.top - drag.grabOffset
                    alpha = 0.88f
                }.shadow(14.dp, RoundedCornerShape(14.dp)).clip(RoundedCornerShape(14.dp))
                    .background(AniLifeColors.Card),
            )
        }
    }

    if (showArrangementDialog) {
        HomeArrangementDialog(
            order = settings.homeSectionOrder,
            hiddenSections = settings.hiddenHomeSections,
            onDismiss = { showArrangementDialog = false },
            onApply = { order, hidden ->
                onSettingsChange {
                    it.copy(homeSectionOrder = order, hiddenHomeSections = hidden)
                }
                showArrangementDialog = false
            },
        )
    }
}

private fun androidx.compose.foundation.lazy.LazyListScope.addHomeRow(
    section: HomeSection,
    category: HomeCategory,
    items: List<AnimeCard>,
    repository: AniListRepository,
    infinite: Boolean,
    onOpen: (Long) -> Unit,
    upscaledIds: Set<Long>,
    drag: HomeDragState,
    onVisible: (AnimeCard) -> Unit = {},
) {
    item(key = section.name) {
        HomeCategoryRow(uiText(homeSectionKey(section)), items, category, repository, infinite, upscaledIds, onOpen, section, drag, onVisible)
        Spacer(Modifier.height(38.dp))
    }
}

@Composable
private fun HomeArrangementDialog(
    order: List<HomeSection>,
    hiddenSections: Set<HomeSection>,
    onDismiss: () -> Unit,
    onApply: (List<HomeSection>, Set<HomeSection>) -> Unit,
) {
    var draftOrder by remember(order) { mutableStateOf(HomeSection.normalizeOrder(order)) }
    var hidden by remember(hiddenSections) { mutableStateOf(hiddenSections) }
    val defaultOrder = HomeSection.defaultOrder
    val shape = RoundedCornerShape(18.dp)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            Modifier.fillMaxSize().padding(24.dp),
            contentAlignment = Alignment.Center,
        ) {
            Column(
                Modifier.widthIn(max = 420.dp)
                    .fillMaxWidth()
                    .clip(shape)
                    .background(AniLifeColors.Card)
                    .adaptiveGlass(shape = shape)
                    .appEnter()
                    .border(1.dp, AniLifeColors.Border, shape)
                    .padding(18.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        uiText(UiText.ARRANGE_HOME),
                        Modifier.weight(1f),
                        color = AniLifeColors.Foreground,
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                    )
                    IconButton(onClick = onDismiss, modifier = Modifier.size(30.dp)) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = uiText(UiText.CLOSE),
                            tint = AniLifeColors.MutedForeground,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
                Text(
                    uiText(UiText.EMPTY_ROWS),
                    color = AniLifeColors.MutedForeground,
                    fontSize = 12.sp,
                    modifier = Modifier.padding(bottom = 10.dp),
                )

                val sectionScrollState = rememberScrollState()
                Box(Modifier.fillMaxWidth().heightIn(max = 460.dp)) {
                Column(
                    Modifier.fillMaxSize()
                        .verticalScroll(sectionScrollState),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    draftOrder.forEachIndexed { index, section ->
                        Row(
                            Modifier.fillMaxWidth().height(36.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                uiText(homeSectionKey(section)),
                                Modifier.weight(1f),
                                color = AniLifeColors.Foreground,
                                fontSize = 13.sp,
                                maxLines = 1,
                            )
                            IconButton(
                                enabled = index > 0,
                                onClick = {
                                    draftOrder = draftOrder.toMutableList().apply {
                                        add(index - 1, removeAt(index))
                                    }
                                },
                                modifier = Modifier.size(30.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.ArrowUpward,
                                    contentDescription = uiText(UiText.MOVE_UP, uiText(homeSectionKey(section))),
                                    tint = if (index > 0) AniLifeColors.Foreground else AniLifeColors.MutedForeground.copy(alpha = 0.4f),
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            IconButton(
                                enabled = index < draftOrder.lastIndex,
                                onClick = {
                                    draftOrder = draftOrder.toMutableList().apply {
                                        add(index + 1, removeAt(index))
                                    }
                                },
                                modifier = Modifier.size(30.dp),
                            ) {
                                Icon(
                                    Icons.Rounded.ArrowDownward,
                                    contentDescription = uiText(UiText.MOVE_DOWN, uiText(homeSectionKey(section))),
                                    tint = if (index < draftOrder.lastIndex) AniLifeColors.Foreground else AniLifeColors.MutedForeground.copy(alpha = 0.4f),
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                            HomeSectionSwitch(section !in hidden) {
                                hidden = if (section in hidden) hidden - section else hidden + section
                            }
                        }
                    }
                }
                PageScrollbar(sectionScrollState, Modifier.align(Alignment.CenterEnd))
                }

                Spacer(Modifier.height(10.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(AniLifeColors.Border))
                Row(
                    Modifier.fillMaxWidth().padding(top = 10.dp),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = {
                            draftOrder = defaultOrder
                            hidden = emptySet()
                        },
                    ) {
                        Text(uiText(UiText.RESET), color = AniLifeColors.Foreground)
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(onClick = { onApply(draftOrder, hidden) }) {
                        Text(uiText(UiText.DONE))
                    }
                }
            }
        }
    }
}

@Composable
private fun HomeSectionSwitch(checked: Boolean, onCheckedChange: () -> Unit) {
    val knobOffset by animateDpAsState(if (checked) 16.dp else 2.dp, appTween(220), label = "home-section-switch")
    Box(
        Modifier.size(width = 34.dp, height = 20.dp)
            .clip(CircleShape)
            .background(if (checked) AniLifeColors.Primary else AniLifeColors.Muted)
            .toggleable(checked, role = Role.Switch) { onCheckedChange() },
        contentAlignment = Alignment.CenterStart,
    ) {
        Box(
            Modifier.padding(start = knobOffset)
                .size(16.dp)
                .clip(CircleShape)
                .background(if (checked) AniLifeColors.PrimaryForeground else AniLifeColors.Foreground),
        )
    }
}

@Composable
private fun HomeSkeleton() {
    val listState = rememberLazyListState()
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 48.dp),
        ) {
            item {
                Shimmer(
                    modifier = Modifier.fillMaxWidth().height(240.dp),
                    shape = RoundedCornerShape(0.dp),
                )
            }
            item { Spacer(Modifier.height(36.dp)) }
            items(3, key = { it }) { SkeletonShelf() }
        }
        PageScrollbar(rememberScrollbarAdapter(listState), Modifier.align(Alignment.CenterEnd))
    }
}

@Composable
private fun SkeletonShelf() {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 32.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Shimmer(
                modifier = Modifier.width(150.dp).height(18.dp),
                shape = RoundedCornerShape(4.dp),
            )
            Spacer(Modifier.weight(1f))
            Shimmer(Modifier.width(60.dp).height(22.dp), CircleShape)
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 32.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            items(8, key = { it }) { PosterSkeleton() }
        }
        Spacer(Modifier.height(26.dp))
    }
}
