package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.delay
import androidx.compose.runtime.collectAsState
import me.enivzoy.anilife.app.data.MangaAniList
import me.enivzoy.anilife.app.data.asMangaDetail
import me.enivzoy.anilife.app.Screen
import me.enivzoy.anilife.app.data.AniListRepository
import me.enivzoy.anilife.app.ui.AniLifeColors
import me.enivzoy.anilife.app.ui.PageScrollbar
import me.enivzoy.anilife.app.ui.RemoteImage
import me.enivzoy.anilife.app.ui.UiText
import me.enivzoy.anilife.app.ui.LocalUiLanguage
import me.enivzoy.anilife.app.ui.uiText
import me.enivzoy.anilife.app.ui.appEnter
import me.enivzoy.anilife.app.ui.liquidGlass
import me.enivzoy.anilife.app.ui.cardMeta
import me.enivzoy.anilife.core.model.AnimeCard

/**
 * The command palette: Ctrl+K anywhere jumps to a title by name or to a page. AniList ranks the
 * results, so the palette lists them in that order instead of filtering them itself.
 */
@Composable
fun CommandPalette(
    repository: AniListRepository,
    onOpenAnime: (Long) -> Unit,
    onNavigate: (Screen) -> Unit,
    onDismiss: () -> Unit,
    caveMode: Boolean = false,
    mangaEnabled: Boolean = false,
    offline: Boolean = false,
    strict: Boolean = false,
    novelsEnabled: Boolean = false,
) {
    val library by repository.libraryEntries.collectAsState()
    val downloads by repository.localEpisodes.collectAsState()
    val books = LocalMangaLibrary.current?.shelf?.entries?.collectAsState()?.value
    val local = remember(library, downloads, books, caveMode, strict, mangaEnabled) {
        if (caveMode) emptyList() else localDestinations(
            library, downloads.map { it.anime }, if (mangaEnabled) books.orEmpty().values.toList() else emptyList(), strict,
        )
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnClickOutside = true),
    ) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 24.dp)) {
            PaletteContent(
                caveMode = caveMode,
                mangaEnabled = mangaEnabled,
                onOpenAnime = { onDismiss(); onOpenAnime(it) },
                onNavigate = { onDismiss(); onNavigate(it) },
                local = local, novelsEnabled = novelsEnabled,
                mangaSearch = if (mangaEnabled && !caveMode && !offline) ({ input ->
                    MangaAniList().search(input).filter { !it.isAdult && (!strict || it.genres.none { genre -> genre.equals("Ecchi", true) }) }
                }) else null,
                search = { if (offline) emptyList() else repository.search(query = it).results },
            )
        }
    }
}

@Composable
internal fun PaletteContent(
    caveMode: Boolean,
    onOpenAnime: (Long) -> Unit,
    onNavigate: (Screen) -> Unit,
    debounceMillis: Long = 300L,
    mangaEnabled: Boolean = false,
    local: List<PalettePage> = emptyList(),
    novelsEnabled: Boolean = false,
    mangaSearch: (suspend (String) -> List<AnimeCard>)? = null,
    search: suspend (String) -> List<AnimeCard>,
) {
    var query by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }
    val trimmed = query.trim()
    val destinations = palettePages(caveMode, mangaEnabled, trimmed, LocalUiLanguage.current, novelsEnabled)
    val searchingTitles = trimmed.length >= 2 && !trimmed.startsWith('>')
    var attempt by remember(trimmed) { mutableIntStateOf(0) }
    // Invalidate the old rows immediately, including during debounce. A cancelled
    // request can only write to the state for its own query.
    var results by remember(trimmed, attempt) { mutableStateOf<List<AnimeCard>>(emptyList()) }
    var searching by remember(trimmed, attempt) { mutableStateOf(searchingTitles) }
    var failed by remember(trimmed, attempt) { mutableStateOf(false) }
    val nearby = remember(local, trimmed) {
        if (!searchingTitles) emptyList() else local.filter { it.title?.contains(trimmed, true) == true }.take(8)
    }
    var manga by remember(trimmed, attempt, mangaSearch != null) { mutableStateOf(emptyList<PalettePage>()) }
    var mangaPending by remember(trimmed, attempt, mangaSearch != null) { mutableStateOf(searchingTitles && mangaSearch != null) }
    LaunchedEffect(trimmed, attempt, mangaSearch != null) {
        if (!searchingTitles || mangaSearch == null) return@LaunchedEffect
        try {
            delay(debounceMillis)
            manga = mangaSearch(trimmed).distinctBy { it.id }.take(5).map {
                PalettePage(UiText.MANGA, Icons.AutoMirrored.Rounded.MenuBook, Screen.Manga(it.asMangaDetail()), it.title)
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        } finally {
            mangaPending = false
        }
    }
    val pages = destinations + nearby + manga
    val uniqueResults = remember(results, nearby) {
        val shown = nearby.mapNotNull { (it.screen as? Screen.Detail)?.id }.toSet()
        results.filterNot { it.id in shown }
    }
    // Local and manga matches can arrive above a highlighted anime while the field has focus.
    val targets = remember(pages, uniqueResults) {
        pages.map { it.screen } + uniqueResults.map { Screen.Detail(it.id) }
    }
    var selection by remember(trimmed, attempt) { mutableStateOf<Screen?>(null) }
    fun selectedIndex() = targets.indexOfFirst { it == selection }
    val focus = remember { FocusRequester() }
    val count = targets.size

    LaunchedEffect(Unit) { focus.requestFocus() }
    LaunchedEffect(trimmed, attempt) {
        if (!searchingTitles) return@LaunchedEffect
        if (attempt == 0) delay(debounceMillis)
        try {
            results = search(trimmed).distinctBy { it.id }.take(10)
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        } finally {
            searching = false
        }
    }

    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .liquidGlass(shape = RoundedCornerShape(16.dp))
            .appEnter()
            .border(1.dp, AniLifeColors.Border, RoundedCornerShape(16.dp)),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(Icons.Rounded.Search, contentDescription = null, tint = AniLifeColors.MutedForeground,
                modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(12.dp))
            Box(Modifier.weight(1f)) {
                if (query.isEmpty()) {
                    Text(uiText(UiText.PALETTE_PLACEHOLDER), color = AniLifeColors.MutedForeground,
                        fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    textStyle = TextStyle(color = AniLifeColors.Foreground, fontSize = 15.sp),
                    cursorBrush = SolidColor(AniLifeColors.Primary),
                    modifier = Modifier.fillMaxWidth().focusRequester(focus).onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown || count == 0 ||
                            event.isCtrlPressed || event.isAltPressed || event.isMetaPressed || event.isShiftPressed
                        ) return@onPreviewKeyEvent false
                        val selected = selectedIndex()
                        when (event.key) {
                            Key.DirectionDown -> selection = targets[(selected + 1) % count]
                            Key.DirectionUp -> selection = targets[if (selected <= 0) count - 1 else selected - 1]
                            Key.Enter, Key.NumPadEnter -> {
                                val index = selected.coerceAtLeast(0)
                                if (index < pages.size) onNavigate(pages[index].screen)
                                else onOpenAnime(uniqueResults[index - pages.size].id)
                            }
                            else -> return@onPreviewKeyEvent false
                        }
                        true
                    },
                )
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(AniLifeColors.Border))
        PaletteBody(searchingTitles, caveMode, uniqueResults, searching || mangaPending, failed, onOpenAnime, onNavigate,
            selected = selectedIndex(), onRetry = { attempt++; focus.requestFocus() }, pages = pages)
    }
}

@Composable
internal fun PaletteBody(
    searchingTitles: Boolean,
    caveMode: Boolean,
    results: List<AnimeCard>,
    searching: Boolean,
    failed: Boolean,
    onOpenAnime: (Long) -> Unit,
    onNavigate: (Screen) -> Unit,
    selected: Int = -1,
    onRetry: () -> Unit = {},
    pages: List<PalettePage> = if (searchingTitles) emptyList() else palettePages(caveMode, false, "", LocalUiLanguage.current),
) {
    Column(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
        Text(
            uiText(if (pages.isNotEmpty() && results.isNotEmpty()) UiText.PALETTE_MATCHES
                else if (searchingTitles && pages.isEmpty()) UiText.PALETTE_TITLES else UiText.PALETTE_PAGES),
            color = AniLifeColors.MutedForeground,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 16.dp, top = 14.dp, bottom = 6.dp),
        )
        val empty = pages.isEmpty() && results.isEmpty()
        if (empty || failed) {
            val message = when {
                !searchingTitles -> UiText.PALETTE_NO_PAGE
                failed -> UiText.PALETTE_FAILED
                searching -> UiText.PALETTE_SEARCHING
                else -> UiText.PALETTE_EMPTY
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(uiText(message), color = AniLifeColors.MutedForeground, fontSize = 13.sp,
                    modifier = Modifier.weight(1f).padding(vertical = 12.dp))
                if (failed) TextButton(onClick = onRetry) { Text(uiText(UiText.ERROR_TRY_AGAIN)) }
            }
            if (empty) return@Column
        }

        val listState = rememberLazyListState()
        LaunchedEffect(selected) {
            if (selected < 0) return@LaunchedEffect
            val layout = listState.layoutInfo
            val row = layout.visibleItemsInfo.firstOrNull { it.index == selected }
            if (row == null || row.offset < 0 || row.offset + row.size > layout.viewportEndOffset) {
                listState.scrollToItem(selected)
            }
        }
        Box(Modifier.fillMaxWidth()) {
            LazyColumn(state = listState, modifier = Modifier.fillMaxWidth()) {
                val count = pages.size + results.size
                items(count, key = { if (it < pages.size) "page:$it" else results[it - pages.size].id }) { index ->
                    val isTitle = index >= pages.size
                    val active = selected == index
                    Row(
                        Modifier.fillMaxWidth()
                            .background(if (active) AniLifeColors.Primary.copy(alpha = 0.16f) else Color.Transparent)
                            .selectable(selected = active) {
                                if (isTitle) onOpenAnime(results[index - pages.size].id)
                                else onNavigate(pages[index].screen)
                            }
                            .padding(horizontal = 16.dp, vertical = if (isTitle) 8.dp else 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (isTitle) {
                            val anime = results[index - pages.size]
                            RemoteImage(url = anime.cover, contentDescription = null,
                                modifier = Modifier.size(width = 30.dp, height = 42.dp).clip(RoundedCornerShape(5.dp)))
                            Column(Modifier.weight(1f)) {
                                Text(anime.title, color = AniLifeColors.Foreground, fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(cardMeta(anime, LocalUiLanguage.current), color = AniLifeColors.MutedForeground,
                                    fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        } else {
                            val page = pages[index]
                            Icon(page.icon, contentDescription = null, tint = AniLifeColors.MutedForeground,
                                modifier = Modifier.size(17.dp))
                            Column(Modifier.weight(1f)) {
                                Text(page.title ?: uiText(page.label), color = AniLifeColors.Foreground, fontSize = 14.sp,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (page.title != null) Text(uiText(page.label), color = AniLifeColors.MutedForeground, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
            PageScrollbar(rememberScrollbarAdapter(listState), Modifier.align(Alignment.CenterEnd))
        }
    }
}

internal fun palettePages(
    caveMode: Boolean, mangaEnabled: Boolean, query: String, language: me.enivzoy.anilife.app.ui.UiLanguage,
    novelsEnabled: Boolean = false,
): List<PalettePage> {
    val pages = when {
        caveMode -> CAVE_PAGES
        mangaEnabled -> PALETTE_PAGES.dropLast(1) + MANGA_PAGES + PALETTE_PAGES.last()
        else -> PALETTE_PAGES
    } + if (novelsEnabled && !caveMode) listOf(PalettePage(UiText.NOVELS, Icons.AutoMirrored.Rounded.MenuBook, Screen.Novels)) else emptyList()
    val needle = query.trim().removePrefix(">").trim()
    if (needle.isEmpty()) return pages
    return pages.filter { page ->
        page.label.inLanguage(language).contains(needle, ignoreCase = true) ||
            page.label.english.contains(needle, ignoreCase = true)
    }.sortedByDescending { it.label.inLanguage(language).startsWith(needle, ignoreCase = true) }
}

private val MANGA_PAGES = listOf(
    PalettePage(UiText.MANGA_LIBRARY, Icons.AutoMirrored.Rounded.MenuBook, Screen.MangaLibrary()),
    PalettePage(UiText.MANGA_EXTENSIONS, Icons.Rounded.Extension, Screen.MangaProviders),
)

internal data class PalettePage(val label: UiText, val icon: ImageVector, val screen: Screen, val title: String? = null)

internal fun localDestinations(
    saved: List<AnimeCard>, downloaded: List<AnimeCard>, books: List<me.enivzoy.anilife.app.data.MangaEntry>, strict: Boolean,
): List<PalettePage> = buildList {
    val seen = hashSetOf<Long>()
    fun offer(card: AnimeCard, label: UiText, icon: ImageVector) {
        if (card.isAdult || (strict && card.genres.any { it.equals("Ecchi", true) }) || !seen.add(card.id)) return
        add(PalettePage(label, icon, Screen.Detail(card.id), card.title))
    }
    downloaded.forEach { offer(it, UiText.DOWNLOADS, Icons.Rounded.Download) }
    saved.forEach { offer(it, UiText.LIBRARY, Icons.Rounded.VideoLibrary) }
    books.forEach { add(PalettePage(UiText.MANGA_LIBRARY, Icons.AutoMirrored.Rounded.MenuBook, Screen.MangaLibrary(it.key), it.title)) }
}

private val PALETTE_PAGES = listOf(
    PalettePage(UiText.HOME, Icons.Rounded.Home, Screen.Home),
    PalettePage(UiText.BROWSE, Icons.Rounded.Explore, Screen.Browse),
    PalettePage(UiText.SCHEDULE, Icons.Rounded.CalendarMonth, Screen.Schedule),
    PalettePage(UiText.LIBRARY, Icons.Rounded.VideoLibrary, Screen.Library),
    PalettePage(UiText.DOWNLOADS, Icons.Rounded.Download, Screen.Downloads),
    PalettePage(UiText.PROVIDERS, Icons.Rounded.Extension, Screen.Providers),
    PalettePage(UiText.SPOTIFY, Icons.Rounded.MusicNote, Screen.Spotify),
    PalettePage(UiText.NOTIFICATIONS, Icons.Rounded.Notifications, Screen.Notifications),
    PalettePage(UiText.PROFILE, Icons.Rounded.Person, Screen.Profile),
    PalettePage(UiText.SETTINGS, Icons.Rounded.Settings, Screen.Settings),
)

private val CAVE_PAGES = PALETTE_PAGES.filter {
    it.screen in setOf(Screen.Home, Screen.Browse, Screen.Schedule, Screen.Library, Screen.Downloads, Screen.Settings)
}
