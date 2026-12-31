package me.enivzoy.anilife.app.player

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import me.enivzoy.anilife.mpv.EndReason
import me.enivzoy.anilife.mpv.Event
import me.enivzoy.anilife.mpv.Format
import me.enivzoy.anilife.mpv.Mpv
import me.enivzoy.anilife.mpv.MpvError
import me.enivzoy.anilife.mpv.PropertyValue
import me.enivzoy.anilife.mpv.defaultPlayerOptions
import me.enivzoy.anilife.app.data.AnimeSubtitleSource
import me.enivzoy.anilife.app.data.AudioLanguage
import me.enivzoy.anilife.app.data.AudioLanguages
import me.enivzoy.anilife.app.data.DiscordPlaybackInfo
import me.enivzoy.anilife.app.data.PlayerAction
import me.enivzoy.anilife.app.data.Presence
import me.enivzoy.anilife.app.data.SillyMode
import me.enivzoy.anilife.app.data.SubtitleAppearance
import java.io.File
import java.nio.file.Path
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread
import io.github.oshai.kotlinlogging.KotlinLogging
import me.enivzoy.anilife.core.diagnostics.ActionBreadcrumbs

private val logger = KotlinLogging.logger {}

private const val AUDIO_SWITCH_CONFIRM_TICKS = 12
private const val AUDIO_SWITCH_CONFIRM_INTERVAL_MS = 100L

data class PlayerSubtitleTrack(
    val id: Int,
    val label: String,
    val language: String?,
    val external: Boolean,
    val selected: Boolean,
    val externalFilename: String? = null,
)

/**
 * Picks the caption track to start with. mpv only auto-selects a track when its own `slang`
 * list matches, so a stream that only carries, say, Japanese captions would otherwise start
 * with the captions switched off even though the viewer asked for them.
 */
internal fun chooseSubtitleTrack(
    tracks: List<PlayerSubtitleTrack>,
    language: String,
): PlayerSubtitleTrack? {
    if (tracks.isEmpty()) return null
    val wanted = language.trim().lowercase().takeIf { it.isNotEmpty() && it != "none" }
        ?: return tracks.first()
    return tracks.firstOrNull { track -> subtitleLanguageMatches(track.language, wanted) }
        ?: tracks.first()
}

internal fun subtitleLanguageMatches(code: String?, wanted: String): Boolean {
    val detected = AudioLanguages.parse(code)
    val requested = AudioLanguages.parse(wanted)
    if (detected != null && requested != null) return audioLanguageMatches(detected, requested)
    val actual = code?.trim()?.lowercase()?.substringBefore('-')?.takeIf(String::isNotBlank) ?: return false
    val target = wanted.trim().lowercase().substringBefore('-')
    return actual == target
}

internal fun hwdecFor(gpuAcceleration: String): String = if (gpuAcceleration == "auto") "auto-copy-safe" else "no"

/**
 * Picks the best embedded track for a provider dub. Prefer a known non-Japanese track; if the
 * file has a Japanese default plus an unlabelled alternate, the alternate is the likely dub.
 */
internal fun preferredDubTrack(tracks: List<PlayerAudioTrack>, preferred: AudioLanguage? = null): PlayerAudioTrack? {
    // A generic Dub source can contain multiple dubbed languages. Match actual tracks only.
    if (preferred?.known == true && preferred.code != "ja") {
        chooseAudioTrack(tracks, preferred)?.let { return it }
    }
    val selected = tracks.firstOrNull { it.selected }
    if (selected?.language?.known == true && selected.language.code != "ja") return selected
    tracks.firstOrNull { it.language.known && it.language.code != "ja" }?.let { return it }
    return if (selected?.language?.known == true && selected.language.code == "ja") {
        tracks.firstOrNull { !it.selected && !it.language.known }
    } else {
        null
    }
}

internal fun withHwdec(options: List<Pair<String, String>>, hwdec: String): List<Pair<String, String>> =
    options.filterNot { it.first == "hwdec" } + ("hwdec" to hwdec)

internal val lightweightBufferKeys = setOf(
    "cache-secs",
    "demuxer-max-bytes",
    "demuxer-max-back-bytes",
    "demuxer-lavf-o",
    "stream-lavf-o",
)

internal fun bufferedPlayerOptions(experimental: Boolean, bufferSize: String = "auto"): List<Pair<String, String>> {
    if (!experimental) {
        return defaultPlayerOptions().filterNot { (name, _) -> name in lightweightBufferKeys } + ("cache" to "no")
    }
    val overrides = when (bufferSize) {
        "small" -> mapOf(
            "cache-secs" to "45",
            "demuxer-max-bytes" to "50MiB",
            "demuxer-max-back-bytes" to "16MiB",
        )
        "medium" -> mapOf(
            "cache-secs" to "120",
            "demuxer-max-bytes" to "150MiB",
            "demuxer-max-back-bytes" to "50MiB",
        )
        "large" -> mapOf(
            "cache-secs" to "300",
            "demuxer-max-bytes" to "400MiB",
            "demuxer-max-back-bytes" to "120MiB",
        )
        else -> return defaultPlayerOptions()
    }
    return defaultPlayerOptions().map { option -> overrides[option.first]?.let { option.first to it } ?: option }
}

// A few servers return a playable bumper instead of the requested full episode.
internal fun isEpisodeBumper(url: String, episodeMinutes: Int?, seconds: Double): Boolean =
    episodeMinutes != null && episodeMinutes >= 3 && seconds > 0 && seconds <= 15 &&
        (url.startsWith("https://", true) || url.startsWith("http://", true))

/**
 * Drives libmpv for the player screen.
 *
 * mpv renders directly into two alternating Skia bitmaps under the controls. Transport
 * state comes back through mpv property observation, so the seek bar, play/pause icon and end
 * time follow the real playback instead of a simulated clock.
 */
class MpvPlaybackEngine(
    url: String,
    headers: Map<String, String> = emptyMap(),
    externalAudioUrl: String? = null,
    fallbackDurationSeconds: Double = 0.0,
    serverSubtitles: List<AnimeSubtitleSource> = emptyList(),
    private val startPositionSeconds: Double = 0.0,
    private val subtitlesByDefault: Boolean = true,
    private val subtitleLanguage: String = "en",
    subtitleAppearance: SubtitleAppearance = SubtitleAppearance(),
    private val renderWidth: Int = 1280,
    private val renderHeight: Int = 720,
    private val renderFormat: String = "bgra",
    private val playbackBufferSize: String = "auto",
    private val gpuAcceleration: String = "off",
    private val experimentalBuffering: Boolean = true,
    private val preferredAudioLanguage: AudioLanguage? = null,
    private val preferredAudioIsDub: Boolean = false,
    /** Series metadata needed for Rich Presence; playback state is supplied by this engine. */
    private var presenceInfo: DiscordPlaybackInfo? = null,
    private val onPresence: (Presence?) -> Unit = {},
    private val onRollback: (failedUrl: String, restoredUrl: String) -> Unit = { _, _ -> },
    private val onSourceFailure: (String, String) -> Unit = { _, _ -> },
    private val normalizeVolume: Boolean = false,
    trackLanguages: List<String> = emptyList(),
    private val defaultDubLanguage: AudioLanguage? = null,
    private val episodeMinutes: Int? = null,
) : AutoCloseable {

    private val audioUrl = externalAudioUrl

    var positionSeconds by mutableStateOf(0.0)
        private set
    var durationSeconds by mutableStateOf(fallbackDurationSeconds)
        private set
    var isPlaying by mutableStateOf(true)
        private set
    internal val frames = VideoFrames(renderWidth.coerceAtLeast(16), renderHeight.coerceAtLeast(16))
    /** A detached snapshot for callers that need to keep a frame beyond the draw pass. */
    val videoFrame: ImageBitmap? get() = frames.snapshot()
    var isLoading by mutableStateOf(true)
        private set
    var pausedForCache by mutableStateOf(false)
        private set
    @Volatile private var lastInputNanos = 0L
    internal val receivingMedia: Boolean
        get() = lastInputNanos.let { it != 0L && System.nanoTime() - it in 0L..3_000_000_000L }
    var bufferedSeconds by mutableStateOf(0)
        private set
    var hasEnded by mutableStateOf(false)
        private set
    var error by mutableStateOf<String?>(null)
        private set
    @Volatile internal var workerFailed = false
        private set
    var subtitleTracks by mutableStateOf<List<PlayerSubtitleTrack>>(emptyList())
        private set
    var audioTracks by mutableStateOf<List<PlayerAudioTrack>>(emptyList())
        private set
    var switchError by mutableStateOf<String?>(null)
        private set
    var audioSwitchPending by mutableStateOf(false)
        private set
    var isMuted by mutableStateOf(false)
        private set
    var subtitleDelaySeconds by mutableStateOf(0.0)
        private set

    val currentUrl: String get() = sourceUrl
    // the source mpv actually opened; may lag currentUrl while a switch is loading
    val currentLoadedUrl: String? get() = loadedUrl

    // The selected embedded track is the only authoritative answer once tracks are loaded. An
    // unlabelled selected track must stay unknown rather than borrowing the source's role/language.
    val currentAudioLanguage: AudioLanguage?
        get() = audioTracks.firstOrNull { it.selected }?.language
            ?: sourceAudioLanguage

    private val closed = AtomicBoolean(false)
    @Volatile private var player: Mpv? = null
    @Volatile private var surface: Mpv.SoftwareVideoSurface? = null
    @Volatile private var worker: Thread? = null
    @Volatile private var sourceUrl = url
    @Volatile private var openingAt = 0L
    @Volatile private var openedInMs: Long? = null

    private fun openStream(mpv: Mpv, url: String) {
        openedInMs = null
        lastInputNanos = 0L
        openingAt = System.nanoTime()
        mpv.loadfile(url)
    }

    internal fun readStats(): PlaybackSnapshot? {
        val current = player ?: return null
        if (closed.get() || isLoading || hasEnded) return null
        return current.readPlaybackSnapshot(bufferedSeconds, openedInMs)
    }
    @Volatile private var sourceHeaders = headers
    @Volatile private var sourceSubtitles = serverSubtitles
    @Volatile private var sourceAudioLanguage = preferredAudioLanguage
    @Volatile private var sourceAudioIsDub = preferredAudioIsDub
    @Volatile private var sourceLanguages = trackLanguages
    @Volatile private var loadedUrl: String? = null
    @Volatile private var externalAudioAttached = false
    @Volatile private var lastGoodSource: LoadedSource? = null
    @Volatile private var pendingRestore: PlaybackRestore? = null
    @Volatile private var pendingSwitchLabel: String? = null
    @Volatile private var rollingBack = false
    @Volatile private var allowRollback = true
    @Volatile private var previousAudioTrackId: Int? = null
    private val audioSwitchGeneration = AtomicInteger()
    private data class LoadedSource(
        val url: String,
        val headers: Map<String, String>,
        val subtitles: List<AnimeSubtitleSource>,
        val language: AudioLanguage?,
        val isDub: Boolean,
        val languages: List<String>,
    )
    @Volatile private var activeSubtitleAppearance = subtitleAppearance
    @Volatile private var lastPresenceReportAt = 0L
    @Volatile private var state = "idle"
    private val positionClock = PositionClock()
    // UI requests race FileLoaded on the mpv event thread. Keep only the latest intent,
    // separate from the clock that drives watch history and presence.
    private val seekLock = Any()
    private var queuedSeek: Double? = null
    // mpv can expose track-list before FileLoaded applies defaults. A user's last
    // choice for this load (including "no") must win over those defaults.
    private var queuedSubtitle: String? = null

    @Synchronized
    fun start() {
        if (worker != null || closed.get()) return
        SillyMode.pause()
        transition("loading")
        worker = thread(name = "AniLife-playback", isDaemon = true) { runPlayback() }
    }

    private fun transition(next: String, detail: String = "") {
        if (state == next && detail.isBlank()) return
        state = next
        logger.info { if (detail.isBlank()) "mpv state=$next" else "mpv state=$next $detail" }
    }

    private fun runPlayback() {
        try {
            val hwdec = hwdecFor(gpuAcceleration)
            val mpv = createMpvWithFallback(sourceHeaders, hwdec)
            player = mpv
            if (closed.get()) return
            if (normalizeVolume) {
                try {
                    mpv.command("af", "add", NORMALIZATION_FILTER)
                } catch (failure: Exception) {
                    logger.warn { "Normalization unavailable: ${failure.javaClass.simpleName}" }
                    switchError = "Volume normalization is unavailable on this player."
                }
            }
            applySubtitleAppearanceTo(mpv, activeSubtitleAppearance)
            mpv.observeDouble("time-pos")
            mpv.observeDouble("duration")
            mpv.observeFlag("pause")
            // Older mpv builds may lack one of the optional cache properties.
            runCatching { mpv.observeFlag("paused-for-cache") }
            runCatching { mpv.observeDouble("demuxer-cache-duration") }
            runCatching { mpv.observeDouble("cache-speed") }
            mpv.observeFlag("mute")
            mpv.observeProperty("aid", Format.STRING)
            mpv.observeProperty("sid", Format.STRING)
            mpv.observeProperty("track-list/count", Format.INT64)
            mpv.startEvents(::onEvent)
            val target = mpv.createSoftwareVideoSurface(renderWidth, renderHeight, renderFormat)
            surface = target
            if (closed.get()) return
            openStream(mpv, sourceUrl)

            var nextFrameAt = System.nanoTime()
            while (!closed.get()) {
                if (target.needsRender()) {
                    // update() consumes the pending frame flag. Render it even if we had to wait.
                    val waitNanos = nextFrameAt - System.nanoTime()
                    if (waitNanos > 0) java.util.concurrent.TimeUnit.NANOSECONDS.sleep(waitNanos)
                    if (closed.get()) break
                    nextFrameAt = System.nanoTime() + 1_000_000_000L / 30
                    frames.render(target::renderInto)
                } else {
                    Thread.sleep(8L)
                }
            }
        } catch (failure: Throwable) {
            if (closed.get()) return
            workerFailed = true
            error = failure.message?.takeIf(String::isNotBlank)
                ?: failure::class.simpleName
                ?: "Playback failed"
            val code = (failure as? MpvError)?.code
            // A missing native runtime cannot be repaired by trying every server.
            if (player != null && failure !is LinkageError) {
                onSourceFailure(sourceUrl, "engine=${failure.javaClass.simpleName} code=$code")
            }
            transition("error", listOfNotNull(code?.let { "code=$it" }, error).joinToString(" ").ifBlank { "playback failed" })
            logger.error(failure) { "mpv playback failed code=$code" }
            isLoading = false
        } finally {
            release()
        }
    }

    @Volatile private var rejectedClip = false

    private fun rejectClip(seconds: Double): Boolean {
        if (!isEpisodeBumper(sourceUrl, episodeMinutes, seconds)) return false
        if (!rejectedClip) {
            rejectedClip = true
            loadedUrl = null
            isLoading = false
            isPlaying = false
            error = "This server returned a short clip instead of the episode."
            runCatching { player?.setPaused(true) }
            onSourceFailure(sourceUrl, "short episode clip (${seconds.toInt()}s)")
        }
        return true
    }

    private fun onEvent(event: Event) {
        if (closed.get()) return
        if (rejectedClip) return
        when (event) {
            is Event.PropertyChange -> when (event.name) {
                "time-pos" -> (event.value as? PropertyValue.DoubleValue)?.value?.let {
                    val position = it.coerceAtLeast(0.0)
                    synchronized(seekLock) {
                        if (!isLoading && positionClock.offer(position)) positionSeconds = position
                    }
                    reportPresence()
                }
                "duration" -> (event.value as? PropertyValue.DoubleValue)?.value?.let {
                    if (it.isFinite() && it > 0.0 && loadedUrl == sourceUrl) {
                        if (isEpisodeBumper(sourceUrl, episodeMinutes, it)) {
                            // A property event from the outgoing file can arrive after a switch.
                            rejectClip(player?.getDoubleProperty("duration") ?: return)
                            return
                        }
                        durationSeconds = it
                        reportPresence(force = true)
                    }
                }
                "pause" -> (event.value as? PropertyValue.Flag)?.value?.let {
                    synchronized(seekLock) { positionClock.flush() }
                    isPlaying = !it
                    transition(if (it) "idle" else "playing")
                    SillyMode.paused(it)
                    reportPresence(force = true)
                }
                "mute" -> (event.value as? PropertyValue.Flag)?.value?.let { isMuted = it }
                "paused-for-cache" -> pausedForCache = (event.value as? PropertyValue.Flag)?.value == true
                "cache-speed" -> {
                    val speed = (event.value as? PropertyValue.DoubleValue)?.value ?: 0.0
                    if (speed > 0.0) lastInputNanos = System.nanoTime()
                }
                "demuxer-cache-duration" -> {
                    val seconds = (event.value as? PropertyValue.DoubleValue)?.value ?: 0.0
                    if (seconds.isFinite() && seconds.toInt() > bufferedSeconds) lastInputNanos = System.nanoTime()
                    bufferedSeconds = if (seconds.isFinite()) seconds.toInt().coerceAtLeast(0) else 0
                }
                "aid", "sid", "track-list/count" -> refreshTracks()
            }
            Event.FileLoaded -> {
                val duration = player?.getDoubleProperty("duration")?.takeIf { it.isFinite() && it > 0.0 }
                if (duration != null && rejectClip(duration)) return
                openedInMs = (System.nanoTime() - openingAt) / 1_000_000L
                val firstLoad = lastGoodSource == null
                synchronized(seekLock) { positionClock.reset() }
                transition("playing")
                ActionBreadcrumbs.record("Started playback")
                if (!externalAudioAttached) {
                    audioUrl?.takeIf(String::isNotBlank)?.let { external ->
                        externalAudioAttached = true
                        runCatching { player?.addExternalAudio(external) }
                            .onFailure { logger.warn { "mpv external audio failed: ${it.message}" } }
                    }
                }
                player?.getFlagProperty("pause")?.let { isPlaying = !it }
                duration?.let { durationSeconds = it }
                refreshTracks()
                player?.let(::applyDefaultSubtitlesInternal)
                providerSubtitleForLoad()?.let(::addSubtitle)
                lastGoodSource = LoadedSource(sourceUrl, sourceHeaders, sourceSubtitles, sourceAudioLanguage, sourceAudioIsDub, sourceLanguages)
                pendingSwitchLabel = null
                rollingBack = false
                val restore = pendingRestore
                restore?.let { player?.let { mpv -> applyRestore(mpv, restore) } }
                synchronized(seekLock) {
                    if (closed.get()) return
                    val resume = if (firstLoad) startPositionSeconds else restore?.positionSeconds
                    val target = queuedSeek ?: resume?.takeIf { it > 0.0 }
                    queuedSeek = null
                    pendingRestore = null
                    queuedSubtitle?.let { selection ->
                        queuedSubtitle = null
                        player?.let { applySubtitleSelection(it, selection) }
                    }
                    if (target != null) performSeek(target)
                    loadedUrl = sourceUrl
                    isLoading = false
                }
                refreshTracks()
                // A replacement may be the first source to open. applyRestore already selected its audio.
                if (firstLoad && restore == null) {
                    applyPreferredAudioInternal(preferredAudioLanguage, preferredAudioIsDub)
                }
                reportPresence(force = true)
            }
            is Event.EndFile -> {
                synchronized(seekLock) { positionClock.reset() }
                pausedForCache = false
                bufferedSeconds = 0
                if (event.reason == EndReason.EOF && loadedUrl == sourceUrl) {
                    isLoading = false
                    isPlaying = false
                    positionSeconds = durationSeconds
                    hasEnded = true
                    transition("idle")
                } else if (event.reason == EndReason.ERROR) {
                    val failedUrl = sourceUrl
                    if (allowRollback && rollBackAfterFailedSwitch()) {
                        isLoading = true
                        onRollback(failedUrl, sourceUrl)
                    } else {
                        isLoading = false
                        error = event.error ?: "mpv could not play this stream"
                        onSourceFailure(failedUrl, "mpv end-file error code=${event.code}")
                        val code = event.code
                        logger.error { "mpv end-file error code=$code error=$error" }
                        transition("error", "code=$code $error")
                    }
                } else if (pendingRestore == null) {
                    isLoading = false
                }
                if (!isLoading || event.reason == EndReason.ERROR) {
                    synchronized(seekLock) {
                        // A failed source may be retried or replaced for this same episode.
                        if (event.reason != EndReason.ERROR) queuedSeek = null
                        queuedSubtitle = null
                    }
                }
                if (!isLoading) onPresence(null)
            }
            is Event.Log -> {
                val level = event.level
                val msg = event.text
                if (level == "error" || level == "fatal") logger.error { "mpv[$level]: $msg" }
                else if (level == "warn") logger.warn { "mpv[$level]: $msg" }
            }
            else -> Unit
        }
    }

    /** Keeps presence metadata current when the episode changes without swapping the stream. */
    fun setPresenceInfo(info: DiscordPlaybackInfo?) {
        presenceInfo = info
        reportPresence(force = true)
    }

    /** Feeds the Discord worker a playback-state snapshot; caller throttles position-only drift. */
    private fun reportPresence(force: Boolean = false) {
        if (closed.get()) return
        val info = presenceInfo ?: return
        val now = System.currentTimeMillis()
        if (!force && now - lastPresenceReportAt < 1_000L) return
        lastPresenceReportAt = now
        onPresence(
            Presence(
                animeId = info.animeId,
                title = info.title,
                episode = info.episode,
                episodeTitle = info.episodeTitle,
                total = info.total,
                cover = info.cover,
                position = positionSeconds,
                duration = durationSeconds,
                paused = !isPlaying,
                embedded = info.embedded,
            ),
        )
    }

    fun togglePause() {
        val playing = !isPlaying
        isPlaying = playing
        player?.setPaused(!playing)
        reportPresence(force = true)
    }

    fun runPlayerAction(action: PlayerAction) {
        when (action) {
            PlayerAction.SEEK_FORWARD_5 -> return seekRelative(5.0)
            PlayerAction.SEEK_BACKWARD_5 -> return seekRelative(-5.0)
            PlayerAction.SEEK_FORWARD_10 -> return seekRelative(10.0)
            PlayerAction.SEEK_BACKWARD_10 -> return seekRelative(-10.0)
            else -> Unit
        }
        val mpv = player ?: return
        when (action) {
            PlayerAction.PLAY_PAUSE -> mpv.command("cycle", "pause")
            PlayerAction.VOLUME_UP -> mpv.command("add", "volume", "5")
            PlayerAction.VOLUME_DOWN -> mpv.command("add", "volume", "-5")
            PlayerAction.MUTE -> mpv.command("cycle", "mute")
            PlayerAction.FULLSCREEN -> Unit
            PlayerAction.TOGGLE_PIP -> Unit
            PlayerAction.SUBTITLE_DELAY_LATER -> {
                mpv.command("add", "sub-delay", "0.1")
                subtitleDelaySeconds += 0.1
            }
            PlayerAction.SUBTITLE_DELAY_EARLIER -> {
                mpv.command("add", "sub-delay", "-0.1")
                subtitleDelaySeconds -= 0.1
            }
            PlayerAction.SPEED_UP -> mpv.command("add", "speed", "0.1")
            PlayerAction.SPEED_DOWN -> mpv.command("add", "speed", "-0.1")
            PlayerAction.FRAME_STEP_FORWARD -> stepFrame(mpv, 1)
            PlayerAction.FRAME_STEP_BACKWARD -> stepFrame(mpv, -1)
            PlayerAction.TAKE_SCREENSHOT -> Unit
            else -> Unit
        }
    }

    private fun stepFrame(mpv: Mpv, direction: Int) {
        mpv.command("set", "pause", "yes")
        mpv.command(if (direction > 0) "frame-step" else "frame-back-step")
    }

    fun screenshotTo(path: Path): Boolean {
        val mpv = player ?: return false
        return runCatching { mpv.screenshotToFile(path.toString()) }.isSuccess
    }

    fun seekTo(seconds: Double) = requestSeek(seconds, relative = false)

    fun seekRelative(deltaSeconds: Double) = requestSeek(deltaSeconds, relative = true)

    private fun requestSeek(seconds: Double, relative: Boolean) {
        if (!seconds.isFinite()) return
        synchronized(seekLock) {
            if (closed.get() || hasEnded || error != null) return
            if (isLoading) {
                val base = queuedSeek ?: pendingRestore?.positionSeconds ?: startPositionSeconds
                queuedSeek = (if (relative) base + seconds else seconds).coerceAtLeast(0.0)
                return
            }
            if (loadedUrl != sourceUrl || !performSeek(seconds, relative)) return
        }
        reportPresence(force = true)
    }

    private fun performSeek(seconds: Double, relative: Boolean = false): Boolean {
        val mpv = player ?: return false
        val target = restorePosition(if (relative) positionSeconds + seconds else seconds, durationSeconds)
        if (!target.isFinite()) return false
        try {
            if (relative) mpv.seekRelative(seconds) else mpv.seekTo(target)
        } catch (failure: IllegalStateException) {
            // A stream can become unavailable even after FileLoaded. Keep the last real position.
            logger.warn { "mpv rejected seek: ${failure.message}" }
            return false
        }
        positionClock.seekAccepted(target)
        positionSeconds = target
        return true
    }

    fun selectSubtitleTrack(id: Int?) {
        val selection = id?.toString() ?: "no"
        synchronized(seekLock) {
            if (closed.get()) return
            if (loadedUrl == null) {
                queuedSubtitle = selection
                return
            }
        }
        player?.let { applySubtitleSelection(it, selection) }
        refreshTracks()
    }

    private fun applySubtitleSelection(mpv: Mpv, selection: String) {
        try {
            mpv.setPropertyValue("sid", selection)
            if (selection != "no") mpv.setPropertyValue("sub-visibility", "yes")
        } catch (_: IllegalStateException) {
            switchError = "Couldn't select the subtitle track."
        }
    }

    fun selectAudioTrack(id: Int?) {
        val mpv = player
        if (mpv == null) {
            switchError = "The player is not ready yet."
            return
        }
        val generation = audioSwitchGeneration.incrementAndGet()
        previousAudioTrackId = audioTracks.firstOrNull { it.selected }?.id
        audioSwitchPending = true
        switchError = null
        val result = runCatching { mpv.setPropertyValue("aid", id?.toString() ?: "no") }
        if (result.isFailure) {
            finishAudioSwitch(generation, id, result.exceptionOrNull())
            return
        }
        refreshTracks()
        thread(name = "AniLife-audio-confirm", isDaemon = true) {
            repeat(AUDIO_SWITCH_CONFIRM_TICKS) {
                Thread.sleep(AUDIO_SWITCH_CONFIRM_INTERVAL_MS)
                if (audioSwitchGeneration.get() != generation) return@thread
                refreshTracks()
                val active = runCatching { mpv.getStringProperty("aid")?.trim() }.getOrNull()
                val selected = audioTracks.firstOrNull { it.selected }?.id
                val matches = if (id == null) {
                    active == null || active == "no" || selected == null
                } else {
                    active?.toIntOrNull() == id || selected == id
                }
                if (matches) {
                    if (audioSwitchGeneration.get() == generation) {
                        previousAudioTrackId = null
                        audioSwitchPending = false
                        switchError = null
                    }
                    return@thread
                }
            }
            finishAudioSwitch(generation, id, null)
        }
    }

    /** Applies a provider/source audio preference without reloading the current stream. */
    fun selectAudioForSource(language: AudioLanguage?, isDub: Boolean) {
        switchError = null
        val applied = applyPreferredAudioInternal(language, isDub)
        if (!applied && audioTracks.size > 1) {
            switchError = "This stream doesn't expose a matching audio track."
        }
    }

    private fun finishAudioSwitch(generation: Int, requested: Int?, failure: Throwable?) {
        if (audioSwitchGeneration.get() != generation) return
        audioSwitchPending = false
        switchError = "Couldn't switch to that audio track. Keeping the previous audio."
        logger.warn { "audio switch failed requested=$requested reason=${failure?.message ?: "mpv did not select the track"}" }
        previousAudioTrackId?.let { previous ->
            runCatching { player?.setPropertyValue("aid", previous.toString()) }
        }
        previousAudioTrackId = null
        refreshTracks()
    }

    private fun applyPreferredAudioInternal(language: AudioLanguage?, isDub: Boolean): Boolean {
        val mpv = player ?: return false
        if (audioTracks.isEmpty()) return false
        // A single audio track is the stream's audio by definition; there is nothing to switch.
        if (audioTracks.size == 1) return true
        val track = when {
            language?.known == true -> chooseAudioTrack(audioTracks, language)
                ?: if (isDub) preferredDubTrack(audioTracks, defaultDubLanguage) else null
            isDub -> preferredDubTrack(audioTracks, defaultDubLanguage)
            else -> audioTracks.firstOrNull { it.language.code == "ja" }
        } ?: return false
        if (!track.selected) {
            runCatching { mpv.setPropertyValue("aid", track.id.toString()) }
                .onFailure { logger.warn { "could not select preferred audio track=${track.id}: ${it.message}" } }
        }
        return true
    }

    // loadfile keeps volume, speed and mute alive; a failed load falls back to the last good stream
    fun switchSource(
        url: String,
        headers: Map<String, String>,
        subtitles: List<AnimeSubtitleSource>,
        audioLanguage: AudioLanguage?,
        label: String? = null,
        audioIsDub: Boolean = false,
        allowRollback: Boolean = true,
        retry: Boolean = false,
        trackLanguages: List<String> = emptyList(),
    ) {
        if (url.isBlank() || (url == sourceUrl && !retry)) return
        synchronized(this) {
            synchronized(seekLock) {
                // A seek belongs to the episode, but track IDs belong to the old source.
                queuedSubtitle = null
                isLoading = true
                loadedUrl = null
            }
            // An unlabelled dub keeps the stream's own default track instead of guessing.
            val wantedAudio = when {
                audioLanguage == null -> currentAudioLanguage
                audioLanguage.known -> audioLanguage
                else -> null
            }
            // If a fallback also fails before FileLoaded, preserve the original
            // transport position and subtitle choice across all remaining attempts.
            val prior = pendingRestore
            pendingRestore = PlaybackRestore(
                positionSeconds = prior?.positionSeconds
                    ?: if (lastGoodSource == null) startPositionSeconds else positionSeconds,
                // a switch before the first successful load should still autoplay
                paused = prior?.paused ?: (!rejectedClip && !isPlaying && lastGoodSource != null),
                subtitlePreference = prior?.subtitlePreference ?: subtitlePreference(),
                audioLanguage = wantedAudio,
                audioIsDub = audioIsDub,
            )
            pendingSwitchLabel = label
            this.allowRollback = allowRollback
            pausedForCache = false
            bufferedSeconds = 0
            sourceUrl = url
            if (rejectedClip && pendingRestore?.paused != true) runCatching { player?.setPaused(false) }
            rejectedClip = false
            sourceHeaders = headers
            sourceSubtitles = subtitles
            sourceAudioLanguage = audioLanguage
            sourceAudioIsDub = audioIsDub
            sourceLanguages = trackLanguages
            switchError = null
            rollingBack = false
            error = null
            hasEnded = false
            audioSwitchGeneration.incrementAndGet()
            audioSwitchPending = false
            audioTracks = emptyList()
            subtitleTracks = emptyList()
            val mpv = player
            if (mpv != null) {
                applyHeaders(mpv, headers)
                // loadfile(replace) releases file-local tracks. sub-remove fails before FileLoaded
                // and when the active track is embedded rather than external.
                transition("loading", "switch")
                openStream(mpv, url)
            }
        }
    }

    /**
     * Applies the "show captions by default" and "preferred caption language" settings to the
     * current file. Called when the file finishes loading and whenever those settings change
     * during playback.
     */
    fun applyDefaultSubtitles() {
        val mpv = player ?: return
        refreshTracks()
        applyDefaultSubtitlesInternal(mpv)
    }

    internal fun providerSubtitleForLoad(): AnimeSubtitleSource? {
        // A fallback can have a transport restore before any source has offered captions.
        val preference = pendingRestore?.subtitlePreference
        if (preference == "off" || (preference == null && !subtitlesByDefault)) return null
        val language = preference ?: subtitleLanguage
        if (findSubtitleTrack(language) != null) return null
        return sourceSubtitles.firstOrNull { subtitleLanguageMatches(it.detectedLanguage, language) }
            ?: sourceSubtitles.firstOrNull()?.takeIf { preference == null && subtitleTracks.isEmpty() }
    }

    private fun applyDefaultSubtitlesInternal(mpv: Mpv) {
        if (!subtitlesByDefault) {
            runCatching { mpv.setPropertyValue("sid", "no") }
            return
        }
        val track = findSubtitleTrack(subtitleLanguage)
            ?: subtitleTracks.firstOrNull { it.selected }
            ?: chooseSubtitleTrack(subtitleTracks, subtitleLanguage) ?: return
        if (track.selected) return
        runCatching { mpv.setPropertyValue("sid", track.id.toString()) }
    }

    fun addSubtitle(source: AnimeSubtitleSource) {
        val mpv = player ?: return
        try {
            mpv.addSubtitle(source.url, source.label, source.detectedLanguage ?: source.language, select = true)
            refreshTracks()
            switchError = null
        } catch (failure: Exception) {
            logger.warn { "Could not load a subtitle track: ${failure.javaClass.simpleName}" }
            switchError = "Couldn't load the selected subtitle track."
        }
    }

    fun setVolume(volume: Int) {
        player?.setVolume(volume)
    }

    fun setSpeed(speed: Double) {
        player?.setSpeed(speed)
    }

    // One bounded retry at the actual playhead. Keep the existing decoder, track
    // selection and output surface alive while mpv refills from the current source.
    fun recoverBuffer(expectedUrl: String) {
        if (closed.get() || !isPlaying || isLoading || hasEnded || currentLoadedUrl != expectedUrl) return
        val mpv = player ?: return
        if (positionSeconds <= 0 || mpv.getFlagProperty("seekable") != true) return
        try {
            mpv.seekTo(positionSeconds)
        } catch (failure: Exception) {
            logger.warn { "Playback recovery unavailable: ${failure.javaClass.simpleName}" }
        }
    }

    fun setMute(muted: Boolean) {
        isMuted = muted
        player?.setPropertyValue("mute", if (muted) "yes" else "no")
    }

    /** Shifts the subtitles earlier (negative) or later (positive), in seconds. */
    fun shiftSubtitles(seconds: Double) {
        if (!seconds.isFinite() || closed.get()) return
        try {
            player?.setPropertyValue("sub-delay", seconds.toString())
            subtitleDelaySeconds = seconds
        } catch (failure: IllegalStateException) {
            logger.warn { "mpv could not update subtitle delay" }
        }
    }

    fun setContentScale(scale: String) {
        player?.setPropertyValue("keepaspect", if (scale == "fill") "no" else "yes")
        player?.setPropertyValue("panscan", if (scale == "crop") "1" else "0")
    }

    fun applySubtitleAppearance(appearance: SubtitleAppearance) {
        activeSubtitleAppearance = appearance
        player?.let { applySubtitleAppearanceTo(it, appearance) }
    }

    private fun applySubtitleAppearanceTo(mpv: Mpv, appearance: SubtitleAppearance) {
        subtitleAppearanceOptions(appearance)
            .filterNot { it.first == "sub-fonts-dir" }
            .forEach { (name, value) -> mpv.setPropertyValue(name, value) }
    }

    private fun applyRestore(mpv: Mpv, restore: PlaybackRestore) {
        applyPreferredAudioInternal(restore.audioLanguage, restore.audioIsDub)
        when (val preference = restore.subtitlePreference) {
            null -> Unit
            "off" -> runCatching { mpv.setPropertyValue("sid", "no") }
            else -> findSubtitleTrack(preference)?.let { track ->
                runCatching {
                    mpv.setPropertyValue("sid", track.id.toString())
                    mpv.setPropertyValue("sub-visibility", "yes")
                }
            }
        }
        if (restore.paused) {
            runCatching { mpv.setPaused(true) }
            isPlaying = false
        }
    }

    private fun findSubtitleTrack(language: String): PlayerSubtitleTrack? =
        subtitleTracks.firstOrNull { it.selected && subtitleLanguageMatches(it.language, language) }
            ?: subtitleTracks.firstOrNull { subtitleLanguageMatches(it.language, language) }

    private fun subtitlePreference(): String? = when {
        subtitleTracks.isEmpty() -> null
        subtitleTracks.none(PlayerSubtitleTrack::selected) -> "off"
        else -> subtitleTracks.first(PlayerSubtitleTrack::selected).language
    }

    private fun rollBackAfterFailedSwitch(): Boolean {
        val good = lastGoodSource ?: return false
        val mpv = player ?: return false
        val restore = pendingRestore?.copy(audioLanguage = good.language, audioIsDub = good.isDub) ?: return false
        if (rollingBack || good.url == sourceUrl) return false
        val failedLabel = pendingSwitchLabel
        rollingBack = true
        switchError = if (failedLabel != null) {
            "Couldn't switch to $failedLabel. Keeping the previous stream."
        } else {
            "Couldn't switch the audio. Keeping the previous stream."
        }
        sourceUrl = good.url
        sourceHeaders = good.headers
        sourceSubtitles = good.subtitles
        sourceAudioLanguage = good.language
        sourceAudioIsDub = good.isDub
        sourceLanguages = good.languages
        pendingRestore = restore
        applyHeaders(mpv, good.headers)
        error = null
        loadedUrl = null
        transition("loading", "rollback")
        openStream(mpv, good.url)
        return true
    }

    private fun applyHeaders(mpv: Mpv, headers: Map<String, String>) {
        runCatching { mpv.setPropertyValue("http-header-fields", httpHeaderFields(headers)) }
    }

    private fun refreshTracks() {
        val text = runCatching { player?.getStringProperty("track-list") }.getOrNull() ?: return
        val tracks = trackListElements(text)
        subtitleTracks = parseSubtitleTracks(tracks)
        audioTracks = parseAudioTracks(tracks).withProviderLanguages(sourceLanguages)
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        audioSwitchGeneration.incrementAndGet()
        audioSwitchPending = false
        onPresence(null)
        // The worker owns teardown in finally, including a close during startup. Never block
        // the Compose event thread or free a native handle still in use by the worker.
        if (!java.awt.EventQueue.isDispatchThread() && Thread.currentThread() !== worker) {
            worker?.join(3_000L)
        }
    }

    @Synchronized
    private fun release() {
        transition("idle")
        frames.close()
        surface?.let { runCatching { it.close() } }
        surface = null
        player?.let { runCatching { it.shutdown() } }
        player = null
    }

    private fun playbackOptions(headers: Map<String, String>, hwdec: String): List<Pair<String, String>> {
        val options = bufferedPlayerOptions(experimentalBuffering, playbackBufferSize)
        return withHwdec(options, hwdec).toMutableList().apply {
            // Captions are drawn into the rendered frame, so they follow these options too.
            add("sub-visibility" to "yes")
            if (experimentalBuffering) add("cache-pause-wait" to "2")
            addAll(subtitleAppearanceOptions(activeSubtitleAppearance))
            add("sub-ass-override" to "no")
            subtitleLanguage.trim().lowercase()
                .takeIf { it.isNotEmpty() && it != "none" }
                ?.let { add("slang" to it) }
            val fields = httpHeaderFields(headers)
            if (fields.isNotEmpty()) add("http-header-fields" to fields)
        }
    }

    private fun createMpvWithFallback(headers: Map<String, String>, hwdec: String): Mpv {
        try {
            return Mpv(initialOptions = playbackOptions(headers, hwdec))
        } catch (e: Exception) {
            if (hwdec != "no") {
                System.err.println("mpv[warn]: GPU decoding was disabled; falling back to CPU decoding.")
                logger.warn(e) { "GPU decoding initialization failed; falling back to CPU decoding" }
                return Mpv(initialOptions = playbackOptions(headers, "no"))
            }
            throw e
        }
    }
}

internal const val NORMALIZATION_FILTER = "@anilife-normalize:lavfi=[dynaudnorm=f=100:g=5:m=3:p=0.9]"

internal fun httpHeaderFields(headers: Map<String, String>): String =
    headers.entries
        .filter { it.key.isNotBlank() && it.value.isNotBlank() }
        .joinToString(",") { (name, value) -> "$name: ${value.replace(',', ' ').replace('\n', ' ')}" }

internal fun subtitleAppearanceOptions(appearance: SubtitleAppearance): List<Pair<String, String>> {
    val position = appearance.verticalOffset.coerceIn(0f, 30f)
    return buildList {
        add("sub-font" to appearance.fontFamily)
        add("sub-scale" to appearance.scale.coerceIn(0.5f, 2f).toString())
        add("sub-color" to mpvSubtitleColor(appearance.textColor, appearance.textOpacity))
        add("sub-back-color" to mpvSubtitleColor(appearance.backgroundColor, appearance.backgroundOpacity))
        add("sub-border-color" to "#FF000000")
        add("sub-border-size" to if (appearance.edgeStyle == "outline") "2.5" else "0")
        add("sub-shadow-color" to "#CC000000")
        add("sub-shadow-offset" to if (appearance.edgeStyle == "shadow") "2" else "0")
        add("sub-pos" to if (appearance.verticalPosition == "top") position.toInt().toString() else (100f - position).toInt().toString())
        add("sub-align-x" to appearance.alignment)
        File(appearance.fontFile).takeIf { appearance.fontFile.isNotBlank() }?.parentFile
            ?.let { add("sub-fonts-dir" to it.absolutePath) }
    }
}

private fun mpvSubtitleColor(color: String, opacity: Float): String {
    val rgb = color.removePrefix("#").takeLast(6).uppercase()
    val alpha = (opacity.coerceIn(0f, 1f) * 255).toInt().toString(16).uppercase().padStart(2, '0')
    return "#$alpha$rgb"
}

