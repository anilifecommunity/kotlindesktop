package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import me.enivzoy.anilife.app.data.AccountService
import me.enivzoy.anilife.app.data.AniListSync
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.data.MyAnimeListSync
import me.enivzoy.anilife.app.data.TrackingAccount
import me.enivzoy.anilife.app.data.TrackingEntry
import me.enivzoy.anilife.app.data.TrackingProfile
import me.enivzoy.anilife.app.data.trackingSettingFor
import me.enivzoy.anilife.app.ui.AniLifeColors
import me.enivzoy.anilife.app.ui.GlassButton
import me.enivzoy.anilife.app.ui.PageScrollbar
import me.enivzoy.anilife.app.ui.hoverScale
import me.enivzoy.anilife.app.ui.liquidGlass
import java.awt.Desktop
import java.net.URI
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale
import kotlin.math.max
import kotlin.math.roundToInt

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
    val joined: String,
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
    val progressText: String,
    val progress: Float,
)

private data class MetricSlice(val label: String, val count: Int, val color: Color)
private data class YearBucket(val label: String, val count: Int)
private data class ActivityDay(val date: LocalDate, val count: Int)
private data class ActivityItem(val key: String, val anime: me.enivzoy.anilife.core.model.AnimeCard, val action: String, val updatedAt: Long)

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
    var state by remember { mutableStateOf<ProfileState>(ProfileState.Loading) }
    var error by remember { mutableStateOf<String?>(null) }
    var reloadKey by remember { mutableIntStateOf(0) }
    var tab by remember { mutableIntStateOf(0) }
    var tokenText by remember { mutableStateOf("") }
    var showTokenField by remember { mutableStateOf(false) }
    var connecting by remember { mutableStateOf(false) }

    suspend fun loadProfile() {
        error = null
        state = ProfileState.Loading
        val current = TrackingAccount.identity.value
        if (current == null) {
            state = ProfileState.Unlinked
            return
        }
        try {
            runCatching { TrackingAccount.refresh() }
            state = ProfileState.Loaded(unifiedProfile(TrackingAccount.profile()))
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Throwable) {
            error = failure.message?.takeIf(String::isNotBlank)
                ?: "Couldn't load your ${current.provider.label} profile."
            state = ProfileState.Unlinked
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
                    try {
                        AniListSync.beginAuth()
                        showTokenField = true
                    } catch (failure: Throwable) {
                        error = failure.message ?: "Couldn't open AniList sign-in."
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
                        if (resolved != null) {
                            onOpenAnime(resolved)
                        } else {
                            error = "Couldn't find ${anime.title} on AniList."
                        }
                    }
                },
                onRefresh = { reloadKey++ },
                onOpenProfile = { url ->
                    runCatching {
                        if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                            Desktop.getDesktop().browse(URI.create(url))
                        } else {
                            throw IllegalStateException("This system cannot open a browser.")
                        }
                    }.onFailure { failure ->
                        error = failure.message ?: "Couldn't open the profile."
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
    }
}

private fun unifiedProfile(profile: TrackingProfile) = UnifiedProfile(
    provider = profile.identity.provider,
    name = profile.identity.name,
    avatar = profile.identity.avatar,
    banner = profile.identity.banner ?: profile.identity.avatar,
    joined = joinedLabel(profile.identity.joinedAt ?: 0L),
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
            progressText = item.progressText,
            progress = item.progress,
        )
    },
)

@Composable
private fun UnlinkedProfile(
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
            Text("Your profile", color = AniLifeColors.Foreground, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Text(
                "Link an AniList or MyAnimeList account to see your stats, history, and continue watching.",
                color = AniLifeColors.MutedForeground,
                fontSize = 13.sp,
                lineHeight = 19.sp,
                textAlign = TextAlign.Center,
            )
            if (retryAvailable) ProfileButton("Retry loading profile", onClick = onRetry, modifier = Modifier.fillMaxWidth())
            ProfileButton("Link AniList", onClick = onAniList, modifier = Modifier.fillMaxWidth())
            if (showTokenField) {
                Text(
                    "After approving in your browser, paste the access token from the redirect URL.",
                    color = AniLifeColors.MutedForeground,
                    fontSize = 11.sp,
                    lineHeight = 16.sp,
                    textAlign = TextAlign.Center,
                )
                OutlinedTextField(
                    value = token,
                    onValueChange = onTokenChange,
                    modifier = Modifier.fillMaxWidth(),
                    label = { Text("AniList access token or redirect URL") },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                )
                ProfileButton(
                    "Save token",
                    onClick = onAniListToken,
                    enabled = token.isNotBlank() && !connecting,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            ProfileButton("Link MyAnimeList", onClick = onMal, enabled = !connecting, modifier = Modifier.fillMaxWidth())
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
        Box(Modifier.fillMaxWidth().height(306.dp)) {
            Box(Modifier.fillMaxWidth().height(222.dp)) {
                AsyncImage(model = data.banner, contentDescription = null, modifier = Modifier.fillMaxSize().background(AniLifeColors.SurfaceVariant), contentScale = ContentScale.Crop)
                Box(
                    Modifier.fillMaxSize().background(
                        Brush.verticalGradient(
                            listOf(Color.Transparent, AniLifeColors.Background.copy(alpha = 0.35f), AniLifeColors.Background),
                        ),
                    ),
                )
            }
            Row(
                Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 160.dp),
                verticalAlignment = Alignment.Top,
            ) {
                AsyncImage(
                    model = data.avatar,
                    contentDescription = data.name,
                    modifier = Modifier.size(120.dp).clip(CircleShape).background(AniLifeColors.SurfaceVariant).border(4.dp, AniLifeColors.Primary, CircleShape),
                    contentScale = ContentScale.Crop,
                )
                Spacer(Modifier.width(18.dp))
                Column(Modifier.weight(1f).padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text(
                        data.name,
                        color = AniLifeColors.Foreground,
                        fontSize = 32.sp,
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
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    OutlinedButton(
                        onClick = { onOpenProfile(data.profileUrl) },
                        shape = CircleShape,
                        border = BorderStroke(1.dp, AniLifeColors.Border),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = AniLifeColors.Foreground),
                    ) {
                        Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(15.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("View profile", fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                    IconButton(onClick = onRefresh) {
                        Icon(Icons.Rounded.Refresh, "Refresh profile", tint = AniLifeColors.MutedForeground)
                    }
                    IconButton(onClick = onLogout) {
                        Icon(Icons.AutoMirrored.Rounded.Logout, "Log out", tint = AniLifeColors.MutedForeground)
                    }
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
    val joined = data.joined.takeIf(String::isNotBlank)?.let { "Joined $it" }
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
    Box(
        Modifier.clip(CircleShape)
            .background(if (selected) AniLifeColors.Primary.copy(alpha = 0.18f) else Color.Transparent)
            .border(1.dp, if (selected) AniLifeColors.Primary.copy(alpha = 0.5f) else AniLifeColors.Border, CircleShape)
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 3.dp),
    ) {
        Text(label, color = if (selected) AniLifeColors.Primary else AniLifeColors.MutedForeground, fontSize = 11.sp)
    }
}

@Composable
private fun TabPills(selected: Int, onSelect: (Int) -> Unit) {
    val labels = listOf("Overview", "Stats", "Activity")
    Row(
        Modifier.fillMaxWidth()
            .liquidGlass(shape = CircleShape, alpha = 0.38f)
            .padding(4.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        labels.forEachIndexed { index, label ->
            Box(
                Modifier.weight(1f)
                    .clip(CircleShape)
                    .background(if (selected == index) AniLifeColors.Primary else Color.Transparent)
                    .clickable { onSelect(index) }
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    color = if (selected == index) AniLifeColors.PrimaryForeground else AniLifeColors.MutedForeground,
                    fontSize = 13.sp,
                    fontWeight = if (selected == index) FontWeight.Bold else FontWeight.Medium,
                )
            }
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
            MetricTile(data.animeCount.toString(), "Anime", Modifier.weight(1f))
            MetricTile(data.watchHours?.let { "$it h" } ?: "—", "Watch time", Modifier.weight(1f))
            MetricTile(data.meanScore?.let { String.format(Locale.ENGLISH, "%.1f", it) } ?: "—", "Mean score", Modifier.weight(1f))
        }
    }
    item(key = "overview-status-title") {
        SectionHeader("Your anime", "View all", Modifier.padding(horizontal = 24.dp), onAction = { onOpenProfile(data.profileUrl) })
    }
    item(key = "overview-status") {
        StatusBreakdown(metrics.list, Modifier.padding(horizontal = 24.dp))
    }
    item(key = "overview-watching-title") {
        SectionHeader("Continue watching", null, Modifier.padding(horizontal = 24.dp, vertical = 18.dp))
    }
    item(key = "overview-watching") {
        if (data.watching.isEmpty()) {
            EmptyState("Nothing in progress right now.", Modifier.padding(horizontal = 24.dp))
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
        SectionHeader("Recent activity", null, Modifier.padding(horizontal = 24.dp, vertical = 20.dp))
    }
    if (metrics.recent.isEmpty()) {
        item(key = "overview-recent-empty") { EmptyState("No recent activity yet.", Modifier.padding(horizontal = 24.dp)) }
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
            MetricTile(String.format(Locale.ENGLISH, "%.1f", metrics.daysWatched), "Days watched", Modifier.weight(1f), 24.sp)
            MetricTile(metrics.episodes.toString(), "Episodes", Modifier.weight(1f), 24.sp)
            MetricTile("${metrics.completionRate}%", "Completion", Modifier.weight(1f), 24.sp)
            MetricTile(metrics.episodesToGo.toString(), "To go", Modifier.weight(1f), 24.sp)
        }
    }
    item(key = "stats-list-formats") {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp).height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            MetricCard("Your list", Modifier.weight(1f).fillMaxHeight()) {
                MetricBars(metrics.list, metrics.list.sumOf { it.count }, "No list data.")
            }
            MetricCard("Formats", Modifier.weight(1f).fillMaxHeight()) {
                MetricBars(metrics.formats, metrics.formats.sumOf { it.count }, "No format data.")
            }
        }
    }
    item(key = "stats-genres-studios") {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 14.dp).height(IntrinsicSize.Max),
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            MetricCard("Top genres", Modifier.weight(1f).fillMaxHeight()) {
                MetricBars(metrics.genres, listTotal, "No genre data.")
            }
            MetricCard("Top studios", Modifier.weight(1f).fillMaxHeight()) {
                MetricBars(metrics.studios, listTotal, "No studio data.")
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
        SectionHeader("Recent activity", null, Modifier.padding(horizontal = 24.dp, vertical = 10.dp))
    }
    if (metrics.recent.isEmpty()) {
        item(key = "activity-empty") { EmptyState("No recent activity yet.", Modifier.padding(horizontal = 24.dp)) }
    } else {
        val groups = metrics.recent.groupBy { relativeDay(it.updatedAt) }
        groups.forEach { (label, itemsForDay) ->
            item(key = "activity-day-$label") {
                Text(
                    label,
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
        MetricCard("Favorite Genres", Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 18.dp)) {
            MetricBars(metrics.genres.take(3), listTotal, "No genre data.")
        }
    }
    item(key = "activity-all-time") {
        MetricCard("All-Time Stats", Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 4.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                AllTimeStat(String.format(Locale.ENGLISH, "%.1f", metrics.daysWatched), "Days watched", Modifier.weight(1f))
                AllTimeStat(metrics.longestStreak.toString(), "Longest streak", Modifier.weight(1f))
                AllTimeStat(metrics.episodes.toString(), "Total episodes", Modifier.weight(1f))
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
) {
    Column(
        modifier.liquidGlass(shape = RoundedCornerShape(20.dp)).padding(horizontal = 14.dp, vertical = 18.dp),
    ) {
        Text(value, color = AniLifeColors.Foreground, fontSize = valueSize, fontWeight = FontWeight.Bold, maxLines = 1)
        Spacer(Modifier.height(4.dp))
        Text(label, color = AniLifeColors.MutedForeground, fontSize = 11.sp, maxLines = 1)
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
                Text(slice.label, color = AniLifeColors.MutedForeground, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(82.dp))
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
    val total = slices.sumOf { it.count }
    Column(modifier) {
        Row(
            Modifier.fillMaxWidth().height(13.dp).clip(CircleShape).background(AniLifeColors.Border),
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
                Text("${slice.label} ${slice.count}", color = AniLifeColors.MutedForeground, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun ReleaseYearsCard(years: List<YearBucket>, modifier: Modifier = Modifier) {
    val maximum = years.maxOfOrNull { it.count }?.coerceAtLeast(1) ?: 1
    Column(modifier.liquidGlass(shape = RoundedCornerShape(22.dp)).padding(20.dp)) {
        Text("Release years", color = AniLifeColors.Foreground, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(18.dp))
        if (years.isEmpty()) {
            Text("No release year data.", color = AniLifeColors.MutedForeground, fontSize = 12.sp)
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
        Text("Your scores", color = AniLifeColors.Foreground, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(16.dp))
        if (scores.sum() == 0) {
            Text("No scores yet.", color = AniLifeColors.MutedForeground, fontSize = 12.sp)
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
    var hovered by remember { mutableStateOf<ActivityDay?>(null) }
    val weeks = activity.chunked(7)
    Column(modifier.liquidGlass(shape = RoundedCornerShape(22.dp)).padding(18.dp)) {
        Text("Activity", color = AniLifeColors.Foreground, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            weeks.forEach { week ->
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    repeat(7) { index ->
                        val day = week.getOrNull(index)
                        if (day == null) {
                            Spacer(Modifier.size(9.dp))
                        } else {
                            Box(
                                Modifier.size(9.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(heatColor(day.count))
                                    .border(1.dp, AniLifeColors.Border.copy(alpha = 0.18f), RoundedCornerShape(2.dp))
                                    .onPointerEvent(PointerEventType.Enter) { hovered = day }
                                    .onPointerEvent(PointerEventType.Exit) { if (hovered == day) hovered = null },
                            )
                        }
                    }
                }
            }
        }
        Spacer(Modifier.height(10.dp))
        Text(
            hovered?.let { day -> "${formatHeatDate(day.date)} · ${day.count} episode${if (day.count == 1) "" else "s"}" }
                ?: "Hover a square for daily activity",
            color = if (hovered != null) AniLifeColors.Foreground else AniLifeColors.MutedForeground,
            fontSize = 11.sp,
            minLines = 1,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "${if (streak == 0) "No streak yet" else "$streak-day streak"} · $activeDays active days",
            color = AniLifeColors.MutedForeground,
            fontSize = 11.sp,
        )
    }
}

private fun heatColor(count: Int): Color = when {
    count <= 0 -> AniLifeColors.CardHover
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
        AsyncImage(
            model = item.cover,
            contentDescription = item.title,
            modifier = Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(RoundedCornerShape(14.dp)).background(AniLifeColors.SurfaceVariant),
            contentScale = ContentScale.Crop,
        )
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
        Text(item.progressText, color = AniLifeColors.MutedForeground, fontSize = 10.sp, maxLines = 1)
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
        modifier.fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .pointerHoverIcon(PointerIcon.Hand)
            .clickable { onOpenAnime(item.anime) }
            .padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        AsyncImage(
            model = item.anime.cover,
            contentDescription = item.anime.title,
            modifier = Modifier.width(42.dp).height(58.dp).clip(RoundedCornerShape(8.dp)).background(AniLifeColors.SurfaceVariant),
            contentScale = ContentScale.Crop,
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(item.anime.title, color = AniLifeColors.Foreground, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(item.action, color = AniLifeColors.MutedForeground, fontSize = 11.sp, maxLines = 1)
        }
        Text(relativeTime(item.updatedAt), color = AniLifeColors.MutedForeground, fontSize = 10.sp)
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
            TextButton(onClick = onAction, contentPadding = PaddingValues(horizontal = 6.dp)) {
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
    val list = statusOrder.map { bucket -> MetricSlice(bucket.label, status[bucket.label] ?: 0, bucket.color) }
        .filter { it.count > 0 }
    val total = list.sumOf { it.count }.coerceAtLeast(entries.size)
    val completed = status["Completed"] ?: 0
    val episodes = entries.sumOf { it.progress.coerceAtLeast(0) }
    val episodesToGo = entries.filter { it.status.apiValue != "COMPLETED" && it.status.apiValue != "DROPPED" }
        .sumOf { entry -> max(0, (entry.anime.episodes ?: 0) - entry.progress) }
    val formats = entries.groupingBy { formatLabel(it.anime.format) }.eachCount()
        .map { (label, count) -> MetricSlice(label, count, AniLifeColors.Primary) }
        .sortedByDescending { it.count }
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
                key = "${entry.entryId}-${entry.updatedAt}",
                anime = entry.anime,
                action = activityLabel(entry),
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

private fun activityLabel(entry: TrackingEntry): String = when (entry.status.apiValue) {
    "CURRENT" -> "Watched episode ${entry.progress.coerceAtLeast(1)}"
    "REPEATING" -> "Rewatching episode ${entry.progress.coerceAtLeast(1)}"
    "COMPLETED" -> "Completed"
    "PLANNING" -> "Plans to watch"
    "PAUSED" -> "Paused at episode ${entry.progress}"
    "DROPPED" -> "Dropped"
    else -> "Updated"
}

private fun relativeDay(epochSeconds: Long): String {
    if (epochSeconds <= 0L) return "Earlier"
    val date = Instant.ofEpochSecond(epochSeconds).atZone(ZoneId.systemDefault()).toLocalDate()
    val days = ChronoUnit.DAYS.between(date, LocalDate.now()).coerceAtLeast(0)
    return when {
        days == 0L -> "Today"
        days == 1L -> "1d ago"
        days <= 7L -> "${days}d ago"
        else -> date.format(DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH))
    }
}

private fun relativeTime(epochSeconds: Long): String {
    if (epochSeconds <= 0L) return ""
    val delta = (Instant.now().epochSecond - epochSeconds).coerceAtLeast(0L)
    return when {
        delta < 60L -> "now"
        delta < 3600L -> "${delta / 60L}m ago"
        delta < 86_400L -> "${delta / 3600L}h ago"
        delta < 7 * 86_400L -> "${delta / 86_400L}d ago"
        else -> Instant.ofEpochSecond(epochSeconds).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("MMM d", Locale.ENGLISH))
    }
}

private fun formatHeatDate(date: LocalDate): String = date.format(DateTimeFormatter.ofPattern("MMM d, uuuu", Locale.ENGLISH))

private data class StatusBucket(val label: String, val color: Color)

private val statusOrder = listOf(
    StatusBucket("Watching", Color(0xFF60A5FA)),
    StatusBucket("Completed", Color(0xFF4ADE80)),
    StatusBucket("Planned", Color(0xFFF59E0B)),
    StatusBucket("Paused", Color(0xFFFBBF24)),
    StatusBucket("Dropped", Color(0xFFF87171)),
)

private fun statusCounts(statuses: Map<String, Int>, entries: List<TrackingEntry>): Map<String, Int> {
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

private fun joinedLabel(epochSeconds: Long): String {
    if (epochSeconds <= 0L) return ""
    return runCatching {
        Instant.ofEpochSecond(epochSeconds)
            .atZone(ZoneId.systemDefault())
            .format(DateTimeFormatter.ofPattern("MMMM uuuu", Locale.ENGLISH))
    }.getOrDefault("")
}