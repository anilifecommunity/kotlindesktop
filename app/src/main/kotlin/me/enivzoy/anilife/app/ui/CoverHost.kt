package me.enivzoy.anilife.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.enivzoy.anilife.app.data.AniListRepository
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.data.ContinueEntry
import me.enivzoy.anilife.app.data.ContinueStore
import me.enivzoy.anilife.app.data.LocalLibraryStore
import me.enivzoy.anilife.app.data.TrackingAccount
import me.enivzoy.anilife.app.screens.BrowseLibrary
import me.enivzoy.anilife.app.screens.ListEntryEditorDialog
import me.enivzoy.anilife.app.screens.LocalStatusDialog
import me.enivzoy.anilife.app.screens.automaticLibraryStatus
import me.enivzoy.anilife.app.screens.toEditorEntry
import me.enivzoy.anilife.app.screens.toEditorScale
import me.enivzoy.anilife.core.model.AnimeCard
import me.enivzoy.anilife.core.model.AnimeDetail

internal enum class CoverAction { Watch, Read, Add, Edit, Refresh }

internal class CoverCommands(
    val repository: AniListRepository,
    val library: LocalLibraryStore,
    val cave: Boolean,
    val settings: AppSettings,
    val perform: (CoverAction, AnimeCard) -> Unit,
) {
    fun listed(card: AnimeCard): Boolean =
        if (!cave && TrackingAccount.identity.value != null) TrackingAccount.entries.value.any { it.matches(card) }
        else library.entries.value.any { it.id == card.id }
}

internal val LocalCoverCommands = compositionLocalOf<CoverCommands?> { null }
internal val LocalCoverRefresh = compositionLocalOf { 0 }

@Composable
internal fun CoverHost(
    repository: AniListRepository,
    settings: AppSettings,
    history: ContinueStore,
    caveLibrary: LocalLibraryStore?,
    enabled: Boolean,
    onWatch: (ContinueEntry) -> Unit,
    onRead: (AnimeDetail) -> Unit,
    onEnableManga: () -> Unit,
    content: @Composable () -> Unit,
) {
    val library = caveLibrary ?: repository.library
    val cave = caveLibrary != null
    val scope = rememberCoroutineScope()
    var refresh by remember { mutableIntStateOf(0) }
    var notice by remember { mutableStateOf<UiText?>(null) }
    var edit by remember { mutableStateOf<AnimeCard?>(null) }
    var enable by remember { mutableStateOf<AnimeCard?>(null) }
    var busy by remember { mutableStateOf(false) }
    val previews = remember { CoverPreviews() }
    val watch by rememberUpdatedState(onWatch)
    val read by rememberUpdatedState(onRead)

    fun runAction(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                notice = UiText.COVER_FAILED
            } finally {
                busy = false
            }
        }
    }

    fun openManga(card: AnimeCard) = runAction {
        val id = TrackingAccount.anilistIdFor(card) ?: error("Missing AniList ID")
        read(repository.detail(id))
    }

    val commands = remember(repository, library, history, settings) {
        CoverCommands(repository, library, cave, settings) { action, card ->
            previews.close()
            val linked = !cave && TrackingAccount.identity.value != null
            when (action) {
                CoverAction.Watch -> runAction {
                    val id = TrackingAccount.anilistIdFor(card) ?: error("Missing AniList ID")
                    val media = if (id == card.id) card else card.copy(id = id)
                    val progress = if (cave && settings.caveIncognito) null
                        else history.entries.value.firstOrNull { it.anime.id == id }
                    val entry = if (linked) TrackingAccount.entries.value.firstOrNull { it.matches(media) } else null
                    watch(BrowseLibrary(history = listOfNotNull(progress), tracking = listOfNotNull(entry)).playback(media))
                }
                CoverAction.Read -> if (settings.expManga) openManga(card) else enable = card
                CoverAction.Add -> runAction {
                    if (linked) TrackingAccount.addToList(card)
                    else withContext(Dispatchers.IO) { library.addNew(listOf(card)) }
                    notice = UiText.COVER_ADDED
                }
                CoverAction.Edit -> edit = card
                CoverAction.Refresh -> runAction {
                    notice = UiText.COVER_REFRESHING
                    repository.refreshCatalog()
                    refresh++
                    if (linked) TrackingAccount.refresh()
                }
            }
        }
    }
    val active = enabled && settings.coverPreviews && (previews.menu != null || LocalWindowInfo.current.isWindowFocused) &&
        edit == null && enable == null
    LaunchedEffect(active) { if (!active) previews.close() }
    CompositionLocalProvider(
        LocalCoverCommands provides commands,
        LocalCoverPreviews provides previews.takeIf { active },
        LocalCoverRefresh provides refresh,
    ) {
        Box(Modifier.fillMaxSize().then(if (active) Modifier.previewViewport(previews) else Modifier)) {
            content()
            if (active) previews.Overlay()
            notice?.let { message ->
                LaunchedEffect(message) { delay(2600); notice = null }
                Text(uiText(message), Modifier.align(Alignment.BottomCenter).padding(20.dp)
                    .background(AniLifeColors.Card, RoundedCornerShape(12.dp)).padding(14.dp),
                    color = AniLifeColors.CardForeground)
            }
        }
    }
    enable?.let { card ->
        AlertDialog(
            onDismissRequest = { enable = null },
            text = { Text(uiText(UiText.COVER_ENABLE)) },
            confirmButton = { TextButton(onClick = {
                enable = null
                onEnableManga()
                openManga(card)
            }) { Text(uiText(UiText.RECOMMENDED_ENABLE)) } },
            dismissButton = { TextButton(onClick = { enable = null }) { Text(uiText(UiText.CANCEL)) } },
        )
    }
    edit?.let { card ->
        val identity = TrackingAccount.identity.value.takeUnless { cave }
        val entry = TrackingAccount.entries.value.firstOrNull { it.matches(card) }
        if (identity != null && entry != null) {
            ListEntryEditorDialog(
                entry.toEditorEntry(), identity.scoreScale.toEditorScale(), identity.provider.label, busy,
                onClose = { edit = null },
                onUpdate = { status, count, score -> runAction {
                    TrackingAccount.updateEntry(entry, status, count, score)
                    edit = null
                } },
                onDelete = { runAction { TrackingAccount.deleteEntry(entry); edit = null } },
            )
        } else {
            val progress = history.entries.value.firstOrNull { it.anime.id == card.id }?.progress
            LocalStatusDialog(card.title, automaticLibraryStatus(card, progress, settings.aniListSubmitPercent),
                library.listStatuses.value[card.id], onDismiss = { edit = null }) { status ->
                withContext(Dispatchers.IO) { library.setListStatus(card.id, status) }
            }
        }
    }
}
