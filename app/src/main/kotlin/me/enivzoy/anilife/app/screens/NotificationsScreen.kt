package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.MarkEmailRead
import androidx.compose.material.icons.rounded.MarkEmailUnread
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.oshai.kotlinlogging.KotlinLogging
import me.enivzoy.anilife.app.data.Notice
import me.enivzoy.anilife.app.data.NoticeStore
import me.enivzoy.anilife.app.data.ReleaseNotifier
import me.enivzoy.anilife.app.ui.AniLifeColors
import me.enivzoy.anilife.app.ui.Chip
import me.enivzoy.anilife.app.ui.EmptyPanel
import me.enivzoy.anilife.app.ui.GlassIconButton
import me.enivzoy.anilife.app.ui.PageScrollbar
import me.enivzoy.anilife.app.ui.RemoteImage
import me.enivzoy.anilife.app.ui.LocalUiLanguage
import me.enivzoy.anilife.app.ui.UiLanguage
import me.enivzoy.anilife.app.ui.UiText
import me.enivzoy.anilife.app.ui.uiText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

private val notificationsLogger = KotlinLogging.logger("AniLife.notifications")

private enum class NoticeTab(val label: UiText) {
    All(UiText.ALL),
    Airing(UiText.NOTICE_AIRING),
    Downloads(UiText.DOWNLOADS),
    Manga(UiText.MANGA),
}

/**
 * The app's notification log: new episodes of the titles in the library, reminders and finished
 * downloads, newest first and grouped by age.
 */
@Composable
fun NotificationsScreen(
    store: NoticeStore,
    notifier: ReleaseNotifier?,
    onOpenAnime: (Long) -> Unit,
    pagePollingEnabled: Boolean = true,
    episodeChecksEnabled: Boolean = true,
    onOpenManga: (() -> Unit)? = null,
) {
    val notices by store.notices.collectAsState()
    var tab by remember { mutableStateOf(NoticeTab.All) }
    var checking by remember { mutableStateOf(false) }
    var showClearConfirm by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val language = LocalUiLanguage.current
    fun updateHistory(action: () -> Unit) {
        scope.launch {
            try {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { action() }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                notificationsLogger.warn { "Could not update notification history: ${failure::class.simpleName}" }
                snackbarHostState.showSnackbar(UiText.NOTICE_HISTORY_ERROR.inLanguage(language))
            }
        }
    }

    LaunchedEffect(pagePollingEnabled, episodeChecksEnabled, notifier) {
        if (pagePollingEnabled && episodeChecksEnabled) {
            while (true) {
                delay(REFRESH_EVERY_MS)
                notifier?.let { activeNotifier ->
                    try {
                        activeNotifier.check()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        notificationsLogger.warn(failure) { "Periodic notification refresh failed." }
                    }
                }
            }
        }
    }

    val shown = remember(notices, tab) { notices.filter { it.matches(tab) } }
    val zone = ZoneId.systemDefault()
    var today by remember(zone) { mutableStateOf(LocalDate.now(zone)) }
    LaunchedEffect(zone) {
        while (true) {
            today = LocalDate.now(zone)
            val midnight = today.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
            delay((midnight - System.currentTimeMillis()).coerceAtLeast(1L))
        }
    }
    val grouped = remember(shown, today, zone) { groupByAge(shown, today, zone) }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 32.dp, end = 32.dp, top = 30.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(uiText(UiText.NOTIFICATIONS), color = AniLifeColors.Foreground, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(6.dp))
                Text(
                    uiText(UiText.NOTICE_DESCRIPTION),
                    color = AniLifeColors.MutedForeground,
                    fontSize = 14.sp,
                )
            }
            IconAction(
                icon = Icons.Rounded.Refresh,
                label = uiText(UiText.REFRESH),
                enabled = !checking && episodeChecksEnabled && notifier != null,
                onClick = {
                    checking = true
                    scope.launch {
                        try {
                            notifier?.check()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            notificationsLogger.warn(failure) { "Manual notification refresh failed." }
                            snackbarHostState.showSnackbar(UiText.NOTICE_REFRESH_ERROR.inLanguage(language))
                        } finally {
                            checking = false
                        }
                    }
                },
            )
            Spacer(Modifier.width(8.dp))
            IconAction(
                icon = Icons.Rounded.Check,
                label = uiText(UiText.NOTICE_MARK_ALL_READ),
                enabled = notices.any { !it.read },
                onClick = { updateHistory { store.markAllRead() } },
            )
            Spacer(Modifier.width(8.dp))
            IconAction(
                icon = Icons.Rounded.DeleteSweep,
                label = uiText(UiText.NOTICE_CLEAR_HISTORY),
                enabled = notices.isNotEmpty(),
                onClick = { showClearConfirm = true },
            )
        }

        Row(
            Modifier.padding(start = 32.dp, end = 32.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            NoticeTab.entries.forEach { entry ->
                if (entry == NoticeTab.Manga && onOpenManga == null && notices.none { it.kind == "manga" }) return@forEach
                val count = notices.count { !it.read && it.matches(entry) }
                val label = uiText(entry.label)
                Chip(
                    text = if (count > 0) "$label · $count" else label,
                    container = if (tab == entry) AniLifeColors.Primary else AniLifeColors.Secondary,
                    content = if (tab == entry) AniLifeColors.PrimaryForeground else AniLifeColors.MutedForeground,
                    modifier = Modifier.clickable { tab = entry },
                )
            }
        }

        Box(Modifier.fillMaxSize()) {
            if (shown.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    EmptyPanel(
                        icon = Icons.Rounded.Notifications,
                        title = uiText(UiText.NOTICE_EMPTY_TITLE),
                        message = uiText(UiText.NOTICE_EMPTY_MESSAGE),
                    )
                }
            } else {
                val listState = remember(tab) { LazyListState() }
                Box(Modifier.fillMaxSize()) {
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        state = listState,
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(
                            start = 32.dp,
                            end = 32.dp,
                            bottom = 48.dp,
                        ),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        grouped.forEach { (name, list) ->
                            item(key = "group-${name.name}") {
                                Text(
                                    uiText(name).uppercase(),
                                    color = AniLifeColors.MutedForeground,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.padding(top = 12.dp, bottom = 2.dp),
                                )
                            }
                            items(list, key = { it.id }) { notice ->
                                NoticeCard(
                                    notice = notice,
                                    onOpenAnime = onOpenAnime,
                                    onOpenManga = onOpenManga,
                                    onToggleRead = { updateHistory { store.setRead(notice.id, !notice.read) } },
                                    onDelete = { updateHistory { store.delete(notice.id) } },
                                )
                            }
                        }
                    }
                    PageScrollbar(listState, Modifier.align(Alignment.CenterEnd))
                }
            }
            SnackbarHost(snackbarHostState, Modifier.align(Alignment.BottomCenter).padding(24.dp))
        }
        if (showClearConfirm) {
            AlertDialog(
                onDismissRequest = { showClearConfirm = false },
                title = { Text(uiText(UiText.NOTICE_CLEAR_QUESTION)) },
                text = { Text(uiText(UiText.NOTICE_CLEAR_WARNING)) },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showClearConfirm = false
                            updateHistory { store.clear() }
                        },
                        colors = ButtonDefaults.textButtonColors(contentColor = AniLifeColors.Primary),
                    ) {
                        Text(uiText(UiText.NOTICE_CLEAR_ALL))
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { showClearConfirm = false },
                        colors = ButtonDefaults.textButtonColors(contentColor = AniLifeColors.Foreground),
                    ) {
                        Text(uiText(UiText.CANCEL))
                    }
                },
                containerColor = AniLifeColors.Card,
                titleContentColor = AniLifeColors.Foreground,
                textContentColor = AniLifeColors.MutedForeground,
            )
        }
    }
}

private fun Notice.matches(tab: NoticeTab): Boolean = when (tab) {
    NoticeTab.All -> true
    NoticeTab.Airing -> kind == "airing" || kind == "reminder"
    NoticeTab.Downloads -> kind == "download"
    NoticeTab.Manga -> kind == "manga"
}

@Composable
private fun NoticeCard(
    notice: Notice,
    onOpenAnime: (Long) -> Unit,
    onOpenManga: (() -> Unit)?,
    onToggleRead: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(AniLifeColors.Card)
            .then(
                if (notice.read) {
                    Modifier.border(1.dp, AniLifeColors.Border, RoundedCornerShape(14.dp))
                } else {
                    Modifier.border(1.dp, AniLifeColors.Primary, RoundedCornerShape(14.dp))
                }
            )
            .clickable(enabled = if (notice.kind == "manga") onOpenManga != null else notice.animeId != null) {
                if (notice.kind == "manga") onOpenManga?.invoke() else notice.animeId?.let(onOpenAnime)
            }
            .padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (!notice.image.isNullOrBlank()) {
            RemoteImage(
                url = notice.image,
                contentDescription = null,
                modifier = Modifier.size(width = 46.dp, height = 66.dp).clip(RoundedCornerShape(8.dp)),
            )
        } else {
            Box(
                Modifier.size(width = 46.dp, height = 66.dp).clip(RoundedCornerShape(8.dp))
                    .background(AniLifeColors.CardHover),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Rounded.Notifications,
                    contentDescription = null,
                    tint = AniLifeColors.MutedForeground,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                notice.title,
                color = AniLifeColors.Foreground,
                fontSize = 15.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            notice.body?.let {
                Text(
                    it,
                    color = AniLifeColors.MutedForeground,
                    fontSize = 13.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                noticeDateLabel(notice.createdAt, LocalUiLanguage.current, ZoneId.systemDefault()),
                color = AniLifeColors.MutedForeground,
                fontSize = 11.sp,
                maxLines = 1,
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                IconAction(
                    icon = if (notice.read) Icons.Rounded.MarkEmailUnread else Icons.Rounded.MarkEmailRead,
                    label = uiText(if (notice.read) UiText.NOTICE_MARK_UNREAD else UiText.NOTICE_MARK_READ),
                    enabled = true,
                    onClick = onToggleRead,
                    buttonSize = 32.dp,
                )
                IconAction(
                    icon = Icons.Rounded.Delete,
                    label = uiText(UiText.NOTICE_DELETE),
                    enabled = true,
                    onClick = onDelete,
                    buttonSize = 32.dp,
                )
            }
        }
    }
}

@Composable
private fun IconAction(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    enabled: Boolean,
    onClick: () -> Unit,
    buttonSize: androidx.compose.ui.unit.Dp = 38.dp,
) {
    GlassIconButton(
        onClick, icon, label, enabled = enabled, size = buttonSize, iconSize = 17.dp,
        shape = CircleShape, alwaysGlass = true,
    )
}

internal fun groupByAge(notices: List<Notice>, today: LocalDate, zone: ZoneId): Map<UiText, List<Notice>> {
    val yesterday = today.minusDays(1)
    val monday = today.minusDays(today.dayOfWeek.value - 1L)
    val monthStart = today.minusDays(29)
    return notices.groupBy { notice ->
        val date = Instant.ofEpochMilli(notice.createdAt).atZone(zone).toLocalDate()
        when {
            date >= today -> UiText.SCHEDULE_TODAY
            date == yesterday -> UiText.SCHEDULE_YESTERDAY
            date >= monday -> UiText.NOTICE_THIS_WEEK
            date >= monthStart -> UiText.NOTICE_LAST_30_DAYS
            else -> UiText.NOTICE_OLDER
        }
    }
}

private val englishDate = DateTimeFormatter.ofPattern("d MMM", Locale.ENGLISH)
private val chineseDate = DateTimeFormatter.ofPattern("M月d日", Locale.SIMPLIFIED_CHINESE)

internal fun noticeDateLabel(timestamp: Long, language: UiLanguage, zone: ZoneId): String =
    Instant.ofEpochMilli(timestamp).atZone(zone)
        .format(if (language == UiLanguage.SIMPLIFIED_CHINESE) chineseDate else englishDate)

private const val REFRESH_EVERY_MS = 15 * 60 * 1000L
