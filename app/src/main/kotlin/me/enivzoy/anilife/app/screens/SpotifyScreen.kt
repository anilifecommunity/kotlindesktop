package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.enivzoy.anilife.app.data.*
import me.enivzoy.anilife.app.ui.*

internal val LocalSpotify = staticCompositionLocalOf<SpotifyController?> { null }

internal fun SpotifyIssue.messageKey() = when (this) {
    SpotifyIssue.SIGN_IN -> UiText.MUSIC_SIGN_IN_ERROR
    SpotifyIssue.EXPIRED -> UiText.MUSIC_EXPIRED
    SpotifyIssue.FORBIDDEN -> UiText.MUSIC_FORBIDDEN
    SpotifyIssue.DEVICE -> UiText.MUSIC_DEVICE
    SpotifyIssue.RATE -> UiText.MUSIC_RATE
    SpotifyIssue.NETWORK -> UiText.MUSIC_NETWORK
    SpotifyIssue.STORAGE -> UiText.MUSIC_STORAGE
    SpotifyIssue.BROWSER -> UiText.MUSIC_BROWSER
}

private val MusicPlace.label get() = if (this == MusicPlace.HOME) UiText.HOME else UiText.MUSIC_READER

@Composable
internal fun SpotifyShortcut(reader: Boolean, modifier: Modifier = Modifier) {
    val controller = LocalSpotify.current ?: return
    val state by controller.state.collectAsState()
    val place = if (reader) MusicPlace.READER else MusicPlace.HOME
    var show by remember { mutableStateOf(false) }
    if (!state.connected && state.choice(place) == null && !show) return
    GlassIconButton({ show = true }, Icons.Rounded.MusicNote, uiText(UiText.SPOTIFY), modifier,
        alwaysGlass = true, selected = show)
    if (show) {
        AlertDialog(
            onDismissRequest = { show = false },
            title = { Text("Spotify · " + uiText(place.label)) },
            text = { MusicPanel(controller, place) },
            confirmButton = { TextButton({ show = false }) { Text(uiText(UiText.DETAIL_BACK)) } },
        )
    }
}

@Composable
internal fun SpotifyScreen() {
    val controller = LocalSpotify.current ?: return
    Column(Modifier.fillMaxSize().padding(horizontal = 26.dp).padding(top = 22.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Spotify", Modifier.weight(1f), fontSize = 30.sp, fontWeight = FontWeight.Bold, color = AniLifeColors.Foreground)
            SpotifySetupButton(controller)
        }
        Note(UiText.MUSIC_SUBTITLE)
        MusicPanel(controller, null)
    }
}

@Composable
private fun Note(text: UiText) {
    Text(uiText(text), fontSize = 13.sp, color = AniLifeColors.MutedForeground)
}

@Composable
private fun MusicPanel(controller: SpotifyController, only: MusicPlace?) {
    val state by controller.state.collectAsState()
    val list = rememberLazyListState()
    LaunchedEffect(controller, state.connected) {
        if (state.connected && state.page == null && !state.busy && state.issue == null) controller.playlists()
    }
    Column(Modifier.fillMaxWidth()) {
        if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        state.issue?.let { issue ->
            Text(uiText(issue.messageKey()), color = AniLifeColors.Destructive, modifier = Modifier.padding(vertical = 6.dp))
        }
        if (state.commandSent) Note(UiText.MUSIC_SENT)
        Box(Modifier.weight(1f, fill = false)) {
            LazyColumn(Modifier.fillMaxWidth().padding(end = 10.dp), state = list,
                contentPadding = PaddingValues(vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (only == null) item("account") { SpotifyAccount(controller, state) }
                item("selections") {
                    if (only != null) MusicChoice(controller, state, only, Modifier.fillMaxWidth())
                    else BoxWithConstraints(Modifier.fillMaxWidth()) {
                        if (maxWidth >= 720.dp) {
                            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                                MusicPlace.entries.forEach { MusicChoice(controller, state, it, Modifier.weight(1f).fillMaxHeight()) }
                            }
                        } else {
                            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                MusicPlace.entries.forEach { MusicChoice(controller, state, it, Modifier.fillMaxWidth()) }
                            }
                        }
                    }
                }
                if (state.connected) item("transport") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GlassButton({ controller.play(pause = true) }, enabled = !state.busy, compact = true,
                            leadingIcon = Icons.Rounded.Pause) { Text(uiText(UiText.MUSIC_PAUSE)) }
                        GlassButton({ controller.play() }, enabled = !state.busy, compact = true,
                            leadingIcon = Icons.Rounded.PlayArrow) { Text(uiText(UiText.MUSIC_RESUME)) }
                    }
                }
                item("link") { LinkPicker(controller, state, only) }
                if (state.connected) {
                    val page = state.page
                    item("library") {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(uiText(UiText.MUSIC_LIST), Modifier.weight(1f), fontWeight = FontWeight.Bold,
                                color = AniLifeColors.Foreground)
                            val offset = page?.offset ?: 0
                            GlassIconButton({ controller.playlists(offset) }, Icons.Rounded.Refresh,
                                uiText(UiText.REFRESH), enabled = !state.busy)
                            GlassIconButton({ controller.playlists(offset - SPOTIFY_PAGE_SIZE) }, Icons.Rounded.ChevronLeft,
                                uiText(UiText.PREVIOUS), enabled = !state.busy && offset > 0)
                            Text((offset / SPOTIFY_PAGE_SIZE + 1).toString(), color = AniLifeColors.Foreground)
                            GlassIconButton({ controller.playlists(offset + SPOTIFY_PAGE_SIZE) }, Icons.Rounded.ChevronRight,
                                uiText(UiText.NEXT), enabled = !state.busy && page?.more == true)
                        }
                        if (page != null && page.items.isEmpty()) Note(UiText.MUSIC_NO_LIST)
                    }
                    items(page?.items.orEmpty()) { item ->
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            GlassIconButton({ controller.open(item) }, Icons.AutoMirrored.Rounded.OpenInNew,
                                uiText(UiText.MUSIC_OPEN), enabled = !state.busy)
                            Text(item.name, Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis,
                                color = AniLifeColors.Foreground)
                            AssignButtons(controller, state, item, only)
                        }
                    }
                }
            }
            PageScrollbar(list, Modifier.align(Alignment.CenterEnd))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SpotifyAccount(controller: SpotifyController, state: SpotifyState) {
    var client by rememberSaveable {
        mutableStateOf(System.getenv("ANILIFE_SPOTIFY_CLIENT_ID").orEmpty().trim())
    }
    GlassSurface(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(uiText(if (state.connected) UiText.MUSIC_CONNECTED else UiText.MUSIC_CONNECTION),
                color = AniLifeColors.Foreground, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            Note(if (state.connected) UiText.MUSIC_ACTIVE else UiText.MUSIC_NOTICE)
            when {
                state.connected -> GlassButton({ controller.disconnect() }, compact = true, danger = true,
                    enabled = !state.busy) { Text(uiText(UiText.MUSIC_DISCONNECT)) }
                state.signingIn -> {
                    Note(UiText.MUSIC_WAIT)
                    GlassButton(controller::cancelLogin) { Text(uiText(UiText.CANCEL)) }
                }
                else -> {
                    Note(UiText.MUSIC_SETUP)
                    SelectionContainer { Text(SPOTIFY_REDIRECT, color = AniLifeColors.Foreground) }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
                        itemVerticalAlignment = Alignment.CenterVertically) {
                        OutlinedTextField(client, { client = it.trim().take(64) }, singleLine = true,
                            label = { Text("Spotify Client ID") }, isError = client.isNotEmpty() && !spotifyClientId.matches(client),
                            modifier = Modifier.widthIn(max = 370.dp))
                        GlassButton({ controller.connect(client) }, enabled = !state.busy && spotifyClientId.matches(client),
                            accent = true, leadingIcon = Icons.Rounded.Link) { Text(uiText(UiText.MUSIC_CONNECTION)) }
                        GlassButton({ controller.open() }, enabled = !state.busy, leadingIcon = Icons.AutoMirrored.Rounded.OpenInNew) {
                            Text(uiText(UiText.MUSIC_DASHBOARD))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MusicChoice(controller: SpotifyController, state: SpotifyState, place: MusicPlace, modifier: Modifier) {
    val item = state.choice(place)
    GlassSurface(modifier, accent = if (item != null) AniLifeColors.Primary else null) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(if (place == MusicPlace.HOME) Icons.Rounded.Home else Icons.AutoMirrored.Rounded.MenuBook, null,
                    tint = AniLifeColors.Primary, modifier = Modifier.size(19.dp))
                Note(place.label)
            }
            Text(item?.name ?: uiText(UiText.MUSIC_EMPTY), color = AniLifeColors.Foreground, maxLines = 1,
                overflow = TextOverflow.Ellipsis, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
            if (item != null) Row(verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                GlassButton({ if (state.connected) controller.play(item) else controller.open(item) },
                    compact = true, enabled = !state.busy, accent = true,
                    leadingIcon = if (state.connected) Icons.Rounded.PlayArrow else Icons.AutoMirrored.Rounded.OpenInNew) {
                    Text(uiText(if (state.connected) UiText.MUSIC_PLAY else UiText.MUSIC_OPEN))
                }
                if (state.connected) GlassIconButton({ controller.open(item) }, Icons.AutoMirrored.Rounded.OpenInNew,
                    uiText(UiText.MUSIC_OPEN), enabled = !state.busy)
                GlassIconButton({ controller.choose(place, null) }, Icons.Rounded.Close,
                    uiText(UiText.MUSIC_CLEAR), enabled = !state.busy)
            }
        }
    }
}

@Composable
private fun LinkPicker(controller: SpotifyController, state: SpotifyState, only: MusicPlace?) {
    var link by rememberSaveable { mutableStateOf("") }
    var name by rememberSaveable { mutableStateOf("") }
    val parsed = remember(link, name) { SpotifyItem.parse(link, name) }
    GlassSurface(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(link, { link = it.take(2048) }, Modifier.fillMaxWidth(), singleLine = true,
                label = { Text(uiText(UiText.MUSIC_LINK)) }, isError = link.isNotBlank() && parsed == null)
            if (link.isNotBlank() && parsed == null) Note(UiText.MUSIC_BAD_LINK)
            if (parsed != null) {
                OutlinedTextField(name, { name = it.take(160) }, Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(uiText(UiText.MUSIC_LABEL)) })
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) { AssignButtons(controller, state, parsed, only) }
            }
        }
    }
}

@Composable
private fun AssignButtons(controller: SpotifyController, state: SpotifyState, item: SpotifyItem, only: MusicPlace?) {
    MusicPlace.entries.filter { only == null || it == only }.forEach { place ->
        val selected = state.choice(place)?.uri == item.uri
        GlassButton({ controller.choose(place, item) }, enabled = !state.busy, compact = true, accent = selected,
            leadingIcon = if (selected) Icons.Rounded.Check else Icons.Rounded.Add) {
            Text(uiText(place.label))
        }
    }
}
