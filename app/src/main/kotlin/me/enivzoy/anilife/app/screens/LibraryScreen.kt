package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.enivzoy.anilife.app.data.ContinueProgress
import me.enivzoy.anilife.app.data.ContinueStore
import me.enivzoy.anilife.app.data.LocalLibraryStore
import me.enivzoy.anilife.app.data.AniListListStatus
import me.enivzoy.anilife.app.data.AniListRepository
import me.enivzoy.anilife.app.data.TrackingAccount
import me.enivzoy.anilife.app.data.TrackingConnection
import me.enivzoy.anilife.app.data.TrackingEntry
import me.enivzoy.anilife.app.data.TrackingIdentity
import me.enivzoy.anilife.app.ui.AniLifeColors
import me.enivzoy.anilife.app.ui.AnimePosterCard
import me.enivzoy.anilife.app.ui.AnimePosterTile
import me.enivzoy.anilife.app.ui.GlassButton
import me.enivzoy.anilife.app.ui.LocalUiLanguage
import me.enivzoy.anilife.app.ui.UiLanguage
import me.enivzoy.anilife.core.model.AnimeCard
import me.enivzoy.anilife.app.ui.EmptyPanel
import me.enivzoy.anilife.app.data.isUpscaled
import me.enivzoy.anilife.app.ui.PageScrollbar
import me.enivzoy.anilife.app.ui.UiText
import me.enivzoy.anilife.app.ui.uiText

@Composable
fun LibraryScreen(
    repository: AniListRepository,
    onOpen: (Long) -> Unit,
    onBrowse: () -> Unit,
    caveLibrary: LocalLibraryStore? = null,
    history: ContinueStore? = null,
    watchedPercent: Int = 80,
) {
    val localEntries by (caveLibrary?.entries ?: repository.libraryEntries).collectAsState()
    val localEpisodes by repository.localEpisodes.collectAsState()
    val upscaledIds = remember(localEpisodes) {
        localEpisodes.filter { it.isUpscaled() }.mapTo(mutableSetOf()) { it.anime.id }
    }
    val user by TrackingAccount.identity.collectAsState()
    val remoteEntries by TrackingAccount.entries.collectAsState()
    val syncStatus by TrackingAccount.status.collectAsState()

    when {
        caveLibrary != null -> LocalLibrary(
            entries = localEntries.filter { it.isAdult },
            upscaledIds = emptySet(),
            onOpen = onOpen,
            onBrowse = onBrowse,
            caveMode = true,
            store = caveLibrary, history = history, watchedPercent = watchedPercent,
        )
        syncStatus.connection == TrackingConnection.RESTORING && user == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = AniLifeColors.Primary)
        }
        user != null -> key(user?.provider, user?.id) {
            AccountLibrary(
                entries = remoteEntries.filterNot { it.anime.isAdult },
                identity = requireNotNull(user),
                syncMessage = syncStatus.message,
                syncing = syncStatus.syncing,
                upscaledIds = upscaledIds,
                onOpen = onOpen,
                onBrowse = onBrowse,
            )
        }
        else -> LocalLibrary(
            entries = localEntries.filterNot { it.isAdult },
            store = repository.library, history = history, watchedPercent = watchedPercent,
            upscaledIds = upscaledIds,
            onOpen = onOpen,
            onBrowse = onBrowse,
        )
    }
}

@Composable
internal fun LocalLibrary(
    entries: List<AnimeCard>,
    upscaledIds: Set<Long>,
    onOpen: (Long) -> Unit,
    onBrowse: () -> Unit,
    caveMode: Boolean = false,
    store: LocalLibraryStore? = null,
    history: ContinueStore? = null,
    watchedPercent: Int = 80,
) = key(caveMode) {
    val overrides = store?.listStatuses?.collectAsState()?.value.orEmpty()
    val recent = history?.entries?.collectAsState()?.value.orEmpty()
    val defaults = remember(entries, recent, watchedPercent, caveMode) {
        val progress = recent.filter { it.anime.isAdult == caveMode }.associate { it.anime.id to it.progress }
        entries.associate { it.id to automaticLibraryStatus(it, progress[it.id], watchedPercent) }
    }
    val items = remember(entries, defaults, overrides) {
        entries.map { LibraryItem(it, status = overrides[it.id] ?: defaults.getValue(it.id)) }
    }
    var editing by remember { mutableStateOf<AnimeCard?>(null) }
    LibraryShelf(items, onBrowse = onBrowse, caveMode = caveMode) { item ->
        AnimePosterCard(
            anime = item.anime,
            onClick = { onOpen(item.anime.id) },
            width = null,
            upscaled = item.anime.id in upscaledIds,
            onEditEntry = if (store == null) null else ({ editing = item.anime }),
        )
    }
    val card = editing
    if (card != null && store != null && card.id in defaults) {
        LocalStatusDialog(card.title, defaults.getValue(card.id), overrides[card.id], onDismiss = { editing = null }) { status ->
            withContext(Dispatchers.IO) { store.setListStatus(card.id, status) }
        }
    }
}

@Composable
internal fun AccountLibrary(
    entries: List<TrackingEntry>,
    identity: TrackingIdentity,
    syncMessage: String?,
    syncing: Boolean,
    upscaledIds: Set<Long>,
    onOpen: (Long) -> Unit,
    onBrowse: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val zh = LocalUiLanguage.current == UiLanguage.SIMPLIFIED_CHINESE
    var error by remember { mutableStateOf<String?>(null) }
    var busyEntry by remember { mutableStateOf<Long?>(null) }
    val items = remember(entries) { entries.map { LibraryItem(it.anime, it) } }
    LibraryShelf(items, identity, syncing, syncMessage, error, onBrowse) { item ->
        val entry = requireNotNull(item.tracking)
        var showEditor by remember(entry.entryId) { mutableStateOf(false) }
        AnimePosterTile(
            anime = entry.anime,
            modifier = Modifier.fillMaxWidth(),
            onEditEntry = { showEditor = true },
            onClick = {
                if (entry.anime.id > 0L) {
                    onOpen(entry.anime.id)
                } else {
                    scope.launch {
                        val resolved = TrackingAccount.anilistIdFor(entry)
                        if (resolved != null) onOpen(resolved)
                        else error = if (zh) "在 AniList 上找不到《${entry.anime.title}》。"
                            else "Couldn't find ${entry.anime.title} on AniList."
                    }
                }
            },
            upscaled = entry.anime.id in upscaledIds,
        ) { WatchProgress(entry) }
        if (showEditor) {
            ListEntryEditorDialog(
                entry = entry.toEditorEntry(),
                scale = identity.scoreScale.toEditorScale(),
                providerLabel = identity.provider.label,
                busy = busyEntry == entry.entryId,
                onClose = { showEditor = false },
                onUpdate = { status, progress, score ->
                    scope.launch {
                        busyEntry = entry.entryId
                        error = null
                        try {
                            TrackingAccount.updateEntry(entry, status, progress, score)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Throwable) {
                            error = failure.message ?: if (zh) "无法更新 ${identity.provider.label}。"
                                else "Couldn't update ${identity.provider.label}."
                        } finally {
                            busyEntry = null
                        }
                    }
                },
                onDelete = {
                    scope.launch {
                        busyEntry = entry.entryId
                        error = null
                        try {
                            TrackingAccount.deleteEntry(entry)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Throwable) {
                            error = failure.message ?: if (zh) "无法从 ${identity.provider.label} 中删除此作品。"
                                else "Couldn't remove this ${identity.provider.label} entry."
                        } finally {
                            busyEntry = null
                        }
                    }
                },
            )
        }
    }
}

internal fun libraryStatusKey(status: AniListListStatus): UiText = when (status) {
    AniListListStatus.CURRENT -> UiText.LIBRARY_WATCHING
    AniListListStatus.PLANNING -> UiText.LIBRARY_PLANNING
    AniListListStatus.COMPLETED -> UiText.LIBRARY_COMPLETED
    AniListListStatus.PAUSED -> UiText.LIBRARY_PAUSED
    AniListListStatus.DROPPED -> UiText.LIBRARY_DROPPED
    AniListListStatus.REPEATING -> UiText.LIBRARY_REWATCHING
}

internal data class LibraryItem(
    val anime: AnimeCard,
    val tracking: TrackingEntry? = null,
    val status: AniListListStatus = tracking?.status ?: AniListListStatus.PLANNING,
)

internal fun automaticLibraryStatus(anime: AnimeCard, progress: ContinueProgress?, watchedPercent: Int): AniListListStatus {
    if (progress == null || progress.episode <= 0) return AniListListStatus.PLANNING
    val finalEpisode = anime.episodes?.takeIf { it > 0 }
    val finished = finalEpisode != null && (progress.episode > finalEpisode ||
        (progress.episode == finalEpisode.toDouble() && progress.duration > 0 &&
            progress.position * 100 >= progress.duration * watchedPercent))
    return if (finished) AniListListStatus.COMPLETED else AniListListStatus.CURRENT
}

internal fun visibleLibraryItems(
    entries: List<LibraryItem>,
    query: String,
    status: AniListListStatus?,
    format: String,
    sort: LibrarySort,
): List<LibraryItem> {
    val term = query.trim()
    val matches = if (term.isEmpty() && status == null && format.isEmpty()) entries else entries.filter { item ->
        val card = item.anime
        (status == null || item.status == status) && (format.isEmpty() || card.format == format) &&
            (term.isEmpty() || card.title.contains(term, true) || card.titleEnglish?.contains(term, true) == true ||
                card.titleRomaji?.contains(term, true) == true || card.titleNative?.contains(term, true) == true ||
                card.aliases.any { it.contains(term, true) })
    }
    return when (sort) {
        // Both the local store and tracking account deliver titles in ascending order.
        LibrarySort.DEFAULT -> matches
        LibrarySort.TITLE_DESC -> matches.asReversed()
        LibrarySort.NEWEST -> matches.sortedByDescending { it.anime.year }
        LibrarySort.RATING -> matches.sortedByDescending { it.anime.score }
        LibrarySort.UPDATED -> matches.sortedByDescending { it.tracking?.updatedAt }
        LibrarySort.SCORE -> matches.sortedByDescending { it.tracking?.score }
    }
}

@Composable
private fun LibraryShelf(
    entries: List<LibraryItem>,
    identity: TrackingIdentity? = null,
    syncing: Boolean = false,
    syncMessage: String? = null,
    error: String? = null,
    onBrowse: () -> Unit,
    caveMode: Boolean = false,
    card: @Composable (LibraryItem) -> Unit,
) {
    val zh = LocalUiLanguage.current == UiLanguage.SIMPLIFIED_CHINESE
    var query by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf(LibrarySort.DEFAULT) }
    var format by rememberSaveable { mutableStateOf("") }
    var statusFilter by rememberSaveable { mutableStateOf<AniListListStatus?>(null) }
    val counts = remember(entries) { entries.groupingBy { it.status }.eachCount() }
    val formats = remember(entries) { entries.mapNotNull { it.anime.format }.filter(String::isNotBlank).distinct().sorted() }
    val activeStatus = statusFilter
    var previouslyPopulated by remember(statusFilter) { mutableStateOf(false) }
    val activeFormat = format.takeIf { it in formats }.orEmpty()
    LaunchedEffect(statusFilter, counts, format, activeFormat, syncing) {
        if (!syncing) {
            // A deliberately selected empty list stays open. Moving its last title returns to All.
            if (previouslyPopulated && activeStatus !in counts) statusFilter = null
            previouslyPopulated = activeStatus in counts
            if (activeFormat.isEmpty()) format = ""
        }
    }
    val results = remember(entries, query, activeStatus, activeFormat, sort) {
        visibleLibraryItems(entries, query, activeStatus, activeFormat, sort)
    }
    val count = if (results.size == entries.size) entries.size.toString() else "${results.size}/${entries.size}"
    val summary = uiText(if (entries.size == 1) UiText.LIBRARY_SAVED_ONE else UiText.LIBRARY_SAVED_MANY, count)
    Column(Modifier.fillMaxSize()) {
        LibraryControls(
            title = identity?.let { uiText(UiText.LIBRARY_ACCOUNT_TITLE, it.provider.label) } ?: uiText(UiText.LIBRARY),
            summary = if (identity == null) summary else "${identity.name} · $summary",
            syncing = syncing,
            query = query, onQuery = { query = it },
            formats = formats, format = activeFormat, onFormat = { format = it },
            sort = sort, onSort = { sort = it },
            counts = counts, account = identity != null, status = activeStatus, onStatus = { statusFilter = it },
        )
        listOfNotNull(syncMessage, error).forEach { message ->
            Text(message, color = AniLifeColors.Destructive, fontSize = 12.sp,
                modifier = Modifier.padding(start = 32.dp, end = 32.dp, bottom = 8.dp))
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            if (results.isEmpty()) {
                val emptyAccount = entries.isEmpty() && identity != null
                val emptyLocal = entries.isEmpty() && identity == null
                EmptyPanel(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    icon = if (entries.isEmpty()) Icons.Rounded.VideoLibrary else Icons.Rounded.SearchOff,
                    title = if (emptyAccount) uiText(UiText.LIBRARY_ACCOUNT_EMPTY, requireNotNull(identity).provider.label)
                        else if (emptyLocal) uiText(if (caveMode) UiText.LIBRARY_CAVE_EMPTY else UiText.LIBRARY_LOCAL_EMPTY)
                        else if (activeStatus != null && activeStatus !in counts) {
                            val label = uiText(libraryTabKey(activeStatus))
                            if (zh) "“$label”中暂无作品" else "No titles in $label"
                        } else uiText(UiText.NO_TITLES),
                    message = if (emptyAccount) uiText(UiText.LIBRARY_ACCOUNT_EMPTY_HELP)
                        else if (emptyLocal) uiText(if (caveMode) UiText.LIBRARY_CAVE_EMPTY_HELP else UiText.LIBRARY_LOCAL_EMPTY_HELP)
                        else if (activeStatus != null && activeStatus !in counts)
                            if (zh) "右键点击封面并编辑列表条目以移动作品。" else "Right-click a poster and choose Edit list entry to move a title here."
                        else if (zh) "请尝试其他标题或清除筛选条件。" else "Try another title or clear the filters.",
                    action = {
                        GlassButton(onClick = {
                            if (entries.isEmpty()) onBrowse() else {
                                query = ""
                                statusFilter = null
                                format = ""
                            }
                        }, accent = true) {
                            Text(if (entries.isEmpty()) uiText(UiText.LIBRARY_EXPLORE) else if (zh) "清除筛选" else "Clear filters")
                        }
                    },
                )
            } else {
                val gridState = key(activeStatus, activeFormat, query, sort) { rememberLazyGridState() }
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 160.dp),
                    state = gridState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 32.dp, end = 32.dp, top = 4.dp, bottom = 40.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(22.dp),
                ) {
                    items(results, key = { row ->
                        row.tracking?.let { "${it.provider.name}-${it.entryId}" } ?: row.anime.id
                    }) { card(it) }
                }
                PageScrollbar(rememberScrollbarAdapter(gridState), Modifier.align(Alignment.CenterEnd))
            }
        }
    }
}

@Composable
private fun BoxScope.WatchProgress(entry: TrackingEntry) {
    val watched = entry.progress
    if (watched <= 0 || entry.status !in setOf(AniListListStatus.CURRENT, AniListListStatus.PAUSED, AniListListStatus.REPEATING)) return
    val total = entry.anime.episodes?.takeIf { it >= watched }
    val count = if (total != null) "$watched/$total" else if (LocalUiLanguage.current == UiLanguage.ENGLISH) "Ep $watched" else "第 $watched 集"
    Text(
        count, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, lineHeight = 13.sp,
        color = AniLifeColors.CardForeground,
        modifier = Modifier.align(Alignment.TopStart).padding(6.dp)
            .background(AniLifeColors.Card.copy(alpha = .95f), CircleShape)
            .padding(horizontal = 7.dp, vertical = 3.dp),
    )
    if (total != null) {
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(4.dp).background(AniLifeColors.Card)) {
            Box(Modifier.fillMaxWidth(watched.toFloat() / total).height(4.dp).background(AniLifeColors.Primary))
        }
    }
}
