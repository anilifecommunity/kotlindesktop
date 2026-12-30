package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material3.Slider
import me.enivzoy.anilife.app.data.ContinueStoreInstance
import me.enivzoy.anilife.app.data.HolidaySchedule
import me.enivzoy.anilife.app.data.AnimeEpisode
import me.enivzoy.anilife.app.data.AnimeVideoSource
import me.enivzoy.anilife.app.data.playbackBackups
import me.enivzoy.anilife.app.data.isLikelyPlayableStream
import me.enivzoy.anilife.app.data.AnimeSubtitleSource
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.data.DiscordPlaybackInfo
import me.enivzoy.anilife.app.data.Presence
import me.enivzoy.anilife.app.data.PlayerAction
import me.enivzoy.anilife.app.data.ScreenshotSaver
import me.enivzoy.anilife.app.data.AniListSync
import me.enivzoy.anilife.app.data.MyAnimeListSync
import me.enivzoy.anilife.app.player.MpvPlaybackEngine
import me.enivzoy.anilife.app.player.TimelinePreview
import me.enivzoy.anilife.app.player.PlaybackProbe
import me.enivzoy.anilife.app.player.RecentPlaybackProbes
import me.enivzoy.anilife.app.player.canProbeTimeline
import me.enivzoy.anilife.app.player.VideoCanvas
import me.enivzoy.anilife.app.player.PlayerAudioChoice
import me.enivzoy.anilife.app.player.WakeLock
import me.enivzoy.anilife.app.player.buildAudioChoices
import me.enivzoy.anilife.app.player.detectedLanguage
import me.enivzoy.anilife.app.data.AudioLanguage
import me.enivzoy.anilife.app.data.AudioLanguages
import me.enivzoy.anilife.app.ui.appTween
import me.enivzoy.anilife.app.ui.UiText
import me.enivzoy.anilife.app.ui.uiText
import me.enivzoy.anilife.core.model.AnimeCard
import me.enivzoy.anilife.core.model.AnimeDetail
import me.enivzoy.anilife.core.model.SkipTimes
import me.enivzoy.anilife.core.model.Window
import me.enivzoy.anilife.core.net.AniSkipClient
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalTime
import java.time.format.DateTimeFormatter
import java.awt.Point
import java.awt.Toolkit
import java.awt.image.BufferedImage

private val HiddenPlayerCursor: PointerIcon by lazy {
    runCatching {
        val image = BufferedImage(1, 1, BufferedImage.TYPE_INT_ARGB)
        PointerIcon(Toolkit.getDefaultToolkit().createCustomCursor(image, Point(0, 0), "hidden-player-cursor"))
    }.getOrDefault(PointerIcon.Default)
}

private suspend fun awaitFile(file: java.nio.file.Path): Boolean {
    repeat(60) {
        if (runCatching { java.nio.file.Files.size(file) > 0L }.getOrDefault(false)) return true
        delay(50)
    }
    return false
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun PlayerScreen(
    title: String,
    showTitle: String = title,
    url: String? = null,
    headers: Map<String, String> = emptyMap(),
    audioUrl: String? = null,
    episode: Double? = null,
    episodeTitle: String? = null,
    durationMinutes: Int? = null,
    episodes: List<Double> = emptyList(),
    episodeTitles: Map<Double, String> = emptyMap(),
    episodeThumbnails: Map<Double, String> = emptyMap(),
    alternatives: List<AnimeVideoSource> = emptyList(),
    audioResolving: Boolean = false,
    audioError: String? = null,
    audioTrack: String = "Sub",
    searchSession: Long = 0L,
    providerStatus: String? = null,
    playbackNotice: String? = null,
    canFindMore: Boolean = false,
    onFindMore: suspend (Boolean, (Int, Int) -> Unit) -> Triple<List<AnimeVideoSource>, Int, Int> = { _, _ -> Triple(emptyList(), 0, 0) },
    onMoreSources: (List<AnimeVideoSource>, Set<String>?) -> Boolean = { _, _ -> false },
    detail: AnimeDetail? = null,
    settings: AppSettings = AppSettings(),
    continueStore: me.enivzoy.anilife.app.data.ContinueStore = ContinueStoreInstance,
    privatePlayback: Boolean = false,
    onSettingsChange: ((AppSettings) -> AppSettings) -> Unit = {},
    isFullscreen: Boolean = true,
    isPipMode: Boolean = false,
    windowKeys: PlayerWindowKeys? = null,
    onTogglePip: () -> Unit = {},
    onClosePip: () -> Unit = {},
    onPipReady: (Boolean) -> Unit = {},
    onToggleFullscreen: () -> Unit = {},
    onSourceSelect: (AnimeVideoSource) -> Unit = {},
    onEpisodeChange: (Double) -> Unit = {},
    onResolutionChange: (String, Double) -> Unit = { _, _ -> },
    onSmartDownload: (Double) -> Unit = {},
    onPreloadNext: (suspend (Double) -> Unit)? = null,
    onSmartDelete: (Double) -> Unit = {},
    onSmartVisit: ((Double, Int) -> List<Double>)? = null,
    onSmartClear: (() -> Unit)? = null,
    onPresence: (Presence?) -> Unit = {},
    fillerEpisodes: Set<Double> = emptySet(),
    onPlaybackOutcome: (String, Boolean) -> Unit = { _, _ -> },
    onBackupResponse: ((AnimeVideoSource, Long) -> Unit)? = null,
    onFirstFrame: () -> Unit = {},
    onStreamingBuffering: (Boolean) -> Unit = {},
    loadSeasonDetail: (suspend (Long) -> AnimeDetail)? = null,
    onOpenSeason: (Long) -> Unit = {},
    onBack: () -> Unit,
) {
    val privacyLatch = remember { me.enivzoy.anilife.app.data.PlaybackPrivacyGate(privatePlayback) }
    if (privatePlayback) privacyLatch.protect()
    val isPrivatePlayback = privacyLatch.isPrivate
    val scope = rememberCoroutineScope()
    val orderedEpisodes = remember(episodes) { episodes.filter { it.isFinite() }.distinct().sorted() }
    val previous = remember(orderedEpisodes, episode) { previousEpisodeNumber(orderedEpisodes, episode) }
    val manualNext = remember(orderedEpisodes, episode) { nextEpisodeNumber(orderedEpisodes, episode) }
    val next = remember(orderedEpisodes, episode, settings.autoSkipFiller, fillerEpisodes) {
        if (settings.autoSkipFiller) nextAutoplayEpisode(orderedEpisodes, episode, fillerEpisodes) else manualNext
    }
    val seriesId = detail?.id?.takeUnless { isPrivatePlayback }
    val series = remember(seriesId, settings.rememberSeriesPlayback, settings.seriesPlaybackPreferences) {
        settings.seriesPlayback(seriesId)
    }
    fun rememberChoice(change: (SeriesPlayback) -> SeriesPlayback) {
        if (seriesId != null && settings.rememberSeriesPlayback) privacyLatch.whenAllowed {
            onSettingsChange { it.updateSeriesPlayback(seriesId, change) }
        }
    }
    val fallbackDurationSeconds = remember(durationMinutes) {
        ((durationMinutes ?: 24).coerceAtLeast(1) * 60).toDouble()
    }
    val playableAlternatives = remember(alternatives) { alternatives.filter(::isLikelyPlayableStream) }
    val selectedSource = remember(playableAlternatives, url, audioTrack) {
        playableAlternatives.firstOrNull { it.url == url && it.audio.equals(audioTrack, true) }
            ?: playableAlternatives.firstOrNull { it.url == url }
    }

    val aniskip = remember { AniSkipClient() }
    // The display title changes when a server resolves. Keep the lookup and its result keyed together.
    var skipTimes by remember(detail?.malId, episode) { mutableStateOf<SkipTimes?>(null) }
    LaunchedEffect(detail?.malId, episode) {
        val malId = detail?.malId ?: return@LaunchedEffect
        val ep = episode?.toInt() ?: return@LaunchedEffect
        if (ep <= 0) return@LaunchedEffect
        val length = ((durationMinutes ?: 24).coerceAtLeast(1) * 60).toDouble()
        skipTimes = runCatching { aniskip.skipTimes(malId, ep, length) }.getOrNull()
    }

    val resumePosition = remember(detail?.id, episode, settings.resumePlayback, continueStore, isPrivatePlayback) {
        val animeId = detail?.id ?: return@remember 0.0
        val ep = episode ?: return@remember 0.0
        if (isPrivatePlayback || !settings.resumePlayback) return@remember 0.0
        continueStore.positionFor(animeId, ep) ?: 0.0
    }
    val playbackInfo = remember(
        detail?.id, showTitle, title, episode, episodeTitle, detail?.episodes, detail?.cover,
    ) {
        DiscordPlaybackInfo(
            animeId = detail?.id ?: 0L,
            title = showTitle.ifBlank { title },
            episode = episode?.takeIf { it > 0.0 } ?: 1.0,
            episodeTitle = episodeTitle,
            total = detail?.episodes?.takeIf { it > 0 },
            cover = detail?.cover,
        )
    }
    // Keep the callback stable so the engine (created once per stream) never captures a stale one.
    val presenceReporter = rememberUpdatedState(onPresence)
    val reportPresence = remember { { p: Presence? -> privacyLatch.whenAllowed { presenceReporter.value(p) } } }
    val currentAlternatives = rememberUpdatedState(alternatives)
    val currentUrl = rememberUpdatedState(url)
    val currentOnSourceSelect = rememberUpdatedState(onSourceSelect)
    val reportOutcome by rememberUpdatedState(onPlaybackOutcome)
    var failedSourceUrls by remember(searchSession, detail?.id, episode) { mutableStateOf<Set<String>>(emptySet()) }
    var recovery by remember(searchSession, detail?.id, episode) { mutableStateOf(ServerRecovery()) }
    var recoveryNotice by remember(searchSession, detail?.id, episode) { mutableStateOf<String?>(null) }
    LaunchedEffect(recoveryNotice) {
        if (recoveryNotice != null) {
            delay(4_500L)
            recoveryNotice = null
        }
    }
    var retryGeneration by remember(searchSession, detail?.id, episode) { mutableIntStateOf(0) }
    var engineRevision by remember(searchSession, detail?.id, episode) { mutableIntStateOf(0) }
    val searchKey = listOf(searchSession, detail?.id, episode, audioTrack.lowercase(), canFindMore)
    var searchJob by remember(searchKey) { mutableStateOf<Job?>(null) }
    var searchGeneration by remember(searchKey) { mutableStateOf(0) }
    var searchStatus by remember(searchKey) { mutableStateOf<String?>(null) }
    var remaining by remember(searchKey) { mutableStateOf<Int?>(null) }
    var pendingFailure by remember(searchKey) { mutableStateOf<Set<String>?>(null) }
    val latestFindMore = rememberUpdatedState(onFindMore)
    val latestMoreSources = rememberUpdatedState(onMoreSources)
    DisposableEffect(searchKey) {
        onDispose { searchGeneration++; searchJob?.cancel(); searchJob = null }
    }
    fun cancelSearch() {
        searchGeneration++
        searchJob?.cancel()
        searchJob = null
        pendingFailure = null
        searchStatus = "Server search cancelled."
    }
    fun findMore(failed: Set<String>? = null) {
        if (!canFindMore || (failed != null && remaining == 0)) return
        if (searchJob?.isActive == true) {
            if (failed != null) pendingFailure = failed
            return
        }
        pendingFailure = failed
        val generation = ++searchGeneration
        searchStatus = "Searching for more servers..."
        searchJob = scope.launch {
            try {
                val automatic = failed != null
                var failedProviders = 0
                val (left, switched) = searchServerBatches(
                    automatic = automatic,
                    lookup = {
                        val (found, remainingProviders, failures) = latestFindMore.value(false) { attempt, total ->
                            scope.launch {
                                if (generation == searchGeneration) searchStatus = "Searching batch ($attempt of $total)..."
                            }
                        }
                        failedProviders += failures
                        found to remainingProviders
                    },
                    apply = { found, remainingProviders ->
                        if (generation != searchGeneration) throw kotlinx.coroutines.CancellationException("Search superseded")
                        remaining = remainingProviders
                        searchStatus = "Searching servers: $remainingProviders providers remaining..."
                        latestMoreSources.value(found, pendingFailure)
                    },
                )
                if (generation != searchGeneration) return@launch
                remaining = left
                val status = serverSearchFinishedStatus(switched, pendingFailure != null, left)
                searchStatus = if (failedProviders > 0) "$status $failedProviders providers could not be checked." else status
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (generation == searchGeneration) searchStatus = "Couldn't search servers: ${failure.message ?: "unknown error"}"
            } finally {
                if (generation == searchGeneration) {
                    searchGeneration++
                    pendingFailure = null
                    searchJob = null
                }
            }
        }
    }

    val chooseSource: (AnimeVideoSource) -> Unit = { source ->
        if (searchJob?.isActive == true) cancelSearch()
        if (source.url == currentUrl.value && source.url in failedSourceUrls) retryGeneration++
        failedSourceUrls = failedSourceUrls - source.url
        currentOnSourceSelect.value(source)
    }

    val selectNextSource: (String, String) -> Unit = { failedUrl, reason ->
        scope.launch {
            if (!failedUrl.startsWith("http", true) || failedUrl != currentUrl.value || failedUrl in failedSourceUrls) return@launch
            privacyLatch.whenAllowed {
                if (detail?.isAdult != true) me.enivzoy.anilife.app.data.RuntimeDiagnostics.playbackFailed()
                reportOutcome(failedUrl, false)
            }
            failedSourceUrls = failedSourceUrls + failedUrl
            val failed = currentAlternatives.value.firstOrNull { it.url == failedUrl }
            recovery = recovery.failed(failed, reason)
            recoveryNotice = null
            if (failed != null) {
                me.enivzoy.anilife.app.data.ServerLog.warn(
                    "Playback failed ${me.enivzoy.anilife.app.data.ServerLog.label(failed)} $reason",
                )
            }
            // Recovery must not record a manual server or language preference.
            if (latestMoreSources.value(emptyList(), failedSourceUrls)) {
                if (searchJob?.isActive == true) cancelSearch()
            } else {
                me.enivzoy.anilife.app.data.ServerLog.warn("No playable fallback source after failure")
                findMore(failedSourceUrls)
            }
        }
    }

    val currentSourceFailure = rememberUpdatedState(selectNextSource)

    val prankVideo = remember(title, episode, url, detail) {
        url?.takeIf { detail != null && episode != null && it.isNotBlank() }?.let { HolidaySchedule.episodePrankFile() }
    }
    var prankActive by remember(title, episode, url, detail) { mutableStateOf(prankVideo != null) }
    val actualUrl = url?.takeIf(String::isNotBlank)
    val playbackUrl = if (prankActive) prankVideo?.toURI()?.toString() else actualUrl
    val hasStream = playbackUrl != null
    val engine = remember(detail?.id, episode, settings.expMpvBuffering, settings.playbackBufferSize, hasStream, audioUrl, prankActive, engineRevision) {
        playbackUrl?.let { stream ->
            MpvPlaybackEngine(
                url = stream,
                headers = if (prankActive) emptyMap() else headers,
                externalAudioUrl = if (prankActive) null else audioUrl,
                fallbackDurationSeconds = fallbackDurationSeconds,
                serverSubtitles = if (prankActive) emptyList() else selectedSource?.subtitles.orEmpty(),
                trackLanguages = if (prankActive) emptyList() else selectedSource?.trackLanguages.orEmpty(),
                startPositionSeconds = if (prankActive) 0.0 else resumePosition,
                subtitlesByDefault = !prankActive && series.captionsEnabled(settings.subtitlesByDefault),
                subtitleLanguage = series.captions?.takeUnless { it == "on" || it == "off" } ?: settings.subtitleLanguage,
                subtitleAppearance = settings.subtitleAppearance,
                playbackBufferSize = settings.playbackBufferSize,
                gpuAcceleration = settings.gpuAcceleration,
                experimentalBuffering = settings.expMpvBuffering,
                preferredAudioLanguage = if (prankActive) null else series.audioLanguage ?: selectedSource?.playbackAudioLanguage,
                defaultDubLanguage = if (prankActive || selectedSource == null) null else AudioLanguages.parse(settings.preferredAudioLanguage),
                normalizeVolume = settings.normalizeVolume && !prankActive,
                preferredAudioIsDub = if (prankActive) false else (selectedSource?.audio ?: audioTrack).equals("Dub", true),
                presenceInfo = playbackInfo,
                onPresence = reportPresence,
                onRollback = { failed, restored ->
                    scope.launch {
                        if (failed != currentUrl.value) return@launch
                        privacyLatch.whenAllowed { reportOutcome(failed, false) }
                        failedSourceUrls = failedSourceUrls + failed
                        recovery = recovery.failed(currentAlternatives.value.firstOrNull { it.url == failed }, "rollback")
                        recoveryNotice = null
                        currentAlternatives.value.firstOrNull { it.url == restored }?.let(currentOnSourceSelect.value)
                    }
                },
                onSourceFailure = if (prankActive) { _, _ -> } else { failedUrl, reason -> currentSourceFailure.value(failedUrl, reason) },
            )
        }
    }
    // The parent keeps the original server list, so carry an explicit language across the URL change.
    var requestedAudio by remember(engine) { mutableStateOf<Pair<String, AudioLanguage>?>(null) }
    var appliedRetry by remember(engine) { mutableIntStateOf(retryGeneration) }
    LaunchedEffect(engine, playbackUrl, headers, retryGeneration) {
        val player = engine ?: return@LaunchedEffect
        val targetUrl = playbackUrl ?: return@LaunchedEffect
        val requested = requestedAudio?.takeIf { it.first == targetUrl }?.second
        requestedAudio = null
        val retry = retryGeneration != appliedRetry
        appliedRetry = retryGeneration
        if (targetUrl == player.currentUrl && !retry) return@LaunchedEffect
        if (player.workerFailed) {
            engineRevision++
            return@LaunchedEffect
        }
        player.switchSource(
            url = targetUrl,
            allowRollback = !retry && player.currentUrl !in failedSourceUrls,
            retry = retry,
            headers = if (prankActive) emptyMap() else headers,
            subtitles = if (prankActive) emptyList() else selectedSource?.subtitles.orEmpty(),
            trackLanguages = if (prankActive) emptyList() else selectedSource?.trackLanguages.orEmpty(),
            audioLanguage = when {
                prankActive -> null
                requested != null -> requested
                player.currentUrl in failedSourceUrls -> series.audioLanguage ?: selectedSource?.playbackAudioLanguage
                else -> selectedSource?.playbackAudioLanguage
            },
            audioIsDub = if (prankActive) false else (selectedSource?.audio ?: audioTrack).equals("Dub", true),
            label = if (prankActive) null else selectedSource?.let { source ->
                listOf(source.provider, source.server).filter(String::isNotBlank).joinToString(" · ")
            },
        )
    }
    LaunchedEffect(engine, settings.subtitleAppearance) {
        engine?.applySubtitleAppearance(settings.subtitleAppearance)
    }
    LaunchedEffect(engine, settings.subtitlesByDefault, settings.subtitleLanguage, prankActive) {
        if (!prankActive) engine?.applyDefaultSubtitles()
    }
    LaunchedEffect(engine) {
        if (engine != null) {
            // A hidden main window may not deliver frames during a PiP episode change.
            if (!isPipMode) withFrameNanos { }
            engine.start()
        }
    }
    LaunchedEffect(engine, prankActive) {
        if (!prankActive) return@LaunchedEffect
        HolidaySchedule.setPrankActive(true)
        val started = System.nanoTime()
        try {
            while (true) {
                delay(200)
                val player = engine ?: break
                if (player.hasEnded || player.error != null) break
                if (player.isLoading && !player.frames.hasFrame &&
                    (System.nanoTime() - started) / 1_000_000L > 20_000L) break
            }
        } finally {
            prankActive = false
            HolidaySchedule.setPrankActive(false)
        }
    }
    DisposableEffect(prankActive) {
        HolidaySchedule.setPrankActive(prankActive)
        onDispose { if (prankActive) HolidaySchedule.setPrankActive(false) }
    }
    LaunchedEffect(prankActive) {
        if (prankActive) onClosePip()
    }
    LaunchedEffect(engine, playbackInfo) {
        engine?.setPresenceInfo(playbackInfo)
    }
    DisposableEffect(engine) {
        onDispose { engine?.close() }
    }

    // Keep one detached still while the resolver replaces the stream. The old player
    // and its decoder buffers can be disposed immediately, including on a PiP switch.
    var handoff by remember(detail?.id) { mutableStateOf<EpisodeHandoff?>(null) }
    val isTransitioningEpisode = handoff != null
    val remote = playbackUrl?.let { it.startsWith("https://", true) || it.startsWith("http://", true) } == true
    var openPanel by remember { mutableStateOf<String?>(null) }
    val audioPanelOpen = openPanel == "audio"
    val inspectAllowed = !isPrivatePlayback && !prankActive && !settings.offlineMode &&
        settings.proxyMode == "direct" && !isTransitioningEpisode && detail?.isAdult != true && remote
    val alternateLanguages = remember(engine, searchKey, inspectAllowed, settings.preferredResolution) {
        mutableStateMapOf<String, List<AudioLanguage>>()
    }
    var inspectingAudio by remember { mutableStateOf(false) }
    LaunchedEffect(
        audioPanelOpen, searchKey, playbackUrl, playableAlternatives, inspectAllowed, settings.preferredResolution, engine,
    ) {
        if (!audioPanelOpen || !inspectAllowed) return@LaunchedEffect
        val candidates = playableAlternatives.asSequence()
            .filter { it.url != playbackUrl && it.audio.equals("Dub", true) && PlaybackProbe.eligible(it) }
            .distinctBy { it.provider to it.server }.take(2)
            .filterNot { it.url in alternateLanguages }.toList()
        if (candidates.isEmpty()) return@LaunchedEffect
        val cap = settings.preferredResolution.removeSuffix("p").toIntOrNull() ?: Int.MAX_VALUE
        inspectingAudio = true
        try {
            kotlinx.coroutines.coroutineScope {
                candidates.forEach { candidate ->
                    launch {
                        val languages = PlaybackProbe.audioLanguages(candidate, cap) ?: return@launch
                        alternateLanguages[candidate.url] = languages
                    }
                }
            }
        } finally {
            inspectingAudio = false
        }
    }
    val languageSnapshot = alternateLanguages.toMap()
    val audioChoices = remember(engine?.audioTracks, playableAlternatives, url, engine?.currentLoadedUrl, audioTrack, languageSnapshot) {
        buildAudioChoices(engine?.audioTracks.orEmpty(), playableAlternatives, engine?.currentLoadedUrl ?: url, audioTrack, languageSnapshot)
    }
    val changeEpisode by rememberUpdatedState(onEpisodeChange)
    val requestEpisodeChange: (Double) -> Unit = { target ->
        if (handoff == null && target != episode) {
            val still = if (isPrivatePlayback || prankActive || settings.performanceMode || !settings.visualEffectsEnabled) null
                else engine?.videoFrame
            handoff = EpisodeHandoff(target, still)
            changeEpisode(target)
        }
    }
    val transition = handoff
    val reveal = remember(transition) { Animatable(0f) }
    val revealSpec = appTween<Float>(180)
    val incoming = transition?.status(
        episode, ready = engine != null && !engine.isLoading && engine.frames.hasFrame,
        failed = (audioError != null && engine == null) || engine?.error != null || prankActive,
    )
    LaunchedEffect(transition, incoming, isPipMode, isPrivatePlayback) {
        when (incoming) {
            null -> return@LaunchedEffect
            EpisodeStatus.WAITING -> delay(12_000)
            EpisodeStatus.FAILED -> Unit
            EpisodeStatus.READY -> if (transition?.still != null && !isPipMode && !isPrivatePlayback) {
                reveal.animateTo(1f, revealSpec)
            }
        }
        handoff = null
    }

    // Only standalone previews simulate playback. Resolving an episode must not
    // advance the timeline, fire skip actions or report made-up progress.
    val previewRoute = engine == null && detail == null
    var simulatedPlaying by remember(title, episode) { mutableStateOf(true) }
    var simulatedPosition by remember(title, episode) { mutableStateOf(0.0) }
    LaunchedEffect(previewRoute, simulatedPlaying, title, episode, fallbackDurationSeconds) {
        if (!previewRoute) return@LaunchedEffect
        while (simulatedPlaying) {
            delay(1_000L)
            simulatedPosition = (simulatedPosition + 1.0).coerceAtMost(fallbackDurationSeconds)
            if (simulatedPosition >= fallbackDurationSeconds) simulatedPlaying = false
        }
    }

    val positionSeconds = engine?.positionSeconds ?: simulatedPosition
    val durationSeconds = engine?.durationSeconds?.takeIf { it > 0.0 } ?: fallbackDurationSeconds
    val playingNowInWindow = { engine?.isPlaying ?: (previewRoute && simulatedPlaying) }
    val isPlaying = playingNowInWindow()
    LaunchedEffect(engine, playbackUrl, retryGeneration, isPrivatePlayback) {
        if (!remote || isPrivatePlayback || prankActive || engine == null) return@LaunchedEffect
        // A successful connection can still return a broken media stream. Confirm that
        // playback actually advances before crediting this server.
        var last: Double? = null
        while (!engine.hasEnded && engine.error == null) {
            delay(1_000L)
            if (engine.currentLoadedUrl != playbackUrl || !engine.isPlaying || engine.pausedForCache) continue
            val position = engine.positionSeconds
            if (last != null && position - last in 0.05..5.0 && engine.frames.hasFrame) {
                privacyLatch.whenAllowed { reportOutcome(playbackUrl, true) }
                break
            }
            last = position
        }
    }
    // A first frame ends speculative lookup. Keep it alive if the open Audio panel
    // still needs a second dub server. Manual search and navigation supersede it.
    val opening = remote && engine != null && engine.isPlaying && !engine.hasEnded && engine.error == null &&
        (engine.isLoading || engine.currentLoadedUrl != playbackUrl || !engine.frames.hasFrame)
    val needAudioBackup = audioPanelOpen && audioTrack.equals("Dub", true) && inspectAllowed &&
        playableAlternatives.none { it.url != playbackUrl && it.audio.equals("Dub", true) }
    var findingBackup by remember(engine, searchKey, playbackUrl) { mutableStateOf(false) }
    val prepareBackup = (opening || needAudioBackup) && canFindMore && !isPrivatePlayback && !prankActive && !settings.offlineMode &&
        !isTransitioningEpisode && detail?.isAdult != true && searchGeneration == 0 && remaining != 0
    val latestAudio = rememberUpdatedState(audioTrack)
    fun hasBackup(source: String) =
        playbackBackups(currentAlternatives.value, source, latestAudio.value, failedSourceUrls).isNotEmpty()
    LaunchedEffect(engine, playbackUrl, retryGeneration, searchKey, prepareBackup) {
        val source = playbackUrl ?: return@LaunchedEffect
        if (!prepareBackup || hasBackup(source)) return@LaunchedEffect
        findingBackup = true
        try {
            if (!needAudioBackup) delay(3_000)
            if (source != currentUrl.value || hasBackup(source) || searchGeneration != 0) return@LaunchedEffect
            val (found, _, _) = latestFindMore.value(true) { _, _ -> }
            if (source == currentUrl.value && searchGeneration == 0 && source !in failedSourceUrls &&
                playbackBackups(found, source, latestAudio.value, failedSourceUrls).isNotEmpty()
            ) {
                latestMoreSources.value(found, null)
            }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            me.enivzoy.anilife.app.data.ServerLog.warn("Backup lookup unavailable reason=${failure.javaClass.simpleName}")
        } finally {
            findingBackup = false
        }
    }

    // Keep the probe result when a backup becomes the active source.
    val verified = remember(engine, retryGeneration, searchKey, isPrivatePlayback, settings.proxyMode, settings.offlineMode) {
        RecentPlaybackProbes()
    }
    val reportBackup by rememberUpdatedState(onBackupResponse)
    val probeAllowed = opening && !isPrivatePlayback && !prankActive && !settings.offlineMode &&
        settings.proxyMode == "direct" && onBackupResponse != null && !isTransitioningEpisode
    val candidates = remember(probeAllowed, playbackUrl, alternatives, audioTrack, failedSourceUrls) {
        if (!probeAllowed) emptyList() else {
            playbackBackups(alternatives, playbackUrl, audioTrack, failedSourceUrls)
                .filter(PlaybackProbe::eligible).distinctBy { it.provider to it.server }.take(2)
        }
    }
    LaunchedEffect(engine, playbackUrl, verified, candidates, settings.preferredResolution) {
        if (candidates.isEmpty()) return@LaunchedEffect
        // Never block the first open or probe an already playing URL.
        delay(1_000)
        val cap = settings.preferredResolution.removeSuffix("p").toIntOrNull() ?: Int.MAX_VALUE
        candidates.filterNot { it.url in verified }.forEach { candidate ->
            launch {
                val millis = PlaybackProbe.measure(candidate, cap) ?: return@launch
                if (currentUrl.value != playbackUrl || candidate.url in failedSourceUrls) return@launch
                privacyLatch.whenAllowed {
                    verified += candidate.url
                    reportBackup?.invoke(candidate, millis)
                }
            }
        }
    }
    var health by remember(engine, playbackUrl, retryGeneration) { mutableStateOf(StreamHealth.OK) }
    val autoQuality = settings.autoQualityOnSlowConnections && settings.preferredResolution == "auto"
    LaunchedEffect(engine, playbackUrl, verified, isTransitioningEpisode, autoQuality) {
        val player = engine ?: return@LaunchedEffect
        val source = playbackUrl ?: return@LaunchedEffect
        if (prankActive || !remote || isTransitioningEpisode) return@LaunchedEffect
        val watchdog = StreamWatchdog()
        while (player.currentUrl == source && player.error == null && !player.hasEnded) {
            val previousHealth = health
            val now = System.nanoTime() / 1_000_000
            val waitingForFirstFrame = player.isLoading || player.currentLoadedUrl != source || !player.frames.hasFrame
            val backups = if (waitingForFirstFrame) {
                playbackBackups(currentAlternatives.value, source, latestAudio.value, failedSourceUrls)
            } else emptyList()
            health = watchdog.check(now, player.positionSeconds, player.isPlaying,
                startupBackupReady = backups.isNotEmpty(),
                verifiedBackup = backups.any { it.url in verified },
                fileLoaded = player.currentLoadedUrl == source,
                openingDub = waitingForFirstFrame && latestAudio.value.equals("Dub", true),
                // A responsive backup can still take >8s for mpv to demux and render its first frame.
                receivingMedia = player.receivingMedia || (waitingForFirstFrame && source in verified),
            )
            if (!waitingForFirstFrame) {
                when (watchdog.recovery(now)) {
                    StreamRecovery.SEEK_IN_PLACE -> withContext(Dispatchers.IO) { player.recoverBuffer(source) }
                    StreamRecovery.LOWER_QUALITY -> if (autoQuality && selectedSource != null) {
                        val replacement = slowerConnectionSource(
                            selectedSource, currentAlternatives.value, failedSourceUrls, player.currentAudioLanguage,
                        )
                        if (replacement != null) {
                            recovery = recovery.failed(selectedSource, "quality")
                            recoveryNotice = null
                            currentOnSourceSelect.value(replacement)
                        }
                    }
                    null -> Unit
                }
            }
            if (health == StreamHealth.STALLED && previousHealth != StreamHealth.STALLED) {
                currentSourceFailure.value(source, "stream stalled")
            } else if (previousHealth == StreamHealth.STALLED && health == StreamHealth.OK) {
                // A slow server may start moving while the fallback lookup is in flight.
                if (pendingFailure != null) cancelSearch()
                failedSourceUrls = failedSourceUrls - source
            }
            delay(1_000)
        }
    }
    val buffering = engine?.pausedForCache == true || health != StreamHealth.OK
    val onlinePlayback = remote && !prankActive && engine != null && engine.error == null &&
        !engine.hasEnded && !isTransitioningEpisode && (isPlaying || engine.pausedForCache)
    val playbackLimit = if (onlinePlayback) settings.streamingDownloadMiB else 0
    LaunchedEffect(playbackLimit) { me.enivzoy.anilife.app.data.streamingBandwidth.setLimit(playbackLimit) }
    DisposableEffect(Unit) { onDispose { me.enivzoy.anilife.app.data.streamingBandwidth.setLimit(0) } }
    val reportBuffering by rememberUpdatedState(onStreamingBuffering)
    val waitingForStream = remote && buffering && !prankActive && engine != null && engine.error == null &&
        !engine.hasEnded && !isTransitioningEpisode && (engine.isPlaying || engine.pausedForCache)
    LaunchedEffect(waitingForStream) { reportBuffering(waitingForStream) }
    DisposableEffect(Unit) { onDispose { reportBuffering(false) } }

    val offsetKey = remember(seriesId, selectedSource, remote, prankActive) {
        if (prankActive) null else subtitleOffsetKey(seriesId, selectedSource, remote)
    }
    LaunchedEffect(engine, engine?.isLoading, offsetKey, settings.rememberSeriesPlayback) {
        if (engine != null && !engine.isLoading && engine.error == null && !prankActive) {
            engine.shiftSubtitles(settings.subtitleOffset(offsetKey))
        }
    }
    fun setSubtitleOffset(value: Double) {
        if (engine == null || !value.isFinite() || prankActive) return
        val offset = value.coerceIn(-600.0, 600.0)
        engine.shiftSubtitles(offset)
        if (offsetKey != null && settings.rememberSeriesPlayback) privacyLatch.whenAllowed {
            onSettingsChange { it.withSubtitleOffset(offsetKey, offset) }
        }
    }
    val previews = remember(engine, playbackUrl, headers, isPrivatePlayback, settings.performanceMode, settings.proxyMode) {
        if (engine == null || playbackUrl == null || prankActive || isPrivatePlayback || settings.performanceMode) null
        else TimelinePreview(playbackUrl, canProbeTimeline(playbackUrl, headers, settings.proxyMode == "direct"), headers)
    }
    val frameReady = engine != null && !engine.isLoading && engine.error == null &&
        engine.frames.hasFrame && engine.currentLoadedUrl == playbackUrl && !prankActive
    LaunchedEffect(engine, frameReady) {
        if (frameReady) onFirstFrame()
    }
    LaunchedEffect(engine, playbackUrl, frameReady, recovery, isPlaying, buffering) {
        if (engine == null || !frameReady || !remote || recovery.failures.isEmpty() ||
            recovery.playing != null || !isPlaying || buffering) return@LaunchedEffect
        var previous = engine.positionSeconds
        while (engine.error == null && !engine.hasEnded && engine.currentLoadedUrl == playbackUrl) {
            delay(750)
            val current = engine.positionSeconds
            if (current - previous in 0.05..5.0 && engine.isPlaying && !engine.pausedForCache &&
                engine.currentLoadedUrl == playbackUrl && currentUrl.value == playbackUrl && engine.error == null) {
                recovery = recovery.confirmed(currentAlternatives.value.firstOrNull { it.url == playbackUrl })
                recoveryNotice = recovery.message
                break
            }
            previous = current
        }
    }
    val previewReady = frameReady && !buffering && !isPipMode && !isTransitioningEpisode
    LaunchedEffect(previews, previewReady, isPlaying) {
        if (!previewReady || previews == null || !isPlaying) return@LaunchedEffect
        withContext(Dispatchers.Default) {
            while (!engine.hasEnded) {
                previews.sample(engine.positionSeconds.toInt(), engine.frames)
                delay(2_500)
            }
        }
    }
    LaunchedEffect(isPlaying) {
        if (isPlaying) WakeLock.acquire() else WakeLock.release()
    }
    DisposableEffect(Unit) {
        onDispose { WakeLock.release() }
    }

    // The simulated timeline (no stream yet) still drives presence; a real engine reports itself.
    LaunchedEffect(previewRoute, playbackInfo, simulatedPlaying, simulatedPosition, fallbackDurationSeconds) {
        if (!previewRoute) return@LaunchedEffect
        reportPresence(
            Presence(
                animeId = playbackInfo.animeId,
                title = playbackInfo.title,
                episode = playbackInfo.episode,
                episodeTitle = playbackInfo.episodeTitle,
                total = playbackInfo.total,
                cover = playbackInfo.cover,
                position = simulatedPosition,
                duration = fallbackDurationSeconds,
                paused = !simulatedPlaying,
            ),
        )
    }
    val simulatedWasActive = rememberUpdatedState(previewRoute)
    DisposableEffect(simulatedWasActive) {
        onDispose { if (simulatedWasActive.value) reportPresence(null) }
    }
    var accumulatedSeekSeconds by remember { mutableStateOf(0.0) }
    var undoSeek by remember(engine, playbackUrl, episode) { mutableStateOf<SeekUndo?>(null) }
    LaunchedEffect(undoSeek) {
        if (undoSeek != null) {
            delay(5_000L)
            undoSeek = null
        }
    }
    var seekJob by remember { mutableStateOf<Job?>(null) }
    fun requestSeek(delta: Double) {
        if (handoff != null || (engine == null && !previewRoute) || !delta.isFinite() || delta == 0.0) return
        accumulatedSeekSeconds += delta
        seekJob?.cancel()
        seekJob = scope.launch {
            delay(150)
            if (handoff != null) return@launch
            val amount = accumulatedSeekSeconds
            accumulatedSeekSeconds = 0.0
            val player = engine
            if (player != null) {
                undoSeek = undoForSeek(player.positionSeconds, player.positionSeconds + amount)
                player.seekRelative(amount)
            }
            else simulatedPosition = (simulatedPosition + amount).coerceIn(0.0, fallbackDurationSeconds)
        }
    }
    LaunchedEffect(engine, episode) {
        seekJob?.cancel()
        seekJob = null
        accumulatedSeekSeconds = 0.0
    }
    DisposableEffect(Unit) {
        onDispose { seekJob?.cancel() }
    }

    val animeCard = remember(detail, title, showTitle) {
        detail?.let { d ->
            AnimeCard(
                id = d.id,
                title = d.title.ifBlank { showTitle.ifBlank { title } },
                titleRomaji = d.titleRomaji,
                titleEnglish = d.titleEnglish,
                titleNative = d.titleNative,
                malId = d.malId,
                cover = d.cover,
                color = d.color,
                banner = d.banner,
                format = d.format,
                status = d.status,
                episodes = d.episodes,
                score = d.score,
                year = d.year,
                season = d.season,
                genres = d.genres,
                nextAiring = d.nextAiring,
                isAdult = d.isAdult,
            )
        }
    }
    if (engine != null && animeCard != null && episode != null && !isPrivatePlayback && !prankActive) {
        // The disposing effect must read the outgoing engine, never the next episode's zero position.
        fun saveProgress() {
            if (engine.isLoading || engine.error != null || engine.positionSeconds <= 0.0) return
            privacyLatch.whenAllowed { continueStore.upsert(animeCard, episode, engine.positionSeconds, engine.durationSeconds) }
        }
        LaunchedEffect(engine, episode, animeCard, continueStore) {
            while (true) {
                delay(10_000L)
                saveProgress()
            }
        }
        DisposableEffect(engine, episode, animeCard, continueStore) {
            onDispose { saveProgress() }
        }
    }

    val episodeLine = remember(episode, episodeTitle) {
        episode?.let { number ->
            val label = formatEpisodeNumber(number)
            episodeTitle?.takeIf(String::isNotBlank)?.let { "Episode $label: $it" } ?: "Episode $label"
        }
    }
    var controlsVisible by remember(detail?.id ?: showTitle) { mutableStateOf(true) }
    var scrubbing by remember(playbackUrl, episode) { mutableStateOf(false) }
    var pointerActivity by remember(title, episode) { mutableIntStateOf(0) }
    var isCapturingScreenshot by remember { mutableStateOf(false) }
    var screenshotNotice by remember { mutableStateOf<String?>(null) }
    val screenshotScope = rememberCoroutineScope()
    LaunchedEffect(screenshotNotice) {
        if (screenshotNotice == null) return@LaunchedEffect
        delay(4000)
        screenshotNotice = null
    }

    val skipReady = engine != null && !engine.isLoading && engine.error == null && !isTransitioningEpisode
    val activeSkip = remember(skipReady, skipTimes, positionSeconds, durationSeconds) {
        if (skipReady) activeSkipWindow(skipTimes, positionSeconds, durationSeconds) else null
    }
    val activeSkipKey = activeSkip?.let { "${it.kind}-${it.window.start}-${it.window.end}" }
    var handledSkipKeys by remember(title, episode, url) { mutableStateOf(emptySet<String>()) }
    var autoSkipCountdown by remember(title, episode, url) { mutableStateOf<Int?>(null) }
    var skipPopupSince by remember(title, episode, url) { mutableStateOf<Double?>(null) }
    LaunchedEffect(activeSkipKey) {
        if (activeSkipKey != null) skipPopupSince = positionSeconds
    }
    LaunchedEffect(engine, activeSkip, settings.autoSkipIntro, settings.autoSkipOutro, activeSkipKey, prankActive) {
        if (prankActive) return@LaunchedEffect
        val active = activeSkip ?: return@LaunchedEffect
        val autoEnabled = if (active.kind == "outro") settings.autoSkipOutro else settings.autoSkipIntro
        if (!autoEnabled || activeSkipKey in handledSkipKeys) return@LaunchedEffect
        try {
            for (remaining in 3 downTo 1) {
                autoSkipCountdown = remaining
                kotlinx.coroutines.delay(1000)
            }
            autoSkipCountdown = null
            if (activeSkipKey != null) handledSkipKeys = handledSkipKeys + activeSkipKey
            val target = skipTarget(active, durationSeconds)
            engine?.seekTo(target)
        } finally {
            autoSkipCountdown = null
        }
    }
    val autoSkipEnabled = activeSkip?.let { window ->
        if (window.kind == "outro") settings.autoSkipOutro else settings.autoSkipIntro
    } ?: false
    val skipOverlayVisible = !prankActive && activeSkip != null && activeSkipKey !in handledSkipKeys &&
        (settings.showSkipButton || autoSkipEnabled) &&
        (controlsVisible || (skipPopupSince != null && positionSeconds - skipPopupSince!! <= 10.0) || autoSkipCountdown != null)
    // The title contains the provider name and changes on a same-episode fallback.
    var playbackSpeed by remember(detail?.id ?: showTitle, episode) { mutableFloatStateOf(series.speed) }
    val hold = remember(engine, episode, isPipMode, windowKeys) { SpeedHold() }
    fun changeSpeed(value: Float) {
        playbackSpeed = value.coerceIn(0.25f, 3f)
        rememberChoice { it.copy(speed = playbackSpeed) }
    }
    val episodeRows = remember(orderedEpisodes, episodeTitles, episodeThumbnails) {
        orderedEpisodes.map { AnimeEpisode(it, episodeTitles[it], episodeThumbnails[it]) }
    }

    var upNextDismissed by remember(detail?.id, episode) { mutableStateOf(false) }
    val sleep = rememberPlayerSleepTimer(engine) { upNextDismissed = true }
    var timerEpisode by remember(detail?.id) { mutableStateOf(episode) }
    LaunchedEffect(episode) {
        if (episode != null && timerEpisode != episode) {
            if (timerEpisode != null) sleep.episodeChanged()
            timerEpisode = episode
        }
    }
    var showStats by remember { mutableStateOf(false) }
    val allowAutoplay = !sleep.expired && !sleep.stopAfterCurrent &&
        canAutoplayEpisode(settings.autoplayNextEpisode, upNextDismissed, prankActive)
    LaunchedEffect(engine, engine?.hasEnded, allowAutoplay, next) {
        if (engine?.hasEnded == true && allowAutoplay) next?.let(requestEpisodeChange)
    }

    val smartDownloader by rememberUpdatedState(onSmartDownload)
    val smartDeleter by rememberUpdatedState(onSmartDelete)
    var smartTriggered by remember(title, episode, url) { mutableStateOf(false) }
    LaunchedEffect(engine, settings.expSmartDownloads, episode, next, prankActive) {
        if (prankActive || !settings.expSmartDownloads) return@LaunchedEffect
        val nextEpisode = next ?: return@LaunchedEffect
        while (!smartTriggered) {
            delay(1_000L)
            val player = engine ?: return@LaunchedEffect
            if (player.hasEnded) return@LaunchedEffect
            val duration = player.durationSeconds
            if (smartDownloadDue(player.positionSeconds, duration)) {
                smartTriggered = true
                smartDownloader(nextEpisode)
            }
        }
    }
    val smartVisitor by rememberUpdatedState(onSmartVisit)
    val smartClearer by rememberUpdatedState(onSmartClear)
    // counting visited episodes, not episode numbers, keeps the rule identical for seasonal splits.
    val smartHistory = remember(detail?.id) { mutableStateListOf<Double>() }
    LaunchedEffect(settings.expSmartDownloads, settings.expSmartDownloadsStartAfter, episode, detail?.id) {
        val current = episode ?: return@LaunchedEffect
        if (!settings.expSmartDownloads) {
            smartHistory.clear()
            smartClearer?.invoke()
            return@LaunchedEffect
        }
        val visitor = smartVisitor
        val dropped = if (visitor != null) {
            visitor(current, settings.expSmartDownloadsStartAfter)
        } else {
            if (smartHistory.lastOrNull() == current) return@LaunchedEffect
            smartHistory += current
            val localDropped = droppableSmartEpisodes(smartHistory, settings.expSmartDownloadsStartAfter)
            if (localDropped.isNotEmpty()) smartHistory.removeAll(localDropped)
            localDropped
        }
        if (dropped.isNotEmpty()) {
            dropped.forEach(smartDeleter)
        }
    }

    // The next episode is offered in the file's last half-minute, with a countdown that plays it
    // unless the viewer stays. Counted in played time, so a pause holds the count.
    val preloadDue = !sleep.stopAfterCurrent && onPreloadNext != null && next != null && remote && !isPrivatePlayback && !scrubbing &&
        !prankActive && !isTransitioningEpisode && !upNextDismissed && isPlaying && !buffering &&
        engine?.currentLoadedUrl == playbackUrl && engine?.error == null &&
        shouldPreloadNext(settings, positionSeconds, durationSeconds)
    androidx.compose.runtime.key(detail?.id, episode, audioTrack) {
        NextEpisodePreloadEffect(preloadDue, next, playbackUrl, onPreloadNext)
    }
    val upNextDue = allowAutoplay && undoSeek == null && !isTransitioningEpisode && engine != null && !engine.hasEnded &&
        next != null && nextEpisodeDue(positionSeconds, durationSeconds, skipTimes?.outro)
    var upNextCountdown by remember(title, episode, url) { mutableStateOf<Int?>(null) }
    val playingNow = rememberUpdatedState(isPlaying && !scrubbing && !buffering && engine?.error == null && engine?.isLoading != true)
    LaunchedEffect(upNextDue, engine, episode, playbackUrl, next, settings.autoplayCountdownSeconds) {
        if (!upNextDue) {
            upNextCountdown = null
            return@LaunchedEffect
        }
        var remaining = settings.autoplayCountdownSeconds.coerceIn(1, 30)
        while (remaining > 0) {
            upNextCountdown = remaining
            if (!playingNow.value) {
                kotlinx.coroutines.delay(250)
                continue
            }
            delay(1_000)
            if (playingNow.value) remaining--
        }
        upNextCountdown = null
        if (!upNextDismissed) next?.let(requestEpisodeChange)
    }

    LaunchedEffect(engine, engine?.hasEnded, animeCard?.malId, episode, isPrivatePlayback, prankActive) {
        if (prankActive) return@LaunchedEffect
        if (!isPrivatePlayback && engine?.hasEnded == true) {
            val malId = animeCard?.malId ?: return@LaunchedEffect
            val watched = episode?.toInt() ?: return@LaunchedEffect
            privacyLatch.whenAllowedSuspending { runCatching { MyAnimeListSync.syncCompletedEpisode(malId, watched) } }
        }
    }
    // AniList progress is submitted once the configured share of the episode has been watched
    // (settings.aniListSubmitPercent, default 80%); a finished episode always submits as well.
    var aniListSubmitted by remember(animeCard?.id, episode) { mutableStateOf(false) }
    LaunchedEffect(engine, settings.aniListSubmitPercent, animeCard?.id, episode, isPrivatePlayback, prankActive) {
        if (prankActive || isPrivatePlayback) return@LaunchedEffect
        val player = engine ?: return@LaunchedEffect
        val anime = animeCard ?: return@LaunchedEffect
        val watched = episode ?: return@LaunchedEffect
        if (settings.aniListSubmitPercent >= 100) return@LaunchedEffect
        while (!aniListSubmitted) {
            kotlinx.coroutines.delay(1000)
            if (privacyLatch.isPrivate) return@LaunchedEffect
            val duration = player.durationSeconds
            if (duration > 0.0 && player.positionSeconds / duration * 100.0 >= settings.aniListSubmitPercent) {
                aniListSubmitted = true
                privacyLatch.whenAllowedSuspending {
                    AniListSync.syncCompletedEpisode(anime, watched)
                    anime.malId?.let { malId ->
                        runCatching { MyAnimeListSync.syncCompletedEpisode(malId, watched.toInt()) }
                    }
                }
            }
        }
    }
    LaunchedEffect(engine, engine?.hasEnded, animeCard?.id, episode, isPrivatePlayback, prankActive) {
        if (prankActive) return@LaunchedEffect
        if (!isPrivatePlayback && engine?.hasEnded == true && !aniListSubmitted) {
            val anime = animeCard ?: return@LaunchedEffect
            val watched = episode ?: return@LaunchedEffect
            aniListSubmitted = true
            privacyLatch.whenAllowedSuspending { AniListSync.syncCompletedEpisode(anime, watched) }
        }
    }

    LaunchedEffect(engine, settings.volume, engine?.isLoading) {
        if (engine?.isLoading == false) engine.setVolume(settings.volume)
    }
    LaunchedEffect(engine, settings.contentScale, engine?.isLoading) {
        if (engine?.isLoading == false) engine.setContentScale(settings.contentScale)
    }

    val actionButtons = remember(settings.playerButtonOrder, settings.playerHiddenButtons) {
        playerButtons(settings.playerButtonOrder, settings.playerHiddenButtons)
    }
    LaunchedEffect(pointerActivity, isPlaying, openPanel, scrubbing, episode, settings.playerControlsTimeoutSeconds) {
        if (openPanel != null || scrubbing) return@LaunchedEffect
        delay(settings.playerControlsTimeoutSeconds.coerceIn(1, 10) * 1_000L)
        if (!isPlaying) return@LaunchedEffect
        controlsVisible = false
    }

    var pausedLongEnough by remember(title, episode, url) { mutableStateOf(false) }
    LaunchedEffect(isPlaying) {
        pausedLongEnough = false
        if (isPlaying) return@LaunchedEffect
        delay(PAUSE_DETAILS_DELAY_MS)
        pausedLongEnough = true
    }

    val bindingsState = rememberUpdatedState(settings.keyBindings)
    val feedback = remember(engine, episode, isPipMode) { PlayerFeedbackState() }
    val reportShortcut: (PlayerAction) -> Unit = { action ->
        feedback.report(action, accumulatedSeekSeconds)
    }
    val feedbackText: @Composable () -> String? = {
        val shown = feedback.visible()
        if (hold.held) "2×" else shown?.label(playingNowInWindow(), engine?.isMuted == true, settings.volume,
            playbackSpeed, engine?.subtitleDelaySeconds ?: 0.0, isFullscreen, isPipMode)
    }
    val shortcutState = rememberUpdatedState(
        PlayerShortcuts(
            onTogglePause = {
                if (engine != null) engine.togglePause()
                else if (previewRoute) {
                    if (simulatedPosition >= fallbackDurationSeconds) simulatedPosition = 0.0
                    simulatedPlaying = !simulatedPlaying
                }
            },
            onSeekRelative = { delta -> requestSeek(delta) },
            onVolumeChange = { delta ->
                onSettingsChange { current -> current.copy(volume = (current.volume + delta).coerceIn(0, 100)) }
            },
            onToggleMute = {
                if (engine != null) engine.runPlayerAction(PlayerAction.MUTE)
            },
            onToggleFullscreen = onToggleFullscreen,
            onTogglePip = onTogglePip,
            onSpeedChange = { delta ->
                changeSpeed(playbackSpeed + delta)
            },
            onSubtitleDelay = { delta -> engine?.let { setSubtitleOffset(it.subtitleDelaySeconds + delta) } },
            onFrameStep = { direction ->
                if (engine != null) {
                    engine.runPlayerAction(
                        if (direction > 0) PlayerAction.FRAME_STEP_FORWARD else PlayerAction.FRAME_STEP_BACKWARD,
                    )
                } else if (previewRoute) {
                    simulatedPlaying = false
                    simulatedPosition = (simulatedPosition + direction / 24.0).coerceIn(0.0, fallbackDurationSeconds)
                }
            },
            onScreenshot = {
                if (engine == null) {
                    screenshotNotice = "Screenshots need a playing video."
                } else if (!isCapturingScreenshot) {
                    isCapturingScreenshot = true
                    screenshotScope.launch {
                        val raw = runCatching { ScreenshotSaver.temporaryFile() }.getOrNull()
                        if (raw != null) runCatching { java.nio.file.Files.deleteIfExists(raw) }
                        val wasVisible = controlsVisible
                        controlsVisible = false
                        delay(100)
                        val captured = raw != null && withContext(Dispatchers.IO) {
                            engine.screenshotTo(raw) && awaitFile(raw)
                        }
                        isCapturingScreenshot = false
                        controlsVisible = wasVisible
                        var saved: java.nio.file.Path? = null
                        if (raw != null) {
                            if (captured) saved = runCatching { ScreenshotSaver.finish(raw, settings.screenshotResolution) }.getOrNull()
                            if (saved == null) runCatching { java.nio.file.Files.deleteIfExists(raw) }
                        }
                        screenshotNotice = when {
                            saved != null -> "Screenshot saved to ${saved.parent}"
                            captured -> "Could not save the screenshot."
                            else -> "Could not capture the frame."
                        }
                    }
                }
            },
        )
    )

    val handleSpeedHold: (androidx.compose.ui.input.key.KeyEvent, Boolean) -> Boolean = { event, controlFocused ->
        hold.preview(event, controlFocused, bindingsState.value) {
            shortcutState.value.onTogglePause()
            reportShortcut(PlayerAction.PLAY_PAUSE)
            if (!isPipMode) {
                controlsVisible = true
                pointerActivity++
            }
        }
    }
    val videoSurface: @Composable (Modifier) -> Unit = { surfaceModifier ->
        ResetSpeedOnBlur(hold)
        hold.ArmSpaceHold()
        val effectiveSpeed = if (hold.held) 2f else playbackSpeed
        LaunchedEffect(engine, effectiveSpeed, engine?.isLoading) {
            if (engine?.isLoading == false) engine.setSpeed(effectiveSpeed.toDouble())
        }
        val still = transition?.still?.takeUnless { isPrivatePlayback || prankActive || incoming == EpisodeStatus.FAILED }
        if (still != null) Image(still, contentDescription = null, modifier = surfaceModifier, alpha = 0.42f)
        if (engine != null) {
            val surface = if (still == null) surfaceModifier else surfaceModifier.graphicsLayer { alpha = reveal.value }
            VideoCanvas(engine.frames, surface, cinema = settings.cinemaEnabled && !isPipMode && !prankActive)
        }
    }

    if (isPipMode && !prankActive) {
        PipPlayerWindow(
            videoSurface = videoSurface,
            isPlaying = playingNowInWindow,
            onTogglePause = { shortcutState.value.onTogglePause() },
            onSeek = { shortcutState.value.onSeekRelative(it) },
            onClose = onClosePip,
            onReady = onPipReady,
            feedback = feedbackText,
            onPreviewKeyEvent = { event, controlFocused ->
                handleSpeedHold(event, controlFocused) ||
                    handlePlayerShortcut(event, shortcutState.value, bindingsState.value, controlFocused, reportShortcut)
            },
        )
    }

    // Keep the main focus target attached while hidden. Windows can deliver a key
    // as soon as it shows the frame again, before a new focus effect would run.
    Box(
        Modifier.fillMaxSize().background(Color.Black)
            .pointerHoverIcon(if (controlsVisible && !prankActive) PointerIcon.Default else HiddenPlayerCursor)
            .playerInput(
                windowKeys = windowKeys,
                controlsVisible = controlsVisible,
                revealControls = {
                    controlsVisible = true
                    pointerActivity++
                },
            ) { event, controlFocused ->
                if (prankActive) {
                    true
                } else if (handleSpeedHold(event, controlFocused)) {
                    true
                } else if (handlePlayerShortcut(event, shortcutState.value, bindingsState.value, controlFocused, reportShortcut)) {
                    controlsVisible = true
                    pointerActivity += 1
                    true
                } else {
                    false
                }
            }
            // The mouse moving anywhere over the picture brings the chrome back. Desktop reports
            // movement as a Move event, which the pointer block below would otherwise miss.
            .onPointerEvent(PointerEventType.Move) {
                if (!prankActive) {
                    controlsVisible = true
                    pointerActivity += 1
                }
            }
            .pointerInput(title, episode, prankActive) {
            if (prankActive) return@pointerInput
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent(PointerEventPass.Initial)
                    val pressed = event.changes.any { change ->
                        change.pressed != change.previousPressed
                    }
                    if (pressed) {
                        controlsVisible = true
                        pointerActivity += 1
                    }
                }
            }
        },
    ) {
        if (isPipMode && !prankActive) return@Box
        val fullscreen by rememberUpdatedState(onToggleFullscreen)
        val seekFromGesture by rememberUpdatedState<(Double) -> Unit> { seconds ->
            requestSeek(seconds)
            reportShortcut(if (seconds > 0) PlayerAction.SEEK_FORWARD_10 else PlayerAction.SEEK_BACKWARD_10)
        }
        videoSurface(Modifier.fillMaxSize().pointerInput(engine, prankActive, openPanel) {
            if (prankActive || openPanel != null) return@pointerInput
            detectTapGestures(onDoubleTap = { position ->
                when (playerDoubleClick(position.x / size.width.coerceAtLeast(1))) {
                    PlayerDoubleClick.REWIND -> seekFromGesture(-10.0)
                    PlayerDoubleClick.FORWARD -> seekFromGesture(10.0)
                    PlayerDoubleClick.FULLSCREEN -> fullscreen()
                }
            })
        })
        var localPlaybackNotice by remember(playbackNotice) { mutableStateOf(playbackNotice) }
        LaunchedEffect(playbackNotice) {
            if (playbackNotice != null) {
                delay(6_000L)
                localPlaybackNotice = null
            }
        }
        val connection = when {
            pendingFailure != null -> uiText(UiText.PLAYER_SEARCHING)
            engine?.error != null -> null
            health == StreamHealth.STALLED -> uiText(UiText.PLAYER_STALLED)
            engine?.isLoading == true && remote -> uiText(
                if (failedSourceUrls.isEmpty()) UiText.PLAYER_CONNECTING else UiText.PLAYER_SWITCHING,
            )
            buffering || engine?.isLoading == true -> uiText(UiText.PLAYER_BUFFERING)
            else -> null
        }
        val notice = screenshotNotice
            ?: connection
            ?: engine?.switchError
            ?: engine?.error
            ?: audioError?.takeIf { engine == null }
            ?: providerStatus
            ?: recoveryNotice?.takeUnless { isPipMode }
            ?: localPlaybackNotice
        if (notice != null && !prankActive) {
            Text(
                notice,
                Modifier.align(Alignment.BottomCenter)
                    .padding(bottom = if (controlsVisible) 226.dp else 56.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.Black.copy(alpha = 0.62f))
                    .padding(horizontal = 12.dp, vertical = 7.dp),
                color = Color.White.copy(alpha = 0.82f),
                fontSize = 12.sp,
                lineHeight = 14.sp,
                fontWeight = FontWeight.Medium,
            )
        }

        if (!prankActive && engine != null && settings.pauseDetails && !isPlaying && pausedLongEnough) {
            PlayerPauseDetails(
                title = showTitle,
                episodeTitle = episodeTitle,
                provider = selectedSource?.provider,
                description = detail?.description?.takeIf { it.isNotBlank() },
                modifier = Modifier.fillMaxSize(),
            )
        }

        val shownSkip = if (skipOverlayVisible) activeSkip else null
        if (shownSkip != null) {
            val skip = shownSkip
            Box(Modifier.align(Alignment.BottomEnd).padding(end = 36.dp, bottom = 148.dp)) {
                PlayerSkipAction(
                    label = if (autoSkipCountdown != null) "${skip.label} ($autoSkipCountdown)" else skip.label,
                    onClick = {
                        if (activeSkipKey != null) handledSkipKeys = handledSkipKeys + activeSkipKey
                        autoSkipCountdown = null
                        val target = skipTarget(skip, durationSeconds)
                        engine?.seekTo(target)
                    },
                )
            }
        }

        if (upNextDue && !prankActive) {
            val nextNumber = next
            Box(Modifier.align(Alignment.BottomEnd).padding(end = 36.dp, bottom = 148.dp)) {
                PlayerUpNextCard(
                    label = nextNumber?.let { "Episode ${formatEpisodeNumber(it)}" } ?: "Next episode",
                    countdown = upNextCountdown,
                    onPlay = { nextNumber?.let(requestEpisodeChange) },
                    onStay = { upNextDismissed = true },
                )
            }
        }

        AnimatedVisibility(
            visible = controlsVisible && !isCapturingScreenshot && !prankActive,
            modifier = Modifier.fillMaxSize(),
            enter = fadeIn(appTween(180)),
            exit = fadeOut(appTween(260)),
        ) {
        PlayerControlsScaffold(
            skipTimes = skipTimes,
            title = showTitle,
            subtitle = episodeLine,
            positionSeconds = positionSeconds,
            durationSeconds = durationSeconds,
            isPlaying = isPlaying,
            controlLayout = settings.playerControlLayout,
            seekSession = playbackUrl,
            onScrubbing = { active ->
                scrubbing = active
                if (active) {
                    seekJob?.cancel()
                    accumulatedSeekSeconds = 0.0
                }
            },
            bufferedSeconds = engine?.bufferedSeconds?.toDouble() ?: 0.0,
            previews = previews.takeIf { previewReady && controlsVisible && openPanel == null },
            canControl = previewRoute || (engine != null && engine.error == null && !isTransitioningEpisode),
            canPrevious = previous != null && !isTransitioningEpisode,
            canNext = manualNext != null && !isTransitioningEpisode,
            onBack = onBack,
            onPrevious = { previous?.let(requestEpisodeChange) },
            onRewind = { requestSeek(-10.0) },
            onPlayPause = {
                if (engine != null) {
                    engine.togglePause()
                } else {
                    if (simulatedPosition >= fallbackDurationSeconds) simulatedPosition = 0.0
                    simulatedPlaying = !simulatedPlaying
                }
            },
            onForward = { requestSeek(10.0) },
            onNext = { manualNext?.let(requestEpisodeChange) },
            onSeek = { seconds ->
                if (engine != null) {
                    val from = if (engine.isLoading && engine.positionSeconds == 0.0) resumePosition else engine.positionSeconds
                    undoSeek = undoForSeek(from, seconds)
                    engine.seekTo(seconds)
                }
                else simulatedPosition = seconds.coerceIn(0.0, fallbackDurationSeconds)
            },
            bottomLeftActions = {
                Icon(Icons.AutoMirrored.Rounded.VolumeUp, contentDescription = "Volume", tint = Color.White.copy(alpha = 0.78f), modifier = Modifier.padding(start = 4.dp).size(17.dp))
                Slider(
                    value = settings.volume.toFloat(),
                    onValueChange = { value -> onSettingsChange { it.copy(volume = value.toInt()) } },
                    valueRange = 0f..100f,
                    modifier = Modifier.width(112.dp),
                )
            },
            bottomActions = { showLabels ->
                for (button in actionButtons) {
                    val label = uiText(button.label)
                    when (button) {
                        PlayerButton.SKIP -> if (settings.showSkipButton && skipTimes == null) PlayerActionPill(
                            "Skip ${settings.skipButtonSeconds}s", Icons.Rounded.FastForward,
                            { requestSeek(settings.skipButtonSeconds.toDouble()) }, showLabels,
                        )
                        PlayerButton.SOURCES -> if (playableAlternatives.isNotEmpty() || canFindMore) PlayerActionPill(
                            selectedSource?.provider ?: label, Icons.Rounded.Dns, { openPanel = "sources" }, showLabels,
                        )
                        PlayerButton.EPISODES -> if (episodeRows.isNotEmpty()) PlayerActionPill(
                            label, Icons.Rounded.VideoLibrary, { openPanel = "episodes" }, showLabels,
                        )
                        PlayerButton.AUDIO -> {
                            val currentAudio = audioChoices.firstOrNull(PlayerAudioChoice::selected)
                            PlayerActionPill(
                                currentAudio?.label?.let { "$label · $it" } ?: label,
                                Icons.Rounded.GraphicEq, { openPanel = "audio" }, showLabels,
                            )
                        }
                        PlayerButton.SUBTITLES -> PlayerActionPill(label, Icons.Rounded.Subtitles, { openPanel = "subtitles" }, showLabels)
                        PlayerButton.SETTINGS -> PlayerActionPill(label, Icons.Rounded.Settings, { openPanel = "settings" }, showLabels)
                        PlayerButton.FULLSCREEN -> PlayerActionPill(
                            if (isFullscreen) uiText(UiText.PLAYER_EXIT_FULLSCREEN) else label,
                            if (isFullscreen) Icons.Rounded.FullscreenExit else Icons.Rounded.Fullscreen,
                            onToggleFullscreen,
                            showLabels,
                        )
                    }
                }
            },
        )
        PlayerPanelLayer(
            panel = openPanel,
            onDismiss = { openPanel = null },
            sources = playableAlternatives,
            selectedSourceUrl = url,
            canFindMore = canFindMore,
            searchingServers = searchJob?.isActive == true,
            serverSearchStatus = (recovery.failures + listOfNotNull(
                recovery.playing?.let { "Playback resumed on $it" }, searchStatus,
            )).joinToString("\n").ifEmpty { null },
            onFindMore = { findMore() },
            onCancelFindMore = { cancelSearch() },
            subtitles = engine?.subtitleTracks.orEmpty(),
            subtitleSources = selectedSource?.subtitles.orEmpty(),
            audioChoices = audioChoices,
            audioResolving = audioResolving || inspectingAudio || (findingBackup && needAudioBackup),
            audioError = audioError ?: engine?.switchError,
            episodes = episodeRows,
            currentEpisode = episode,
            posterUrl = detail?.cover,
            volume = settings.volume.toFloat(),
            onVolumeChange = { value -> onSettingsChange { it.copy(volume = value.toInt()) } },
            speed = playbackSpeed,
            onSpeedChange = ::changeSpeed,
            subtitleDelay = engine?.subtitleDelaySeconds ?: 0.0,
            onSubtitleDelay = ::setSubtitleOffset,
            sleepRemaining = sleep.remaining,
            onSleepTimer = sleep::set,
            sleepEpisodes = sleep.episodesLeft,
            onSleepEpisodes = sleep::afterEpisodes,
            showStats = showStats,
            onToggleStats = { showStats = !showStats },
            screenSize = settings.contentScale,
            onScreenSizeChange = { value -> onSettingsChange { it.copy(contentScale = value) } },
            resolution = settings.preferredResolution,
            onResolutionChange = { value ->
                onSettingsChange { it.copy(preferredResolution = value) }
                if (searchJob?.isActive == true) cancelSearch()
                onResolutionChange(value, positionSeconds)
            },
            autoplayNext = settings.autoplayNextEpisode,
            controlLayout = settings.playerControlLayout,
            onControlLayoutChange = { layout -> onSettingsChange { it.copy(playerControlLayout = layout) } },
            onAutoplayNextChange = { value -> onSettingsChange { it.copy(autoplayNextEpisode = value) } },
            onAudioChoice = { choice ->
                rememberChoice { it.copy(audio = choice.language.takeIf { lang -> lang.known }?.key) }
                val trackId = choice.embeddedTrackId
                val source = choice.source
                if (trackId != null) {
                    if (searchJob?.isActive == true) cancelSearch()
                    engine?.selectAudioTrack(trackId)
                    openPanel = null
                } else if (source != null) {
                    openPanel = null
                    if (engine?.currentLoadedUrl == source.url) {
                        if (searchJob?.isActive == true) cancelSearch()
                        engine.selectAudioForSource(source.playbackAudioLanguage, source.audio.equals("Dub", true))
                        chooseSource(source)
                    } else {
                        requestedAudio = choice.language.takeIf { it.known }?.let { source.url to it }
                        chooseSource(source)
                    }
                }
            },
            onSourceSelect = { source ->
                openPanel = null
                rememberChoice { it.copy(audio = source.playbackAudioLanguage?.takeIf { lang -> lang.known }?.key) }
                chooseSource(source)
            },
            onEpisodeSelect = { selectedEpisode -> openPanel = null; requestEpisodeChange(selectedEpisode) },
            onSubtitleSelect = { track, source ->
                val code = source?.detectedLanguage ?: engine?.subtitleTracks?.firstOrNull { it.id == track }?.language
                val selected = if (track == null && source == null) "off" else AudioLanguages.parse(code)?.key ?: "on"
                rememberChoice { it.copy(captions = selected) }
                if (source != null) engine?.addSubtitle(source) else engine?.selectSubtitleTrack(track)
                openPanel = null
            },
        )
        }
        if (!isCapturingScreenshot && !prankActive && !isPipMode && !isTransitioningEpisode && openPanel == null) {
            if (showStats && engine != null && !engine.hasEnded) {
                PlaybackStats(engine, Modifier.align(Alignment.TopStart).padding(start = 24.dp, top = 112.dp))
            }
            undoSeek?.let { undo ->
                if (engine != null && !engine.hasEnded && engine.error == null && !scrubbing) {
                    Text(
                        uiText(UiText.PLAYER_UNDO_SEEK) + " · " + formatPlayerTime(undo.origin),
                        Modifier.align(Alignment.TopCenter).padding(top = 54.dp).clip(RoundedCornerShape(24.dp))
                            .background(Color.Black.copy(alpha = 0.78f)).clickable {
                                seekJob?.cancel()
                                accumulatedSeekSeconds = 0.0
                                undoSeek = null
                                engine.seekTo(undo.origin)
                            }.padding(horizontal = 16.dp, vertical = 9.dp),
                        color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    )
                }
            }
            if (engine?.hasEnded == true && manualNext == null && detail != null && episode != null &&
                loadSeasonDetail != null && !settings.offlineMode && !isPrivatePlayback && !sleep.stopAfterCurrent) {
                NextSeasonOffer(detail, episode, loadSeasonDetail, onOpenSeason, Modifier.align(Alignment.Center))
            }
        }
        val message = feedbackText()
        if (message != null && !isCapturingScreenshot && !prankActive) {
            PlayerFeedback(message, Modifier.align(Alignment.TopCenter).padding(top = 104.dp))
        }
    }
}

internal fun canAutoplayEpisode(enabled: Boolean, dismissed: Boolean, prankActive: Boolean): Boolean =
    enabled && !dismissed && !prankActive

internal enum class EpisodeStatus { WAITING, FAILED, READY }

internal class EpisodeHandoff(val target: Double, val still: ImageBitmap?) {
    fun status(episode: Double?, ready: Boolean, failed: Boolean): EpisodeStatus = when {
        episode != target -> EpisodeStatus.WAITING
        failed -> EpisodeStatus.FAILED
        ready -> EpisodeStatus.READY
        else -> EpisodeStatus.WAITING
    }
}

/** The episode before [current], or null at the start of the list. */
internal fun previousEpisodeNumber(episodes: List<Double>, current: Double?): Double? {
    if (current == null || !current.isFinite()) return null
    return episodes.asSequence()
        .filter { it.isFinite() && it < current }
        .maxOrNull()
}

/** The episode after [current], or null at the end of the list. */
internal fun nextEpisodeNumber(episodes: List<Double>, current: Double?): Double? {
    if (current == null || !current.isFinite()) return null
    return episodes.asSequence()
        .filter { it.isFinite() && it > current }
        .minOrNull()
}

// zero keeps everything; otherwise everything older than the newest [keep] visits is returned.
internal fun droppableSmartEpisodes(visited: List<Double>, keep: Int): List<Double> =
    if (keep <= 0 || visited.size <= keep) emptyList() else visited.dropLast(keep)

internal fun smartDownloadDue(position: Double, duration: Double): Boolean =
    duration > 0.0 && position.isFinite() && position / duration >= 0.5

@Composable
internal fun NextEpisodePreloadEffect(
    due: Boolean,
    next: Double?,
    playbackUrl: String?,
    onPreload: (suspend (Double) -> Unit)?,
) {
    val preload by rememberUpdatedState(onPreload)
    var preloaded by remember(next) { mutableStateOf(false) }
    LaunchedEffect(due, next, playbackUrl) {
        if (!due || next == null || preloaded) return@LaunchedEffect
        // A quick drag past the credits shouldn't start a search.
        delay(750L)
        // Pausing or buffering cancels this effect. Only remember a completed attempt.
        preload?.invoke(next) ?: return@LaunchedEffect
        preloaded = true
    }
}

// Leave room in the 60-second source cache for the autoplay countdown.
internal fun shouldPreloadNext(settings: AppSettings, position: Double, duration: Double): Boolean =
    settings.autoplayNextEpisode && !settings.offlineMode && !settings.expSmartDownloads &&
        !settings.expServerSelectionAvailability && settings.preferredResolution == "auto" &&
        duration.isFinite() && duration > 0 && position >= duration * 0.5 &&
        duration - position in 0.0..45.0

internal fun formatEpisodeNumber(number: Double): String =
    if (number % 1.0 == 0.0) number.toLong().toString() else number.toString()

internal fun estimateEpisodeEndTime(now: LocalTime, durationMinutes: Int): String? =
    durationMinutes.takeIf { it > 0 }
        ?.let { now.plusMinutes(it.toLong()).format(DateTimeFormatter.ofPattern("H:mm")) }

internal data class PlayerSkipWindow(
    val kind: String,
    val label: String,
    val window: Window,
)

internal fun activeSkipWindow(skip: SkipTimes?, position: Double, duration: Double): PlayerSkipWindow? {
    skip?.recap?.let { window ->
        if (window.isValid && position >= window.start && position < window.end) {
            return PlayerSkipWindow("recap", "Skip Recap", window)
        }
    }
    skip?.intro?.let { window ->
        if (window.isValid && position >= window.start && position < window.end) {
            return PlayerSkipWindow("intro", "Skip Intro", window)
        }
    }
    skip?.outro?.let { window ->
        if (window.isValid && position >= window.start && position < window.end && outroIsCredits(window, duration)) {
            return PlayerSkipWindow("outro", "Skip Outro", window)
        }
    }
    return null
}

internal fun outroIsCredits(window: Window, duration: Double): Boolean =
    duration > 0.0 && window.end >= duration * 0.75

internal fun skipTarget(window: PlayerSkipWindow, duration: Double): Double =
    if (window.kind == "outro" && duration > 0.0) minOf(window.window.end, duration) else window.window.end

/** The stretch of a file in which the next episode is offered. */
internal const val NEXT_EPISODE_TAIL_SECONDS = 30

/** Offered here even over credits that haven't finished. */
internal const val NEXT_EPISODE_FINAL_SECONDS = 5

/** How long a pause has to hold before the episode's billing shows over the picture. */
internal const val PAUSE_DETAILS_DELAY_MS = 15_000L

/**
 * Whether the next episode should be offered now: only in the file's last half-minute, and while
 * highlighted credits still roll, not until they finish (or five seconds are all that's left), so
 * a preview or post-credits scene after them still plays.
 */
internal fun nextEpisodeDue(position: Double, duration: Double, outro: Window?): Boolean {
    if (duration <= 0.0 || position < 0.0) return false
    val remaining = duration - position
    if (remaining < 0.0 || remaining > NEXT_EPISODE_TAIL_SECONDS) return false
    if (outro == null || !outroIsCredits(outro, duration)) return true
    return !(position < outro.end && remaining > NEXT_EPISODE_FINAL_SECONDS)
}

@Composable
internal fun PlayerSkipAction(label: String, onClick: () -> Unit) {
    Row(
        Modifier.clip(RoundedCornerShape(999.dp))
            .background(Color.Black.copy(alpha = 0.62f))
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, color = Color.White, fontSize = 13.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

/**
 * The episode's billing over a paused picture: the series, the episode and its synopsis, so a
 * viewer coming back to the screen knows what they are looking at.
 */
@Composable
internal fun PlayerPauseDetails(
    title: String,
    episodeTitle: String?,
    provider: String?,
    description: String?,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.background(
            Brush.horizontalGradient(
                0f to Color.Black.copy(alpha = 0.86f),
                0.62f to Color.Black.copy(alpha = 0.55f),
                1f to Color.Transparent,
            )
        ),
        contentAlignment = Alignment.CenterStart,
    ) {
        Column(
            Modifier
                .align(Alignment.CenterStart)
                .padding(start = 56.dp, end = 40.dp)
                .widthIn(max = 520.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                title,
                color = Color.White,
                fontSize = 30.sp,
                lineHeight = 36.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (!episodeTitle.isNullOrBlank()) {
                Text(
                    episodeTitle,
                    color = Color.White.copy(alpha = 0.92f),
                    fontSize = 16.sp,
                    lineHeight = 20.sp,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!provider.isNullOrBlank()) {
                Text(
                    provider,
                    color = Color.White.copy(alpha = 0.62f),
                    fontSize = 13.sp,
                    lineHeight = 16.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!description.isNullOrBlank()) {
                Text(
                    description.replace(remember { Regex("<[^>]*>") }, "").trim(),
                    color = Color.White.copy(alpha = 0.78f),
                    fontSize = 13.sp,
                    lineHeight = 19.sp,
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/**
 * The next episode, offered in the file's last half-minute with a countdown that plays it unless
 * the viewer stays.
 */
@Composable
internal fun PlayerUpNextCard(
    label: String,
    countdown: Int?,
    onPlay: () -> Unit,
    onStay: () -> Unit,
) {
    Column(
        Modifier
            .width(320.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(Color.Black.copy(alpha = 0.86f))
            .border(1.dp, Color.White.copy(alpha = 0.16f), RoundedCornerShape(18.dp))
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text("Up next", color = Color.White.copy(alpha = 0.62f), fontSize = 12.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium)
        Text(
            label,
            color = Color.White,
            fontSize = 14.sp,
            lineHeight = 17.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            Row(
                Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.White.copy(alpha = 0.24f))
                    .clickable(onClick = onPlay)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                Text(
                    if (countdown != null) "Play now · ${countdown}s" else "Play now",
                    color = Color.White,
                    fontSize = 13.sp,
                    lineHeight = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            Row(
                Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.White.copy(alpha = 0.12f))
                    .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(10.dp))
                    .clickable(onClick = onStay)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
            ) {
                Text("Stay", color = Color.White, fontSize = 13.sp, lineHeight = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

internal fun serverSearchFinishedStatus(switched: Boolean, automatic: Boolean, remaining: Int): String = when {
    switched -> "Found another server."
    remaining <= 0 -> "No more providers to search."
    automatic -> "No playable fallback found. Select Find more servers to search $remaining remaining providers."
    else -> "Search complete: $remaining providers remaining."
}
