package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import me.enivzoy.anilife.app.data.AniListListStatus
import me.enivzoy.anilife.app.data.AniListRepository
import me.enivzoy.anilife.app.data.TrackingAccount
import me.enivzoy.anilife.app.data.TrackingConnection
import me.enivzoy.anilife.app.data.TrackingEntry
import me.enivzoy.anilife.app.data.TrackingIdentity
import me.enivzoy.anilife.app.ui.AniLifeColors
import me.enivzoy.anilife.app.ui.AnimePosterCard
import me.enivzoy.anilife.app.ui.appEnter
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
    caveLibrary: me.enivzoy.anilife.app.data.LocalLibraryStore? = null,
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
            upscaledIds = upscaledIds,
            onOpen = onOpen,
            onBrowse = onBrowse,
        )
    }
}

@Composable
internal fun LocalLibrary(
    entries: List<me.enivzoy.anilife.core.model.AnimeCard>,
    upscaledIds: Set<Long>,
    onOpen: (Long) -> Unit,
    onBrowse: () -> Unit,
    caveMode: Boolean = false,
) {
    if (entries.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            EmptyPanel(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                icon = Icons.Rounded.VideoLibrary,
                title = uiText(if (caveMode) UiText.LIBRARY_CAVE_EMPTY else UiText.LIBRARY_LOCAL_EMPTY),
                message = uiText(if (caveMode) UiText.LIBRARY_CAVE_EMPTY_HELP else UiText.LIBRARY_LOCAL_EMPTY_HELP),
                action = {
                    Button(
                        onClick = onBrowse,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AniLifeColors.Primary,
                            contentColor = AniLifeColors.PrimaryForeground,
                        ),
                    ) {
                        Text(uiText(UiText.LIBRARY_EXPLORE), fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                },
            )
        }
    } else {
        val gridState = rememberLazyGridState()
        Column(Modifier.fillMaxSize()) {
            Column(
                Modifier.fillMaxWidth().padding(start = 32.dp, end = 32.dp, top = 30.dp, bottom = 16.dp),
            ) {
                Text(uiText(UiText.LIBRARY), color = AniLifeColors.Foreground, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                val summaryKey = if (caveMode) {
                    if (entries.size == 1) UiText.LIBRARY_SAVED_ONE else UiText.LIBRARY_SAVED_MANY
                } else {
                    if (entries.size == 1) UiText.LIBRARY_LOCAL_ONE else UiText.LIBRARY_LOCAL_MANY
                }
                Text(
                    text = uiText(summaryKey, entries.size),
                    color = AniLifeColors.MutedForeground,
                    fontSize = 14.sp,
                )
            }
            Box(Modifier.weight(1f).fillMaxWidth()) {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 160.dp),
                    state = gridState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 32.dp, end = 32.dp, top = 4.dp, bottom = 40.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(26.dp),
                ) {
                    items(items = entries, key = { it.id }) { anime ->
                        AnimePosterCard(
                            anime = anime,
                            onClick = { onOpen(anime.id) },
                            width = null,
                            upscaled = anime.id in upscaledIds,
                        )
                    }
                }
                PageScrollbar(rememberScrollbarAdapter(gridState), Modifier.align(Alignment.CenterEnd))
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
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
    var error by remember { mutableStateOf<String?>(null) }
    var busyEntry by remember { mutableStateOf<Long?>(null) }
    var statusFilter by remember { mutableStateOf<AniListListStatus?>(null) }
    val counts = remember(entries) { entries.groupingBy { it.status }.eachCount() }
    val activeFilter = statusFilter?.takeIf { it in counts }
    LaunchedEffect(statusFilter, activeFilter, syncing) {
        if (!syncing && activeFilter == null) statusFilter = null
    }
    val gridState = key(activeFilter) { rememberLazyGridState() }
    val filteredEntries = remember(entries, activeFilter) {
        if (activeFilter == null) entries else entries.filter { it.status == activeFilter }
    }

    Column(Modifier.fillMaxSize()) {
        Column(
            Modifier.fillMaxWidth().padding(start = 32.dp, end = 32.dp, top = 26.dp, bottom = 16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(uiText(UiText.LIBRARY_ACCOUNT_TITLE, identity.provider.label), color = AniLifeColors.Foreground, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                    Text(
                        uiText(UiText.LIBRARY_ACCOUNT_SUMMARY, identity.name, filteredEntries.size, entries.size, identity.provider.label),
                        color = AniLifeColors.MutedForeground,
                        fontSize = 13.sp,
                    )
                }
                if (syncing) CircularProgressIndicator(Modifier.width(20.dp), strokeWidth = 2.dp)
            }
            syncMessage?.let { Text(it, color = AniLifeColors.Destructive, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp)) }
            error?.let { Text(it, color = AniLifeColors.Destructive, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp)) }
            FlowRow(
                modifier = Modifier.padding(top = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                StatusChip(
                    label = uiText(UiText.ALL),
                    selected = activeFilter == null,
                    onClick = { statusFilter = null },
                )
                AniListListStatus.entries.forEach { status ->
                    val count = counts[status] ?: 0
                    if (count > 0) {
                        StatusChip(
                            label = "${uiText(libraryStatusKey(status))} ($count)",
                            selected = activeFilter == status,
                            onClick = { statusFilter = status },
                        )
                    }
                }
            }
        }

        if (filteredEntries.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                EmptyPanel(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    icon = Icons.Rounded.VideoLibrary,
                    title = uiText(UiText.LIBRARY_ACCOUNT_EMPTY, identity.provider.label),
                    message = uiText(UiText.LIBRARY_ACCOUNT_EMPTY_HELP),
                    action = {
                        Button(
                            onClick = onBrowse,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = AniLifeColors.Primary,
                                contentColor = AniLifeColors.PrimaryForeground,
                            ),
                        ) { Text(uiText(UiText.LIBRARY_EXPLORE)) }
                    },
                )
            }
        } else {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                LazyVerticalGrid(
                    columns = GridCells.Adaptive(minSize = 160.dp),
                    state = gridState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 32.dp, end = 32.dp, top = 4.dp, bottom = 40.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalArrangement = Arrangement.spacedBy(22.dp),
                ) {
                    items(filteredEntries, key = { "${it.provider.name}-${it.entryId}" }) { entry ->
                        var showEditor by remember(entry.entryId) { mutableStateOf(false) }
                        Box(
                            Modifier.pointerInput(entry.entryId) {
                                // Right-click opens the entry editor; primary clicks stay with the card.
                                awaitEachGesture {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    if (event.buttons.isSecondaryPressed) {
                                        showEditor = true
                                        do {
                                            val follow = awaitPointerEvent(PointerEventPass.Initial)
                                        } while (follow.changes.any { it.pressed })
                                    }
                                }
                            },
                        ) {
                            AnimePosterCard(
                                anime = entry.anime,
                                onClick = {
                                    if (entry.anime.id > 0L) {
                                        onOpen(entry.anime.id)
                                    } else {
                                        scope.launch {
                                            val resolved = TrackingAccount.anilistIdFor(entry)
                                            if (resolved != null) onOpen(resolved)
                                            else error = "Couldn't find ${entry.anime.title} on AniList."
                                        }
                                    }
                                },
                                width = null,
                                upscaled = entry.anime.id in upscaledIds,
                            )
                        }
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
                                            error = failure.message ?: "Couldn't update ${identity.provider.label}."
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
                                            error = failure.message ?: "Couldn't remove this ${identity.provider.label} entry."
                                        } finally {
                                            busyEntry = null
                                        }
                                    }
                                },
                            )
                        }
                    }
                }
                PageScrollbar(rememberScrollbarAdapter(gridState), Modifier.align(Alignment.CenterEnd))
            }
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

@Composable
private fun StatusChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val bg = if (selected) AniLifeColors.Primary else AniLifeColors.Muted
    val fg = if (selected) AniLifeColors.PrimaryForeground else AniLifeColors.MutedForeground
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(label, color = fg, fontSize = 12.sp, fontWeight = FontWeight.Medium)
    }
}
