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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.key
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.enivzoy.anilife.app.data.AniListRepository
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.ui.AniLifeColors
import me.enivzoy.anilife.app.ui.glassSurface
import me.enivzoy.anilife.app.ui.isGlassTheme
import me.enivzoy.anilife.app.ui.isLiquidGlass
import me.enivzoy.anilife.app.data.ContinueEntry
import me.enivzoy.anilife.app.data.ContinueStore
import me.enivzoy.anilife.app.data.LocalLibraryStore
import me.enivzoy.anilife.app.data.TrackingAccount
import me.enivzoy.anilife.app.ui.UiLanguage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import me.enivzoy.anilife.app.ui.EmptyPanel
import me.enivzoy.anilife.app.ui.ErrorPanel
import me.enivzoy.anilife.app.ui.LoadState
import me.enivzoy.anilife.app.ui.PageScrollbar
import me.enivzoy.anilife.app.ui.PosterSkeleton
import me.enivzoy.anilife.app.ui.loadState
import me.enivzoy.anilife.app.ui.UiText
import me.enivzoy.anilife.app.ui.LocalUiLanguage
import me.enivzoy.anilife.app.ui.uiText
import me.enivzoy.anilife.core.model.AnimeCard
import me.enivzoy.anilife.core.model.BrowseCriteria
import me.enivzoy.anilife.core.model.SearchPage
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

internal fun appendSearchPage(current: SearchPage, incoming: SearchPage): SearchPage =
    current.copy(
        results = (current.results + incoming.results).distinctBy { it.id },
        hasNext = incoming.hasNext,
    )

internal data class SearchCursor(val query: String, val filters: BrowseCriteria, val page: Int = 1) {
    fun next(input: String, criteria: BrowseCriteria): SearchCursor? =
        if (input.trim() == query && filters == criteria) copy(page = page + 1) else null
}

class BrowseSession {
    internal var query by mutableStateOf("")
    internal var filters by mutableStateOf(BrowseFilters())
    internal var cursor by mutableStateOf<SearchCursor?>(null)
    internal var displayed by mutableStateOf<SearchCursor?>(null)
    internal var results by mutableStateOf<LoadState<SearchPage>>(LoadState.Loading)
    internal var privatePresets by mutableStateOf(emptyMap<String, BrowseFilters>())
}

@Composable
fun BrowseScreen(
    repository: AniListRepository,
    onOpen: (Long) -> Unit,
    settings: AppSettings,
    session: BrowseSession,
    continueStore: ContinueStore,
    caveLibrary: LocalLibraryStore?,
    onPlay: (ContinueEntry) -> Unit,
    onSettingsChange: ((AppSettings) -> AppSettings) -> Unit,
) {
    val cave = caveLibrary != null
    val store = caveLibrary ?: repository.library
    val saved by store.entries.collectAsState()
    val history by continueStore.entries.collectAsState()
    val identity by TrackingAccount.identity.collectAsState()
    val tracking by TrackingAccount.entries.collectAsState()
    val account = identity.takeUnless { cave }
    val linked = account != null
    val library = remember(
        saved, history, tracking, linked, cave, settings.caveIncognito, settings.strictFilter,
        settings.historySuggestions, settings.aniListSubmitPercent,
    ) {
        val visibleHistory = if (cave && settings.caveIncognito) emptyList() else history.filter {
            it.anime.isAdult == cave && (cave || !settings.strictFilter || it.anime.genres.none { g -> g.equals("Ecchi", true) })
        }
        BrowseLibrary(
            local = if (linked) emptyList() else saved,
            tracking = if (linked) tracking else emptyList(),
            history = visibleHistory,
            suggestions = settings.historySuggestions,
            watchedPercent = settings.aniListSubmitPercent,
        )
    }
    val presets = remember(settings.browsePresets) { decodeBrowsePresets(settings.browsePresets) }
    BrowseContent(
        onOpen = onOpen, settings = settings, session = session, library = library,
        onPlay = { onPlay(library.playback(it)) },
        onAdd = { card ->
            if (linked) {
                check(TrackingAccount.identity.value == account)
                TrackingAccount.addToList(card)
            } else {
                withContext(Dispatchers.IO) { store.addNew(listOf(card)) }
            }
        },
        presets = if (cave) session.privatePresets else presets,
        onPresets = { updated ->
            if (cave) session.privatePresets = updated
            else onSettingsChange { it.copy(browsePresets = encodeBrowsePresets(updated)) }
        },
        onView = { view -> onSettingsChange { it.copy(browseView = view) } },
        loadTags = { repository.browseTags(settings.spoilerProtection) },
        search = repository::browse,
    )
}

@Composable
internal fun BrowseContent(
    onOpen: (Long) -> Unit,
    settings: AppSettings,
    debounceMillis: Long = if (settings.expDebouncedSearch) 350L else 300L,
    session: BrowseSession = remember { BrowseSession() },
    library: BrowseLibrary = remember { BrowseLibrary() },
    onPlay: (AnimeCard) -> Unit = { onOpen(it.id) },
    onAdd: (suspend (AnimeCard) -> Unit)? = null,
    presets: Map<String, BrowseFilters> = emptyMap(),
    onPresets: (Map<String, BrowseFilters>) -> Unit = {},
    onView: (String) -> Unit = {},
    loadTags: suspend () -> List<String> = { emptyList() },
    search: suspend (String, BrowseCriteria, Int) -> SearchPage,
) {
    var query by session::query
    var filters by session::filters
    val favourite = library.forYou(filters.criteria)
    val criteria = if (favourite == null) filters.criteria else filters.criteria.copy(include = setOf(favourite))
    var showFilters by remember { mutableStateOf(false) }
    var pending by remember { mutableStateOf(emptySet<Long>()) }
    var addFailed by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var state by session::results
    var cursor by session::cursor
    var displayedSearch by session::displayed
    var loadingMore by remember { mutableStateOf(false) }
    var loadMoreError by remember { mutableStateOf<String?>(null) }
    var asyncRefreshing by remember { mutableStateOf(false) }
    var asyncRefreshError by remember { mutableStateOf<String?>(null) }
    var searchGeneration by remember { mutableIntStateOf(0) }
    var loadMoreJob by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()

    var firstVisit by remember { mutableStateOf(true) }
    LaunchedEffect(query, criteria, reload, me.enivzoy.anilife.app.ui.LocalCoverRefresh.current) {
        val cached = firstVisit && cursor?.next(query, criteria) != null && state is LoadState.Ready
        firstVisit = false
        if (cached) return@LaunchedEffect
        val generation = ++searchGeneration
        // Old cards can remain visible during debounce or a failed refresh. Never page them
        // with the new query until its first page has actually arrived.
        cursor = null
        val first = SearchCursor(query.trim(), criteria)
        loadMoreJob?.cancel()
        loadMoreJob = null
        loadingMore = false
        loadMoreError = null
        asyncRefreshError = null
        // Debounce typing, but apply committed filter changes immediately.
        if (first.query.isNotEmpty() && first.query != displayedSearch?.query) delay(debounceMillis)
        if (generation != searchGeneration) return@LaunchedEffect
        val previous = (state as? LoadState.Ready)?.value
        if (!settings.expAsyncFetching || previous == null) {
            state = LoadState.Loading
            asyncRefreshing = false
        } else {
            asyncRefreshing = true
        }
        val result = loadState { search(first.query, first.filters, first.page) }
        if (generation != searchGeneration) return@LaunchedEffect
        asyncRefreshing = false
        if (settings.expAsyncFetching && result is LoadState.Failed && previous != null) {
            state = LoadState.Ready(previous)
            asyncRefreshError = result.message
        } else {
            asyncRefreshError = null
            state = result
            if (result is LoadState.Ready) {
                displayedSearch = first
                cursor = first
            }
        }
    }

    fun loadMore() {
        if (!settings.expPagination || loadingMore || asyncRefreshing) return
        val current = state as? LoadState.Ready ?: return
        if (!current.value.hasNext) return
        val generation = searchGeneration
        val next = cursor?.next(query, criteria) ?: return
        loadingMore = true
        loadMoreError = null
        loadMoreJob = scope.launch {
            try {
                val result = loadState { search(next.query, next.filters, next.page) }
                if (generation != searchGeneration || next.query != query.trim() || next.filters != criteria) return@launch
                when (result) {
                    is LoadState.Ready -> {
                        val shown = (state as? LoadState.Ready)?.value
                        if (shown != null) {
                            state = LoadState.Ready(appendSearchPage(shown, result.value))
                            cursor = next
                            loadMoreError = null
                        }
                    }
                    is LoadState.Failed -> loadMoreError = result.message
                    LoadState.Loading -> Unit
                }
            } finally {
                if (generation == searchGeneration) {
                    loadingMore = false
                }
            }
        }
    }

    val language = LocalUiLanguage.current
    val rawPage = (state as? LoadState.Ready)?.value
    val visiblePage = remember(rawPage, library, filters) {
        rawPage?.copy(results = rawPage.results.filter { library.visible(it, filters) })
    }
    val currentResults = cursor?.next(query, criteria) != null
    if (showFilters) {
        BrowseFiltersDialog(
            initial = filters, presets = presets,
            loadTags = loadTags,
            onSave = { name, value -> onPresets(presets + (name to value)) },
            onDelete = { onPresets(presets - it) },
            onApply = { filters = it; showFilters = false },
            onDismiss = { showFilters = false },
        )
    }
    LaunchedEffect(addFailed) {
        if (addFailed) {
            delay(4500)
            addFailed = false
        }
    }

    Column(Modifier.fillMaxSize()) {
        BrowseToolbar(
            filters = filters,
            onChange = { filters = it },
            onFilters = { showFilters = true },
            query = query, onQuery = { query = it },
            view = settings.browseView, onView = onView,
            favourite = favourite,
            count = visiblePage?.results?.size,
            refreshing = asyncRefreshing,
            canPick = currentResults && !visiblePage?.results.isNullOrEmpty(),
            onPick = { visiblePage?.results?.randomOrNull()?.let { onOpen(it.id) } },
        )
        if (addFailed) {
            Text(
                if (language == UiLanguage.ENGLISH) "Couldn’t add this title. Check your library and try again."
                else "无法添加此作品。请检查收藏库后重试。",
                color = AniLifeColors.Destructive, modifier = Modifier.padding(horizontal = 32.dp, vertical = 6.dp),
            )
        }
        asyncRefreshError?.let { message ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 32.dp, end = 32.dp, bottom = 12.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(AniLifeColors.Destructive.copy(alpha = 0.12f))
                    .border(1.dp, AniLifeColors.Destructive.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    message,
                    color = AniLifeColors.Destructive,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                TextButton(onClick = { reload++ }) {
                    Text(uiText(UiText.ERROR_TRY_AGAIN), color = AniLifeColors.Foreground, fontSize = 12.sp)
                }
            }
        }

        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (val current = state) {
                LoadState.Loading -> BrowseSkeleton(useKeys = settings.expHardwareScrolling)
                is LoadState.Failed -> Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.Center) {
                    ErrorPanel(current.message, onRetry = { reload++ })
                }
                is LoadState.Ready -> {
                    // Local filtering can empty a page even when more results exist.
                    val page = visiblePage ?: return@Box
                    val canPage = settings.expPagination && page.hasNext && currentResults
                    if (page.results.isEmpty() && !canPage) {
                        Box(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), contentAlignment = Alignment.Center) {
                            EmptyPanel(
                                icon = Icons.Rounded.SearchOff,
                                title = uiText(UiText.NO_TITLES),
                                message = uiText(UiText.TRY_SEARCH),
                            )
                        }
                    } else {
                        // Preserve scroll during a refresh. Reset when another query or genre
                        // actually replaces the visible grid, never on page append.
                        key(displayedSearch) {
                            ResultsGrid(
                                page = page,
                                view = settings.browseView,
                                library = library,
                                onOpen = onOpen,
                                onPlay = onPlay,
                                pending = pending,
                                onAdd = if (onAdd == null) null else ({ card ->
                                    if (card.id !in pending) {
                                        pending = pending + card.id
                                        scope.launch {
                                            try {
                                                onAdd(card)
                                            } catch (cancelled: CancellationException) {
                                                throw cancelled
                                            } catch (_: Exception) {
                                                addFailed = true
                                            } finally {
                                                pending = pending - card.id
                                            }
                                        }
                                    }
                                }),
                                onLoadMore = if (canPage) ::loadMore else null,
                                loadingMore = loadingMore,
                                loadMoreError = loadMoreError,
                                useKeys = settings.expHardwareScrolling,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ResultsGrid(
    page: SearchPage,
    view: String,
    library: BrowseLibrary,
    onOpen: (Long) -> Unit,
    onPlay: (AnimeCard) -> Unit,
    onAdd: ((AnimeCard) -> Unit)?,
    pending: Set<Long>,
    onLoadMore: (() -> Unit)?,
    loadingMore: Boolean,
    loadMoreError: String?,
    useKeys: Boolean,
) {
    val gridState = rememberLazyGridState()
    val canLoadMore by rememberUpdatedState(onLoadMore != null)
    val loadMore by rememberUpdatedState(onLoadMore)
    val itemCount by rememberUpdatedState(page.results.size)
    val hasNext by rememberUpdatedState(page.hasNext)
    val hasError by rememberUpdatedState(loadMoreError != null)

    LaunchedEffect(gridState) {
        snapshotFlow { if (canLoadMore) gridState.layoutInfo.visibleItemsInfo.lastOrNull()?.index else null }
            .distinctUntilChanged()
            .collect { last ->
                if (last != null && hasNext && !hasError && last >= itemCount - 5) loadMore?.invoke()
            }
    }

    val compact = view == "LIST"
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val width = when (view) {
            "SMALL" -> 136.dp
            "LARGE" -> 212.dp
            else -> if (maxHeight < 360.dp) 136.dp else 168.dp
        }
        LazyVerticalGrid(
            columns = if (compact) GridCells.Fixed(1) else GridCells.Adaptive(minSize = width),
            state = gridState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 32.dp, end = 32.dp, top = 4.dp, bottom = 40.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalArrangement = Arrangement.spacedBy(if (compact) 10.dp else 26.dp),
        ) {
            items(
                items = page.results,
                key = if (useKeys) ({ anime -> anime.id }) else null,
                contentType = { if (compact) "list" else "poster" },
            ) { anime ->
                val mark = library.mark(anime)
                BrowsePoster(
                    anime, compact, mark.status, mark.progress,
                    onOpen = { onOpen(anime.id) }, onPlay = { onPlay(anime) },
                    onAdd = if (mark.listed || onAdd == null || anime.id in pending) null else ({ onAdd(anime) }),
                )
            }
            if (onLoadMore != null) {
                item(key = "page-loader", span = { GridItemSpan(maxLineSpan) }) {
                    Box(Modifier.fillMaxWidth().padding(vertical = 12.dp), contentAlignment = Alignment.Center) {
                        when {
                            loadingMore -> CircularProgressIndicator(
                                modifier = Modifier.size(26.dp),
                                color = AniLifeColors.Primary,
                                strokeWidth = 2.dp,
                            )
                            loadMoreError != null -> Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Text(loadMoreError, Modifier.weight(1f, fill = false), color = AniLifeColors.MutedForeground, fontSize = 12.sp)
                                TextButton(onClick = { onLoadMore() }) {
                                    Text(uiText(UiText.ERROR_TRY_AGAIN), fontSize = 12.sp)
                                }
                            }
                            // Duplicate-only pages don't advance the visible index. Allow explicit
                            // continuation without starting an unbounded chain of requests.
                            else -> TextButton(onClick = onLoadMore) {
                                Text(uiText(UiText.BROWSE_LOAD_MORE))
                            }
                        }
                    }
                }
            }
        }
        PageScrollbar(rememberScrollbarAdapter(gridState), Modifier.align(Alignment.CenterEnd))
    }
}


@Composable
private fun BrowseSkeleton(useKeys: Boolean = true) {
    val gridState = rememberLazyGridState()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCells.Adaptive(minSize = if (maxHeight < 360.dp) 136.dp else 168.dp),
            state = gridState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 32.dp, end = 32.dp, top = 4.dp, bottom = 40.dp),
            horizontalArrangement = Arrangement.spacedBy(20.dp),
            verticalArrangement = Arrangement.spacedBy(26.dp),
        ) {
            if (useKeys) {
                items(15, key = { it }, contentType = { "skeleton" }) {
                    PosterSkeleton(modifier = Modifier.fillMaxWidth(), width = null)
                }
            } else {
                items(15, key = { it }) {
                    PosterSkeleton(modifier = Modifier.fillMaxWidth(), width = null)
                }
            }
        }
        PageScrollbar(rememberScrollbarAdapter(gridState), Modifier.align(Alignment.CenterEnd))
    }
}

@Composable
internal fun CatalogueSearchField(value: String, onValueChange: (String) -> Unit, placeholder: String) {
    val shape = if (isLiquidGlass) CircleShape else RoundedCornerShape(12.dp)
    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        singleLine = true,
        textStyle = TextStyle(color = AniLifeColors.Foreground, fontSize = 15.sp),
        cursorBrush = SolidColor(AniLifeColors.Foreground),
        modifier = Modifier
            .fillMaxWidth()
            .height(46.dp)
            .clip(shape)
            .then(
                if (isGlassTheme) Modifier.glassSurface(shape = shape)
                else Modifier.background(AniLifeColors.Card).border(1.dp, AniLifeColors.Border, shape),
            ),
        decorationBox = { innerTextField ->
            Row(
                modifier = Modifier.fillMaxSize().padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    tint = AniLifeColors.MutedForeground,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(10.dp))
                Box(Modifier.weight(1f)) {
                    if (value.isEmpty()) {
                        Text(placeholder, color = AniLifeColors.MutedForeground, fontSize = 15.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    innerTextField()
                }
                if (value.isNotEmpty()) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .clickable { onValueChange("") }
                            .pointerHoverIcon(PointerIcon.Hand),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = uiText(UiText.CLEAR_SEARCH),
                            tint = AniLifeColors.MutedForeground,
                            modifier = Modifier.size(16.dp),
                        )
                    }
                }
            }
        },
    )
}
