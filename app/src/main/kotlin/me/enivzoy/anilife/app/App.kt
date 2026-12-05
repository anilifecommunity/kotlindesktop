package me.enivzoy.anilife.app

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.awt.Desktop
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import me.enivzoy.anilife.app.data.AniListRepository
import me.enivzoy.anilife.app.data.AnimeVideoProviders
import me.enivzoy.anilife.app.data.AnimeVideoSource
import me.enivzoy.anilife.app.data.sourceHeight
import me.enivzoy.anilife.app.data.AutoDetectService
import me.enivzoy.anilife.app.data.asAutoDetectLibrary
import me.enivzoy.anilife.app.data.mergeVideoSources
import me.enivzoy.anilife.app.data.DiscordOAuth
import me.enivzoy.anilife.app.data.AppSettingsStore
import me.enivzoy.anilife.app.data.SillyMode
import me.enivzoy.anilife.app.data.DEFAULT_DISCORD_APPLICATION_ID
import me.enivzoy.anilife.app.data.DiscordPresenceManager
import me.enivzoy.anilife.app.data.DownloadQueueManager
import me.enivzoy.anilife.app.data.UpscaleQueueManager
import me.enivzoy.anilife.app.data.UpscaleMode
import me.enivzoy.anilife.app.data.shouldFastUpscaleSmartDownload
import me.enivzoy.anilife.app.data.DirectMediaDownloader
import me.enivzoy.anilife.app.data.DownloadStatus
import me.enivzoy.anilife.app.data.LocalPlayback
import me.enivzoy.anilife.app.data.isUpscaled
import me.enivzoy.anilife.app.data.playbackAudio
import me.enivzoy.anilife.app.data.toDetail
import me.enivzoy.anilife.app.data.ProviderCatalog
import me.enivzoy.anilife.app.screens.BrowseScreen
import me.enivzoy.anilife.app.screens.AnimeWatchScreen
import me.enivzoy.anilife.app.screens.CommandPalette
import me.enivzoy.anilife.app.screens.DetailScreen
import me.enivzoy.anilife.app.screens.DownloadsScreen
import me.enivzoy.anilife.app.screens.HomeScreen
import me.enivzoy.anilife.app.screens.LibraryScreen
import me.enivzoy.anilife.app.screens.PlayerScreen
import me.enivzoy.anilife.app.screens.ProvidersScreen
import me.enivzoy.anilife.app.screens.ScheduleScreen
import me.enivzoy.anilife.app.screens.SettingsScreen
import me.enivzoy.anilife.app.screens.UpdateDialog
import me.enivzoy.anilife.app.screens.ProfileScreen
import me.enivzoy.anilife.app.screens.NotificationsScreen
import me.enivzoy.anilife.app.data.MyAnimeListSync
import me.enivzoy.anilife.app.data.AniListSync
import me.enivzoy.anilife.app.data.TrackingAccount
import me.enivzoy.anilife.app.data.trackingProviderFromSetting
import me.enivzoy.anilife.app.data.Updater
import me.enivzoy.anilife.app.data.UpdateState
import me.enivzoy.anilife.app.data.UpdateException
import me.enivzoy.anilife.app.data.UpdateHttpException
import me.enivzoy.anilife.app.data.SizeMismatchException
import me.enivzoy.anilife.app.data.ChecksumException
import me.enivzoy.anilife.app.data.redactForLog
import me.enivzoy.anilife.app.data.HolidaySchedule
import me.enivzoy.anilife.app.data.MenuAmbience
import me.enivzoy.anilife.app.data.MpvBootstrap
import me.enivzoy.anilife.app.data.NoticeStoreInstance
import me.enivzoy.anilife.app.data.extractAmbienceTrack
import me.enivzoy.anilife.app.data.menuAmbienceTracks
import me.enivzoy.anilife.app.data.ContinueStoreInstance
import me.enivzoy.anilife.app.data.ReleaseNotifier
import me.enivzoy.anilife.core.model.Update
import me.enivzoy.anilife.core.model.AnimeCard
import me.enivzoy.anilife.core.model.AnimeDetail
import me.enivzoy.anilife.core.diagnostics.ActionBreadcrumbs
import me.enivzoy.anilife.core.diagnostics.DiagnosticsPaths
import me.enivzoy.anilife.core.diagnostics.MemoryProfiler
import io.github.oshai.kotlinlogging.KotlinLogging
import me.enivzoy.anilife.app.ui.AniLifeColors
import me.enivzoy.anilife.app.ui.RemoteImages
import me.enivzoy.anilife.app.ui.LocalUiLanguage
import me.enivzoy.anilife.app.ui.effectiveUiLanguage
import me.enivzoy.anilife.app.ui.AppSidebar
import me.enivzoy.anilife.app.ui.appEnter
import me.enivzoy.anilife.app.ui.discoMode
import me.enivzoy.anilife.app.ui.appearanceOverlay
import me.enivzoy.anilife.app.ui.effectiveAppearanceEffect
import me.enivzoy.anilife.app.ui.visualEffectsActive
import me.enivzoy.anilife.app.ui.liquidGlass
import me.enivzoy.anilife.app.ui.rememberAppScreenTransition
import me.enivzoy.anilife.mpv.Mpv
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private val logger = KotlinLogging.logger {}
private val updaterLogger = KotlinLogging.logger("AniLife.updater")

internal fun downloadQueueProgress(jobs: List<me.enivzoy.anilife.app.data.DownloadJob>): Float? {
    val active = jobs.filter {
        it.status == me.enivzoy.anilife.app.data.DownloadStatus.Queued ||
            it.status == me.enivzoy.anilife.app.data.DownloadStatus.Running
    }
    if (active.isEmpty()) return null
    val fractions = active.map { job ->
        when {
            job.status == me.enivzoy.anilife.app.data.DownloadStatus.Queued -> 0f
            job.progressFraction != null -> job.progressFraction
            job.total != null && job.total > 0L ->
                (job.downloaded.toDouble() / job.total.toDouble()).toFloat().coerceIn(0f, 1f)
            else -> null
        }
    }
    if (fractions.any { it == null }) return Float.NaN
    return fractions.filterNotNull().average().toFloat().coerceIn(0f, 1f)
}
private const val UPDATE_LOG_TAIL_BYTES = 200 * 1024

@Composable
fun AniLifeApp(
    settingsStore: AppSettingsStore,
    onPlayerFullscreen: (Boolean) -> Unit = {},
    onPlayerPip: (Boolean) -> Unit = {},
    onExitApplication: () -> Unit = {},
) {
    val settings by settingsStore.settings.collectAsState()
    LaunchedEffect(settingsStore) {
        while (true) {
            settingsStore.expireHoliday()
            delay(60_000)
        }
    }
    CompositionLocalProvider(LocalUiLanguage provides effectiveUiLanguage(settings.uiLanguage)) {
        AniLifeAppContent(settingsStore, onPlayerFullscreen, onPlayerPip, onExitApplication)
    }
}

@Composable
private fun AniLifeAppContent(
    settingsStore: AppSettingsStore,
    onPlayerFullscreen: (Boolean) -> Unit,
    onPlayerPip: (Boolean) -> Unit,
    onExitApplication: () -> Unit,
) {
    var isSillyMode by remember { mutableStateOf(false) }
    val normalVideoProviders = remember(settingsStore) {
        AnimeVideoProviders(
            providerPriority = { settingsStore.settings.value.serverPriority.map { it.provider }.distinct() },
            maxSources = 4,
            maxLookupMillis = 45_000L,
            onSourcesDiscovered = { sources ->
                val current = settingsStore.settings.value.serverPriority
                if (me.enivzoy.anilife.app.data.mergeDiscoveredServers(current, sources) != current) {
                    settingsStore.update { settings ->
                        val merged = me.enivzoy.anilife.app.data.mergeDiscoveredServers(settings.serverPriority, sources)
                        merged.drop(settings.serverPriority.size).forEach { server ->
                            me.enivzoy.anilife.app.data.ServerLog.info("Discovered provider=${server.provider} server=${server.server}")
                        }
                        settings.copy(serverPriority = merged)
                    }
                }
            },
        )
    }
    val caveLibrary = remember { me.enivzoy.anilife.app.data.LocalLibraryStore.cave() }
    // Cave streams share the modules downloaded by ExtensionIndexer instead of keeping a second,
    // usually empty, cave-providers copy.
    val caveVideoProviders = remember(settingsStore) {
        AnimeVideoProviders(
            manualOnly = true,
            files = me.enivzoy.anilife.app.data.WasmProviderFileStore(),
            providerPriority = {
                (settingsStore.settings.value.caveServerPriority + settingsStore.settings.value.serverPriority)
                    .map { it.provider }
                    .distinct()
            },
            maxSources = 4,
            maxLookupMillis = 45_000L,
            onSourcesDiscovered = { sources ->
                val current = settingsStore.settings.value.caveServerPriority
                if (me.enivzoy.anilife.app.data.mergeDiscoveredServers(current, sources) != current) {
                    settingsStore.update { settings ->
                        settings.copy(caveServerPriority = me.enivzoy.anilife.app.data.mergeDiscoveredServers(settings.caveServerPriority, sources))
                    }
                }
            },
        )
    }
    val animeVideoProviders = if (isSillyMode) caveVideoProviders else normalVideoProviders
    val continueStore = if (isSillyMode) me.enivzoy.anilife.app.data.CaveContinueStoreInstance else ContinueStoreInstance
    val audioPreferences = me.enivzoy.anilife.app.data.SeriesAudioPreferenceStoreInstance
    val repository = remember {
        AniListRepository(
            titleLanguage = settingsStore.settings.value.titleLanguage,
            videoProviders = normalVideoProviders,
        )
    }
    LaunchedEffect(repository) {
        TrackingAccount.cardResolver = { malIds ->
            repository.lookupCards(malIds, byMalId = true, failFast = false).cards
        }
    }
    val mediaProviders = remember { ProviderCatalog() }
    val discordPresence = remember { DiscordPresenceManager() }
    val releaseNotifier = remember(repository) { ReleaseNotifier(repository) }
    val updater = remember { Updater() }
    val availableUpdate by updater.update.collectAsState()
    val scope = rememberCoroutineScope()
    val downloadScope = remember { CoroutineScope(SupervisorJob() + Dispatchers.Default) }
    val downloadQueue = remember(repository) { DownloadQueueManager(repository, downloadScope, 2) }
    val caveDownloads = remember { me.enivzoy.anilife.app.data.CaveDownloads(downloadScope) }
    val upscaleQueue = remember(repository) { UpscaleQueueManager(repository, scope) }
    val downloadJobs by downloadQueue.jobs.collectAsState()
    val caveDownloadJobs by caveDownloads.queue.jobs.collectAsState()
    val autoDetect = remember(repository) {
        AutoDetectService(library = repository.asAutoDetectLibrary(), scope = downloadScope)
    }
    val autoDetectScan by autoDetect.scan.collectAsState()
    val autoDetectRunning by autoDetect.running.collectAsState()
    val autoDetectStatus by autoDetect.status.collectAsState()
    val settings by settingsStore.settings.collectAsState()
    val discordState by discordPresence.state.collectAsState()
    val smartDownloaded = remember(repository) { java.util.concurrent.ConcurrentHashMap.newKeySet<String>() }
    val smartUpscales = remember(repository) { java.util.concurrent.ConcurrentHashMap.newKeySet<String>() }
    val smartDownloadIds = remember(repository) { mutableMapOf<String, MutableSet<String>>() }
    val smartDownloadFiles = remember(repository) { java.util.concurrent.ConcurrentHashMap<String, me.enivzoy.anilife.app.data.LocalEpisode>() }
    LaunchedEffect(settings.expImageCaching) {
        RemoteImages.diskCacheEnabled = settings.expImageCaching
    }
    val backStack = remember { mutableStateListOf<Screen>() }
    var screen by remember { mutableStateOf<Screen>(Screen.Home) }
    val mergedAudioKeys = remember { mutableStateOf(emptySet<String>()) }
    var playerResolveJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    LaunchedEffect(screen is Screen.Player) {
        if (screen !is Screen.Player) {
            mergedAudioKeys.value = emptySet()
            playerResolveJob?.cancel()
            playerResolveJob = null
        }
    }
    var homeLoaded by remember { mutableStateOf(false) }
    var playerFullscreen by remember { mutableStateOf(false) }
    var isPipMode by remember { mutableStateOf(false) }
    val playerResolveGeneration = remember { java.util.concurrent.atomic.AtomicLong() }
    val clipboard = LocalClipboardManager.current
    var updateCheckStatus by remember { mutableStateOf<String?>(null) }
    var checkingForUpdates by remember { mutableStateOf(false) }
    var updateState by remember { mutableStateOf<UpdateState>(UpdateState.Idle) }
    var showProviderPrompt by remember { mutableStateOf(false) }
    var shareNotice by remember { mutableStateOf(false) }

    suspend fun checkForUpdates(showUpToDate: Boolean) {
        if (checkingForUpdates) return
        checkingForUpdates = true
        updateCheckStatus = if (showUpToDate) "Checking for updates…" else null
        shareNotice = false
        updater.clear()
        try {
            val currentVersion = Updater.currentVersion()
            val update = updater.check(currentVersion, settings.updateChannel)
            updateCheckStatus = if (update == null && showUpToDate) {
                "AniLife $currentVersion is up to date."
            } else {
                null
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            val detail = failure.message?.takeIf(String::isNotBlank) ?: "Unknown error"
            updateCheckStatus = "Update check failed: $detail"
            updaterLogger.error {
                "update check failed ${failure::class.java.simpleName}: ${redactForLog(detail)}"
            }
        } finally {
            checkingForUpdates = false
        }
    }

    fun shareUpdateLogs() {
        val text = if (me.enivzoy.anilife.app.data.DiagnosticLogging.suppressedForSession) {
            "Diagnostic logging is paused for this session after using Cave incognito. Restart the app to resume it."
        } else if (!settings.effectiveDiagnosticsEnabled) {
            "Diagnostic logging is off. Enable it in Settings > Diagnostics and reproduce the issue. Existing logs may be from an earlier session."
        } else runCatching {
            val bytes = Files.readAllBytes(Updater.logFile())
            val tail = if (bytes.size > UPDATE_LOG_TAIL_BYTES) {
                bytes.copyOfRange(bytes.size - UPDATE_LOG_TAIL_BYTES, bytes.size)
            } else {
                bytes
            }
            String(tail, StandardCharsets.UTF_8)
        }.getOrElse { failure ->
            updaterLogger.warn {
                "update logs not read ${failure::class.java.simpleName}: " +
                    redactForLog(failure.message.orEmpty())
            }
            "updater.log is missing."
        }
        clipboard.setText(AnnotatedString(text))
        if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.OPEN)) {
            runCatching { Desktop.getDesktop().open(DiagnosticsPaths.logs.toFile()) }
                .onFailure { failure ->
                    updaterLogger.warn {
                        "update logs folder not opened ${failure::class.java.simpleName}: " +
                            redactForLog(failure.message.orEmpty())
                    }
                }
        }
        shareNotice = true
    }

    fun installUpdate(update: Update) {
        if (updateState.busy) return
        scope.launch {
            shareNotice = false
            updateState = UpdateState.Downloading(null)
            var lastPercent = -1
            try {
                val extension = if (update.url.contains(".msi", ignoreCase = true)) "msi" else "exe"
                val destination = Updater.updatesDirectory().resolve("anilife-${update.version}.$extension")
                updater.download(update, destination) { bytes, total ->
                    val percent = if (total != null && total > 0L) {
                        (bytes * 100 / total).toInt()
                    } else {
                        -1
                    }
                    if (percent != lastPercent) {
                        lastPercent = percent
                        updateState = UpdateState.Downloading(if (percent >= 0) percent / 100f else null)
                    }
                }
                updateState = UpdateState.Installing
                updater.installWindows(destination)
                delay(1500L)
                updater.clear()
                onExitApplication()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                updaterLogger.error {
                    "install failed ${failure::class.java.simpleName}: " +
                        redactForLog(failure.message.orEmpty())
                }
                updateState = UpdateState.Failed(shortUpdateFailureMessage(failure))
            }
        }
    }

    LaunchedEffect(Unit) {
        Updater.reportPreviousInstall()
        AniListSync.restore()
        MyAnimeListSync.configure()
        MyAnimeListSync.restore()
        DiscordOAuth.restore()
    }
    LaunchedEffect(settings.trackingProvider) {
        TrackingAccount.setPreferred(trackingProviderFromSetting(settings.trackingProvider))
    }
    LaunchedEffect(isSillyMode, settings.strictFilter) {
        repository.setContentFilter(disco = isSillyMode, strict = settings.strictFilter)
    }
    LaunchedEffect(settings.effectiveDiagnosticsEnabled, settings.experimentalFeaturesEnabled) {
        me.enivzoy.anilife.app.data.DiagnosticLogging.syncWith(settings)
        me.enivzoy.anilife.app.data.DiagnosticLogging.logSessionContext(settings, Updater.currentVersion())
        if (me.enivzoy.anilife.app.data.DiagnosticLogging.active) MemoryProfiler.start(this) else MemoryProfiler.stop()
    }
    DisposableEffect(Unit) {
        onDispose { MemoryProfiler.stop() }
    }
    LaunchedEffect(settings.checkUpdatesOnLaunch) {
        if (settings.checkUpdatesOnLaunch) {
            checkForUpdates(showUpToDate = false)
        } else {
            updater.clear()
            updateCheckStatus = null
        }
    }
    var lastUpdateChannel by remember { mutableStateOf(settings.updateChannel) }
    LaunchedEffect(settings.updateChannel) {
        if (lastUpdateChannel != settings.updateChannel) {
            lastUpdateChannel = settings.updateChannel
            checkForUpdates(showUpToDate = false)
        }
    }
    var mpvBootstrapDone by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        try {
            val path = MpvBootstrap.ensure { status -> NoticeStoreInstance.add(kind = "mpv", title = "mpv", body = status) }
            if (path == null) {
                NoticeStoreInstance.add(kind = "mpv", title = "mpv", body = "libmpv not found. Install mpv manually.")
            }
        } finally {
            // Always release menu ambience's wait, even if the bootstrap throws or is cancelled.
            mpvBootstrapDone = true
        }
    }

    // Configuration only: the player reports position/pause/episode changes directly to the worker.
    LaunchedEffect(settings.discordPresenceEnabled, settings.discordApplicationId, isSillyMode, settings.caveIncognito) {
        discordPresence.configure(
            enabled = settings.discordPresenceEnabled && !(isSillyMode && settings.caveIncognito),
            configuredApplicationId = settings.discordApplicationId,
        )
    }
    DisposableEffect(discordPresence) {
        onDispose { discordPresence.close() }
    }

    LaunchedEffect(
        settings.autoDetectEnabled,
        settings.autoDetectDirectories,
        settings.autoDetectSettleSeconds,
        settings.audio,
    ) {
        autoDetect.configure(
            directories = settings.autoDetectDirectories,
            settleSeconds = settings.autoDetectSettleSeconds,
            audio = settings.audio,
            autoImport = true,
        )
        if (settings.autoDetectEnabled) autoDetect.start() else autoDetect.stop()
    }
    DisposableEffect(autoDetect) {
        onDispose { autoDetect.stop() }
    }

    fun updateSettings(transform: (me.enivzoy.anilife.app.data.AppSettings) -> me.enivzoy.anilife.app.data.AppSettings) {
        settingsStore.update(transform)
        if (isSillyMode && settingsStore.settings.value.caveIncognito) {
            me.enivzoy.anilife.app.data.DiagnosticLogging.suppressForSession()
            discordPresence.clear()
        }
        repository.setTitleLanguage(settingsStore.settings.value.titleLanguage)
        caveLibrary.setTitleLanguage(settingsStore.settings.value.titleLanguage)
        caveDownloads.setTitleLanguage(settingsStore.settings.value.titleLanguage)
    }

    fun connectDiscord() {
        val id = settings.discordApplicationId.ifBlank { DEFAULT_DISCORD_APPLICATION_ID }
        if (!settings.discordPresenceEnabled || settings.discordApplicationId != id) {
            updateSettings { it.copy(discordPresenceEnabled = true, discordApplicationId = id) }
        }
        discordPresence.configure(
            enabled = true,
            configuredApplicationId = id,
            reconnect = true,
        )
    }

    var picking by remember { mutableStateOf(false) }
    var pickError by remember { mutableStateOf<String?>(null) }
    val mpvLibrary = remember { runCatching { Mpv.defaultLibraryPath() }.getOrNull() }
    var showIntro by remember { mutableStateOf(settings.playIntro) }
    var introVideo by remember { mutableStateOf<java.io.File?>(null) }
    val menuAmbience = remember {
        MenuAmbience(tracks = menuAmbienceTracks, openTrack = { name -> extractAmbienceTrack(name) })
    }
    LaunchedEffect(Unit) {
        if (HolidaySchedule.season()) {
            HolidaySchedule.introPrankFile()?.let {
                introVideo = it
                showIntro = true
            }
            HolidaySchedule.ensureVideo()
        }
    }

    LaunchedEffect(screen is Screen.Player) {
        playerFullscreen = screen is Screen.Player && settings.fullscreenOnPlayback
        if (screen !is Screen.Player) isPipMode = false
    }
    LaunchedEffect(playerFullscreen) { onPlayerFullscreen(playerFullscreen) }
    LaunchedEffect(isPipMode) { onPlayerPip(isPipMode) }

    fun navigateTo(next: Screen) {
        if (next == screen) return
        if (next is Screen.Player || next is Screen.Watch) menuAmbience.stopForVideo()
        if (shouldPushBackStack(screen, next)) {
            backStack.add(screen)
        }
        screen = next
    }

    fun goBack() {
        val next = popBackStackScreen(backStack) ?: Screen.Home
        if (next is Screen.Player || next is Screen.Watch) menuAmbience.stopForVideo()
        screen = next
    }

    fun pickRandom() {
        if (picking) return
        picking = true
        scope.launch {
            try {
                val pick = repository.random()
                if (pick != null) {
                    navigateTo(Screen.Detail(pick.id))
                } else {
                    pickError = "AniList returned no title. Try the dice again."
                }
            } catch (e: CancellationException) {
                throw e
            } catch (t: Throwable) {
                pickError = t.message?.takeIf { it.isNotBlank() } ?: "Couldn't reach AniList."
            } finally {
                picking = false
            }
        }
    }

    fun localPlayerScreen(
        detail: AnimeDetail,
        entry: me.enivzoy.anilife.app.data.LocalEpisode,
    ): Screen.Player {
        val all = if (isSillyMode) caveDownloads.episodes.value else repository.localEpisodes.value
        val quality = if (entry.isUpscaled()) "4K" else "Downloaded"
        return Screen.Player(
            title = "${detail.title} · Episode ${formatPlayerEpisode(entry.episode)} · $quality",
            url = entry.path.toUri().toString(),
            detail = detail,
            episode = entry.episode,
            episodeTitle = entry.episodeTitle,
            episodes = LocalPlayback.seriesEpisodes(all, detail.id, if (isSillyMode) null else detail.title, detail.episodes),
            audioTrack = entry.audio,
        )
    }

    suspend fun resolvePlayerEpisode(
        target: Screen.Player,
        episode: Double,
        audio: String,
        generation: Long,
    ) {
        val modeAtStart = isSillyMode
        val anime = target.detail ?: return
        val current = screen as? Screen.Player ?: return
        if (current.detail?.id != anime.id || current.episode != episode) return
        if (generation != playerResolveGeneration.get()) return
        val label = formatPlayerEpisode(episode)
        val localEpisodes = if (isSillyMode) caveDownloads.episodes.value else repository.localEpisodes.value
        val local = me.enivzoy.anilife.app.data.LocalPlayback.find(
            entries = localEpisodes,
            animeId = anime.id,
            title = if (isSillyMode) null else anime.title,
            episode = episode,
            audio = audio,
        )
        if (local != null) {
            if (generation != playerResolveGeneration.get()) return
            val quality = if (local.isUpscaled()) "4K" else "Downloaded"
            logger.info { "local playback used episode=$episode audio=${local.audio}" }
            screen = current.copy(
                title = "${anime.title} · Episode $label · $quality",
                url = local.path.toUri().toString(),
                headers = emptyMap(),
                alternatives = emptyList(),
                audioTrack = local.audio,
                audioResolving = false,
                audioError = null,
                providerStatus = null,
                episode = episode,
                episodeTitle = local.episodeTitle ?: target.episodeTitles[episode],
                episodes = me.enivzoy.anilife.app.data.LocalPlayback.seriesEpisodes(
                    localEpisodes,
                    anime.id,
                    if (isSillyMode) null else anime.title,
                    anime.episodes,
                ).let { localNumbers ->
                    (target.episodes + localNumbers).distinct().sorted()
                },
            )
            return
        }
        val startedAt = System.nanoTime()
        val onlineAudio = playbackAudio(audio, settings.audio)
        val fallbackLanguage = settingsStore.settings.value.preferredAudioLanguage
        val requestedLanguage = audioPreferences.get(anime.id) ?: fallbackLanguage
        screen = current.copy(
            providerStatus = "Connecting to fastest server (attempt 1 of 4)…",
            audioError = null,
        )
        val rows = animeVideoProviders.episodes(anime.id, anime.episodes, anime.malId)
        val resolved = animeVideoProviders.sources(
            anilistId = anime.id,
            malId = anime.malId,
            titles = listOfNotNull(anime.title, anime.titleRomaji, anime.titleNative) + anime.synonyms,
            episode = episode,
            dub = onlineAudio.equals("Dub", ignoreCase = true),
            adult = isSillyMode || me.enivzoy.anilife.app.data.adultProviderLookup(anime.isAdult, anime.genres),
            language = requestedLanguage,
            fallbackLanguage = fallbackLanguage,
            onProgress = { attempt, total ->
                scope.launch {
                    val now = screen as? Screen.Player ?: return@launch
                    if (generation != playerResolveGeneration.get()) return@launch
                    if (now.detail?.id != anime.id || now.episode != episode) return@launch
                    if (now.url != null) return@launch
                    screen = now.copy(
                        providerStatus = "Connecting to fastest server (attempt $attempt of $total)…",
                    )
                }
            },
            onPlayable = { early ->
                scope.launch {
                    val now = screen as? Screen.Player ?: return@launch
                    if (generation != playerResolveGeneration.get()) return@launch
                    if (now.detail?.id != anime.id || now.episode != episode || now.url != null) return@launch
                    if (requestedLanguage == null) {
                        early.audioLanguage.code?.let { audioPreferences.remember(anime.id, it) }
                    }
                    screen = now.copy(
                        url = early.url,
                        headers = early.headers,
                        alternatives = listOf(early),
                        audioTrack = onlineAudio,
                        audioResolving = false,
                        audioError = null,
                        providerStatus = null,
                        playbackNotice = null,
                    )
                }
            },
        )
        if (modeAtStart != isSillyMode || screen !is Screen.Player) return
        if (generation != playerResolveGeneration.get()) return
        val currentAfterResolve = screen as? Screen.Player ?: return
        if (currentAfterResolve.episode != episode || currentAfterResolve.detail?.id != anime.id) return
        val elapsedMs = (System.nanoTime() - startedAt) / 1_000_000L
        val enabled = me.enivzoy.anilife.app.data.prioritizeServers(resolved, if (isSillyMode) settingsStore.settings.value.caveServerPriority else settingsStore.settings.value.serverPriority)
        val alreadyPlaying = currentAfterResolve.url
        val preferredResolution = settingsStore.settings.value.preferredResolution
        val selected = if (preferredResolution == "auto") {
            enabled.firstOrNull { it.url == alreadyPlaying } ?: enabled.firstOrNull()
        } else {
            pickPlaybackSource(enabled, preferredResolution)
                ?: enabled.firstOrNull { it.url == alreadyPlaying }
                ?: enabled.firstOrNull()
        }
        if (selected == null) {
            me.enivzoy.anilife.app.data.ServerLog.warn("No enabled playback server episode=$episode resolved=${resolved.size}")
            logger.warn { "stream resolution found no enabled servers; episode=$episode audio=$audio elapsedMs=$elapsedMs" }
            val message = when {
                resolved.isNotEmpty() -> "All available servers are disabled in Settings > Servers."
                !animeVideoProviders.hasProviders() ->
                    if (isSillyMode) {
                        "No providers installed. Leave the Cave and import a .wasm or .json extension from Providers."
                    } else {
                        "No providers installed. Import a .wasm or .json extension from Providers."
                    }
                else -> "No streams are available for this episode."
            }
            screen = currentAfterResolve.copy(audioError = message, providerStatus = null)
            return
        }
        val fallback = !target.url.isNullOrBlank() && resolved.none { it.url == target.url }
        me.enivzoy.anilife.app.data.ServerLog.info("Playback selected episode=$episode ${me.enivzoy.anilife.app.data.ServerLog.label(selected)}")
        logger.info {
            "stream resolved episode=$episode audio=$audio servers=${resolved.size} elapsedMs=$elapsedMs " +
                "fallback=$fallback selected=${selected.provider}/${selected.server} " +
                "headers=${selected.headers.keys.sorted().joinToString(",")}"
        }
        if (fallback) logger.warn { "fallback server used for episode=$episode selected=${selected.provider}/${selected.server}" }
        val now = screen as? Screen.Player ?: return
        if (now.detail?.id != anime.id || now.episode != episode) return
        if (generation != playerResolveGeneration.get()) return
        val localNumbers = me.enivzoy.anilife.app.data.LocalPlayback.availableEpisodes(
            localEpisodes,
            anime.id,
            if (isSillyMode) null else anime.title,
        )
        val numbers = (rows.map { it.number } + localNumbers).distinct().sorted()
        val requestedCode = requestedLanguage?.let {
            me.enivzoy.anilife.app.data.AudioLanguages.parse(it)?.code
        }
        val selectedCode = selected.audioLanguage.code
        val languageNotice = if (requestedCode != null && selectedCode != null && selectedCode != requestedCode) {
            val wanted = me.enivzoy.anilife.app.data.AudioLanguages.displayName(
                me.enivzoy.anilife.app.data.AudioLanguage(code = requestedCode),
            )
            "$wanted audio isn't available for this episode; using ${selected.resolvedLanguage}."
        } else {
            null
        }
        if (languageNotice != null) {
            me.enivzoy.anilife.app.data.ServerLog.warn(
                "Requested audio=$requestedCode unavailable episode=$episode; using ${selected.language.ifBlank { "unspecified" }}",
            )
        }
        if (requestedCode == null) selectedCode?.let { audioPreferences.remember(anime.id, it) }
        screen = now.copy(
            title = "${anime.title} · Episode $label · ${selected.provider} ${selected.quality ?: selected.format.uppercase()}",
            url = selected.url,
            headers = selected.headers,
            alternatives = enabled,
            audioTrack = onlineAudio,
            audioResolving = false,
            audioError = languageNotice,
            providerStatus = null,
            playbackNotice = languageNotice,
            episode = episode,
            episodeTitle = rows.firstOrNull { it.number == episode }?.title,
            episodes = numbers,
            episodeTitles = rows.mapNotNull { row -> row.title?.takeIf(String::isNotBlank)?.let { row.number to it } }.toMap(),
            episodeThumbnails = rows.mapNotNull { row -> row.thumbnail?.takeIf(String::isNotBlank)?.let { row.number to it } }.toMap(),
        )
    }

    fun changePlaybackResolution(target: Screen.Player, preferred: String, position: Double) {
        val anime = target.detail ?: return
        val episode = target.episode ?: return
        if (target.url?.startsWith("http", ignoreCase = true) != true) return
        playerResolveJob?.cancel()
        val generation = playerResolveGeneration.incrementAndGet()
        val label = resolutionLabel(preferred)
        logger.info { "quality change requested resolution=$preferred position=$position" }
        screen = target.copy(
            providerStatus = "Changing quality… reconnecting.",
            playbackNotice = "Changing quality… reconnecting.",
        )
        playerResolveJob = scope.launch {
            try {
                val settingsNow = settingsStore.settings.value
                val fallbackLanguage = settingsNow.preferredAudioLanguage
                val requestedLanguage = audioPreferences.get(anime.id) ?: fallbackLanguage
                val sources = animeVideoProviders.sources(
                    anilistId = anime.id,
                    malId = anime.malId,
                    titles = listOfNotNull(anime.title, anime.titleRomaji, anime.titleNative) + anime.synonyms,
                    episode = episode,
                    dub = playbackAudio(target.audioTrack, settingsNow.audio).equals("Dub", true),
                    refresh = true,
                    adult = isSillyMode || me.enivzoy.anilife.app.data.adultProviderLookup(anime.isAdult, anime.genres),
                    mode = me.enivzoy.anilife.app.data.ProviderSelectionMode.PLAYBACK,
                    language = requestedLanguage,
                    fallbackLanguage = fallbackLanguage,
                )
                if (generation != playerResolveGeneration.get()) return@launch
                val enabled = me.enivzoy.anilife.app.data.prioritizeServers(
                    sources,
                    if (isSillyMode) settingsNow.caveServerPriority else settingsNow.serverPriority,
                )
                val selected = pickPlaybackSource(enabled, preferred)
                val now = screen as? Screen.Player ?: return@launch
                if (now.detail?.id != anime.id || now.episode != episode) return@launch
                if (selected == null) {
                    screen = now.copy(
                        providerStatus = null,
                        playbackNotice = "No $label stream found; keeping the current quality.",
                    )
                    return@launch
                }
                if (selected.url == now.url) {
                    screen = now.copy(
                        providerStatus = null,
                        playbackNotice = "Already using the $label stream.",
                    )
                    return@launch
                }
                screen = now.copy(
                    title = "${anime.title} · Episode ${formatPlayerEpisode(episode)} · ${selected.provider} ${selected.quality ?: selected.format.uppercase()}",
                    url = selected.url,
                    headers = selected.headers,
                    alternatives = enabled,
                    audioTrack = selected.audio,
                    audioResolving = false,
                    audioError = null,
                    providerStatus = null,
                    playbackNotice = null,
                )
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Throwable) {
                val now = screen as? Screen.Player
                if (now?.detail?.id == anime.id && now.episode == episode) {
                    screen = now.copy(
                        providerStatus = null,
                        playbackNotice = "Couldn't change quality: ${failure.message ?: "unknown error"}",
                    )
                }
            }
        }
    }

    fun smartDownloadNext(anime: AnimeDetail?, episode: Double, audio: String) {
        if (isSillyMode || !settings.expSmartDownloads || anime == null) return
        val onlineAudio = playbackAudio(audio, settings.audio)
        val key = "${anime.id}:$episode"
        if (key in smartDownloaded) return
        val alreadyDownloaded = repository.localEpisodes.value.any { it.anime.id == anime.id && it.episode == episode }
        val alreadyQueued = downloadQueue.jobs.value.any { job ->
            job.anime?.id == anime.id && job.episode == episode &&
                job.status != DownloadStatus.Failed && job.status != DownloadStatus.Cancelled
        }
        if (alreadyDownloaded || alreadyQueued) return
        smartDownloaded += key
        scope.launch {
            try {
                val titles = listOfNotNull(anime.title, anime.titleRomaji, anime.titleNative) + anime.synonyms
                val fallbackLanguage = settingsStore.settings.value.preferredAudioLanguage
                val requestedLanguage = audioPreferences.get(anime.id) ?: fallbackLanguage
                val sources = animeVideoProviders.sources(
                    anilistId = anime.id,
                    malId = anime.malId,
                    titles = titles,
                    episode = episode,
                    dub = onlineAudio.equals("Dub", ignoreCase = true),
                    adult = me.enivzoy.anilife.app.data.adultProviderLookup(anime.isAdult, anime.genres),
                    mode = me.enivzoy.anilife.app.data.ProviderSelectionMode.DOWNLOAD,
                    language = requestedLanguage,
                    fallbackLanguage = fallbackLanguage,
                )
                val source = me.enivzoy.anilife.app.data.pickDownloadSource(
                    sources,
                    me.enivzoy.anilife.app.data.DownloadTarget(resolution = 1080, server = "Auto"),
                    serverPriority = settingsStore.settings.value.serverPriority,
                )
                if (source == null) {
                    smartDownloaded -= key
                    return@launch
                }
                val root = settings.downloadDirectory?.takeIf(String::isNotBlank)?.let(java.nio.file.Path::of)
                    ?: DirectMediaDownloader.defaultDownloadDirectory()
                if (key !in smartDownloaded || !settingsStore.settings.value.expSmartDownloads) {
                    smartDownloaded -= key
                    return@launch
                }
                val downloadId = downloadQueue.enqueue(
                    title = anime.title,
                    episode = episode,
                    url = source.url,
                    audio = source.audio.lowercase(),
                    downloadRoot = root,
                    anime = anime.toCard(),
                    headers = source.headers,
                    provider = source.provider,
                    maxHeight = 1080,
                    onDownloaded = { completed, entry ->
                        smartDownloadFiles[completed.id] = entry
                        scope.launch {
                            if (shouldFastUpscaleSmartDownload(
                                    settingsStore.settings.value,
                                    completed,
                                    entry,
                                    owned = key in smartDownloaded,
                                    localEpisodes = repository.localEpisodes.value,
                                ) && Files.isRegularFile(entry.path) && smartUpscales.add(completed.id)
                            ) {
                                upscaleQueue.enqueue(listOf(entry), UpscaleMode.Fast4K, sourceDownloadId = completed.id)
                            }
                        }
                    },
                    resolve = { exclusions ->
                        val fresh = animeVideoProviders.sources(
                            anilistId = anime.id,
                            malId = anime.malId,
                            titles = titles,
                            episode = episode,
                            dub = onlineAudio.equals("Dub", ignoreCase = true),
                            refresh = exclusions.urls.isNotEmpty(),
                            adult = me.enivzoy.anilife.app.data.adultProviderLookup(anime.isAdult, anime.genres),
                            mode = me.enivzoy.anilife.app.data.ProviderSelectionMode.DOWNLOAD,
                            language = requestedLanguage,
                            fallbackLanguage = fallbackLanguage,
                        )
                        me.enivzoy.anilife.app.data.pickDownloadSource(
                            fresh,
                            me.enivzoy.anilife.app.data.DownloadTarget(resolution = 1080, server = "Auto"),
                            exclusions,
                            settingsStore.settings.value.serverPriority,
                        )
                    },
                )
                smartDownloadIds.getOrPut(key) { mutableSetOf() }.add(downloadId)
            } catch (cancelled: CancellationException) {
                smartDownloaded -= key
                throw cancelled
            } catch (_: Throwable) {
                smartDownloaded -= key
            }
        }
    }

    fun deleteSmartDownload(anime: AnimeDetail?, episode: Double) {
        if (!settings.expSmartDownloads || anime == null) return
        val key = "${anime.id}:$episode"
        if (!smartDownloaded.remove(key)) return
        val downloadIds = smartDownloadIds.remove(key).orEmpty().toSet()
        val queued = downloadQueue.jobs.value.filter { job ->
            job.id in downloadIds
        }
        queued.forEach { downloadQueue.remove(it.id) }
        scope.launch {
            val generated = upscaleQueue.cancelDownloads(downloadIds)
            val originals = downloadIds.mapNotNull { smartDownloadFiles.remove(it)?.path }
            val paths = (queued.mapNotNull { it.localEpisode?.path } + originals + generated).toSet()
            val entries = repository.localEpisodes.value.filter { it.path in paths }
            entries.forEach { entry ->
                val deleted = kotlinx.coroutines.withContext(Dispatchers.IO) {
                    runCatching { Files.deleteIfExists(entry.path); true }.getOrDefault(false)
                }
                if (deleted) repository.removeLocalEpisode(entry)
            }
            smartUpscales.removeAll(downloadIds)
        }
    }

    var paletteOpen by remember { mutableStateOf(false) }

    LaunchedEffect(settings.expMenuAmbience, screen is Screen.Player, screen is Screen.Watch, isSillyMode, settings.caveMusic, showIntro, mpvBootstrapDone) {
        menuAmbience.update(
            enabled = settings.expMenuAmbience,
            video = screen is Screen.Player || screen is Screen.Watch,
            otherAudio = !mpvBootstrapDone || showIntro || (isSillyMode && settings.caveMusic),
        )
    }
    DisposableEffect(menuAmbience) { onDispose { menuAmbience.close() } }

    LaunchedEffect(isSillyMode, settings.caveMusic) {
        if (isSillyMode && settings.caveMusic) SillyMode.start() else SillyMode.stop()
    }
    LaunchedEffect(screen is Screen.Player, isSillyMode, settings.caveMusic) {
        if (screen is Screen.Player) SillyMode.pause() else if (isSillyMode && settings.caveMusic) SillyMode.resume()
    }
    DisposableEffect(Unit) {
        onDispose { SillyMode.stop() }
    }

    val effectsActive = visualEffectsActive(settings, screen is Screen.Player)
    val appearanceEffect = effectiveAppearanceEffect(settings, screen is Screen.Player)
    Box(
        Modifier.fillMaxSize()
            .discoMode(effectsActive && isSillyMode && settings.caveDiscoMode)
            .appearanceOverlay(appearanceEffect)
            .onPreviewKeyEvent { event ->
                if (HolidaySchedule.prankActive) {
                    true
                } else if (event.type == KeyEventType.KeyDown &&
                    (event.isCtrlPressed || event.isMetaPressed) &&
                    event.key == Key.K
                ) {
                    paletteOpen = !paletteOpen
                    true
                } else {
                    false
                }
            },
    ) {
    Row(Modifier.fillMaxSize()) {
        if (screen !is Screen.Player) {
            AppSidebar(
                current = screen,
                onNavigate = ::navigateTo,
                onRandom = ::pickRandom,
                onSearch = { paletteOpen = true },
                downloadProgress = downloadQueueProgress(if (isSillyMode) caveDownloadJobs else downloadJobs),
                sillyMode = isSillyMode,
                showDisco = settings.showDiscoButton,
                onSillyMode = {
                    if (!isSillyMode && settingsStore.settings.value.caveIncognito) {
                        me.enivzoy.anilife.app.data.DiagnosticLogging.suppressForSession()
                        discordPresence.clear()
                    }
                    isSillyMode = !isSillyMode
                    backStack.clear()
                    screen = Screen.Home
                },
            )
        }

        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight()
                .onPreviewKeyEvent { event ->
                    if (HolidaySchedule.prankActive) {
                        true
                    } else if (event.type == KeyEventType.KeyDown && event.key == Key.Escape &&
                        (screen is Screen.Detail || screen is Screen.Watch || screen is Screen.Player)
                    ) {
                        goBack()
                        true
                    } else {
                        false
                    }
                },
        ) {
            key(settings.titleLanguage, isSillyMode) {
            val screenTransition = rememberAppScreenTransition()
            AnimatedContent(
                targetState = screen,
                transitionSpec = {
                    if (settings.expFadeTransitions) screenTransition
                    else EnterTransition.None togetherWith ExitTransition.None
                },
                // Payload updates (resolved stream URL, audio merge, error text) must not count
                // as a new route: doing so briefly composed two PlayerScreens and therefore two
                // mpv engines for the same playback session.
                contentKey = { target -> target.animatedContentKey() },
                label = "screen",
            ) { target ->
                Box(Modifier.fillMaxSize().appEnter()) {
                when (target) {
                    Screen.Home -> HomeScreen(
                        repository = repository,
                        settings = settings,
                        onSettingsChange = ::updateSettings,
                        onOpen = { navigateTo(Screen.Detail(it)) },
                        onContinue = { entry ->
                            val local = LocalPlayback.pick(
                                if (isSillyMode) caveDownloads.episodes.value else repository.localEpisodes.value,
                                entry.anime.id,
                                if (isSillyMode) null else entry.anime.title,
                                entry.progress.episode.toDouble(),
                                settings.audio.lowercase(),
                            )
                            if (local != null) {
                                navigateTo(localPlayerScreen(entry.anime.toDetail(), local))
                            } else {
                                val modeAtStart = isSillyMode
                                scope.launch {
                                    val detail = runCatching { repository.detail(entry.anime.id) }.getOrNull()
                                    if (modeAtStart != isSillyMode || screen != Screen.Home) return@launch
                                    if (detail != null) {
                                        val nextEp = (entry.progress.episode).takeIf { it > 0.0 }
                                        navigateTo(Screen.Watch(detail, nextEp))
                                    } else {
                                        navigateTo(Screen.Detail(entry.anime.id))
                                    }
                                }
                            }
                        },
                        onContentReady = { homeLoaded = true },
                        caveMode = isSillyMode,
                        continueStore = continueStore,
                        caveLibrary = if (isSillyMode) caveLibrary else null,
                    )
                    Screen.Browse -> BrowseScreen(
                        repository = repository,
                        settings = settings,
                        onOpen = { navigateTo(Screen.Detail(it)) },
                    )
                    Screen.Schedule -> ScheduleScreen(repository = repository, onOpen = { navigateTo(Screen.Detail(it)) }, caveLibrary = if (isSillyMode) caveLibrary else null)
                    Screen.Library -> LibraryScreen(
                        repository = repository,
                        onOpen = { navigateTo(Screen.Detail(it)) },
                        onBrowse = { navigateTo(Screen.Browse) },
                        caveLibrary = if (isSillyMode) caveLibrary else null,
                    )
                    Screen.Settings -> SettingsScreen(
                        settings = settings,
                        caveMode = isSillyMode,
                        repository = repository,
                        videoProviders = normalVideoProviders,
                        discordState = discordState,
                        onSettingsChange = ::updateSettings,
                        onDiscordConnect = ::connectDiscord,
                        autoDetect = autoDetect,
                        autoDetectScan = autoDetectScan,
                        autoDetectRunning = autoDetectRunning,
                        autoDetectStatus = autoDetectStatus,
                        currentVersion = Updater.currentVersion(),
                        updateCheckStatus = updateCheckStatus,
                        checkingForUpdates = checkingForUpdates,
                        onCheckForUpdates = { scope.launch { checkForUpdates(showUpToDate = true) } },
                    )
                    Screen.Providers -> ProvidersScreen(catalog = mediaProviders)
                    Screen.Notifications -> NotificationsScreen(
                        store = NoticeStoreInstance,
                        notifier = releaseNotifier,
                        onOpenAnime = { navigateTo(Screen.Detail(it)) },
                    )
                    Screen.Profile -> ProfileScreen(
                settings = settings,
                onSettingsChange = ::updateSettings,
                onOpenAnime = { navigateTo(Screen.Detail(it)) },
            )
                    Screen.Downloads -> if (isSillyMode) me.enivzoy.anilife.app.screens.CaveDownloadsScreen(
                        downloads = caveDownloads,
                        onPlay = { entry -> navigateTo(localPlayerScreen(entry.anime.toDetail(), entry)) },
                        onBrowse = { navigateTo(Screen.Browse) },
                    ) else DownloadsScreen(
                        repository = repository,
                        settings = settings,
                        onSettingsChange = ::updateSettings,
                        onPlay = { title, url ->
                            val entry = repository.localEpisodes.value
                                .firstOrNull { LocalPlayback.matchesLocation(it, url) }
                            if (entry == null) {
                                navigateTo(Screen.Player(title, url))
                            } else {
                                navigateTo(localPlayerScreen(entry.anime.toDetail(), entry))
                            }
                        },
                        onOpen = { id -> navigateTo(Screen.Detail(id)) },
                        onBrowse = { navigateTo(Screen.Browse) },
                        queueManager = downloadQueue,
                        upscaleQueue = upscaleQueue,
                    )
                    is Screen.Detail -> DetailScreen(
                        repository = repository,
                        providers = animeVideoProviders,
                        id = target.id,
                        onBack = ::goBack,
                        onOpen = { navigateTo(Screen.Detail(it)) },
onWatch = { detail, episode, serverSelectionEnabled ->
    val continueEpisode = if (isSillyMode && settings.caveIncognito) null else continueStore.entries.value
        .firstOrNull { it.anime.id == detail.id }
        ?.progress?.episode?.toDouble()
    val audio = settings.audio.lowercase()
    val wanted = episode ?: continueEpisode
    val localEpisodes = if (isSillyMode) caveDownloads.episodes.value else repository.localEpisodes.value
    val local = when {
        wanted != null -> LocalPlayback.find(
            localEpisodes,
            detail.id,
            if (isSillyMode) null else detail.title,
            wanted,
            audio,
        )
        else -> LocalPlayback.find(
            localEpisodes,
            detail.id,
            if (isSillyMode) null else detail.title,
            1.0,
            audio,
        )
    }
    if (local != null) {
        navigateTo(localPlayerScreen(detail, local))
    } else {
        scope.launch {
            if (animeVideoProviders.hasProviders()) {
                navigateTo(Screen.Watch(detail, wanted, serverSelectionEnabled = serverSelectionEnabled))
            } else {
                showProviderPrompt = true
            }
        }
    }
                        },
                        onPlayRecap = { title, stream ->
                            navigateTo(
                                Screen.Player(
                                    title = title,
                                    url = stream.videoUrl,
                                    audioUrl = stream.audioUrl,
                                ),
                            )
                        },
                        queueManager = downloadQueue,
                        settings = settings,
                        caveMode = isSillyMode,
                        caveLibrary = if (isSillyMode) caveLibrary else null,
                        caveDownloads = if (isSillyMode) caveDownloads else null,
                        continueStore = continueStore,
                        currentServerPriority = if (isSillyMode) ({ settingsStore.settings.value.caveServerPriority }) else ({ settingsStore.settings.value.serverPriority }),
                    )
                    is Screen.Watch -> AnimeWatchScreen(
                        detail = target.detail,
                        repository = repository,
                        providers = animeVideoProviders,
                        initialEpisode = target.initialEpisode,
                        initialDub = settings.audio.equals("dub", ignoreCase = true),
                        preferredLanguage = audioPreferences.get(target.detail.id)
                            ?: settings.preferredAudioLanguage,
                        fallbackLanguage = settings.preferredAudioLanguage,
                        serverSelectionEnabled = target.serverSelectionEnabled,
                        serverPriority = if (isSillyMode) settings.caveServerPriority else settings.serverPriority,
                        caveMode = isSillyMode,
                        privatePlayback = isSillyMode && settings.caveIncognito,
                        continueStore = continueStore,
                        onBack = ::goBack,
                        onPlay = { title, url, headers, alternatives, episode, episodeTitle, episodes, episodeTitles, episodeThumbnails ->
                            alternatives.firstOrNull { it.url == url }?.audioLanguage?.code?.let {
                                audioPreferences.remember(target.detail.id, it)
                            }
                            navigateTo(
                                Screen.Player(
                                    title = title,
                                    url = url,
                                    headers = headers,
                                    alternatives = alternatives,
                                    audioTrack = alternatives.firstOrNull { it.url == url }?.audio ?: "Sub",
                                    detail = target.detail,
                                    episode = episode,
                                    episodeTitle = episodeTitle,
                                    episodes = episodes,
                                    episodeTitles = episodeTitles,
                                    episodeThumbnails = episodeThumbnails,
                                ),
                            )
                        },
                    )
                    is Screen.Player -> {
                        val privatePlayback = isSillyMode && settings.caveIncognito
                        LaunchedEffect(target.detail?.id, target.episode) {
                            val anime = target.detail ?: return@LaunchedEffect
                            val episodeNumber = target.episode ?: return@LaunchedEffect
                            // downloaded/local playback uses a filesystem path, so there is nothing to resolve
                            if (target.url?.startsWith("http", ignoreCase = true) != true) return@LaunchedEffect
                            val key = "${anime.id}:$episodeNumber"
                            if (key in mergedAudioKeys.value) return@LaunchedEffect
                            val current = screen as? Screen.Player ?: return@LaunchedEffect
                            val currentAudio = current.alternatives.firstOrNull { it.url == current.url }?.audio ?: current.audioTrack
                            if (current.alternatives.any { it.audio.equals("Dub", true) } &&
                                current.alternatives.any { it.audio.equals("Sub", true) }
                            ) {
                                mergedAudioKeys.value = mergedAudioKeys.value + key
                                return@LaunchedEffect
                            }
                            val fetchDub = !currentAudio.equals("Dub", true)
                            screen = current.copy(audioResolving = true, audioError = null)
                            var failure = false
                            val others = try {
                                animeVideoProviders.sources(
                                    anilistId = anime.id,
                                    malId = anime.malId,
                                    titles = listOfNotNull(anime.title, anime.titleRomaji, anime.titleNative) + anime.synonyms,
                                    episode = episodeNumber,
                                    dub = fetchDub,
                                    adult = me.enivzoy.anilife.app.data.adultProviderLookup(anime.isAdult, anime.genres),
                                )
                            } catch (cancelled: CancellationException) {
                                mergedAudioKeys.value = mergedAudioKeys.value - key
                                throw cancelled
                            } catch (error: Throwable) {
                                failure = true
                                logger.warn { "other-audio lookup failed episode=$episodeNumber ${error.message}" }
                                emptyList()
                            }
                            val now = screen as? Screen.Player ?: return@LaunchedEffect
                            if (now.detail?.id != anime.id || now.episode != episodeNumber) return@LaunchedEffect
                            if (others.isNotEmpty()) {
                                mergedAudioKeys.value = mergedAudioKeys.value + key
                            }
                            screen = now.copy(
                                alternatives = me.enivzoy.anilife.app.data.prioritizeServers(mergeVideoSources(now.alternatives + others), if (isSillyMode) settingsStore.settings.value.caveServerPriority else settingsStore.settings.value.serverPriority),
                                audioResolving = false,
                                audioError = if (failure) "Couldn't check the other audio tracks." else null,
                            )
                        }
                        PlayerScreen(
                            title = target.title,
                            showTitle = target.detail?.title?.takeIf(String::isNotBlank) ?: target.title.substringBefore(" · Episode "),
                            url = target.url,
                            headers = target.headers,
audioUrl = target.audioUrl,
alternatives = me.enivzoy.anilife.app.data.prioritizeServers(target.alternatives, if (isSillyMode) settings.caveServerPriority else settings.serverPriority),
                            audioResolving = target.audioResolving,
                            audioError = target.audioError,
                            providerStatus = target.providerStatus,
                            playbackNotice = target.playbackNotice,
                            episode = target.episode,
                            episodeTitle = target.episodeTitle,
                            durationMinutes = target.detail?.duration,
                            episodes = target.episodes,
                            episodeTitles = target.episodeTitles,
                            episodeThumbnails = target.episodeThumbnails,
                            detail = target.detail,
                            settings = settings,
                            continueStore = continueStore,
                            privatePlayback = privatePlayback,
                            onSettingsChange = { updated -> updateSettings { updated } },
                            isFullscreen = playerFullscreen,
                            isPipMode = isPipMode,
                            onTogglePip = { isPipMode = !isPipMode },
                            onClosePip = { isPipMode = false },
                            onToggleFullscreen = { playerFullscreen = !playerFullscreen },
                            onSourceSelect = { source ->
                                val serverName = source.server.takeIf(String::isNotBlank) ?: source.provider
                                ActionBreadcrumbs.record("Clicked server: $serverName")
                                me.enivzoy.anilife.app.data.ServerLog.info("Playback manually selected ${me.enivzoy.anilife.app.data.ServerLog.label(source)}")
                                // A manual choice supersedes any in-flight automatic resolution.
                                playerResolveJob?.cancel()
                                playerResolveGeneration.incrementAndGet()
                                target.detail?.id?.let { seriesId ->
                                    audioPreferences.remember(
                                        seriesId,
                                        source.audioLanguage.code ?: source.language,
                                    )
                                }
                                logger.info {
                                    "server selected provider=${source.provider} server=${source.server} " +
                                        "quality=${source.quality} url=${redactForLog(source.url)} " +
                                        "headers=${source.headers.keys.sorted().joinToString(",")}"
                                }
                                screen = target.copy(
                                    title = "${target.detail?.title ?: target.title.substringBefore(" · Episode ")} · Episode ${formatPlayerEpisode(target.episode ?: 1.0)} · ${source.provider} ${source.quality ?: source.format.uppercase()}",
                                    url = source.url,
                                    headers = source.headers,
                                    audioTrack = source.audio,
                                    audioResolving = false,
                                    audioError = null,
                                    providerStatus = null,
                                    playbackNotice = null,
                                )
                            },
                            onSmartDownload = { nextEpisode ->
                                smartDownloadNext(target.detail, nextEpisode, target.audioTrack)
                            },
                            onSmartDelete = { oldEpisode -> deleteSmartDownload(target.detail, oldEpisode) },
                            onResolutionChange = { resolution, position ->
                                changePlaybackResolution(target, resolution, position)
                            },
                            onEpisodeChange = { episode ->
                                if (target.detail != null) {
                                    playerResolveJob?.cancel()
                                    val generation = playerResolveGeneration.incrementAndGet()
                                    val optimistic = target.copy(
                                        episode = episode,
                                        episodeTitle = target.episodeTitles[episode],
                                        url = null,
                                        headers = emptyMap(),
                                        alternatives = emptyList(),
                                        audioResolving = false,
                                        audioError = null,
                                        providerStatus = "Connecting to fastest server (attempt 1 of 4)…",
                                        playbackNotice = null,
                                    )
                                    screen = optimistic
                                    playerResolveJob = scope.launch {
                                        resolvePlayerEpisode(optimistic, episode, target.audioTrack, generation)
                                    }
                                } else {
                                    screen = target.copy(episode = episode, episodeTitle = target.episodeTitles[episode])
                                }
                            },
                            onPresence = { presence ->
                                if (privatePlayback) {
                                    Unit
                                } else if (presence != null) {
                                    discordPresence.show(presence)
                                } else {
                                    // mpv reports an end-of-file and Compose disposes the old engine when
                                    // switching episodes. Don't flash idle unless we really left the player.
                                    if (screen !is Screen.Player) {
                                        discordPresence.clearPlayer()
                                    } else {
                                        scope.launch {
                                            delay(700)
                                            if (screen !is Screen.Player) discordPresence.clearPlayer()
                                        }
                                    }
                                }
                            },
                            onBack = ::goBack,
                        )
                    }
                }
                }
                }
            }
        }
    }
        if (showIntro) IntroOverlay(homeReady = homeLoaded, videoFile = introVideo, onFinished = { showIntro = false })
    }

    if (picking) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(AniLifeColors.Scrim.copy(alpha = 0.35f)),
            contentAlignment = Alignment.Center,
        ) {
            Row(
                modifier = Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .background(AniLifeColors.Card)
                    .padding(horizontal = 22.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                CircularProgressIndicator(
                    modifier = Modifier.size(20.dp),
                    color = AniLifeColors.Foreground,
                    strokeWidth = 2.dp,
                )
                Text("Rolling the dice…", color = AniLifeColors.Foreground, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            }
        }
    }

    if (paletteOpen) {
        CommandPalette(
            repository = repository,
            onOpenAnime = { navigateTo(Screen.Detail(it)) },
            onNavigate = ::navigateTo,
            onDismiss = { paletteOpen = false },
            caveMode = isSillyMode,
        )
    }

    pickError?.let { message ->
        AlertDialog(
            onDismissRequest = { pickError = null },
            modifier = Modifier.liquidGlass(shape = RoundedCornerShape(28.dp)).appEnter(),
            containerColor = AniLifeColors.Card,
            titleContentColor = AniLifeColors.Foreground,
            textContentColor = AniLifeColors.MutedForeground,
            title = { Text("Random pick failed", fontWeight = FontWeight.SemiBold) },
            text = { Text(message, fontSize = 14.sp, lineHeight = 21.sp) },
            confirmButton = {
                TextButton(onClick = { pickError = null }) {
                    Text("Close", color = AniLifeColors.Primary, fontWeight = FontWeight.SemiBold)
                }
            },
        )
    }

    if (showProviderPrompt) {
        AlertDialog(
            onDismissRequest = { showProviderPrompt = false },
            title = { Text("No providers installed", fontWeight = FontWeight.SemiBold) },
            text = {
                Text(
                    "AniLife ships without default providers. Import a .wasm or .json extension from the Providers screen to start watching.",
                    fontSize = 14.sp,
                    lineHeight = 21.sp,
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showProviderPrompt = false
                        navigateTo(Screen.Providers)
                    },
                ) {
                    Text("Open Providers", color = AniLifeColors.Primary, fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { showProviderPrompt = false }) {
                    Text("Cancel", color = AniLifeColors.MutedForeground, fontWeight = FontWeight.SemiBold)
                }
            },
            containerColor = AniLifeColors.Card,
            titleContentColor = AniLifeColors.Foreground,
            textContentColor = AniLifeColors.MutedForeground,
        )
    }

    availableUpdate?.let { update ->
        UpdateDialog(
            update = update,
            state = updateState,
            onUpdate = {
                shareNotice = false
                installUpdate(update)
            },
            onLater = {
                updater.clear()
                updateState = UpdateState.Idle
                shareNotice = false
            },
            onShareLogs = { shareUpdateLogs() },
            shareNotice = shareNotice,
        )
    }
}

private fun shortUpdateFailureMessage(failure: Exception): String = when (failure) {
    is UpdateHttpException -> "Update request failed (HTTP ${failure.status})."
    is SizeMismatchException -> "Downloaded file size didn't match. Retry or share logs."
    is ChecksumException -> "Checksum didn't match. Retry or share logs."
    is UpdateException -> failure.message?.takeIf(String::isNotBlank) ?: "Update failed."
    else -> "Update failed. Check your connection and retry."
}

private fun Screen.animatedContentKey(): String = when (this) {
    is Screen.Detail -> "detail:$id"
    is Screen.Watch -> "watch:$navId"
    // One player composition per title. Episode, source, audio and error updates keep the key;
// PlayerScreen disposes the old engine before creating the next one.
    is Screen.Player -> "player:${detail?.id ?: title}"
    else -> this::class.simpleName ?: toString()
}

private fun formatPlayerEpisode(number: Double): String =
    if (number % 1.0 == 0.0) number.toLong().toString() else number.toString()

internal fun pickPlaybackSource(sources: List<AnimeVideoSource>, preferred: String): AnimeVideoSource? {
    val cap = when (preferred) {
        "1080p" -> 1080
        "720p" -> 720
        "480p" -> 480
        "360p" -> 360
        else -> return sources.firstOrNull()
    }
    val within = sources.filter { sourceHeight(it.quality).let { height -> height == 0 || height <= cap } }
    if (within.isEmpty()) return sources.minByOrNull { sourceHeight(it.quality) }
    val best = within.maxOf { sourceHeight(it.quality) }
    return within.firstOrNull { sourceHeight(it.quality) == best } ?: within.first()
}

private fun resolutionLabel(value: String): String =
    if (value == "auto") "Auto" else value

private fun AnimeDetail.toCard() = AnimeCard(
    id = id,
    title = title,
    titleRomaji = titleRomaji,
    titleEnglish = titleEnglish,
    titleNative = titleNative,
    malId = malId,
    cover = cover,
    color = color,
    banner = banner,
    format = format,
    status = status,
    episodes = episodes,
    score = score,
    year = year,
    season = season,
    genres = genres,
    nextAiring = nextAiring,
    isAdult = isAdult,
)

    
