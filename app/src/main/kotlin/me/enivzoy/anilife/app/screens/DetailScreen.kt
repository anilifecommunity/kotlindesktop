package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kashif_e.backdrop.backdrops.layerBackdrop
import com.kashif_e.backdrop.backdrops.rememberLayerBackdrop
import me.enivzoy.anilife.app.data.AniListRepository
import me.enivzoy.anilife.app.data.DirectMediaDownloader
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.data.AnimeVideoProviders
import me.enivzoy.anilife.app.data.ContinueStoreInstance
import me.enivzoy.anilife.app.data.AnimeVideoSource
import me.enivzoy.anilife.app.data.MediaAutoDetector
import me.enivzoy.anilife.app.data.LocalEpisode
import me.enivzoy.anilife.app.data.isUpscaled
import me.enivzoy.anilife.app.data.matchesAnime
import me.enivzoy.anilife.app.ui.AniLifeColors
import me.enivzoy.anilife.app.ui.AudioType
import me.enivzoy.anilife.app.ui.AnimeRow
import me.enivzoy.anilife.app.ui.GlassChoiceRow
import me.enivzoy.anilife.app.ui.UiText
import me.enivzoy.anilife.app.ui.uiText
import me.enivzoy.anilife.app.ui.ErrorPanel
import me.enivzoy.anilife.app.ui.GlassIconButton
import me.enivzoy.anilife.app.ui.LoadState
import me.enivzoy.anilife.app.ui.LocalGlassBackdrop
import me.enivzoy.anilife.app.ui.PageScrollbar
import me.enivzoy.anilife.app.ui.appEnter
import me.enivzoy.anilife.app.ui.RemoteImage
import me.enivzoy.anilife.app.ui.RecapSelectorDialog
import me.enivzoy.anilife.app.ui.nextRecapPage
import me.enivzoy.anilife.app.ui.Resolution
import me.enivzoy.anilife.app.ui.Shimmer
import me.enivzoy.anilife.app.ui.loadState
import me.enivzoy.anilife.core.model.AnimeDetail
import me.enivzoy.anilife.core.model.RecapVideo
import me.enivzoy.anilife.core.net.RecapFinder
import me.enivzoy.anilife.core.net.RecapStream
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.IOException
import java.nio.file.Path

 



@Composable
internal fun DetailScreen(
    repository: AniListRepository,
    providers: AnimeVideoProviders,
    id: Long,
    onBack: () -> Unit,
    onOpen: (Long) -> Unit,
    onWatch: (AnimeDetail, Double?, Boolean) -> Unit,
    onPlayRecap: (String, RecapStream) -> Unit,
    queueManager: me.enivzoy.anilife.app.data.DownloadQueueManager? = null,
    settings: AppSettings? = null,
    caveMode: Boolean = false,
    caveLibrary: me.enivzoy.anilife.app.data.LocalLibraryStore? = null,
    caveDownloads: me.enivzoy.anilife.app.data.CaveDownloads? = null,
    continueStore: me.enivzoy.anilife.app.data.ContinueStore = ContinueStoreInstance,
    currentServerPriority: () -> List<me.enivzoy.anilife.app.data.ServerPreference> = { settings?.serverPriority.orEmpty() },
    onManga: ((AnimeDetail) -> Unit)? = null,
) {
    var attempt by remember(id) { mutableIntStateOf(0) }
    var state by remember(id) { mutableStateOf<LoadState<AnimeDetail>>(LoadState.Loading) }
    var showDownloadDialog by remember(id) { mutableStateOf(false) }
    var loadedDetail by remember(id) { mutableStateOf<AnimeDetail?>(null) }
    var downloadNotice by remember(id) { mutableStateOf<Pair<String, String>?>(null) }
    val library by (caveLibrary?.entries ?: repository.libraryEntries).collectAsState()
    val storedLocalEpisodes by (caveDownloads?.episodes ?: repository.localEpisodes).collectAsState()
    val localEpisodes = storedLocalEpisodes
    val identity by me.enivzoy.anilife.app.data.TrackingAccount.identity.collectAsState()
    val trackingEntries by me.enivzoy.anilife.app.data.TrackingAccount.entries.collectAsState()
    val scope = rememberCoroutineScope()
    var aniListActionError by remember(id) { mutableStateOf<String?>(null) }
    var aniListActionPending by remember(id) { mutableStateOf(false) }
    var showEntryEditor by remember(id) { mutableStateOf(false) }
    var isLoadingRecap by remember(id) { mutableStateOf(false) }
    var recapStage by remember(id) { mutableStateOf("") }
    var recapVideos by remember(id) { mutableStateOf(emptyList<RecapVideo>()) }
    var showRecapSelector by remember(id) { mutableStateOf(false) }
    var recapError by remember(id) { mutableStateOf<String?>(null) }
    var recapSearchFailed by remember(id) { mutableStateOf(false) }
    var recapPage by remember(id) { mutableIntStateOf(0) }
    var recapExhausted by remember(id) { mutableStateOf(false) }
    var recapJob by remember(id) { mutableStateOf<Job?>(null) }
    var recapGeneration by remember(id) { mutableIntStateOf(0) }
    var mashupJob by remember(id) { mutableStateOf<Job?>(null) }
    var mashupGeneration by remember(id) { mutableIntStateOf(0) }
    var mashupBusy by remember(id) { mutableStateOf(false) }
    var mashupStatus by remember(id) { mutableStateOf<String?>(null) }
    var mashupOutput by remember(id) { mutableStateOf<Path?>(null) }
    var mashupResolution by remember(id) { mutableStateOf(Resolution.Auto) }
    var confirmMashup by remember(id) { mutableStateOf(false) }
    var confirmStopMashup by remember(id) { mutableStateOf(false) }
    val snackbarHostState = remember { SnackbarHostState() }

    fun searchRecaps(title: String) {
        recapGeneration++
        val generation = recapGeneration
        recapJob?.cancel()
        recapPage = 0
        recapExhausted = false
        recapVideos = emptyList()
        recapError = null
        recapSearchFailed = false
        recapStage = "Checking yt-dlp…"
        isLoadingRecap = true
        recapJob = scope.launch {
            try {
                val executable = me.enivzoy.anilife.app.data.SillyMode.recapYtDlp()
                if (generation != recapGeneration) return@launch
                recapStage = "Searching YouTube for full-season recaps…"
                val results = RecapFinder.find(title, executable)
                if (generation == recapGeneration) recapVideos = results
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (generation != recapGeneration) return@launch
                recapSearchFailed = true
                recapError = "Could not search for recaps. Check your connection or update yt-dlp."
            } finally {
                if (generation == recapGeneration) isLoadingRecap = false
            }
        }
    }

    fun updateRecapYtDlp() {
        recapGeneration++
        val generation = recapGeneration
        recapJob?.cancel()
        recapError = null
        recapStage = "Updating yt-dlp…"
        isLoadingRecap = true
        recapJob = scope.launch {
            try {
                me.enivzoy.anilife.app.data.YtDlp.update()
                if (generation == recapGeneration) loadedDetail?.let { searchRecaps(it.title) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (generation == recapGeneration) {
                    recapSearchFailed = true
                    recapError = "Could not update yt-dlp. Check your connection and try again."
                }
            } finally {
                if (generation == recapGeneration) isLoadingRecap = false
            }
        }
    }

    DisposableEffect(id) {
        onDispose {
            recapGeneration++
            recapJob?.cancel()
            mashupGeneration++
            mashupJob?.cancel()
        }
    }

    LaunchedEffect(id, attempt, me.enivzoy.anilife.app.ui.LocalCoverRefresh.current) {
        state = LoadState.Loading
        val result = loadState { repository.detail(id) }
        state = result
        if (result is LoadState.Ready) loadedDetail = result.value
    }

    val glassSource = rememberLayerBackdrop()
    Box(Modifier.fillMaxSize()) {
        Box(Modifier.fillMaxSize().layerBackdrop(glassSource)) {
        when (val current = state) {
            LoadState.Loading -> DetailSkeleton()
            is LoadState.Failed -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                ErrorPanel(current.message, onRetry = { attempt++ })
            }
            is LoadState.Ready -> {
                val card = remember(current.value) { current.value.toCard() }
                RecordRecentAnime(card, settings, caveMode)
                val remoteEntry = remember(trackingEntries, card) { trackingEntries.firstOrNull { it.matches(card) } }
                DetailContent(
                    detail = current.value,
                    onManga = if (settings?.expManga == true && !caveMode && !current.value.isAdult && onManga != null) {
                        { onManga(current.value) }
                    } else null,
                    providers = providers,
                    caveMode = caveMode,
                    continueStore = continueStore,
                    onOpen = onOpen,
                    onWatch = { episode ->
                        onWatch(current.value, episode, settings?.expServerSelectionAvailability == true)
                    },
                    onRecapClick = {
                        if (!isLoadingRecap) {
                            showRecapSelector = true
                            searchRecaps(current.value.title)
                        }
                    },
                    recapLoading = isLoadingRecap,
                    inLibrary = if (!caveMode && identity != null) {
                        remoteEntry != null
                    } else {
                        library.any { it.id == current.value.id }
                    },
                    libraryProviderLabel = if (!caveMode) identity?.provider?.label else null,
                    libraryActionError = aniListActionError,
                    libraryActionPending = aniListActionPending,
                    onEditAniListEntry = if (!caveMode && remoteEntry != null) {
                        ({ showEntryEditor = true })
                    } else null,
                    queueManager = if (caveMode) caveDownloads?.queue else queueManager,
                    settings = settings,
                    localEpisodes = localEpisodes,
                    upscaled = remember(localEpisodes, card.id, card.title) {
                        localEpisodes.any { it.isUpscaled() && it.matchesAnime(card.id, card.title) }
                    },
                    onDownloadClick = { showDownloadDialog = true },
                    onToggleLibrary = {
                    if (!caveMode && identity != null) {
                        scope.launch {
                            aniListActionPending = true
                            aniListActionError = null
                            try {
                                if (remoteEntry != null) {
                                    me.enivzoy.anilife.app.data.TrackingAccount.deleteEntry(remoteEntry)
                                } else {
                                    me.enivzoy.anilife.app.data.TrackingAccount.addToList(card)
                                }
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (failure: Throwable) {
                                aniListActionError = failure.message ?: "Couldn't update your account list."
                            } finally {
                                aniListActionPending = false
                            }
                        }
                        null
                    } else {
                        try {
                            val store = if (caveMode) requireNotNull(caveLibrary) else repository.library
                            if (library.any { it.id == current.value.id }) {
                                store.remove(current.value.id)
                            } else {
                                store.add(card)
                            }
                            null
                        } catch (error: IOException) {
                            error.message ?: "Check that AniLife can write to your app data folder."
                        }
                    }
                },
            )
                if (showEntryEditor) {
                    val account = identity
                    val tracked = remoteEntry
                    if (tracked != null && account != null) {
                    ListEntryEditorDialog(
                        entry = tracked.toEditorEntry(),
                        scale = account.scoreScale.toEditorScale(),
                        providerLabel = tracked.provider.label,
                        busy = aniListActionPending,
                        onClose = { showEntryEditor = false },
                        onUpdate = { status, progress, score ->
                            scope.launch {
                                aniListActionPending = true
                                aniListActionError = null
                                try {
                                    me.enivzoy.anilife.app.data.TrackingAccount.updateEntry(tracked, status, progress, score)
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (failure: Throwable) {
                                    aniListActionError = failure.message ?: "Couldn't update your account list."
                                } finally {
                                    aniListActionPending = false
                                }
                            }
                        },
                        onDelete = {
                            scope.launch {
                                aniListActionPending = true
                                aniListActionError = null
                                try {
                                    me.enivzoy.anilife.app.data.TrackingAccount.deleteEntry(tracked)
                                    showEntryEditor = false
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (failure: Throwable) {
                                    aniListActionError = failure.message ?: "Couldn't update your account list."
                                } finally {
                                    aniListActionPending = false
                                }
                            }
                        },
                    )
                    }
                }
            }
        }
        }

        CompositionLocalProvider(LocalGlassBackdrop provides glassSource) {
            DetailBackButton(id, onBack, Modifier.align(Alignment.TopStart).padding(16.dp))
        }
        SnackbarHost(snackbarHostState, Modifier.align(Alignment.BottomCenter).padding(24.dp))
    }
    if (showRecapSelector) {
        RecapSelectorDialog(
            synopsis = loadedDetail?.description,
            videos = recapVideos,
            page = recapPage,
            exhausted = recapExhausted,
            loading = isLoadingRecap,
            loadingText = recapStage,
            error = recapError,
            searchFailed = recapSearchFailed,
            mashupStatus = mashupStatus,
            mashupBusy = mashupBusy,
            mashupOutput = mashupOutput?.toString(),
            mashupAvailable = !caveMode,
            onCreateMashup = { confirmMashup = true },
            onCancelMashup = { mashupStatus = "Cancelling..."; mashupJob?.cancel() },
            onPlayMashup = {
                mashupOutput?.let { output ->
                    showRecapSelector = false
                    recapGeneration++
                    recapJob?.cancel()
                    isLoadingRecap = false
                    onPlayRecap("${loadedDetail?.title ?: "Series"} · Mashup", RecapStream(output.toUri().toString()))
                }
            },
            onRetry = { if (recapSearchFailed) loadedDetail?.let { searchRecaps(it.title) } else recapError = null },
            onUpdateYtDlp = { updateRecapYtDlp() },
            onSkip = { nextRecapPage(recapPage)?.let { recapPage = it } ?: run { recapExhausted = true } },
            onDismiss = {
                // Closing the panel cancels a running mashup, which can represent hours of downloading and rendering.
                if (mashupBusy) confirmStopMashup = true
                else { showRecapSelector = false; recapGeneration++; recapJob?.cancel(); isLoadingRecap = false }
            },
            onVideoSelected = select@{ video ->
                if (mashupBusy) {
                    recapError = "A mashup is being created. Cancel it before playing a recap."
                    return@select
                }
                recapGeneration++
                val generation = recapGeneration
                recapStage = "Opening recap…"
                isLoadingRecap = true
                recapError = null
                recapJob = scope.launch {
                    try {
                        val executable = me.enivzoy.anilife.app.data.SillyMode.recapYtDlp()
                        val stream = RecapFinder.resolveStream(video.id, executable)
                        if (generation != recapGeneration) return@launch
                        if (stream == null) {
                            recapError = "Couldn't play that recap. Try another video."
                        } else {
                            showRecapSelector = false
                            onPlayRecap("${loadedDetail?.title ?: "Recap"} · ${video.title}", stream)
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        if (generation == recapGeneration) recapError = "Couldn't play that recap. Try another video or update yt-dlp."
                    } finally {
                        if (generation == recapGeneration) isLoadingRecap = false
                    }
                }
            },
        )
    }
    if (confirmStopMashup) {
        AlertDialog(
            onDismissRequest = { confirmStopMashup = false },
            containerColor = AniLifeColors.Card,
            titleContentColor = AniLifeColors.Foreground,
            textContentColor = AniLifeColors.MutedForeground,
            title = { Text("Stop creating the mashup?") },
            text = { Text("Closing this panel cancels the mashup. Downloaded episodes and progress will be discarded.") },
            dismissButton = { TextButton(onClick = { confirmStopMashup = false }) { Text("Keep creating") } },
            confirmButton = {
                TextButton(onClick = {
                    confirmStopMashup = false
                    mashupJob?.cancel()
                    showRecapSelector = false
                    recapGeneration++
                    recapJob?.cancel()
                    isLoadingRecap = false
                }) { Text("Stop and close") }
            },
        )
    }
    if (confirmMashup) {
        AlertDialog(
            onDismissRequest = { confirmMashup = false },
            containerColor = AniLifeColors.Card,
            titleContentColor = AniLifeColors.Foreground,
            textContentColor = AniLifeColors.MutedForeground,
            title = { Text("Create episode mashup?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("This downloads every episode (${loadedDetail?.episodes?.toString() ?: "unknown count"}) using your ${settings?.audio ?: "sub"} preference, uses significant bandwidth and temporary disk space, and saves a rendered video. Only continue if you have permission to download and combine this material. Closing the panel cancels the job.")
                    Text("Quality", color = AniLifeColors.Foreground, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        Resolution.entries.forEach { resolution ->
                            TextButton(
                                onClick = { mashupResolution = resolution },
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                            ) {
                                Text(
                                    if (resolution == Resolution.Auto) "Best" else resolution.label,
                                    color = if (mashupResolution == resolution) AniLifeColors.Primary else AniLifeColors.MutedForeground,
                                    fontSize = 12.sp,
                                )
                            }
                        }
                    }
                    val root = settings?.downloadDirectory?.takeIf(String::isNotBlank)
                        ?: DirectMediaDownloader.defaultDownloadDirectory().toString()
                    Text("Saved under $root", color = AniLifeColors.MutedForeground, fontSize = 12.sp)
                }
            },
            dismissButton = { TextButton(onClick = { confirmMashup = false }) { Text("Cancel") } },
            confirmButton = {
                TextButton(onClick = {
                    confirmMashup = false
                    loadedDetail?.let { detail ->
                        mashupGeneration++
                        val generation = mashupGeneration
                        mashupBusy = true
                        mashupOutput = null
                        mashupStatus = "Preparing mashup"
                        mashupJob = scope.launch {
                            try {
                                val downloadRoot = settings?.downloadDirectory?.takeIf(String::isNotBlank)
                                    ?.let { Path.of(it) }
                                    ?: DirectMediaDownloader.defaultDownloadDirectory()
                                val output = me.enivzoy.anilife.app.data.createEpisodeMashup(
                                    detail, providers, settings?.audio ?: "sub", settings?.preferredAudioLanguage,
                                    currentServerPriority(),
                                    downloadRoot = downloadRoot,
                                    resolution = when (mashupResolution) {
                                        Resolution.Auto, Resolution.P1080 -> 1080
                                        Resolution.P720 -> 720
                                        Resolution.P480 -> 480
                                        Resolution.P360 -> 360
                                    },
                                ) { progress ->
                                    scope.launch { if (generation == mashupGeneration && mashupBusy && mashupJob?.isActive == true) mashupStatus = progress }
                                }
                                mashupOutput = output
                                mashupStatus = "Mashup ready."
                            } catch (cancelled: CancellationException) {
                                mashupStatus = "Mashup cancelled."
                                throw cancelled
                            } catch (failure: Exception) {
                                mashupStatus = "Couldn't create mashup: ${failure.message ?: "unknown error"}"
                            } finally {
                                if (generation == mashupGeneration) mashupBusy = false
                            }
                        }
                    }
                }) { Text("Download and create") }
            },
        )
    }
    if (showDownloadDialog && (queueManager != null || caveDownloads != null) && loadedDetail != null) {
        val d = loadedDetail!!
        val downloaded = remember(localEpisodes, d.id, d.title, caveMode) {
            localEpisodes.asSequence()
                .filter { it.anime.id == d.id || (!caveMode && MediaAutoDetector.matchScore(d.title, it.anime) >= 0.55) }
                .filter { it.episode % 1.0 == 0.0 }
                .groupBy({ it.audio.equals("dub", ignoreCase = true) }, { it.episode.toInt() })
                .mapValues { it.value.toSet() }
        }
        val malId = d.malId
        val watchedThrough = remember(trackingEntries, d, caveMode) {
            val card = d.toCard()
            if (caveMode) 0 else trackingEntries.firstOrNull { it.matches(card) }?.progress ?: 0
        }
        val servers = currentServerPriority()
        val serverOptions = remember(servers) {
            listOf("Auto") + servers.filter { it.enabled && it.provider.isNotBlank() && it.server.isNotBlank() }
                .map { me.enivzoy.anilife.app.data.downloadServerLabel(it.provider, it.server) }.distinct()
        }
        DownloadConfigDialog(
            detail = d,
            downloadedEpisodeNumbers = downloaded[false].orEmpty(),
            downloadedDubs = downloaded[true].orEmpty(),
            watchedThrough = watchedThrough,
            serverOptions = serverOptions,
            loadFillers = if (caveMode || settings?.offlineMode == true || malId == null || malId <= 0) null
                else { through -> providers.downloadFillers(malId, through) },
            defaultStartEpisode = 1,
            defaultSaveDirectory = settings?.downloadDirectory ?: DirectMediaDownloader.defaultDownloadDirectory().toString(),
            displayedSaveDirectory = if (caveMode) java.nio.file.Path.of(settings?.downloadDirectory ?: DirectMediaDownloader.defaultDownloadDirectory().toString()).resolve("Anime Collection").toString() else settings?.downloadDirectory ?: DirectMediaDownloader.defaultDownloadDirectory().toString(),
            unknownEpisodeFallback = if (caveMode) 1 else 0,
            onDismiss = { showDownloadDialog = false },
            onConfirm = { config ->
                showDownloadDialog = false
                scope.launch {
                    val titles = listOfNotNull(d.title, d.titleRomaji, d.titleNative) + d.synonyms
                    val dub = config.audio == AudioType.Dub
                    val selectedEpisodes = config.episodeNumbers
                    var queued = 0
                    try {
                        val downloadRoot = withContext(Dispatchers.IO) {
                            DirectMediaDownloader.ensureDownloadDirectory(Path.of(config.saveDirectory))
                        }
                        val target = me.enivzoy.anilife.app.data.DownloadTarget(
                            resolution = when (config.resolution) {
                                Resolution.Auto, Resolution.P1080 -> 1080
                                Resolution.P720 -> 720
                                Resolution.P480 -> 480
                                Resolution.P360 -> 360
                            },
                            server = config.firstChoiceServer,
                            switchServers = config.switchServers,
                            strictResolution = config.strictResolution,
                        )
                        selectedEpisodes.forEach { episode ->
                            val resolve: suspend (me.enivzoy.anilife.app.data.DownloadSourceExclusions) -> AnimeVideoSource? = { exclusions ->
                                val fresh = providers.sources(
                                    d.id,
                                    d.malId,
                                    titles,
                                    episode.toDouble(),
                                    dub,
                                    downloadExclusions = exclusions,
                                    earlyMatch = target::matchesDownloadPreference,
                                    adult = caveMode || me.enivzoy.anilife.app.data.adultProviderLookup(d.isAdult, d.genres),
                                    preferAdultProviders = caveMode || d.isAdult,
                                    mode = me.enivzoy.anilife.app.data.ProviderSelectionMode.DOWNLOAD,
                                    language = me.enivzoy.anilife.app.data.SeriesAudioPreferenceStoreInstance.get(d.id)
                                        ?: settings?.preferredAudioLanguage,
                                    fallbackLanguage = settings?.preferredAudioLanguage,
                                )
                                me.enivzoy.anilife.app.data.pickDownloadSource(fresh, target, exclusions, currentServerPriority())
                            }
                            if (caveMode) {
                                requireNotNull(caveDownloads).enqueue(
                                    anime = d.toCard(), episode = episode.toDouble(), audio = config.audio.name.lowercase(),
                                    normalDownloadRoot = downloadRoot, maxHeight = target.resolution, resolve = resolve,
                                    preferredServer = target.server,
                                    switchServers = target.switchServers,
                                    strictResolution = target.strictResolution,
                                    batchSize = selectedEpisodes.size,
                                )
                            } else {
                                requireNotNull(queueManager).enqueue(
                                    title = d.title, episode = episode.toDouble(), url = "", audio = config.audio.name.lowercase(),
                                    downloadRoot = downloadRoot, anime = d.toCard(), maxHeight = target.resolution,
                                    preferredServer = target.server,
                                    audioLanguage = me.enivzoy.anilife.app.data.SeriesAudioPreferenceStoreInstance.get(d.id) ?: settings?.preferredAudioLanguage,
                                    switchServers = target.switchServers,
                                    strictResolution = target.strictResolution,
                                    batchSize = selectedEpisodes.size, resolve = resolve,
                                )
                            }
                            queued++
                        }
                        downloadNotice = "Downloads started" to
                            "$queued episode${if (queued == 1) " was" else "s were"} added to your download queue. Track progress in Downloads."
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (failure: Exception) {
                        downloadNotice = "Couldn't start downloads" to
                            (failure.message?.takeIf(String::isNotBlank) ?: "AniLife couldn't prepare the download folder.")
                    }
                }
            },
        )
    }
    downloadNotice?.let { message ->
        AlertDialog(
            onDismissRequest = { downloadNotice = null },
            modifier = Modifier.appEnter(),
            containerColor = AniLifeColors.Card,
            titleContentColor = AniLifeColors.Foreground,
            textContentColor = AniLifeColors.MutedForeground,
            title = { Text(message.first, fontWeight = FontWeight.SemiBold) },
            text = { Text(message.second, fontSize = 14.sp, lineHeight = 21.sp) },
            confirmButton = {
                TextButton(onClick = { downloadNotice = null }) {
                    Text("Close", color = AniLifeColors.Primary, fontWeight = FontWeight.SemiBold)
                }
            },
        )
    }
}

@Composable
internal fun DetailBackButton(id: Long, onBack: () -> Unit, modifier: Modifier = Modifier) {
    // Escape is handled by the content pane. Give it a focused descendant even
    // while the details are loading, before the first click on a tab or card.
    val focus = remember { FocusRequester() }
    LaunchedEffect(id) { focus.requestFocus() }
    GlassIconButton(
        onClick = onBack,
        icon = Icons.AutoMirrored.Rounded.ArrowBack,
        contentDescription = uiText(UiText.DETAIL_BACK),
        iconTint = AniLifeColors.Foreground,
        modifier = modifier.focusRequester(focus),
        size = 40.dp,
        iconSize = 20.dp,
        shape = CircleShape,
        accent = AniLifeColors.Primary,
        alwaysGlass = true,
    )
}

@Composable
private fun DetailContent(
    detail: AnimeDetail,
    providers: AnimeVideoProviders,
    caveMode: Boolean,
    continueStore: me.enivzoy.anilife.app.data.ContinueStore,
    onOpen: (Long) -> Unit,
    onWatch: (Double?) -> Unit,
    onRecapClick: () -> Unit,
    onManga: (() -> Unit)?,
    recapLoading: Boolean,
    inLibrary: Boolean,
    libraryProviderLabel: String?,
    libraryActionError: String?,
    libraryActionPending: Boolean,
    onToggleLibrary: () -> String?,
    onEditAniListEntry: (() -> Unit)? = null,
    queueManager: me.enivzoy.anilife.app.data.DownloadQueueManager? = null,
    settings: AppSettings? = null,
    localEpisodes: List<LocalEpisode> = emptyList(),
    upscaled: Boolean = false,
    onDownloadClick: () -> Unit = {},
) {
    var notice by remember(detail.id) { mutableStateOf<Pair<String, String>?>(null) }
    val downloadsAvailable by me.enivzoy.anilife.app.data.TurboDownloadEngine.available.collectAsState()
    val scrollState = rememberScrollState()
    Box(Modifier.fillMaxSize()) {
        Column(Modifier.fillMaxSize().verticalScroll(scrollState)) {
            AnimeOverview(detail, upscaled) {
                DetailActions(
                    inLibrary = inLibrary,
                    libraryProviderLabel = libraryProviderLabel,
                    libraryActionPending = libraryActionPending,
                    downloadsAvailable = downloadsAvailable,
                    recapLoading = recapLoading,
                    onWatch = { onWatch(null) },
                    onDownload = if (queueManager != null) onDownloadClick else null,
                    onRecap = onRecapClick,
                    onManga = onManga,
                    onEdit = onEditAniListEntry,
                    onToggleLibrary = {
                        onToggleLibrary()?.let { message -> notice = "Couldn't update library" to message }
                    },
                )
            }
            val relationCards = remember(detail, caveMode) {
                detail.relations.map { it.anime }.filter { it.isAdult == caveMode }.distinctBy { it.id }
            }
            Spacer(Modifier.height(28.dp))
            DetailSections(
                detail = detail,
                providers = providers,
                caveMode = caveMode,
                privatePlayback = caveMode && settings?.caveIncognito == true,
                offline = settings?.offlineMode == true,
                continueStore = continueStore,
                relationCards = relationCards,
                localEpisodes = localEpisodes,
                onOpen = onOpen,
                onWatch = onWatch,
            )
            val suggestions = remember(detail, relationCards, caveMode) {
                val relatedIds = relationCards.map { it.id }.toSet()
                detail.recommendations.filter { it.isAdult == caveMode && it.id !in relatedIds && it.id != detail.id }
                    .distinctBy { it.id }
            }
            if (suggestions.isNotEmpty()) {
                Spacer(Modifier.height(32.dp))
                AnimeRow(title = uiText(UiText.DETAIL_SIMILAR), items = suggestions, onOpen = onOpen)
            }
            Spacer(Modifier.height(56.dp))
        }
        PageScrollbar(rememberScrollbarAdapter(scrollState), Modifier.align(Alignment.CenterEnd))
    }
    LaunchedEffect(libraryActionError) {
        if (libraryActionError != null) notice = "Couldn't update AniList" to libraryActionError
    }

    notice?.let { (heading, message) ->
        AlertDialog(
            onDismissRequest = { notice = null },
            modifier = Modifier.appEnter(),
            containerColor = AniLifeColors.Card,
            titleContentColor = AniLifeColors.Foreground,
            textContentColor = AniLifeColors.MutedForeground,
            title = { Text(heading, fontWeight = FontWeight.SemiBold) },
            text = { Text(message, fontSize = 14.sp, lineHeight = 21.sp) },
            confirmButton = {
                TextButton(onClick = { notice = null }) {
                    Text("Close", color = AniLifeColors.Primary, fontWeight = FontWeight.SemiBold)
                }
            },
        )
    }
}

@Composable
private fun DetailSections(
    detail: AnimeDetail,
    providers: AnimeVideoProviders,
    caveMode: Boolean,
    privatePlayback: Boolean,
    offline: Boolean,
    continueStore: me.enivzoy.anilife.app.data.ContinueStore,
    relationCards: List<me.enivzoy.anilife.core.model.AnimeCard>,
    localEpisodes: List<LocalEpisode>,
    onOpen: (Long) -> Unit,
    onWatch: (Double?) -> Unit,
) {
    val aniListEntries by me.enivzoy.anilife.app.data.TrackingAccount.entries.collectAsState()
    val continueEntries by continueStore.entries.collectAsState()
    val watchedEpisodes = remember(aniListEntries, detail, caveMode) {
        val card = detail.toCard()
        if (caveMode) 0 else aniListEntries.firstOrNull { it.matches(card) }?.progress ?: 0
    }
    val continueProgress = if (privatePlayback) null else continueEntries.firstOrNull { it.anime.id == detail.id }?.progress
    val tabs = buildList {
        add(UiText.PLAYER_EPISODES)
        if (detail.characters.isNotEmpty()) add(UiText.DETAIL_CHARACTERS)
        if (relationCards.isNotEmpty()) add(UiText.DETAIL_ORDER)
    }
    var selectedTab by remember(detail.id) { mutableStateOf(UiText.PLAYER_EPISODES) }
    val activeTab = selectedTab.takeIf { it in tabs } ?: UiText.PLAYER_EPISODES
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val gutter = detailGutter(maxWidth)
        Column(Modifier.fillMaxWidth()) {
            if (tabs.size > 1) {
                GlassChoiceRow(
                    count = tabs.size, selected = tabs.indexOf(activeTab), height = 34.dp,
                    onSelect = { selectedTab = tabs[it] },
                    modifier = Modifier.padding(horizontal = gutter).widthIn(max = 142.dp * tabs.size),
                ) { index, selected ->
                    Text(uiText(tabs[index]), color = if (selected) AniLifeColors.Primary else AniLifeColors.Foreground,
                        fontSize = 13.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(18.dp))
            }
            when (activeTab) {
                UiText.PLAYER_EPISODES -> Box(Modifier.padding(horizontal = gutter)) {
                    EpisodeSection(
                        detail = detail,
                        providers = providers,
                        aniListWatchedEpisodes = watchedEpisodes,
                        offline = offline,
                        continueProgress = continueProgress,
                        localEpisodes = localEpisodes,
                    ) { episode -> onWatch(episode) }
                }
                UiText.DETAIL_CHARACTERS -> LazyRow(
                    contentPadding = PaddingValues(horizontal = gutter),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                ) {
                    itemsIndexed(detail.characters, key = { index, character -> "$index|${character.name}" }) { _, character ->
                        CharacterCard(character)
                    }
                }
                UiText.DETAIL_ORDER -> {
                    Text(uiText(UiText.DETAIL_ORDER_NOTE), color = AniLifeColors.MutedForeground, fontSize = 13.sp,
                        modifier = Modifier.padding(horizontal = gutter).padding(bottom = 12.dp))
                    AnimeRow(
                        title = uiText(UiText.DETAIL_RELATED),
                        items = (relationCards + detail.toCard()).distinctBy { it.id }.sortedWith(
                            compareBy({ it.year ?: Int.MAX_VALUE }, { it.id }),
                        ),
                        onOpen = onOpen,
                    )
                }
                else -> Unit
            }
        }
    }
}

private fun AnimeDetail.toCard() = me.enivzoy.anilife.core.model.AnimeCard(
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

@Composable
private fun CharacterCard(character: AnimeDetail.Character) {
    Column(
        modifier = Modifier.width(96.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        RemoteImage(
            url = character.image,
            contentDescription = character.name,
            modifier = Modifier.size(78.dp).clip(CircleShape),
            placeholderColor = AniLifeColors.CardHover,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = character.name,
            color = AniLifeColors.Foreground,
            fontSize = 12.sp,
            lineHeight = 16.sp,
            fontWeight = FontWeight.Medium,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
        val voiceActor = character.voiceActor
        if (!voiceActor.isNullOrBlank()) {
            Text(
                text = voiceActor,
                color = AniLifeColors.MutedForeground,
                fontSize = 10.sp,
                lineHeight = 14.sp,
                textAlign = TextAlign.Center,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun DetailSkeleton() {
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val gutter = detailGutter(maxWidth)
        val poster = detailPosterWidth(maxWidth)
        val wide = maxWidth >= 1100.dp
        Column(Modifier.fillMaxWidth().padding(horizontal = gutter).padding(top = if (wide) 104.dp else 70.dp)) {
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(24.dp)) {
                Shimmer(Modifier.width(poster).aspectRatio(2f / 3f), RoundedCornerShape(16.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    Shimmer(Modifier.fillMaxWidth(0.38f).height(18.dp), CircleShape)
                    Shimmer(Modifier.fillMaxWidth(0.78f).height(32.dp), RoundedCornerShape(8.dp))
                    Shimmer(Modifier.fillMaxWidth(0.52f).height(16.dp), CircleShape)
                    Shimmer(Modifier.fillMaxWidth(0.66f).height(44.dp), CircleShape)
                }
            }
            Spacer(Modifier.height(48.dp))
            repeat(3) {
                Shimmer(Modifier.fillMaxWidth(0.7f).height(14.dp), CircleShape)
                Spacer(Modifier.height(10.dp))
            }
        }
    }
}
