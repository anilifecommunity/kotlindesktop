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
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(dismissOnClickOutside = true),
    ) {
        Box(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 24.dp)) {
            PaletteContent(
                caveMode = caveMode,
                onOpenAnime = { onDismiss(); onOpenAnime(it) },
                onNavigate = { onDismiss(); onNavigate(it) },
                search = { repository.search(query = it).results },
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
    search: suspend (String) -> List<AnimeCard>,
) {
    var query by remember { mutableStateOf("") }
    val trimmed = query.trim()
    val searchingTitles = trimmed.length >= 2
    var attempt by remember(trimmed) { mutableIntStateOf(0) }
    // Invalidate the old rows immediately, including during debounce. A cancelled
    // request can only write to the state for its own query.
    var results by remember(trimmed, attempt) { mutableStateOf<List<AnimeCard>>(emptyList()) }
    var searching by remember(trimmed, attempt) { mutableStateOf(searchingTitles) }
    var failed by remember(trimmed, attempt) { mutableStateOf(false) }
    var selected by remember(trimmed, attempt, caveMode) { mutableIntStateOf(-1) }
    val focus = remember { FocusRequester() }
    val pages = palettePages(caveMode)
    val count = if (searchingTitles) results.size else pages.size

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
                        when (event.key) {
                            Key.DirectionDown -> selected = (selected + 1) % count
                            Key.DirectionUp -> selected = if (selected <= 0) count - 1 else selected - 1
                            Key.Enter, Key.NumPadEnter -> {
                                val index = selected.coerceAtLeast(0)
                                if (searchingTitles) onOpenAnime(results[index].id)
                                else onNavigate(pages[index].screen)
                            }
                            else -> return@onPreviewKeyEvent false
                        }
                        true
                    },
                )
            }
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(AniLifeColors.Border))
        PaletteBody(searchingTitles, caveMode, results, searching, failed, onOpenAnime, onNavigate,
            selected = selected, onRetry = { attempt++; focus.requestFocus() })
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
) {
    Column(Modifier.fillMaxWidth().heightIn(max = 420.dp)) {
        Text(
            uiText(if (searchingTitles) UiText.PALETTE_TITLES else UiText.PALETTE_PAGES),
            color = AniLifeColors.MutedForeground,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 16.dp, top = 14.dp, bottom = 6.dp),
        )
        if (searchingTitles && (searching || failed || results.isEmpty())) {
            val message = when {
                searching -> UiText.PALETTE_SEARCHING
                failed -> UiText.PALETTE_FAILED
                else -> UiText.PALETTE_EMPTY
            }
            Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(uiText(message), color = AniLifeColors.MutedForeground, fontSize = 13.sp,
                    modifier = Modifier.weight(1f).padding(vertical = 12.dp))
                if (failed) TextButton(onClick = onRetry) { Text(uiText(UiText.ERROR_TRY_AGAIN)) }
            }
            return@Column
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
        val pages = palettePages(caveMode)
        Box(Modifier.fillMaxWidth()) {
            LazyColumn(state = listState, modifier = Modifier.fillMaxWidth()) {
                val count = if (searchingTitles) results.size else pages.size
                items(count, key = { if (searchingTitles) results[it].id else pages[it].label.name }) { index ->
                    val active = selected == index
                    Row(
                        Modifier.fillMaxWidth()
                            .background(if (active) AniLifeColors.Primary.copy(alpha = 0.16f) else Color.Transparent)
                            .selectable(selected = active) {
                                if (searchingTitles) onOpenAnime(results[index].id)
                                else onNavigate(pages[index].screen)
                            }
                            .padding(horizontal = 16.dp, vertical = if (searchingTitles) 8.dp else 11.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (searchingTitles) {
                            val anime = results[index]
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
                            Text(uiText(page.label), color = AniLifeColors.Foreground, fontSize = 14.sp)
                        }
                    }
                }
            }
            PageScrollbar(rememberScrollbarAdapter(listState), Modifier.align(Alignment.CenterEnd))
        }
    }
}

private fun palettePages(caveMode: Boolean) = if (caveMode) CAVE_PAGES else PALETTE_PAGES

private data class PalettePage(val label: UiText, val icon: ImageVector, val screen: Screen)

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
