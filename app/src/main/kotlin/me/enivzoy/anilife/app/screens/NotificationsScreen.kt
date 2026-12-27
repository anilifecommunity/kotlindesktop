package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DoneAll
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.LiveTv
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.oshai.kotlinlogging.KotlinLogging
import me.enivzoy.anilife.app.data.Notice
import me.enivzoy.anilife.app.data.NoticeStore
import me.enivzoy.anilife.app.data.ReleaseNotifier
import me.enivzoy.anilife.app.ui.AniLifeColors
import me.enivzoy.anilife.app.ui.GlassButton
import me.enivzoy.anilife.app.ui.glassSurface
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

private enum class NoticeTab(val icon: ImageVector, val label: UiText? = null) {
    All(Icons.Rounded.Notifications, UiText.ALL),
    Unread(Icons.Rounded.MarkEmailUnread),
    Airing(Icons.Rounded.LiveTv, UiText.NOTICE_AIRING),
    Downloads(Icons.Rounded.Download, UiText.DOWNLOADS),
    Manga(Icons.AutoMirrored.Rounded.MenuBook, UiText.MANGA),
}

private fun UiLanguage.noticeText(english: String, chinese: String): String =
    if (this == UiLanguage.SIMPLIFIED_CHINESE) chinese else english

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
    val refreshStatus = notifier?.status?.collectAsState()?.value
    val checking = refreshStatus?.checking == true
    val canRefresh = episodeChecksEnabled && notifier != null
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
        if (pagePollingEnabled && episodeChecksEnabled && notifier != null) {
            while (true) {
                delay(REFRESH_EVERY_MS)
                if (!notifier.status.value.checking) {
                    try {
                        notifier.check()
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        notificationsLogger.warn(failure) { "Periodic notification refresh failed." }
                    }
                }
            }
        }
    }

    val showManga = onOpenManga != null || notices.any { it.kind == "manga" }
    // Deleting the last manga alert may also remove its tab if the reader is disabled.
    val current = if (tab == NoticeTab.Manga && !showManga) NoticeTab.All else tab
    LaunchedEffect(showManga) {
        if (!showManga && tab == NoticeTab.Manga) tab = NoticeTab.All
    }
    val shown = remember(notices, current) { notices.filter { it.matches(current) } }
    val unread = notices.count { !it.read }
    val refresh: () -> Unit = {
        if (canRefresh && !checking) scope.launch {
            try {
                notifier?.check()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                notificationsLogger.warn(failure) { "Manual notification refresh failed." }
                snackbarHostState.showSnackbar(UiText.NOTICE_REFRESH_ERROR.inLanguage(language))
            }
        }
    }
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

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        Column(Modifier.widthIn(max = 1200.dp).fillMaxSize().padding(horizontal = 24.dp)) {
            val checkedAt = refreshStatus?.lastSuccess?.takeIf { canRefresh && it > 0 }
            NotificationHeader(
                unread = unread, hasHistory = notices.isNotEmpty(), checking = checking,
                checkedAt = checkedAt?.let { noticeTime(it, today, language, zone) },
                onRefresh = refresh.takeIf { canRefresh && notices.isNotEmpty() },
                onRead = { updateHistory { store.markAllRead() } },
                onClear = { showClearConfirm = true },
            )
            NotificationFilters(current, showManga, notices) { tab = it }

            Box(Modifier.weight(1f).fillMaxWidth()) {
                if (shown.isEmpty()) {
                    NotificationEmpty(
                        current, checking, showManga,
                        onRefresh = refresh.takeIf { canRefresh && notices.isEmpty() && current == NoticeTab.All },
                        onAll = { tab = NoticeTab.All },
                    )
                } else {
                    val listState = remember(current) { LazyListState() }
                    LazyColumn(
                        Modifier.fillMaxSize(),
                        state = listState,
                        contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 40.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        grouped.forEach { (name, list) ->
                            item(key = "group-${name.name}") {
                                Text(
                                    uiText(name).uppercase(),
                                    color = AniLifeColors.MutedForeground,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.Bold,
                                    letterSpacing = 1.sp,
                                    modifier = Modifier.padding(top = 14.dp, bottom = 2.dp),
                                )
                            }
                            items(list, key = { it.id }) { notice ->
                                NoticeCard(
                                    notice = notice,
                                    time = noticeTime(notice.createdAt, today, language, zone),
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
        }
        SnackbarHost(snackbarHostState, Modifier.align(Alignment.BottomCenter).padding(24.dp))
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
    NoticeTab.Unread -> !read
    NoticeTab.Airing -> kind == "airing" || kind == "reminder"
    NoticeTab.Downloads -> kind == "download"
    NoticeTab.Manga -> kind == "manga"
}

@Composable
private fun NotificationHeader(
    unread: Int,
    hasHistory: Boolean,
    checking: Boolean,
    checkedAt: String?,
    onRefresh: (() -> Unit)?,
    onRead: () -> Unit,
    onClear: () -> Unit,
) {
    val language = LocalUiLanguage.current
    BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 24.dp, bottom = 18.dp)) {
        val compact = maxWidth < 700.dp
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    uiText(UiText.NOTIFICATIONS), color = AniLifeColors.Foreground,
                    fontSize = if (compact) 24.sp else 30.sp, fontWeight = FontWeight.Bold,
                )
                val status = listOfNotNull(
                    if (unread > 0) language.noticeText("$unread unread", "$unread 条未读") else null,
                    checkedAt?.let { language.noticeText("Last checked $it", "上次检查 $it") },
                ).joinToString("  ·  ")
                if (status.isNotEmpty()) Text(status, color = AniLifeColors.MutedForeground, fontSize = 13.sp)
            }
            if (onRefresh != null) {
                val label = uiText(if (checking) UiText.NOTICE_SETTINGS_CHECKING else UiText.REFRESH)
                if (compact) IconAction(Icons.Rounded.Refresh, label, !checking, onRefresh)
                else GlassButton(onRefresh, enabled = !checking, leadingIcon = Icons.Rounded.Refresh, shape = CircleShape) {
                    Text(label, fontSize = 13.sp)
                }
            }
            if (unread > 0) {
                val label = uiText(UiText.NOTICE_MARK_ALL_READ)
                if (compact) IconAction(Icons.Rounded.DoneAll, label, true, onRead)
                else GlassButton(onRead, leadingIcon = Icons.Rounded.DoneAll, shape = CircleShape) {
                    Text(label, fontSize = 13.sp)
                }
            }
            if (hasHistory) IconAction(Icons.Rounded.DeleteSweep, uiText(UiText.NOTICE_CLEAR_HISTORY), true, onClear)
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun NotificationFilters(
    current: NoticeTab,
    showManga: Boolean,
    notices: List<Notice>,
    onSelect: (NoticeTab) -> Unit,
) {
    val language = LocalUiLanguage.current
    BoxWithConstraints(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
        val showIcons = maxWidth >= if (showManga) 720.dp else 610.dp
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            NoticeTab.entries.forEach { tab ->
                if (tab == NoticeTab.Manga && !showManga) return@forEach
                val count = notices.count { it.matches(tab) }
                val active = current == tab
                GlassButton(
                    { onSelect(tab) },
                    modifier = Modifier.semantics { selected = active },
                    leadingIcon = tab.icon.takeIf { showIcons },
                    accent = active,
                    shape = CircleShape,
                ) {
                    Text(
                        tab.label?.let { uiText(it) } ?: language.noticeText("Unread", "未读"),
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Medium,
                        fontSize = 13.sp,
                    )
                    if (count > 0) Text(count.toString(), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
private fun NotificationEmpty(
    tab: NoticeTab,
    checking: Boolean,
    showManga: Boolean,
    onRefresh: (() -> Unit)?,
    onAll: () -> Unit,
) {
    val language = LocalUiLanguage.current
    val title = when (tab) {
        NoticeTab.All -> language.noticeText("No notifications yet", "暂无通知")
        NoticeTab.Unread -> language.noticeText("You're all caught up", "所有通知均已阅读")
        NoticeTab.Airing -> language.noticeText("No episode alerts yet", "暂无剧集提醒")
        NoticeTab.Downloads -> language.noticeText("No download updates yet", "暂无下载通知")
        NoticeTab.Manga -> language.noticeText("No chapter alerts yet", "暂无漫画更新通知")
    }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(vertical = 16.dp)
            .glassSurface(RoundedCornerShape(24.dp), alpha = 0.32f)
            .padding(horizontal = 24.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            Modifier.size(84.dp).background(AniLifeColors.Primary.copy(alpha = 0.08f), CircleShape)
                .border(1.dp, AniLifeColors.Primary.copy(alpha = 0.17f), CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                if (tab == NoticeTab.Unread) Icons.Rounded.DoneAll else tab.icon, null,
                tint = AniLifeColors.Primary, modifier = Modifier.size(36.dp),
            )
        }
        Text(title, color = AniLifeColors.Foreground, fontSize = 21.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        if (tab == NoticeTab.All) {
            Text(
                if (showManga) language.noticeText(
                    "New episodes, manga chapters and download updates will appear here.",
                    "新剧集、漫画章节和下载更新将显示在这里。",
                ) else uiText(UiText.NOTICE_EMPTY_MESSAGE),
                color = AniLifeColors.MutedForeground, fontSize = 14.sp, lineHeight = 21.sp,
                textAlign = TextAlign.Center, modifier = Modifier.widthIn(max = 430.dp),
            )
            if (onRefresh != null) {
                GlassButton(onRefresh, enabled = !checking, accent = true, leadingIcon = Icons.Rounded.Refresh, shape = CircleShape) {
                    Text(uiText(if (checking) UiText.NOTICE_SETTINGS_CHECKING else UiText.NOTICE_SETTINGS_CHECK_NOW), fontSize = 14.sp)
                }
            }
        } else {
            GlassButton(onAll, shape = CircleShape) {
                Text(language.noticeText("View all notifications", "查看所有通知"), fontSize = 14.sp)
            }
        }
    }
}

private val notificationClock = DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

private fun noticeTime(timestamp: Long, today: LocalDate, language: UiLanguage, zone: ZoneId): String {
    val dateTime = Instant.ofEpochMilli(timestamp).atZone(zone)
    return if (dateTime.toLocalDate() == today) dateTime.format(notificationClock)
    else noticeDateLabel(timestamp, language, zone)
}

@Composable
private fun NoticeCard(
    notice: Notice,
    time: String,
    onOpenAnime: (Long) -> Unit,
    onOpenManga: (() -> Unit)?,
    onToggleRead: () -> Unit,
    onDelete: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(AniLifeColors.Card.copy(alpha = if (notice.read) 0.56f else 0.80f))
            .border(1.dp, if (notice.read) AniLifeColors.Border else AniLifeColors.Primary.copy(alpha = 0.34f), RoundedCornerShape(16.dp))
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
                    when (notice.kind) {
                        "download" -> Icons.Rounded.Download
                        "airing", "reminder" -> Icons.Rounded.LiveTv
                        "manga" -> Icons.AutoMirrored.Rounded.MenuBook
                        else -> Icons.Rounded.Notifications
                    },
                    contentDescription = null,
                    tint = AniLifeColors.MutedForeground,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (!notice.read) {
                    Box(Modifier.size(7.dp).background(AniLifeColors.Primary, CircleShape))
                    Spacer(Modifier.width(9.dp))
                }
                Text(
                    notice.title,
                    color = AniLifeColors.Foreground,
                    fontSize = 15.sp,
                    fontWeight = if (notice.read) FontWeight.Medium else FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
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
                time,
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
