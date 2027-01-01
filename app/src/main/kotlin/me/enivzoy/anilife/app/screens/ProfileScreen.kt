package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import me.enivzoy.anilife.app.ui.CoverArtwork
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import io.github.oshai.kotlinlogging.KotlinLogging
import me.enivzoy.anilife.app.data.openDesktopBrowser
import java.net.URI
import java.time.DateTimeException
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.enivzoy.anilife.app.data.AccountService
import me.enivzoy.anilife.app.data.AniListListStatus
import me.enivzoy.anilife.app.data.AniListSync
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.data.MyAnimeListSync
import me.enivzoy.anilife.app.data.TrackingAccount
import me.enivzoy.anilife.app.data.TrackingEntry
import me.enivzoy.anilife.app.data.TrackingProfile
import me.enivzoy.anilife.app.data.trackingSettingFor
import me.enivzoy.anilife.app.ui.AniLifeColors
import me.enivzoy.anilife.app.ui.GlassButton
import me.enivzoy.anilife.app.ui.GlassChoiceRow
import me.enivzoy.anilife.app.ui.GlassIconButton
import me.enivzoy.anilife.app.ui.LocalUiLanguage
import me.enivzoy.anilife.app.ui.PageScrollbar
import me.enivzoy.anilife.app.ui.UiLanguage
import me.enivzoy.anilife.app.ui.UiText
import me.enivzoy.anilife.app.ui.hoverScale
import me.enivzoy.anilife.app.ui.liquidGlass
import me.enivzoy.anilife.app.ui.uiText

private val profileLogger = KotlinLogging.logger {}

sealed interface ProfileState {
    data object Loading : ProfileState
    data object Unlinked : ProfileState
    data class Loaded(val data: UnifiedProfile) : ProfileState
}

data class UnifiedProfile(
    val provider: AccountService,
    val name: String,
    val avatar: String?,
    val banner: String?,
    val joined: YearMonth?,
    val profileUrl: String,
    val animeCount: Int,
    val watchHours: Int?,
    val meanScore: Double?,
    val scoreMaximum: Double,
    val statuses: Map<String, Int>,
    val watching: List<WatchingItem>,
)

data class WatchingItem(
    val anime: me.enivzoy.anilife.core.model.AnimeCard,
    val title: String,
    val cover: String?,
    val watchedEpisodes: Int,
    val totalEpisodes: Int,
    val progress: Float,
)

private data class MetricSlice(val label: String, val count: Int, val color: Color, val textKey: UiText? = null) {
    fun display(language: UiLanguage): String = profileMetricDisplay(label, textKey, language)
}
private data class YearBucket(val label: String, val count: Int)
private data class ActivityDay(val date: LocalDate, val count: Int)
private data class ActivityItem(val key: String, val anime: me.enivzoy.anilife.core.model.AnimeCard, val status: AniListListStatus, val progress: Int, val updatedAt: Long)

private data class ProfileMetrics(
    val daysWatched: Double,
    val episodes: Int,
    val completionRate: Int,
    val episodesToGo: Int,
    val list: List<MetricSlice>,
    val formats: List<MetricSlice>,
    val genres: List<MetricSlice>,
    val studios: List<MetricSlice>,
    val years: List<YearBucket>,
    val scores: List<Int>,
    val recent: List<ActivityItem>,
    val activity: List<ActivityDay>,
    val activeDays: Int,
    val streak: Int,
    val longestStreak: Int,
)

@Composable
fun ProfileScreen(
    settings: AppSettings,
    onSettingsChange: ((AppSettings) -> AppSettings) -> Unit,
    onOpenAnime: (Long) -> Unit,
) {
    val identity by TrackingAccount.identity.collectAsState()
    val linked by TrackingAccount.linked.collectAsState()
    val entries by TrackingAccount.entries.collectAsState()
    val scope = rememberCoroutineScope()
    // Keep the dashboard through a failed refresh, but never across account changes.
    var state by remember(identity?.provider, identity?.id) { mutableStateOf<ProfileState>(ProfileState.Loading) }
    var error by remember(identity?.provider, identity?.id) { mutableStateOf<String?>(null) }
    var refreshing by remember(identity?.provider, identity?.id) { mutableStateOf(false) }
    var reloadKey by remember { mutableIntStateOf(0) }
    var tab by remember { mutableIntStateOf(0) }
    var tokenText by remember { mutableStateOf("") }
    var showTokenField by remember { mutableStateOf(false) }
    var connecting by remember { mutableStateOf(false) }

    suspend fun loadProfile() {
        error = null
        val current = identity
        if (current == null) {
            state = ProfileState.Unlinked
            return
        }
        refreshing = state is ProfileState.Loaded
        if (!refreshing) state = ProfileState.Loading
        try {
            try {
                TrackingAccount.refresh()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                // The profile endpoint can still succeed with the cached list.
            }
            currentCoroutineContext().ensureActive()
            val profile = TrackingAccount.profile()
            currentCoroutineContext().ensureActive()
            check(profile.identity.provider == current.provider && profile.identity.id == current.id) {
                "Account changed. Please retry."
            }
            state = ProfileState.Loaded(unifiedProfile(profile))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            currentCoroutineContext().ensureActive()
            error = failure.message?.takeIf(String::isNotBlank)
                ?: "Couldn't load your ${current.provider.label} profile."
            if (state !is ProfileState.Loaded) state = ProfileState.Unlinked
        } finally {
            refreshing = false
        }
    }

    LaunchedEffect(identity?.provider, identity?.id, reloadKey) {
        loadProfile()
    }

    Box(Modifier.fillMaxSize()) {
        when (val current = state) {
            ProfileState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = AniLifeColors.Primary)
            }

            ProfileState.Unlinked -> UnlinkedProfile(
                retryAvailable = identity != null,
                onRetry = { reloadKey++ },
                error = error,
                token = tokenText,
                onTokenChange = { tokenText = it },
                showTokenField = showTokenField,
                connecting = connecting,
                onAniList = {
                    scope.launch {
                        connecting = true
                        error = null
                        try {
                            error = launchAniListLogin()
                            showTokenField = error == null || me.enivzoy.anilife.app.data.linuxHost()
                        } finally {
                            connecting = false
                        }
                    }
                },
                onAniListToken = {
                    scope.launch {
                        error = null
                        connecting = true
                        try {
                            AniListSync.connect(tokenText)
                            tokenText = ""
                            showTokenField = false
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Throwable) {
                            error = failure.message ?: "AniList sign-in failed."
                        } finally {
                            connecting = false
                        }
                    }
                },
                onMal = {
                    scope.launch {
                        error = null
                        connecting = true
                        try {
                            MyAnimeListSync.configure()
                            MyAnimeListSync.connect()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Throwable) {
                            error = failure.message ?: "MyAnimeList sign-in failed."
                        } finally {
                            connecting = false
                        }
                    }
                },
            )

            is ProfileState.Loaded -> LoadedProfile(
                data = current.data,
                entries = entries,
                linkedProviders = linked,
                tab = tab,
                longestStreak = settings.longestStreak,
                onTab = { tab = it },
                onProvider = { provider ->
                    onSettingsChange { it.copy(trackingProvider = trackingSettingFor(provider)) }
                },
                error = error,
                onOpenAnime = { anime ->
                    scope.launch {
                        val resolved = TrackingAccount.anilistIdFor(anime)
                        currentCoroutineContext().ensureActive()
                        if (resolved != null) {
                            onOpenAnime(resolved)
                        } else {
                            error = "Couldn't find ${anime.title} on AniList."
                        }
                    }
                },
                onRefresh = { if (!refreshing) reloadKey++ },
                onOpenProfile = { url ->
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) {
                                openDesktopBrowser(URI.create(url))
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            error = failure.message ?: "Couldn't open the profile."
                        }
                    }
                },
                onLogout = {
                    scope.launch {
                        error = null
                        try {
                            if (current.data.provider == AccountService.ANI_LIST) {
                                AniListSync.disconnect()
                            } else {
                                MyAnimeListSync.disconnect()
                            }
                            state = ProfileState.Unlinked
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (failure: Throwable) {
                            error = failure.message ?: "Couldn't sign out."
                        }
                    }
                },
            )
        }
        if (refreshing) {
            LinearProgressIndicator(Modifier.fillMaxWidth().height(2.dp), color = AniLifeColors.Primary)
        }
    }
}

private fun unifiedProfile(profile: TrackingProfile) = UnifiedProfile(
    provider = profile.identity.provider,
    name = profile.identity.name,
    avatar = profile.identity.avatar,
    banner = profile.identity.banner ?: profile.identity.avatar,
    joined = profileJoinedMonth(profile.identity.joinedAt, ZoneId.systemDefault()),
    profileUrl = profile.identity.profileUrl,
    animeCount = profile.animeCount ?: 0,
    watchHours = profile.watchHours,
    meanScore = profile.meanScore,
    scoreMaximum = profile.identity.scoreScale.maximum,
    statuses = profile.statuses.mapKeys { it.key.apiValue },
    watching = profile.watching.map { item ->
        WatchingItem(
            anime = item.anime,
            title = item.anime.title,
            cover = item.anime.cover,
            watchedEpisodes = item.watchedEpisodes,
            totalEpisodes = item.totalEpisodes,
            progress = item.progress,
        )
    },
)

@Composable
internal fun UnlinkedProfile(
    retryAvailable: Boolean,
    onRetry: () -> Unit,
    error: String?,
    token: String,
    onTokenChange: (String) -> Unit,
    showTokenField: Boolean,
    connecting: Boolean,
    onAniList: () -> Unit,
    onAniListToken: () -> Unit,
    onMal: () -> Unit,
) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 460.dp)
                .verticalScroll(rememberScrollState())
                .liquidGlass(shape = RoundedCornerShape(26.dp))
                .padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(uiText(UiText.PROFILE_TITLE), color = AniLifeColors.Foreground, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Text(
                uiText(UiText.PROFILE_LINK_HELP),
                color = AniLifeColors.MutedForeground,
                fontSize = 13.sp,
                lineHeight = 19.sp,
                textAlign = TextAlign.Center,
            )
            if (retryAvailable) ProfileButton(uiText(UiText.PROFILE_RETRY), onClick = onRetry, modifier = Modifier.fillMaxWidth())
            ProfileButton(uiText(UiText.PROFILE_LINK_ANILIST), onClick = onAniList, enabled = !connecting, modifier = Modifier.fillMaxWidth())
            if (showTokenField) {
                LinuxAniListLoginLink()
                Text(
                    uiText(UiText.PROFILE_TOKEN_HELP),
                    color = AniLifeColors.MutedForeground,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    textAlign = TextAlign.Center,
                )
                OutlinedTextField(
                    value = token,
                    onValueChange = onTokenChange,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text(uiText(UiText.PROFILE_TOKEN_LABEL)) },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                )
                ProfileButton(
                    uiText(UiText.PROFILE_SAVE_TOKEN),
                    onClick = onAniListToken,
                    enabled = token.isNotBlank() && !connecting,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            ProfileButton(uiText(UiText.PROFILE_LINK_MAL), onClick = onMal, enabled = !connecting, modifier = Modifier.fillMaxWidth())
            error?.let { Text(it, color = AniLifeColors.Destructive, fontSize = 12.sp, textAlign = TextAlign.Center) }
        }
    }
}

@Composable
internal fun LoadedProfile(
    data: UnifiedProfile,
    entries: List<TrackingEntry>,
    linkedProviders: Set<AccountService>,
    tab: Int,
    longestStreak: Int,
    onTab: (Int) -> Unit,
    onProvider: (AccountService) -> Unit,
    error: String?,
    onOpenAnime: (me.enivzoy.anilife.core.model.AnimeCard) -> Unit,
    onRefresh: () -> Unit,
    onOpenProfile: (String) -> Unit,
    onLogout: () -> Unit,
) {
    val listState = rememberLazyListState()
    val metrics = remember(entries, data, longestStreak) { buildMetrics(entries, data, longestStreak) }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 44.dp),
        ) {
            item(key = "profile-header") {
                ProfileHeader(data, linkedProviders, tab, onTab, onProvider, onRefresh, onOpenProfile, onLogout, error)
            }
            when (tab) {
                0 -> overviewItems(data, metrics, onOpenAnime, onOpenProfile)
                1 -> statsItems(metrics)
                2 -> activityItems(metrics, onOpenAnime)
            }
        }
        PageScrollbar(listState, Modifier.align(Alignment.CenterEnd))
    }
}

@Composable
private fun ProfileHeader(
    data: UnifiedProfile,
    linkedProviders: Set<AccountService>,
    tab: Int,
    onTab: (Int) -> Unit,
    onProvider: (AccountService) -> Unit,
    onRefresh: () -> Unit,
    onOpenProfile: (String) -> Unit,
    onLogout: () -> Unit,
    error: String?,
) {
    Column(Modifier.fillMaxWidth()) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val compact = maxWidth < 820.dp
            if (!data.banner.isNullOrBlank()) {
                AsyncImage(
                    model = data.banner,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxWidth().height(if (compact) 196.dp else 244.dp)
                        .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                        .drawWithCache {
                            val fade = Brush.verticalGradient(
                                0f to Color.White, 0.28f to Color.White.copy(alpha = 0.94f),
                                0.65f to Color.White.copy(alpha = 0.22f), 1f to Color.White.copy(alpha = 0f),
                            )
                            onDrawWithContent {
                                drawContent()
                                drawRect(fade, blendMode = BlendMode.DstIn)
                            }
                        },
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 24.dp).padding(top = if (compact) 116.dp else 146.dp, bottom = 20.dp),
                verticalAlignment = Alignment.Top,
            ) {
                Box(
                    Modifier.size(if (compact) 92.dp else 116.dp).clip(CircleShape)
                        .background(AniLifeColors.SurfaceVariant).border(3.dp, AniLifeColors.Primary, CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    if (data.avatar.isNullOrBlank()) {
                        Text(data.name.take(1).uppercase(), fontSize = 32.sp, fontWeight = FontWeight.Bold, color = AniLifeColors.Foreground)
                    } else {
                        AsyncImage(model = data.avatar, contentDescription = data.name,
                            modifier = Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    }
                }
                Spacer(Modifier.width(18.dp))
                Column(Modifier.weight(1f).padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(
                        data.name,
                        color = AniLifeColors.Foreground,
                        fontSize = if (compact) 25.sp else 32.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    ProviderBadge(data)
                    if (linkedProviders.size > 1) {
                        Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                            linkedProviders.sortedBy { it.ordinal }.forEach { provider ->
                                ProviderPill(provider.label, provider == data.provider) { onProvider(provider) }
                            }
                        }
                    }
                }
                Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (compact) {
                        GlassIconButton({ onOpenProfile(data.profileUrl) }, Icons.AutoMirrored.Rounded.OpenInNew,
                            uiText(UiText.PROFILE_VIEW), alwaysGlass = true, shape = CircleShape)
                    } else {
                        GlassButton({ onOpenProfile(data.profileUrl) }, leadingIcon = Icons.AutoMirrored.Rounded.OpenInNew, shape = CircleShape) {
                            Text(uiText(UiText.PROFILE_VIEW), fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    GlassIconButton(onRefresh, Icons.Rounded.Refresh, uiText(UiText.PROFILE_REFRESH), alwaysGlass = true, shape = CircleShape)
                    GlassIconButton(onLogout, Icons.AutoMirrored.Rounded.Logout, uiText(UiText.PROFILE_LOGOUT), alwaysGlass = true, shape = CircleShape)
                }
            }
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = 24.dp)) {
            error?.let { Text(it, color = AniLifeColors.Destructive, fontSize = 12.sp, modifier = Modifier.padding(bottom = 8.dp)) }
            TabPills(tab, onTab)
            Spacer(Modifier.height(6.dp))
        }
    }
}

@Composable
private fun ProviderBadge(data: UnifiedProfile) {
    val joined = data.joined?.let { uiText(UiText.PROFILE_JOINED, profileJoinedLabel(it, LocalUiLanguage.current)) }
    Row(
        Modifier.clip(CircleShape)
            .background(AniLifeColors.Primary.copy(alpha = 0.12f))
            .border(1.dp, AniLifeColors.Primary.copy(alpha = 0.3f), CircleShape)
            .padding(horizontal = 10.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(6.dp).clip(CircleShape).background(AniLifeColors.Primary))
        Text(
            listOfNotNull(data.provider.label, joined).joinToString(" · "),
            color = AniLifeColors.Foreground.copy(alpha = 0.86f),
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
        )
    }
}

@Composable
private fun ProviderPill(label: String, selected: Boolean, onClick: () -> Unit) {
    GlassButton(onClick, accent = selected, compact = true, shape = CircleShape) {
        Text(label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
internal fun TabPills(selected: Int, onSelect: (Int) -> Unit) {
    val tabs = listOf(
        UiText.PROFILE_OVERVIEW to Icons.Rounded.Dashboard,
        UiText.PROFILE_STATS to Icons.Rounded.BarChart,
        UiText.PROFILE_ACTIVITY to Icons.Rounded.History,
    )
    GlassChoiceRow(tabs.size, selected, 40.dp, onSelect) { index, active ->
        val color = if (active) AniLifeColors.Foreground else AniLifeColors.MutedForeground
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Icon(tabs[index].second, null, Modifier.size(17.dp), tint = color)
            Text(uiText(tabs[index].first), color = color, fontSize = 14.sp,
                fontWeight = if (active) FontWeight.Bold else FontWeight.Medium)
        }
    }
}

private fun LazyListScope.overviewItems(
    data: UnifiedProfile,
    metrics: ProfileMetrics,
    onOpenAnime: (me.enivzoy.anilife.core.model.AnimeCard) -> Unit,
    onOpenProfile: (String) -> Unit,
) {
    item(key = "overview-metrics") {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            MetricTile(data.animeCount.toString(), uiText(UiText.PROFILE_ANIME), Modifier.weight(1f), icon = Icons.Rounded.VideoLibrary)
            MetricTile(data.watchHours?.let { "$it h" } ?: "—", uiText(UiText.PROFILE_WATCH_TIME), Modifier.weight(1f), icon = Icons.Rounded.Schedule)
            MetricTile(data.meanScore?.let { String.format(Locale.ENGLISH, "%.1f", it) } ?: "—", uiText(UiText.PROFILE_MEAN_SCORE), Modifier.weight(1f), icon = Icons.Rounded.Star)
        }
    }
    item(key = "overview-status-title") {
        SectionHeader(uiText(UiText.PROFILE_YOUR_ANIME), uiText(UiText.PROFILE_VIEW_ALL), Modifier.padding(horizontal = 24.dp), onAction = { onOpenProfile(data.profileUrl) })
    }
    item(key = "overview-status") {
        StatusBreakdown(metrics.list, Modifier.padding(horizontal = 24.dp).padding(top = 12.dp))
    }
    item(key = "overview-watching-title") {
        SectionHeader(uiText(UiText.CONTINUE_WATCHING), null, Modifier.padding(horizontal = 24.dp, vertical = 18.dp))
    }
    item(key = "overview-watching") {
        if (data.watching.isEmpty()) {
            EmptyState(uiText(UiText.PROFILE_NOT_WATCHING), Modifier.padding(horizontal = 24.dp))
        } else {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                items(data.watching, key = { it.anime.id.takeIf { id -> id > 0L } ?: -(it.anime.malId ?: 0L) }) { item ->
                    WatchingCard(item) { onOpenAnime(item.anime) }
                }
            }
        }
    }
    item(key = "overview-recent-title") {
        SectionHeader(uiText(UiText.PROFILE_RECENT_ACTIVITY), null, Modifier.padding(horizontal = 24.dp, vertical = 20.dp))
    }
    if (metrics.recent.isEmpty()) {
        item(key = "overview-recent-empty") { EmptyState(uiText(UiText.PROFILE_NO_ACTIVITY), Modifier.padding(horizontal = 24.dp)) }
    } else {
        items(metrics.recent.take(5), key = { it.key }) { item ->
            ActivityRow(item, Modifier.padding(horizontal = 24.dp), onOpenAnime)
        }
    }
}

private fun LazyListScope.statsItems(metrics: ProfileMetrics) {
    val listTotal = metrics.list.sumOf { it.count }.coerceAtLeast(metrics.formats.sumOf { it.count })
    item(key = "stats-metrics") {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 18.dp),
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            MetricTile(String.format(Locale.ENGLISH, "%.1f", metrics.daysWatched), uiText(UiText.PROFILE_DAYS_WATCHED), Modifier.weight(1f), 24.sp)
            MetricTile(metrics.episodes.toString(), uiText(UiText.PLAYER_EPISODES), Modifier.weight(1f), 24.sp)
            MetricTile("${metrics.completionRate}%", uiText(UiText.PROFILE_COMPLETION), Modifier.weight(1f), 24.sp)
            MetricTile(metrics.episodesToGo.toString(), uiText(UiText.PROFILE_TO_GO), Modifier.weight(1f), 24.sp)
        }
    }
    item(key = "stats-list-formats") {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            MetricCard(uiText(UiText.PROFILE_YOUR_LIST), Modifier.weight(1f).fillMaxHeight()) {
                MetricBars(metrics.list, metrics.list.sumOf { it.count }, uiText(UiText.PROFILE_NO_LIST))
            }
            MetricCard(uiText(UiText.PROFILE_FORMATS), Modifier.weight(1f).fillMaxHeight()) {
                MetricBars(metrics.formats, metrics.formats.sumOf { it.count }, uiText(UiText.PROFILE_NO_FORMAT))
            }
        }
    }
    item(key = "stats-genres-studios") {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 14.dp).height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            MetricCard(uiText(UiText.PROFILE_TOP_GENRES), Modifier.weight(1f).fillMaxHeight()) {
                MetricBars(metrics.genres, listTotal, uiText(UiText.PROFILE_NO_GENRE))
            }
            MetricCard(uiText(UiText.PROFILE_TOP_STUDIOS), Modifier.weight(1f).fillMaxHeight()) {
                MetricBars(metrics.studios, listTotal, uiText(UiText.PROFILE_NO_STUDIO))
            }
        }
    }
    item(key = "stats-years") {
        ReleaseYearsCard(metrics.years, Modifier.padding(horizontal = 24.dp))
    }
    item(key = "stats-scores") {
        ScoresCard(metrics.scores, Modifier.padding(horizontal = 24.dp, vertical = 14.dp))
    }
}

private fun LazyListScope.activityItems(
    metrics: ProfileMetrics,
    onOpenAnime: (me.enivzoy.anilife.core.model.AnimeCard) -> Unit,
) {
    item(key = "activity-heatmap") {
        HeatmapCard(metrics.activity, metrics.activeDays, metrics.streak, Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 18.dp))
    }
    item(key = "activity-title") {
        SectionHeader(uiText(UiText.PROFILE_RECENT_ACTIVITY), null, Modifier.padding(horizontal = 24.dp, vertical = 10.dp))
    }
    if (metrics.recent.isEmpty()) {
        item(key = "activity-empty") { EmptyState(uiText(UiText.PROFILE_NO_ACTIVITY), Modifier.padding(horizontal = 24.dp)) }
    } else {
        val today = LocalDate.now()
        val zone = ZoneId.systemDefault()
        val groups = metrics.recent.groupBy { profileRelativeDay(it.updatedAt, today, zone, UiLanguage.ENGLISH) }
        groups.forEach { (label, itemsForDay) ->
            item(key = "activity-day-$label") {
                Text(
                    profileRelativeDay(itemsForDay.first().updatedAt, today, zone, LocalUiLanguage.current),
                    color = AniLifeColors.MutedForeground,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.padding(start = 24.dp, end = 24.dp, top = 14.dp, bottom = 6.dp),
                )
            }
            items(itemsForDay, key = { it.key }) { item ->
                ActivityRow(item, Modifier.padding(horizontal = 24.dp), onOpenAnime)
            }
        }
    }
    val listTotal = metrics.list.sumOf { it.count }.coerceAtLeast(metrics.formats.sumOf { it.count })
    item(key = "activity-favorite-genres") {
        MetricCard(uiText(UiText.PROFILE_FAVORITE_GENRES), Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 18.dp)) {
            MetricBars(metrics.genres.take(3), listTotal, uiText(UiText.PROFILE_NO_GENRE))
        }
    }
    item(key = "activity-all-time") {
        MetricCard(uiText(UiText.PROFILE_ALL_TIME), Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AllTimeStat(String.format(Locale.ENGLISH, "%.1f", metrics.daysWatched), uiText(UiText.PROFILE_DAYS_WATCHED), Modifier.weight(1f))
                AllTimeStat(metrics.longestStreak.toString(), uiText(UiText.PROFILE_LONGEST_STREAK), Modifier.weight(1f))
                AllTimeStat(metrics.episodes.toString(), uiText(UiText.PROFILE_TOTAL_EPISODES), Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun AllTimeStat(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value, color = AniLifeColors.Foreground, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(4.dp))
        Text(label, color = AniLifeColors.MutedForeground, fontSize = 10.sp, textAlign = TextAlign.Center)
    }
}

@Composable
private fun MetricTile(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
    valueSize: androidx.compose.ui.unit.TextUnit = 30.sp,
    icon: ImageVector? = null,
) {
    Row(
        modifier.liquidGlass(shape = RoundedCornerShape(20.dp), alpha = 0.38f)
            .padding(horizontal = 16.dp, vertical = 18.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(value, color = AniLifeColors.Foreground, fontSize = valueSize, fontWeight = FontWeight.Bold, maxLines = 1)
            Text(label, color = AniLifeColors.MutedForeground, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (icon != null) {
            Icon(icon, null, Modifier.size(42.dp).background(AniLifeColors.Primary.copy(alpha = 0.11f), CircleShape).padding(10.dp),
                tint = AniLifeColors.Primary)
        }
    }
}

@Composable
private fun MetricCard(title: String, modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Column(
        modifier.liquidGlass(shape = RoundedCornerShape(22.dp)).padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(title, color = AniLifeColors.Foreground, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        content()
    }
}

@Composable
private fun MetricBars(slices: List<MetricSlice>, total: Int, empty: String) {
    if (slices.isEmpty()) {
        Text(empty, color = AniLifeColors.MutedForeground, fontSize = 12.sp)
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(11.dp)) {
        slices.forEach { slice ->
            val fraction = if (total > 0) slice.count.toFloat() / total.toFloat() else 0f
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(slice.display(LocalUiLanguage.current), color = AniLifeColors.MutedForeground, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(82.dp))
                Box(Modifier.weight(1f).height(6.dp).clip(CircleShape).background(AniLifeColors.Border)) {
                    Box(Modifier.fillMaxWidth(fraction.coerceIn(0f, 1f)).fillMaxHeight().clip(CircleShape).background(slice.color))
                }
                Spacer(Modifier.width(8.dp))
                Text("${slice.count} · ${(fraction * 100).roundToInt()}%", color = AniLifeColors.Foreground, fontSize = 10.sp, textAlign = TextAlign.End, modifier = Modifier.width(58.dp))
            }
        }
    }
}

@Composable
private fun StatusBreakdown(slices: List<MetricSlice>, modifier: Modifier = Modifier) {
    Column(modifier) {
        Row(
            Modifier.fillMaxWidth().height(10.dp).clip(CircleShape).background(AniLifeColors.Border),
        ) {
            slices.filter { it.count > 0 }.forEach { slice ->
                Box(Modifier.weight(slice.count.toFloat()).fillMaxHeight().background(slice.color))
            }
        }
        Spacer(Modifier.height(12.dp))
        StatusLegend(slices)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StatusLegend(slices: List<MetricSlice>) {
    FlowRow(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        slices.forEach { slice ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(slice.color))
                Text("${slice.display(LocalUiLanguage.current)} ${slice.count}", color = AniLifeColors.MutedForeground, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun ReleaseYearsCard(years: List<YearBucket>, modifier: Modifier = Modifier) {
    val maximum = years.maxOfOrNull { it.count }?.coerceAtLeast(1) ?: 1
    Column(modifier.liquidGlass(shape = RoundedCornerShape(22.dp)).padding(20.dp)) {
        Text(uiText(UiText.PROFILE_RELEASE_YEARS), color = AniLifeColors.Foreground, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(18.dp))
        if (years.isEmpty()) {
            Text(uiText(UiText.PROFILE_NO_YEARS), color = AniLifeColors.MutedForeground, fontSize = 12.sp)
        } else {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.Bottom) {
                years.forEach { bucket ->
                    Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(bucket.count.toString(), color = AniLifeColors.MutedForeground, fontSize = 10.sp)
                        Spacer(Modifier.height(5.dp))
                        Box(Modifier.height(86.dp).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                            Box(
                                Modifier.width(24.dp)
                                    .height((12 + 74 * bucket.count.toFloat() / maximum.toFloat()).dp)
                                    .clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp))
                                    .background(if (bucket.count > 0) AniLifeColors.Primary else AniLifeColors.SurfaceVariant),
                            )
                        }
                        Spacer(Modifier.height(7.dp))
                        Text(bucket.label, color = AniLifeColors.MutedForeground, fontSize = 11.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun ScoresCard(scores: List<Int>, modifier: Modifier = Modifier) {
    val maximum = scores.maxOrNull()?.coerceAtLeast(1) ?: 1
    val best = scores.maxOrNull() ?: 0
    Column(modifier.liquidGlass(shape = RoundedCornerShape(22.dp)).padding(20.dp)) {
        Text(uiText(UiText.PROFILE_SCORES), color = AniLifeColors.Foreground, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(16.dp))
        if (scores.sum() == 0) {
            Text(uiText(UiText.PROFILE_NO_SCORES), color = AniLifeColors.MutedForeground, fontSize = 12.sp)
            return
        }
        Row(Modifier.fillMaxWidth().height(124.dp), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.Bottom) {
            scores.forEachIndexed { index, count ->
                Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Bottom) {
                    Text(if (count > 0) count.toString() else "", color = AniLifeColors.MutedForeground, fontSize = 9.sp, modifier = Modifier.height(14.dp))
                    Box(
                        Modifier.width(12.dp)
                            .height((6 + 76 * count.toFloat() / maximum.toFloat()).dp)
                            .clip(RoundedCornerShape(topStart = 6.dp, topEnd = 6.dp))
                            .background(if (count == best && count > 0) AniLifeColors.Primary else AniLifeColors.SurfaceVariant),
                    )
                    Spacer(Modifier.height(6.dp))
                    Text("${index + 1}", color = AniLifeColors.MutedForeground, fontSize = 9.sp)
                }
            }
        }
    }
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun HeatmapCard(
    activity: List<ActivityDay>,
    activeDays: Int,
    streak: Int,
    modifier: Modifier = Modifier,
) {
    if (activity.isEmpty()) return
    val language = LocalUiLanguage.current
    val locale = if (language == UiLanguage.SIMPLIFIED_CHINESE) Locale.SIMPLIFIED_CHINESE else Locale.ENGLISH
    val first = activity.first().date
    val padding = first.dayOfWeek.value - 1
    val weeks = (activity.size + padding + 6) / 7
    var hovered by remember(activity) { mutableStateOf<ActivityDay?>(null) }
    var grid by remember { mutableStateOf(IntSize.Zero) }
    Column(modifier.liquidGlass(shape = RoundedCornerShape(22.dp), alpha = 0.38f).padding(20.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(uiText(UiText.PROFILE_ACTIVITY), color = AniLifeColors.Foreground, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text(
                if (streak == 0) uiText(UiText.PROFILE_NO_STREAK, activeDays) else uiText(UiText.PROFILE_STREAK, streak, activeDays),
                color = AniLifeColors.Foreground, fontSize = 13.sp, fontWeight = FontWeight.Medium,
            )
        }
        BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 16.dp)) {
            val labelWidth = 38.dp
            val pitch = (maxWidth - labelWidth) / weeks
            val rowHeight = pitch.coerceIn(17.dp, 29.dp)
            Column {
                Box(Modifier.fillMaxWidth().height(22.dp).padding(start = labelWidth)) {
                    for (week in 0 until weeks - 1) {
                        val monday = first.plusDays((week * 7 - padding).toLong())
                        if (monday.dayOfMonth <= 7) {
                            Text(monday.month.getDisplayName(java.time.format.TextStyle.SHORT, locale),
                                Modifier.offset(x = pitch * week), fontSize = 11.sp, color = AniLifeColors.MutedForeground)
                        }
                    }
                }
                Row {
                    Column(Modifier.width(labelWidth)) {
                        java.time.DayOfWeek.values().forEachIndexed { index, day ->
                            Box(Modifier.height(rowHeight), contentAlignment = Alignment.CenterStart) {
                                if (index % 2 == 0) Text(day.getDisplayName(java.time.format.TextStyle.SHORT, locale),
                                    fontSize = 11.sp, color = AniLifeColors.MutedForeground)
                            }
                        }
                    }
                    // Draw the entire grid in one pass. Only the detail label and highlight change on hover.
                    Canvas(
                        Modifier.weight(1f).height(rowHeight * 7)
                            .onSizeChanged { grid = it }
                            .onPointerEvent(PointerEventType.Move) { event ->
                                val point = event.changes.first().position
                                val index = activityCellIndex(point, grid, weeks, padding)
                                hovered = activity.getOrNull(index)
                            }
                            .onPointerEvent(PointerEventType.Exit) { hovered = null },
                    ) {
                        val dx = size.width / weeks
                        val dy = size.height / 7f
                        val gap = minOf(4.dp.toPx(), dx * 0.20f, dy * 0.20f)
                        val radius = CornerRadius(minOf(dx, dy) * 0.21f)
                        activity.forEachIndexed { index, day ->
                            val cell = index + padding
                            val origin = Offset(cell / 7 * dx + gap / 2, cell % 7 * dy + gap / 2)
                            val cellSize = Size(dx - gap, dy - gap)
                            drawRoundRect(heatColor(day.count), origin, cellSize, radius)
                            if (day == hovered) {
                                drawRoundRect(AniLifeColors.Foreground, origin, cellSize, radius,
                                    style = androidx.compose.ui.graphics.drawscope.Stroke(1.5.dp.toPx()))
                            }
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                hovered?.let { day -> uiText(if (day.count == 1) UiText.PROFILE_HEATMAP_ONE else UiText.PROFILE_HEATMAP_MANY, profileHeatDate(day.date, language), day.count) }
                    ?: uiText(UiText.PROFILE_HEATMAP_HINT),
                modifier = Modifier.weight(1f),
                color = if (hovered != null) AniLifeColors.Foreground else AniLifeColors.MutedForeground,
                fontSize = 12.sp,
            )
            listOf(0, 1, 3, 6).forEach { level ->
                Box(Modifier.size(13.dp).background(heatColor(level), RoundedCornerShape(3.dp)))
            }
        }
    }
}

internal fun activityCellIndex(point: Offset, size: IntSize, weeks: Int, padding: Int): Int {
    if (point.x < 0 || point.y < 0 || point.x >= size.width || point.y >= size.height) return -1
    return (point.x * weeks / size.width).toInt() * 7 + (point.y * 7 / size.height).toInt() - padding
}

private fun heatColor(count: Int): Color = when {
    count <= 0 -> AniLifeColors.Foreground.copy(alpha = 0.09f)
    count <= 2 -> AniLifeColors.Primary.copy(alpha = 0.32f)
    count <= 5 -> AniLifeColors.Primary.copy(alpha = 0.62f)
    else -> AniLifeColors.Primary
}

@Composable
private fun WatchingCard(item: WatchingItem, onClick: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    Column(
        Modifier.width(154.dp)
            .pointerHoverIcon(PointerIcon.Hand)
            .hoverScale()
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
    ) {
        CoverArtwork(item.anime, onClick, Modifier.fillMaxWidth().aspectRatio(2f / 3f)) {
            AsyncImage(
                model = item.cover,
                contentDescription = item.title,
                modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(14.dp)).background(AniLifeColors.SurfaceVariant),
                contentScale = ContentScale.Crop,
            )
        }
        Spacer(Modifier.height(7.dp))
        Text(
            item.title,
            color = AniLifeColors.Foreground,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(3.dp))
        Text(uiText(UiText.PROFILE_WATCH_PROGRESS, item.watchedEpisodes, item.totalEpisodes), color = AniLifeColors.MutedForeground, fontSize = 10.sp, maxLines = 1)
        Spacer(Modifier.height(5.dp))
        LinearProgressIndicator(
            progress = { item.progress.coerceIn(0f, 1f) },
            modifier = Modifier.fillMaxWidth().height(3.dp).clip(CircleShape),
            color = AniLifeColors.Primary,
            trackColor = AniLifeColors.Border,
        )
    }
}

@Composable
private fun ActivityRow(
    item: ActivityItem,
    modifier: Modifier = Modifier,
    onOpenAnime: (me.enivzoy.anilife.core.model.AnimeCard) -> Unit,
) {
    Row(
        modifier.fillMaxWidth().padding(vertical = 4.dp)
            .hoverScale(1.005f)
            .clip(RoundedCornerShape(16.dp))
            .background(AniLifeColors.Card.copy(alpha = 0.55f))
            .border(1.dp, AniLifeColors.Border.copy(alpha = 0.32f), RoundedCornerShape(16.dp))
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable { onOpenAnime(item.anime) }
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        CoverArtwork(item.anime, { onOpenAnime(item.anime) }, Modifier.width(52.dp).height(72.dp)) {
            AsyncImage(
                model = item.anime.cover,
                contentDescription = item.anime.title,
                modifier = Modifier.fillMaxSize().clip(RoundedCornerShape(8.dp)).background(AniLifeColors.SurfaceVariant),
                contentScale = ContentScale.Crop,
            )
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(item.anime.title, color = AniLifeColors.Foreground, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(profileActivityLabel(item.status, item.progress, LocalUiLanguage.current), color = AniLifeColors.MutedForeground, fontSize = 13.sp, maxLines = 1)
        }
        Text(profileRelativeTime(item.updatedAt, Instant.now().epochSecond, ZoneId.systemDefault(), LocalUiLanguage.current), color = AniLifeColors.MutedForeground, fontSize = 12.sp)
    }
}

@Composable
private fun SectionHeader(
    title: String,
    action: String?,
    modifier: Modifier = Modifier,
    onAction: (() -> Unit)? = null,
) {
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(title, color = AniLifeColors.Foreground, fontSize = 17.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (action != null && onAction != null) {
            GlassButton(onClick = onAction, compact = true, shape = CircleShape) {
                Text(action, color = AniLifeColors.Primary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
private fun EmptyState(text: String, modifier: Modifier = Modifier) {
    Text(text, color = AniLifeColors.MutedForeground, fontSize = 12.sp, modifier = modifier.padding(vertical = 12.dp))
}

@Composable
private fun ProfileButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    danger: Boolean = false,
) {
    GlassButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        accent = !danger,
        danger = danger,
        shape = RoundedCornerShape(12.dp),
    ) {
        Text(text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
    }
}

private fun buildMetrics(entries: List<TrackingEntry>, data: UnifiedProfile, longestStreak: Int): ProfileMetrics {
    val status = statusCounts(data.statuses, entries)
    val list = statusOrder.map { bucket -> MetricSlice(bucket.label, status[bucket.label] ?: 0, bucket.color, bucket.textKey) }
        .filter { it.count > 0 }
    val total = list.sumOf { it.count }.coerceAtLeast(entries.size)
    val completed = status["Completed"] ?: 0
    val episodes = entries.sumOf { it.progress.coerceAtLeast(0) }
    val episodesToGo = entries.filter { it.status.apiValue != "COMPLETED" && it.status.apiValue != "DROPPED" }
        .sumOf { entry -> max(0, (entry.anime.episodes ?: 0) - entry.progress) }
    val formats = profileFormatBuckets(entries.map { it.anime.format })
        .map { bucket -> MetricSlice(bucket.label, bucket.count, AniLifeColors.Primary, bucket.textKey) }
    val genres = entries.flatMap { it.anime.genres }.filter(String::isNotBlank).groupingBy { it }.eachCount()
        .map { (label, count) -> MetricSlice(label, count, AniLifeColors.Primary) }
        .sortedByDescending { it.count }
        .take(5)
    val studios = entries.flatMap { it.anime.studios }.filter(String::isNotBlank).groupingBy { it }.eachCount()
        .map { (label, count) -> MetricSlice(label, count, AniLifeColors.Primary) }
        .sortedByDescending { it.count }
        .take(5)
    val years = releaseBuckets(entries)
    val scores = normalizeScores(entries, data.scoreMaximum)
    val activity = activityDays(entries)
    val activeDays = activity.count { it.count > 0 }
    val recent = entries.filter { it.updatedAt > 0L }
        .sortedByDescending { it.updatedAt }
        .map { entry ->
            ActivityItem(
                key = "${entry.provider}-${entry.entryId}-${entry.anime.id}-${entry.anime.malId}-${entry.updatedAt}",
                anime = entry.anime,
                status = entry.status,
                progress = entry.progress,
                updatedAt = entry.updatedAt,
            )
        }
    return ProfileMetrics(
        daysWatched = data.watchHours?.div(24.0) ?: (episodes * 24.0 / 60.0 / 24.0),
        episodes = episodes,
        completionRate = if (total > 0) (completed * 100.0 / total).roundToInt() else 0,
        episodesToGo = episodesToGo,
        list = list,
        formats = formats,
        genres = genres,
        studios = studios,
        years = years,
        scores = scores,
        recent = recent,
        activity = activity,
        activeDays = activeDays,
        streak = streak(activity),
        longestStreak = longestStreak.coerceAtLeast(streak(activity)),
    )
}

internal fun profileMetricDisplay(label: String, textKey: UiText?, language: UiLanguage): String =
    textKey?.inLanguage(language) ?: label

internal data class ProfileFormatBucket(val label: String, val count: Int, val textKey: UiText?)

internal fun profileFormatBuckets(formats: List<String?>): List<ProfileFormatBucket> =
    formats.groupBy(::formatLabel).map { (label, values) ->
        val keys = values.map(::profileFormatKey).distinct()
        ProfileFormatBucket(label, values.size, keys.singleOrNull())
    }.sortedByDescending { it.count }

private fun profileFormatKey(value: String?): UiText? = when (value?.uppercase(Locale.ROOT)) {
    null -> UiText.PROFILE_UNKNOWN_FORMAT
    "MOVIE" -> UiText.SCHEDULE_MOVIE
    "SPECIAL" -> UiText.SCHEDULE_SPECIAL
    "MUSIC" -> UiText.PROFILE_MUSIC_FORMAT
    else -> null
}

private fun formatLabel(value: String?): String = when (value?.uppercase(Locale.ROOT)) {
    "TV", "TV_SHORT" -> "TV"
    "MOVIE" -> "Movie"
    "OVA" -> "OVA"
    "ONA" -> "ONA"
    "SPECIAL" -> "Special"
    "MUSIC" -> "Music"
    else -> value?.replace('_', ' ')?.lowercase(Locale.ROOT)?.replaceFirstChar { it.titlecase(Locale.ROOT) } ?: "Unknown"
}

private fun releaseBuckets(entries: List<TrackingEntry>): List<YearBucket> {
    val buckets = linkedMapOf("80s" to 0, "90s" to 0, "00s" to 0, "10s" to 0, "20s" to 0)
    entries.forEach { entry ->
        val year = entry.anime.year ?: return@forEach
        val key = when {
            year < 1990 -> "80s"
            year < 2000 -> "90s"
            year < 2010 -> "00s"
            year < 2020 -> "10s"
            else -> "20s"
        }
        buckets[key] = (buckets[key] ?: 0) + 1
    }
    val labels = if ((buckets["80s"] ?: 0) > 0) buckets.keys.toList() else buckets.keys.filter { it != "80s" }
    return labels.map { label -> YearBucket(label, buckets[label] ?: 0) }
}

private fun normalizeScores(entries: List<TrackingEntry>, maximum: Double): List<Int> {
    val counts = IntArray(10)
    entries.forEach { entry ->
        val score = entry.score
        if (score > 0.0 && maximum > 0.0) {
            val normalized = (score / maximum * 10.0).roundToInt().coerceIn(1, 10)
            counts[normalized - 1]++
        }
    }
    return counts.toList()
}

private fun activityDays(entries: List<TrackingEntry>): List<ActivityDay> {
    val today = LocalDate.now()
    val start = today.minusDays(209)
    val counts = mutableMapOf<LocalDate, Int>()
    entries.forEach { entry ->
        if (entry.updatedAt <= 0L) return@forEach
        val date = Instant.ofEpochSecond(entry.updatedAt).atZone(ZoneId.systemDefault()).toLocalDate()
        if (!date.isBefore(start) && !date.isAfter(today)) counts[date] = (counts[date] ?: 0) + 1
    }
    return (0L until 210L).map { offset ->
        val date = start.plusDays(offset)
        ActivityDay(date, counts[date] ?: 0)
    }
}

private fun streak(activity: List<ActivityDay>): Int {
    val byDate = activity.associateBy { it.date }
    var cursor = LocalDate.now()
    if ((byDate[cursor]?.count ?: 0) == 0) cursor = cursor.minusDays(1)
    var value = 0
    while ((byDate[cursor]?.count ?: 0) > 0) {
        value++
        cursor = cursor.minusDays(1)
    }
    return value
}

internal fun profileActivityLabel(status: AniListListStatus, progress: Int, language: UiLanguage): String {
    val key = when (status) {
        AniListListStatus.CURRENT -> UiText.PROFILE_WATCHED_EPISODE
        AniListListStatus.REPEATING -> UiText.PROFILE_REWATCHING_EPISODE
        AniListListStatus.COMPLETED -> UiText.LIBRARY_COMPLETED
        AniListListStatus.PLANNING -> UiText.PROFILE_PLANS_TO_WATCH
        AniListListStatus.PAUSED -> UiText.PROFILE_PAUSED_EPISODE
        AniListListStatus.DROPPED -> UiText.LIBRARY_DROPPED
    }
    val displayedProgress = if (status == AniListListStatus.CURRENT || status == AniListListStatus.REPEATING) progress.coerceAtLeast(1) else progress
    return String.format(Locale.ROOT, key.inLanguage(language), displayedProgress)
}

internal fun profileRelativeDay(epochSeconds: Long, today: LocalDate, zone: ZoneId, language: UiLanguage): String {
    if (epochSeconds <= 0L) return UiText.PROFILE_EARLIER.inLanguage(language)
    val date = Instant.ofEpochSecond(epochSeconds).atZone(zone).toLocalDate()
    val days = ChronoUnit.DAYS.between(date, today).coerceAtLeast(0)
    return when {
        days == 0L -> UiText.SCHEDULE_TODAY.inLanguage(language)
        days <= 7L -> String.format(Locale.ROOT, UiText.PROFILE_DAYS_AGO.inLanguage(language), days)
        else -> profileShortDate(date, language)
    }
}

internal fun profileRelativeTime(epochSeconds: Long, now: Long, zone: ZoneId, language: UiLanguage): String {
    if (epochSeconds <= 0L) return ""
    val delta = (now - epochSeconds).coerceAtLeast(0L)
    val key = when {
        delta < 60L -> return UiText.PROFILE_NOW.inLanguage(language)
        delta < 3600L -> UiText.PROFILE_MINUTES_AGO
        delta < 86_400L -> UiText.PROFILE_HOURS_AGO
        delta < 7 * 86_400L -> UiText.PROFILE_DAYS_AGO
        else -> return profileShortDate(Instant.ofEpochSecond(epochSeconds).atZone(zone).toLocalDate(), language)
    }
    val amount = when (key) {
        UiText.PROFILE_MINUTES_AGO -> delta / 60L
        UiText.PROFILE_HOURS_AGO -> delta / 3600L
        else -> delta / 86_400L
    }
    return String.format(Locale.ROOT, key.inLanguage(language), amount)
}

private val profileFormatters = java.util.concurrent.ConcurrentHashMap<String, DateTimeFormatter>()
private fun profileFormatter(pattern: String): DateTimeFormatter =
    profileFormatters.computeIfAbsent(pattern) { DateTimeFormatter.ofPattern(it, Locale.ENGLISH) }

private fun profileShortDate(date: LocalDate, language: UiLanguage): String =
    date.format(profileFormatter(if (language == UiLanguage.SIMPLIFIED_CHINESE) "M月d日" else "MMM d"))

internal fun profileHeatDate(date: LocalDate, language: UiLanguage): String =
    date.format(profileFormatter(if (language == UiLanguage.SIMPLIFIED_CHINESE) "uuuu年M月d日" else "MMM d, uuuu"))

internal data class StatusBucket(val label: String, val color: Color, val textKey: UiText)

internal val statusOrder = listOf(
    StatusBucket("Watching", Color(0xFF60A5FA), UiText.LIBRARY_WATCHING),
    StatusBucket("Completed", Color(0xFF4ADE80), UiText.LIBRARY_COMPLETED),
    StatusBucket("Planned", Color(0xFFF59E0B), UiText.PROFILE_PLANNED),
    StatusBucket("Paused", Color(0xFFFBBF24), UiText.LIBRARY_PAUSED),
    StatusBucket("Dropped", Color(0xFFF87171), UiText.LIBRARY_DROPPED),
)

internal fun statusCounts(statuses: Map<String, Int>, entries: List<TrackingEntry>): Map<String, Int> {
    val counts = statusOrder.associate { it.label to 0 }.toMutableMap()
    statuses.forEach { (key, count) ->
        val label = statusLabelFor(key) ?: return@forEach
        counts[label] = (counts[label] ?: 0) + count.coerceAtLeast(0)
    }
    if (counts.values.sum() == 0) {
        entries.forEach { entry ->
            val label = statusLabelFor(entry.status.apiValue) ?: return@forEach
            counts[label] = (counts[label] ?: 0) + 1
        }
    }
    return counts
}

private fun statusLabelFor(key: String): String? = when (key.trim().uppercase(Locale.ROOT)) {
    "CURRENT", "REPEATING", "WATCHING" -> "Watching"
    "COMPLETED" -> "Completed"
    "PLANNING", "PLANNED", "PLAN_TO_WATCH" -> "Planned"
    "PAUSED", "ON_HOLD" -> "Paused"
    "DROPPED" -> "Dropped"
    else -> null
}

internal fun profileJoinedMonth(epochSeconds: Long?, zone: ZoneId): YearMonth? {
    if (epochSeconds == null || epochSeconds <= 0L) return null
    return try {
        YearMonth.from(Instant.ofEpochSecond(epochSeconds).atZone(zone))
    } catch (invalidDate: DateTimeException) {
        profileLogger.warn { "Profile joined date is outside the supported range." }
        null
    }
}

internal fun profileJoinedLabel(month: YearMonth, language: UiLanguage): String =
    month.format(profileFormatter(if (language == UiLanguage.SIMPLIFIED_CHINESE) "uuuu年M月" else "MMMM uuuu"))
