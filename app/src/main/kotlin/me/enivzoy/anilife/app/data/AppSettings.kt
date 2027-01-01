package me.enivzoy.anilife.app.data

import androidx.compose.ui.input.key.Key
import io.github.oshai.kotlinlogging.KotlinLogging
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.File
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.Locale
import java.util.Properties
import java.util.UUID
import java.time.LocalDate
import java.time.DateTimeException
import me.enivzoy.anilife.app.ui.UiLanguage

private val settingsLogger by lazy { KotlinLogging.logger("AniLife.settings") }

internal fun deviceAudioLanguage(): String? =
    AudioLanguages.parse(Locale.getDefault().language)?.code

const val DEFAULT_DISCORD_APPLICATION_ID = "1567301811604553728"
val gpuAccelerationModes = setOf("auto", "off")

enum class MangaLayout { PAGE, VERTICAL, HORIZONTAL }

internal data class BrowserGrid(val columns: Int, val rows: Int) {
    override fun toString(): String = "${columns}x$rows"

    companion object {
        fun parse(value: String?): BrowserGrid {
            val match = Regex("^([1-5])x([1-6])$").matchEntire(value.orEmpty())
                ?: return BrowserGrid(3, 6)
            return BrowserGrid(match.groupValues[1].toInt(), match.groupValues[2].toInt())
        }
    }
}

enum class HomeSection(val label: String) {
    CONTINUE_WATCHING("Continue watching"),
    BECAUSE_YOU_WATCHED("Because you watched..."),
    NEW_EPISODES("New episodes"),
    TRENDING_NOW("Trending now"),
    THIS_SEASON("This season"),
    ALL_TIME_POPULAR("All-time popular"),
    TOP_RATED("Top rated"),
    MOVIES("Movies"),
    COMING_SOON("Coming soon"),
    MY_LIBRARY("My library"),
    RECENTLY_VIEWED("Recently viewed"),
    ;

    companion object {
        val defaultOrder: List<HomeSection> = entries.toList()

        fun parseOrder(value: String?): List<HomeSection> {
            val stored = value.orEmpty().split(',')
                .mapNotNull { name -> entries.firstOrNull { it.name.equals(name.trim(), ignoreCase = true) } }
                .distinct()
            return stored + entries.filterNot(stored::contains)
        }

        fun parseHidden(value: String?): Set<HomeSection> =
            value.orEmpty().split(',')
                .mapNotNull { name -> entries.firstOrNull { it.name.equals(name.trim(), ignoreCase = true) } }
                .toSet()

        fun normalizeOrder(order: List<HomeSection>): List<HomeSection> {
            val unique = order.distinct()
            return unique + entries.filterNot(unique::contains)
        }
    }
}

data class SubtitleAppearance(
    val fontFamily: String = "sans-serif",
    val fontFile: String = "",
    val scale: Float = 1f,
    val textColor: String = "#FFFFFF",
    val textOpacity: Float = 1f,
    val backgroundColor: String = "#000000",
    val backgroundOpacity: Float = 0f,
    val edgeStyle: String = "outline",
    val verticalPosition: String = "bottom",
    val verticalOffset: Float = 3f,
    val alignment: String = "center",
)

enum class BackgroundMode {
    AURORA, STILL, SOLID, IMAGE;

    companion object {
        fun parse(value: String?) = entries.firstOrNull { it.name == value } ?: AURORA
    }
}

internal fun defaultPerformanceMode(cores: Int = Runtime.getRuntime().availableProcessors()): Boolean =
    cores in 1..4

data class AppSettings(
    val audio: String = "sub",
    val preferredAudioLanguage: String? = deviceAudioLanguage(),
    val serverPriority: List<ServerPreference> = emptyList(),
    val caveServerPriority: List<ServerPreference> = emptyList(),
    val serverGridDensity: String = "3x6",
    val providerGridDensity: String = "3x6",
    val serverPriorityMode: ServerPriorityMode = ServerPriorityMode.MANUAL,
    val subtitleLanguage: String = "en",
    val subtitlesByDefault: Boolean = true,
    val autoplayNextEpisode: Boolean = true,
    val resumePlayback: Boolean = true,
    val fullscreenOnPlayback: Boolean = true,
    val playbackBufferSize: String = "auto",
    val gpuAcceleration: String = "auto",
    val contentScale: String = "fit",
    val screenshotResolution: String = "native",
    val showSkipButton: Boolean = true,
    val skipButtonSeconds: Int = 85,
    val autoSkipIntro: Boolean = false,
    val autoSkipOutro: Boolean = false,
    val pauseDetails: Boolean = false,
    val volume: Int = 100,
    val subtitleScale: Float = 1f,
    val aniListSubmitPercent: Int = 80,
    /** Add titles saved by a restore or an import to the signed-in account's Plan to Watch. */
    val syncSavedToAccount: Boolean = true,
    /** AUTO, ANI_LIST or MY_ANIME_LIST. AUTO follows the only linked provider. */
    val trackingProvider: String = "AUTO",
    val checkUpdatesOnLaunch: Boolean = true,
    val skippedUpdateVersion: String = "",
    val updateChannel: UpdateChannel = UpdateChannel.RELEASE,
    val episodeNotifications: Boolean = true,
    val backgroundEpisodeChecks: Boolean = false,
    val episodeCheckIntervalMinutes: Int = 15,
    val downloadNotifications: Boolean = false,
    val desktopNotifications: Boolean = false,
    val hideDesktopNotificationDetails: Boolean = false,
    val muteNotificationsDuringPlayback: Boolean = true,
    val captionFont: String = "sans-serif",
    val captionFontFile: String = "",
    val buttonColor: String = "#87D66A",
    val backgroundColor: String = "#0A0F0A",
    val animeCardColor: String = "#111A11",
    val downloadProgressColor: String = "#87D66A",
    val checkboxColor: String = "#87D66A",
    val checkboxTickColor: String = "#0A0F0A",
    val sidebarIconBackgroundColor: String = "#1A261A",
    val themeCss: String = "",
    val sidebarIconBackgroundEnabled: Boolean = false,
    val sidebarIconShape: String = "rounded",
    val sidebarIconsJoined: Boolean = false,
    val appFont: String = "SansSerif",
    val appFontFile: String = "",
    val downloadDirectory: String? = null,
    val preferredResolution: String = "auto",
    val playIntro: Boolean = true,
    val minimizeToTray: Boolean = true,
    val titleLanguage: String = "english",
    val spoilerProtection: Boolean = false,
    val discordPresenceEnabled: Boolean = true,
    val highRefreshRateUi: Boolean = false,
    val themeMode: String = "DEFAULT",
    val backgroundMode: BackgroundMode = BackgroundMode.AURORA,
    val performanceMode: Boolean = false,
    val coverPreviews: Boolean = true,
    val offlineMode: Boolean = false,
    val streamingDownloadMiB: Int = 0,
    val playerControlLayout: String = "classic",
    val ambientCinema: Boolean = false,
    val autoplayCountdownSeconds: Int = 8,
    val autoQualityOnSlowConnections: Boolean = false,
    val normalizeVolume: Boolean = false,
    val autoSkipFiller: Boolean = false,
    val seriesPlaybackPreferences: String = "",
    val seriesSubtitleOffsets: String = "",
    val rememberSeriesPlayback: Boolean = true,
    val mangaDoublePage: Boolean = false,
    val mangaCropMargins: Boolean = false,
    val mangaAutoCleanup: Boolean = false,
    val mangaShortcutOverrides: String = "",
    val expLightNovels: Boolean = false,
    val expWebNovels: Boolean = false,
    val expComics: Boolean = false,
    val activityPill: Boolean = false,
    val compactInterface: Boolean = false,
    val hiddenShortcuts: String = "",
    val historySuggestions: Boolean = true,
    val rememberRecentAnime: Boolean = false,
    val favoriteSettings: String = "",
    val browsePresets: String = "",
    val browseView: String = "MEDIUM",
    val recoverSession: Boolean = true,
    val playerControlsTimeoutSeconds: Int = 3,
    val playerButtonOrder: String = "",
    val playerHiddenButtons: String = "",
    val homeFeatured: Boolean = true,
    val homeEvents: Boolean = true,
    val homeReading: Boolean = true,
    val automaticBackups: Boolean = true,
    val wallpaperPath: String = "",
    val wallpaperBlur: Float = 8f,
    val wallpaperDim: Float = .55f,
    val adaptiveArtwork: Boolean = false,
    val lastSeenVersion: String = "",
    val releaseNotesVersion: String = "",
    val releaseNotes: String = "",
    val auroraSpeed: Float = 1f,
    val auroraIntensity: Float = 1f,
    val visualEffectsEnabled: Boolean = true,
    val appearanceEffect: AppearanceEffect = AppearanceEffect.AUTO,
    val smoothScrolling: Boolean = true,
    val scrollbarVisibility: String = "AUTOMATIC",
    val scrollAnimationDuration: String = "NORMAL",
    val reducedMotion: Boolean = false,
    val glassBlurIntensity: Float = 1f,
    val glassTransparency: Float = 0.5f,
    val glassHighlightIntensity: Float = 1f,
    val discordApplicationId: String = DEFAULT_DISCORD_APPLICATION_ID,
    val homeSectionOrder: List<HomeSection> = HomeSection.defaultOrder,
    val hiddenHomeSections: Set<HomeSection> = emptySet(),
    val captionTextColor: String = "#FFFFFF",
    val captionTextOpacity: Float = 1f,
    val captionBackgroundColor: String = "#000000",
    val captionBackgroundOpacity: Float = 0f,
    val captionEdgeStyle: String = "outline",
    val captionVerticalPosition: String = "bottom",
    val captionVerticalOffset: Float = 3f,
    val captionAlignment: String = "center",
    val captionPreset: String = "classic",
    val keyBindings: Map<PlayerAction, Key> = DefaultPlayerKeyBindings,
    val expDebouncedSearch: Boolean = true,
    val expImageCaching: Boolean = true,
    val expAsyncFetching: Boolean = false,
    val expPagination: Boolean = false,
    val expInfiniteHome: Boolean = false,
    val expFadeTransitions: Boolean = true,
    val expHardwareScrolling: Boolean = true,
    val expMpvBuffering: Boolean = true,
    val diagnosticsEnabled: Boolean = false,
    val expServerSelectionAvailability: Boolean = false,
    val expMenuAmbience: Boolean = false,
    val expManga: Boolean = false,
    val mangaAutoStart: Boolean = false,
    val mangaPort: Int = 4567,
    val mangaSource: String = "",
    val mangaMatches: List<String> = emptyList(),
    val mangaIndex: String = "",
    val mangaRtl: Boolean = true,
    val mangaLayout: MangaLayout = MangaLayout.PAGE,
    val mangaFitWidth: Boolean = false,
    val mangaZoom: Int = 100,
    val uiLanguage: UiLanguage = UiLanguage.ENGLISH,
    val holidayTheme: HolidayThemeSnapshot? = null,
    val expSmartDownloads: Boolean = false,
    val expSmartDownloadsFast4K: Boolean = false,
    val expSmartDownloadsStartAfter: Int = 2,
    val autoDetectEnabled: Boolean = false,
    val autoDetectDirectories: List<String> = emptyList(),
    val autoDetectSettleSeconds: Int = 45,
    val dnsProvider: String = "system",
    val proxyMode: String = "direct",
    val proxyKind: String = "socks5",
    val proxyHost: String = "",
    val proxyPort: Int = 1080,
    val proxyUsername: String = "",
    val expProxyOnRateLimit: Boolean = false,
    val caveDiscoMode: Boolean = true,
    val caveMusic: Boolean = true,
    val caveIncognito: Boolean = false,
    val showDiscoButton: Boolean = true,
    val strictFilter: Boolean = false,
    val dopamineEnabled: Boolean = true,
    val currentStreak: Int = 0,
    val lastOpenedDate: String = "",
    val longestStreak: Int = 0,
    val softwareUiRendering: Boolean = false,
) {
    val subtitleAppearance: SubtitleAppearance
        get() = SubtitleAppearance(
            fontFamily = captionFont,
            fontFile = captionFontFile,
            scale = subtitleScale,
            textColor = captionTextColor,
            textOpacity = captionTextOpacity,
            backgroundColor = captionBackgroundColor,
            backgroundOpacity = captionBackgroundOpacity,
            edgeStyle = captionEdgeStyle,
            verticalPosition = captionVerticalPosition,
            verticalOffset = captionVerticalOffset,
            alignment = captionAlignment,
        )

    /** Opt-in experimental features. Default-on compatibility toggles are exposed elsewhere. */
    val readersEnabled: Boolean get() = expComics || expLightNovels || expWebNovels

    val experimentalFeaturesEnabled: Boolean
        get() = expAsyncFetching ||
            expPagination ||
            expInfiniteHome ||
            expServerSelectionAvailability ||
            expMenuAmbience ||
            expManga || readersEnabled ||
            uiLanguage != UiLanguage.ENGLISH ||
            expSmartDownloads ||
            (expSmartDownloads && expSmartDownloadsFast4K)

    val experimentalFeatureNames: List<String>
        get() = buildList {
            if (expAsyncFetching) add("async-fetching")
            if (expPagination) add("infinite-pagination")
            if (expInfiniteHome) add("infinite-home")
            if (expServerSelectionAvailability) add("server-selection")
            if (expMenuAmbience) add("menu-ambience")
            if (expManga) add("manga")
            if (expLightNovels) add("light-novels")
            if (expWebNovels) add("web-novels")
            if (expComics) add("local-comics")
            if (uiLanguage != UiLanguage.ENGLISH) add("interface-language")
            if (expSmartDownloads) add("smart-downloads")
            if (expSmartDownloads && expSmartDownloadsFast4K) add("smart-downloads-fast-4k")
        }

    // The stored preference survives both experimental features and Linux preview builds.
    val effectiveDiagnosticsEnabled: Boolean
        get() = diagnosticsEnabled || diagnosticsLocked

    val diagnosticsLocked: Boolean
        get() = DiagnosticLogging.linuxPreview || experimentalFeaturesEnabled
}

private sealed interface HolidaySnapshotRead {
    data class Present(val snapshot: HolidayThemeSnapshot) : HolidaySnapshotRead
    data object Absent : HolidaySnapshotRead
    data class Invalid(val previousCss: String?, val previousLanguage: UiLanguage) : HolidaySnapshotRead
}

private fun readHolidaySnapshot(properties: Properties): HolidaySnapshotRead {
    val end = properties.getProperty("holidayEndDate") ?: return HolidaySnapshotRead.Absent
    val previousCss = properties.getProperty("holidayPreviousCss")?.take(20_000)
    val previousLanguage = properties.getProperty("holidayPreviousLanguage")
        ?.let { name -> UiLanguage.entries.firstOrNull { it.name == name } }
        ?: UiLanguage.ENGLISH
    try {
        val appliedCss = requireNotNull(properties.getProperty("holidayAppliedCss"))
        require(appliedCss.length <= 20_000)
        requireNotNull(previousCss)
        val restoreCss = requireNotNull(properties.getProperty("holidayRestoreCss")?.toBooleanStrictOrNull())
        val restoreLanguage = requireNotNull(properties.getProperty("holidayRestoreLanguage")?.toBooleanStrictOrNull())
        return HolidaySnapshotRead.Present(
            HolidayThemeSnapshot(LocalDate.parse(end), previousCss, previousLanguage, appliedCss, restoreCss, restoreLanguage),
        )
    } catch (failure: IllegalArgumentException) {
        settingsLogger.warn(failure) { "Invalid holiday snapshot; restoring the pre-holiday theme and English." }
    } catch (failure: DateTimeException) {
        settingsLogger.warn(failure) { "Invalid holiday snapshot date; restoring the pre-holiday theme and English." }
    } catch (failure: NoSuchElementException) {
        settingsLogger.warn(failure) { "Invalid holiday snapshot language; restoring the pre-holiday theme and English." }
    }
    return HolidaySnapshotRead.Invalid(previousCss, previousLanguage)
}

class AppSettingsStore(private val file: File = settingsFile(), private val today: () -> LocalDate = LocalDate::now) {
    private val lock = Any()
    private val writer = CoalescingTaskWriter("settings")
    private val mutableSettings = MutableStateFlow(readSettings())
    val settings = mutableSettings.asStateFlow()

    init {
        expireHoliday()
    }

    fun expireHoliday() = update { it.restoreExpiredHoliday(today()) }

    fun update(transform: (AppSettings) -> AppSettings) = synchronized(lock) {
        val current = mutableSettings.value
        val candidate = preserveHolidayOverrides(current, transform(current).validated())
        val updated = if (candidate.serverPriority.any { it.priorityMode != candidate.serverPriorityMode }) {
            candidate.copy(serverPriority = candidate.serverPriority.map { it.copy(priorityMode = candidate.serverPriorityMode) })
        } else candidate
        if (updated == current) return@synchronized
        mutableSettings.value = updated
        if (java.awt.EventQueue.isDispatchThread()) {
            writer.schedule(file) { writeSettings(updated) }
        } else {
            writer.writeNow(file) { writeSettings(updated) }
        }
    }

    private fun readSettings(): AppSettings {
        writer.flush(file)
        if (!file.isFile) return AppSettings(performanceMode = defaultPerformanceMode())
        val properties = Properties()
        try {
            file.inputStream().use(properties::load)
        } catch (failure: Exception) {
            settingsLogger.warn(failure) {
                "Could not read settings; keeping the file for recovery and using defaults."
            }
            return AppSettings()
        }
        val holiday = readHolidaySnapshot(properties)
        return AppSettings(
            audio = properties.getProperty("audio", "sub"),
            preferredAudioLanguage = properties.getProperty("preferredAudioLanguage")
                ?.let { AudioLanguages.parse(it)?.code }
                ?: deviceAudioLanguage(),
            serverPriority = (1..(properties.getProperty("serverPriorityCount")?.toIntOrNull()?.coerceIn(0, 10000) ?: 3)).map { index ->
                ServerPreference(
                    provider = properties.getProperty("serverPriority${index}Provider", ""),
                    server = properties.getProperty("serverPriority${index}Server", ""),
                    enabled = properties.getProperty("serverPriority${index}Enabled", "true").toBooleanStrictOrNull() ?: true,
                    audioKinds = parseServerAudioKinds(properties.getProperty("serverPriority${index}Audio")),
                    languages = parseServerLanguages(properties.getProperty("serverPriority${index}Languages")),
                    pinnedPosition = properties.getProperty("serverPriority${index}PinnedPosition")?.toIntOrNull()?.takeIf { it >= 0 },
                    priorityMode = parseServerPriorityMode(properties.getProperty("serverPriorityMode")),
                )
            }.filter { it.provider.isNotBlank() && it.server.isNotBlank() },
            caveServerPriority = (1..(properties.getProperty("caveServerPriorityCount")?.toIntOrNull()?.coerceIn(0, 10000) ?: 0)).map { index ->
                ServerPreference(
                    provider = properties.getProperty("caveServerPriority${index}Provider", ""),
                    server = properties.getProperty("caveServerPriority${index}Server", ""),
                    enabled = properties.getProperty("caveServerPriority${index}Enabled", "true").toBooleanStrictOrNull() ?: true,
                    audioKinds = parseServerAudioKinds(properties.getProperty("caveServerPriority${index}Audio")),
                    languages = parseServerLanguages(properties.getProperty("caveServerPriority${index}Languages")),
                )
            }.filter { it.provider.isNotBlank() && it.server.isNotBlank() },
            serverGridDensity = BrowserGrid.parse(properties.getProperty("serverGridDensity")).toString(),
            providerGridDensity = BrowserGrid.parse(properties.getProperty("providerGridDensity")).toString(),
            serverPriorityMode = parseServerPriorityMode(properties.getProperty("serverPriorityMode")),
            subtitleLanguage = properties.getProperty("subtitleLanguage", "en"),
            subtitlesByDefault = properties.getProperty("subtitlesByDefault", "true").toBooleanStrictOrNull() ?: true,
            autoplayNextEpisode = properties.getProperty("autoplayNextEpisode", "true").toBooleanStrictOrNull() ?: true,
            aniListSubmitPercent = properties.getProperty("aniListSubmitPercent", "80")
                .toIntOrNull()?.coerceIn(1, 100) ?: 80,
            syncSavedToAccount = properties.getProperty("syncSavedToAccount", "true").toBooleanStrictOrNull() ?: true,
            trackingProvider = properties.getProperty("trackingProvider", "AUTO"),
            resumePlayback = properties.getProperty("resumePlayback", "true").toBooleanStrictOrNull() ?: true,
            fullscreenOnPlayback = properties.getProperty("fullscreenOnPlayback", "true").toBooleanStrictOrNull() ?: true,
            playbackBufferSize = properties.getProperty("playbackBufferSize", "auto"),
            gpuAcceleration = properties.getProperty("gpuAcceleration")
                ?: if (properties.getProperty("hardwareDecoding") == "false") "off" else "auto",
            softwareUiRendering = properties.getProperty("softwareUiRendering")?.toBooleanStrictOrNull() ?: false,
            contentScale = properties.getProperty("contentScale", "fit"),
            screenshotResolution = properties.getProperty("screenshotResolution", "native"),
            showSkipButton = properties.getProperty("showSkipButton", "true").toBooleanStrictOrNull() ?: true,
            skipButtonSeconds = properties.getProperty("skipButtonSeconds", "85").toIntOrNull() ?: 85,
            autoSkipIntro = properties.getProperty("autoSkipIntro", "false").toBooleanStrictOrNull() ?: false,
            autoSkipOutro = properties.getProperty("autoSkipOutro", "false").toBooleanStrictOrNull() ?: false,
            pauseDetails = properties.getProperty("pauseDetails", "false").toBooleanStrictOrNull() ?: false,
            volume = properties.getProperty("volume", "100").toIntOrNull() ?: 100,
            subtitleScale = properties.getProperty("subtitleScale", "1.0").toFloatOrNull() ?: 1f,
            checkUpdatesOnLaunch = properties.getProperty("checkUpdatesOnLaunch", "true").toBooleanStrictOrNull() ?: true,
            skippedUpdateVersion = properties.getProperty("skippedUpdateVersion", ""),
            updateChannel = UpdateChannel.parse(properties.getProperty("updateChannel")),
            episodeNotifications = properties.getProperty("episodeNotifications", "true").toBooleanStrictOrNull() ?: true,
            backgroundEpisodeChecks = properties.getProperty("backgroundEpisodeChecks", "false").toBooleanStrictOrNull() ?: false,
            episodeCheckIntervalMinutes = properties.getProperty("episodeCheckIntervalMinutes")?.toIntOrNull()?.takeIf { it in setOf(15, 30, 60) } ?: 15,
            downloadNotifications = properties.getProperty("downloadNotifications", "false").toBooleanStrictOrNull() ?: false,
            desktopNotifications = properties.getProperty("desktopNotifications", "false").toBooleanStrictOrNull() ?: false,
            hideDesktopNotificationDetails = properties.getProperty("hideDesktopNotificationDetails", "false").toBooleanStrictOrNull() ?: false,
            muteNotificationsDuringPlayback = properties.getProperty("muteNotificationsDuringPlayback", "true").toBooleanStrictOrNull() ?: true,
            captionFont = properties.getProperty("captionFont", "sans-serif"),
            captionFontFile = resolvePortableFontPath(properties.getProperty("captionFontFile", ""), System.getProperty("os.name"), portableUserDataDirectory()),
            buttonColor = properties.getProperty("buttonColor", "#87D66A"),
            backgroundColor = properties.getProperty("backgroundColor", "#0A0F0A"),
            animeCardColor = properties.getProperty("animeCardColor", "#111A11"),
            downloadProgressColor = properties.getProperty("downloadProgressColor", "#87D66A"),
            checkboxColor = properties.getProperty("checkboxColor", "#87D66A"),
            checkboxTickColor = properties.getProperty("checkboxTickColor", "#0A0F0A"),
            sidebarIconBackgroundColor = properties.getProperty("sidebarIconBackgroundColor", "#1A261A"),
            themeCss = properties.getProperty("themeCss", ""),
            sidebarIconBackgroundEnabled = properties.getProperty("sidebarIconBackgroundEnabled", "false").toBooleanStrictOrNull() ?: false,
            sidebarIconShape = properties.getProperty("sidebarIconShape", "rounded"),
            sidebarIconsJoined = properties.getProperty("sidebarIconsJoined", "false").toBooleanStrictOrNull() ?: false,
            appFont = properties.getProperty("appFont", "SansSerif"),
            appFontFile = resolvePortableFontPath(properties.getProperty("appFontFile", ""), System.getProperty("os.name"), portableUserDataDirectory()),
            downloadDirectory = properties.getProperty("downloadDirectory")?.takeIf(String::isNotBlank),
            preferredResolution = properties.getProperty("preferredResolution", "auto").takeIf { it in resolutionChoices } ?: "auto",
            playIntro = properties.getProperty("playIntro", "true").toBooleanStrictOrNull() ?: true,
            minimizeToTray = properties.getProperty("minimizeToTray", "true").toBooleanStrictOrNull() ?: true,
            titleLanguage = properties.getProperty("titleLanguage") ?: if (properties.getProperty("preferEnglishTitles", "true").toBooleanStrictOrNull() ?: true) "english" else "romaji",
            discordPresenceEnabled = properties.getProperty("discordPresenceEnabled", "true").toBooleanStrictOrNull() ?: true,
            highRefreshRateUi = properties.getProperty("highRefreshRateUi", "false").toBooleanStrictOrNull() ?: false,
            themeMode = properties.getProperty("themeMode", "DEFAULT"),
            backgroundMode = BackgroundMode.parse(properties.getProperty("backgroundMode")),
            performanceMode = properties.getProperty("performanceMode")?.toBooleanStrictOrNull() ?: defaultPerformanceMode(),
            coverPreviews = properties.getProperty("coverPreviews")?.toBooleanStrictOrNull() ?: true,
            streamingDownloadMiB = properties.getProperty("streamingDownloadMiB")?.toIntOrNull()?.takeIf { it in streamingDownloadOptions } ?: 0,
            offlineMode = properties.getProperty("offlineMode")?.toBooleanStrictOrNull() ?: false,
            playerControlLayout = properties.getProperty("playerControlLayout") ?: "classic",
            ambientCinema = properties.getProperty("ambientCinema")?.toBooleanStrictOrNull() ?: false,
            autoplayCountdownSeconds = properties.getProperty("autoplayCountdownSeconds")?.toIntOrNull() ?: 8,
            autoQualityOnSlowConnections = properties.getProperty("autoQualityOnSlowConnections")?.toBooleanStrictOrNull() ?: false,
            normalizeVolume = properties.getProperty("normalizeVolume")?.toBooleanStrictOrNull() ?: false,
            spoilerProtection = properties.getProperty("spoilerProtection")?.toBooleanStrictOrNull() ?: false,
            autoSkipFiller = properties.getProperty("autoSkipFiller")?.toBooleanStrictOrNull() ?: false,
            seriesPlaybackPreferences = properties.getProperty("seriesPlaybackPreferences") ?: "",
            seriesSubtitleOffsets = properties.getProperty("seriesSubtitleOffsets") ?: "",
            rememberSeriesPlayback = properties.getProperty("rememberSeriesPlayback")?.toBooleanStrictOrNull() ?: true,
            mangaDoublePage = properties.getProperty("mangaDoublePage")?.toBooleanStrictOrNull() ?: false,
            mangaCropMargins = properties.getProperty("mangaCropMargins")?.toBooleanStrictOrNull() ?: false,
            mangaAutoCleanup = properties.getProperty("mangaAutoCleanup")?.toBooleanStrictOrNull() ?: false,
            mangaShortcutOverrides = properties.getProperty("mangaShortcutOverrides", ""),
            expLightNovels = properties.getProperty("expLightNovels")?.toBooleanStrictOrNull() ?: false,
            expWebNovels = properties.getProperty("expWebNovels")?.toBooleanStrictOrNull() ?: false,
            expComics = properties.getProperty("expComics")?.toBooleanStrictOrNull() ?: false,
            activityPill = properties.getProperty("activityPill")?.toBooleanStrictOrNull() ?: false,
            compactInterface = properties.getProperty("compactInterface")?.toBooleanStrictOrNull() ?: false,
            hiddenShortcuts = properties.getProperty("hiddenShortcuts") ?: "",
            historySuggestions = properties.getProperty("historySuggestions")?.toBooleanStrictOrNull() ?: true,
            rememberRecentAnime = properties.getProperty("rememberRecentAnime")?.toBooleanStrictOrNull() ?: false,
            favoriteSettings = properties.getProperty("favoriteSettings", ""),
            browsePresets = properties.getProperty("browsePresets").orEmpty(),
            browseView = properties.getProperty("browseView", "MEDIUM"),
            recoverSession = properties.getProperty("recoverSession")?.toBooleanStrictOrNull() ?: true,
            playerControlsTimeoutSeconds = properties.getProperty("playerControlsTimeoutSeconds")?.toIntOrNull() ?: 3,
            playerButtonOrder = properties.getProperty("playerButtonOrder") ?: "",
            playerHiddenButtons = properties.getProperty("playerHiddenButtons") ?: "",
            homeFeatured = properties.getProperty("homeFeatured")?.toBooleanStrictOrNull() ?: true,
            homeEvents = properties.getProperty("homeEvents")?.toBooleanStrictOrNull() ?: true,
            homeReading = properties.getProperty("homeReading")?.toBooleanStrictOrNull() ?: true,
            automaticBackups = properties.getProperty("automaticBackups")?.toBooleanStrictOrNull() ?: true,
            wallpaperPath = properties.getProperty("wallpaperPath") ?: "",
            wallpaperBlur = properties.getProperty("wallpaperBlur")?.toFloatOrNull() ?: 8f,
            wallpaperDim = properties.getProperty("wallpaperDim")?.toFloatOrNull() ?: .55f,
            adaptiveArtwork = properties.getProperty("adaptiveArtwork")?.toBooleanStrictOrNull() ?: false,
            lastSeenVersion = properties.getProperty("lastSeenVersion") ?: "",
            releaseNotesVersion = properties.getProperty("releaseNotesVersion") ?: "",
            releaseNotes = properties.getProperty("releaseNotes") ?: "",
            auroraSpeed = properties.getProperty("auroraSpeed")?.toFloatOrNull() ?: 1f,
            auroraIntensity = properties.getProperty("auroraIntensity")?.toFloatOrNull() ?: 1f,
            visualEffectsEnabled = properties.getProperty("visualEffectsEnabled", "true").toBooleanStrictOrNull() ?: true,
            appearanceEffect = AppearanceEffect.parse(properties.getProperty("appearanceEffect")),
            smoothScrolling = properties.getProperty("smoothScrolling", "true").toBooleanStrictOrNull() ?: true,
            scrollbarVisibility = properties.getProperty("scrollbarVisibility", "AUTOMATIC"),
            scrollAnimationDuration = properties.getProperty("scrollAnimationDuration", "NORMAL"),
            reducedMotion = properties.getProperty("reducedMotion", "false").toBooleanStrictOrNull() ?: false,
            glassBlurIntensity = properties.getProperty("glassBlurIntensity", "1.0").toFloatOrNull() ?: 1f,
            glassTransparency = properties.getProperty("glassTransparency", "0.5").toFloatOrNull() ?: 0.5f,
            glassHighlightIntensity = properties.getProperty("glassHighlightIntensity", "1.0").toFloatOrNull() ?: 1f,
            discordApplicationId = properties.getProperty("discordApplicationId", DEFAULT_DISCORD_APPLICATION_ID),
            homeSectionOrder = HomeSection.parseOrder(properties.getProperty("homeSectionOrder")),
            hiddenHomeSections = HomeSection.parseHidden(properties.getProperty("hiddenHomeSections")),
            captionTextColor = properties.getProperty("captionTextColor", "#FFFFFF"),
            captionTextOpacity = properties.getProperty("captionTextOpacity", "1.0").toFloatOrNull() ?: 1f,
            captionBackgroundColor = properties.getProperty("captionBackgroundColor", "#000000"),
            captionBackgroundOpacity = properties.getProperty("captionBackgroundOpacity", "0.0").toFloatOrNull() ?: 0f,
            captionEdgeStyle = properties.getProperty("captionEdgeStyle", "outline"),
            captionVerticalPosition = properties.getProperty("captionVerticalPosition", "bottom"),
            captionVerticalOffset = properties.getProperty("captionVerticalOffset", "3.0").toFloatOrNull() ?: 3f,
            captionAlignment = properties.getProperty("captionAlignment", "center"),
            captionPreset = properties.getProperty("captionPreset", "classic"),
            keyBindings = parsePlayerKeyBindings(properties.getProperty("playerKeyBindings")),
            expDebouncedSearch = properties.getProperty("expDebouncedSearch", "true").toBooleanStrictOrNull() ?: true,
            expImageCaching = properties.getProperty("expImageCaching", "true").toBooleanStrictOrNull() ?: true,
            expAsyncFetching = properties.getProperty("expAsyncFetching", "false").toBooleanStrictOrNull() ?: false,
            expPagination = properties.getProperty("expPagination", "false").toBooleanStrictOrNull() ?: false,
            expInfiniteHome = properties.getProperty("expInfiniteHome", "false").toBooleanStrictOrNull() ?: false,
            expFadeTransitions = properties.getProperty("expFadeTransitions", "true").toBooleanStrictOrNull() ?: true,
            expHardwareScrolling = properties.getProperty("expHardwareScrolling", "true").toBooleanStrictOrNull() ?: true,
            expMpvBuffering = properties.getProperty("expMpvBuffering", "true").toBooleanStrictOrNull() ?: true,
            diagnosticsEnabled = properties.getProperty("diagnosticsEnabled")
                ?.toBooleanStrictOrNull()
                ?: properties.getProperty("expDiagnosticLogging", "false").toBooleanStrictOrNull()
                ?: false,
            caveDiscoMode = properties.getProperty("caveDiscoMode", "true").toBooleanStrictOrNull() ?: true,
            caveMusic = properties.getProperty("caveMusic", "true").toBooleanStrictOrNull() ?: true,
            caveIncognito = properties.getProperty("caveIncognito", "false").toBooleanStrictOrNull() ?: false,
            showDiscoButton = properties.getProperty("showDiscoButton", "true").toBooleanStrictOrNull() ?: true,
            strictFilter = properties.getProperty("strictFilter", "false").toBooleanStrictOrNull() ?: false,
            dopamineEnabled = properties.getProperty("dopamineEnabled", "true").toBooleanStrictOrNull() ?: true,
            currentStreak = properties.getProperty("currentStreak", "0").toIntOrNull()?.coerceAtLeast(0) ?: 0,
            lastOpenedDate = properties.getProperty("lastOpenedDate").orEmpty(),
            longestStreak = properties.getProperty("longestStreak", "0").toIntOrNull()?.coerceAtLeast(0) ?: 0,
            expServerSelectionAvailability = properties.getProperty("expServerSelectionAvailability", "false").toBooleanStrictOrNull() ?: false,
            expMenuAmbience = properties.getProperty("expMenuAmbience", "false").toBooleanStrictOrNull() ?: false,
            expManga = properties.getProperty("expManga").toBoolean(),
            mangaAutoStart = properties.getProperty("mangaAutoStart").toBoolean(),
            mangaPort = properties.getProperty("mangaPort")?.toIntOrNull() ?: 4567,
            mangaSource = properties.getProperty("mangaSource").orEmpty(),
            mangaMatches = properties.getProperty("mangaMatches").orEmpty().split(',').filter(String::isNotBlank),
            mangaIndex = properties.getProperty("mangaIndex").orEmpty(),
            mangaRtl = properties.getProperty("mangaRtl")?.toBooleanStrictOrNull() ?: true,
            mangaLayout = MangaLayout.entries.firstOrNull { it.name == properties.getProperty("mangaLayout") } ?: MangaLayout.PAGE,
            mangaFitWidth = properties.getProperty("mangaFitWidth").toBoolean(),
            mangaZoom = properties.getProperty("mangaZoom")?.toIntOrNull() ?: 100,
            uiLanguage = UiLanguage.parse(properties.getProperty("uiLanguage")),
            holidayTheme = null,
            expSmartDownloads = properties.getProperty("expSmartDownloads", "false").toBooleanStrictOrNull() ?: false,
            expSmartDownloadsFast4K = properties.getProperty("expSmartDownloadsFast4K", "false").toBooleanStrictOrNull() ?: false,
            expSmartDownloadsStartAfter = properties.getProperty("expSmartDownloadsStartAfter", "2")
                .toIntOrNull()?.coerceIn(0, 3) ?: 2,
            autoDetectEnabled = properties.getProperty("autoDetectEnabled", "false").toBooleanStrictOrNull() ?: false,
            autoDetectDirectories = parseDirectories(properties.getProperty("autoDetectDirectories")),
            autoDetectSettleSeconds = properties.getProperty("autoDetectSettleSeconds", "45")
                .toIntOrNull()?.coerceIn(10, 600) ?: 45,
            dnsProvider = me.enivzoy.anilife.core.net.DnsProvider
                .parse(properties.getProperty("dnsProvider")).id,
            proxyMode = properties.getProperty("proxyMode", "direct")
                .takeIf { it in setOf("direct", "system", "manual") } ?: "direct",
            proxyKind = properties.getProperty("proxyKind", "socks5")
                .takeIf { it in setOf("http", "socks5", "socks4") } ?: "socks5",
            proxyHost = properties.getProperty("proxyHost", "").trim().take(255),
            proxyPort = properties.getProperty("proxyPort", "1080").toIntOrNull()?.coerceIn(1, 65535) ?: 1080,
            proxyUsername = properties.getProperty("proxyUsername", "").trim().take(255),
            expProxyOnRateLimit = properties.getProperty("expProxyOnRateLimit", "false").toBooleanStrictOrNull() ?: false,
        ).validated().let { settings ->
            when (holiday) {
                is HolidaySnapshotRead.Present -> settings.copy(holidayTheme = holiday.snapshot)
                is HolidaySnapshotRead.Invalid -> settings.copy(
                    themeCss = holiday.previousCss.orEmpty(),
                    uiLanguage = holiday.previousLanguage,
                    holidayTheme = null,
                ).also { fallback ->
                    runCatching { writeSettings(fallback) }.onFailure { failure ->
                        settingsLogger.warn(failure) { "Could not persist the holiday fallback settings." }
                    }
                }
                HolidaySnapshotRead.Absent -> settings
            }
        }
    }

    private fun writeSettings(settings: AppSettings) {
        file.parentFile?.mkdirs()
        val properties = Properties().apply {
            setProperty("audio", settings.audio)
            setProperty("preferredAudioLanguage", settings.preferredAudioLanguage.orEmpty())
            setProperty("serverPriorityCount", settings.serverPriority.size.toString())
            settings.serverPriority.forEachIndexed { index, preference ->
                setProperty("serverPriority${index + 1}Provider", preference.provider)
                setProperty("serverPriority${index + 1}Server", preference.server)
                setProperty("serverPriority${index + 1}Enabled", preference.enabled.toString())
                setProperty("serverPriority${index + 1}Audio", preference.audioKinds.sorted().joinToString("|"))
                setProperty("serverPriority${index + 1}Languages", preference.languages.sorted().joinToString("|"))
                preference.pinnedPosition?.let { setProperty("serverPriority${index + 1}PinnedPosition", it.toString()) }
            }
            setProperty("serverPriorityMode", settings.serverPriorityMode.name)
            setProperty("serverGridDensity", settings.serverGridDensity)
            setProperty("providerGridDensity", settings.providerGridDensity)
            setProperty("caveServerPriorityCount", settings.caveServerPriority.size.toString())
            settings.caveServerPriority.forEachIndexed { index, preference ->
                setProperty("caveServerPriority${index + 1}Provider", preference.provider)
                setProperty("caveServerPriority${index + 1}Server", preference.server)
                setProperty("caveServerPriority${index + 1}Enabled", preference.enabled.toString())
                setProperty("caveServerPriority${index + 1}Audio", preference.audioKinds.sorted().joinToString("|"))
                setProperty("caveServerPriority${index + 1}Languages", preference.languages.sorted().joinToString("|"))
            }
            setProperty("subtitleLanguage", settings.subtitleLanguage)
            setProperty("subtitlesByDefault", settings.subtitlesByDefault.toString())
            setProperty("autoplayNextEpisode", settings.autoplayNextEpisode.toString())
            setProperty("aniListSubmitPercent", settings.aniListSubmitPercent.toString())
            setProperty("syncSavedToAccount", settings.syncSavedToAccount.toString())
            setProperty("trackingProvider", settings.trackingProvider)
            setProperty("resumePlayback", settings.resumePlayback.toString())
            setProperty("fullscreenOnPlayback", settings.fullscreenOnPlayback.toString())
            setProperty("playbackBufferSize", settings.playbackBufferSize)
            setProperty("gpuAcceleration", settings.gpuAcceleration)
            setProperty("softwareUiRendering", settings.softwareUiRendering.toString())
            setProperty("contentScale", settings.contentScale)
            setProperty("screenshotResolution", settings.screenshotResolution)
            setProperty("showSkipButton", settings.showSkipButton.toString())
            setProperty("skipButtonSeconds", settings.skipButtonSeconds.toString())
            setProperty("autoSkipIntro", settings.autoSkipIntro.toString())
            setProperty("autoSkipOutro", settings.autoSkipOutro.toString())
            setProperty("pauseDetails", settings.pauseDetails.toString())
            setProperty("volume", settings.volume.toString())
            setProperty("subtitleScale", settings.subtitleScale.toString())
            setProperty("checkUpdatesOnLaunch", settings.checkUpdatesOnLaunch.toString())
            setProperty("skippedUpdateVersion", settings.skippedUpdateVersion)
            setProperty("updateChannel", settings.updateChannel.name)
            setProperty("episodeNotifications", settings.episodeNotifications.toString())
            setProperty("backgroundEpisodeChecks", settings.backgroundEpisodeChecks.toString())
            setProperty("episodeCheckIntervalMinutes", settings.episodeCheckIntervalMinutes.toString())
            setProperty("downloadNotifications", settings.downloadNotifications.toString())
            setProperty("desktopNotifications", settings.desktopNotifications.toString())
            setProperty("hideDesktopNotificationDetails", settings.hideDesktopNotificationDetails.toString())
            setProperty("muteNotificationsDuringPlayback", settings.muteNotificationsDuringPlayback.toString())
            setProperty("captionFont", settings.captionFont)
            setProperty("captionFontFile", settings.captionFontFile)
            setProperty("buttonColor", settings.buttonColor)
            setProperty("backgroundColor", settings.backgroundColor)
            setProperty("animeCardColor", settings.animeCardColor)
            setProperty("downloadProgressColor", settings.downloadProgressColor)
            setProperty("checkboxColor", settings.checkboxColor)
            setProperty("checkboxTickColor", settings.checkboxTickColor)
            setProperty("sidebarIconBackgroundColor", settings.sidebarIconBackgroundColor)
            setProperty("themeCss", settings.themeCss)
            setProperty("sidebarIconBackgroundEnabled", settings.sidebarIconBackgroundEnabled.toString())
            setProperty("sidebarIconShape", settings.sidebarIconShape)
            setProperty("sidebarIconsJoined", settings.sidebarIconsJoined.toString())
            setProperty("appFont", settings.appFont)
            setProperty("appFontFile", settings.appFontFile)
            settings.downloadDirectory?.let { setProperty("downloadDirectory", it) }
            setProperty("preferredResolution", settings.preferredResolution)
            setProperty("playIntro", settings.playIntro.toString())
            setProperty("minimizeToTray", settings.minimizeToTray.toString())
            setProperty("titleLanguage", settings.titleLanguage)
            setProperty("spoilerProtection", settings.spoilerProtection.toString())
            setProperty("discordPresenceEnabled", settings.discordPresenceEnabled.toString())
            setProperty("highRefreshRateUi", settings.highRefreshRateUi.toString())
            setProperty("themeMode", settings.themeMode)
            setProperty("backgroundMode", settings.backgroundMode.name)
            setProperty("performanceMode", settings.performanceMode.toString())
            setProperty("coverPreviews", settings.coverPreviews.toString())
            setProperty("streamingDownloadMiB", settings.streamingDownloadMiB.toString())
            setProperty("offlineMode", settings.offlineMode.toString())
            setProperty("playerControlLayout", settings.playerControlLayout)
            setProperty("ambientCinema", settings.ambientCinema.toString())
            setProperty("autoplayCountdownSeconds", settings.autoplayCountdownSeconds.toString())
            setProperty("autoQualityOnSlowConnections", settings.autoQualityOnSlowConnections.toString())
            setProperty("normalizeVolume", settings.normalizeVolume.toString())
            setProperty("autoSkipFiller", settings.autoSkipFiller.toString())
            setProperty("seriesPlaybackPreferences", settings.seriesPlaybackPreferences)
            setProperty("seriesSubtitleOffsets", settings.seriesSubtitleOffsets)
            setProperty("rememberSeriesPlayback", settings.rememberSeriesPlayback.toString())
            setProperty("mangaDoublePage", settings.mangaDoublePage.toString())
            setProperty("mangaCropMargins", settings.mangaCropMargins.toString())
            setProperty("mangaAutoCleanup", settings.mangaAutoCleanup.toString())
            setProperty("mangaShortcutOverrides", settings.mangaShortcutOverrides)
            setProperty("expLightNovels", settings.expLightNovels.toString())
            setProperty("expWebNovels", settings.expWebNovels.toString())
            setProperty("expComics", settings.expComics.toString())
            setProperty("activityPill", settings.activityPill.toString())
            setProperty("compactInterface", settings.compactInterface.toString())
            setProperty("hiddenShortcuts", settings.hiddenShortcuts)
            setProperty("historySuggestions", settings.historySuggestions.toString())
            setProperty("rememberRecentAnime", settings.rememberRecentAnime.toString())
            setProperty("favoriteSettings", settings.favoriteSettings)
            setProperty("browsePresets", settings.browsePresets)
            setProperty("browseView", settings.browseView)
            setProperty("recoverSession", settings.recoverSession.toString())
            setProperty("playerControlsTimeoutSeconds", settings.playerControlsTimeoutSeconds.toString())
            setProperty("playerButtonOrder", settings.playerButtonOrder)
            setProperty("playerHiddenButtons", settings.playerHiddenButtons)
            setProperty("homeFeatured", settings.homeFeatured.toString())
            setProperty("homeEvents", settings.homeEvents.toString())
            setProperty("homeReading", settings.homeReading.toString())
            setProperty("automaticBackups", settings.automaticBackups.toString())
            setProperty("wallpaperPath", settings.wallpaperPath)
            setProperty("wallpaperBlur", settings.wallpaperBlur.toString())
            setProperty("wallpaperDim", settings.wallpaperDim.toString())
            setProperty("adaptiveArtwork", settings.adaptiveArtwork.toString())
            setProperty("lastSeenVersion", settings.lastSeenVersion)
            setProperty("releaseNotesVersion", settings.releaseNotesVersion)
            setProperty("releaseNotes", settings.releaseNotes)
            setProperty("auroraSpeed", settings.auroraSpeed.toString())
            setProperty("auroraIntensity", settings.auroraIntensity.toString())
            setProperty("visualEffectsEnabled", settings.visualEffectsEnabled.toString())
            setProperty("appearanceEffect", settings.appearanceEffect.name)
            setProperty("smoothScrolling", settings.smoothScrolling.toString())
            setProperty("scrollbarVisibility", settings.scrollbarVisibility)
            setProperty("scrollAnimationDuration", settings.scrollAnimationDuration)
            setProperty("reducedMotion", settings.reducedMotion.toString())
            setProperty("glassBlurIntensity", settings.glassBlurIntensity.toString())
            setProperty("glassTransparency", settings.glassTransparency.toString())
            setProperty("glassHighlightIntensity", settings.glassHighlightIntensity.toString())
            setProperty("discordApplicationId", settings.discordApplicationId)
            setProperty("homeSectionOrder", settings.homeSectionOrder.joinToString(",") { it.name })
            setProperty("hiddenHomeSections", settings.hiddenHomeSections.joinToString(",") { it.name })
            setProperty("captionTextColor", settings.captionTextColor)
            setProperty("captionTextOpacity", settings.captionTextOpacity.toString())
            setProperty("captionBackgroundColor", settings.captionBackgroundColor)
            setProperty("captionBackgroundOpacity", settings.captionBackgroundOpacity.toString())
            setProperty("captionEdgeStyle", settings.captionEdgeStyle)
            setProperty("captionVerticalPosition", settings.captionVerticalPosition)
            setProperty("captionVerticalOffset", settings.captionVerticalOffset.toString())
            setProperty("captionAlignment", settings.captionAlignment)
            setProperty("captionPreset", settings.captionPreset)
            setProperty("playerKeyBindings", serializePlayerKeyBindings(settings.keyBindings))
            setProperty("expDebouncedSearch", settings.expDebouncedSearch.toString())
            setProperty("expImageCaching", settings.expImageCaching.toString())
            setProperty("expAsyncFetching", settings.expAsyncFetching.toString())
            setProperty("expPagination", settings.expPagination.toString())
            setProperty("expInfiniteHome", settings.expInfiniteHome.toString())
            setProperty("expFadeTransitions", settings.expFadeTransitions.toString())
            setProperty("expHardwareScrolling", settings.expHardwareScrolling.toString())
            setProperty("expMpvBuffering", settings.expMpvBuffering.toString())
            setProperty("diagnosticsEnabled", settings.diagnosticsEnabled.toString())
            setProperty("caveDiscoMode", settings.caveDiscoMode.toString())
            setProperty("caveMusic", settings.caveMusic.toString())
            setProperty("caveIncognito", settings.caveIncognito.toString())
            setProperty("showDiscoButton", settings.showDiscoButton.toString())
            setProperty("strictFilter", settings.strictFilter.toString())
            setProperty("dopamineEnabled", settings.dopamineEnabled.toString())
            setProperty("currentStreak", settings.currentStreak.toString())
            setProperty("lastOpenedDate", settings.lastOpenedDate)
            setProperty("longestStreak", settings.longestStreak.toString())
            setProperty("expServerSelectionAvailability", settings.expServerSelectionAvailability.toString())
            setProperty("expMenuAmbience", settings.expMenuAmbience.toString())
            setProperty("expManga", settings.expManga.toString())
            setProperty("mangaAutoStart", settings.mangaAutoStart.toString())
            setProperty("mangaPort", settings.mangaPort.toString())
            setProperty("mangaSource", settings.mangaSource)
            setProperty("mangaMatches", settings.mangaMatches.joinToString(","))
            setProperty("mangaIndex", settings.mangaIndex)
            setProperty("mangaRtl", settings.mangaRtl.toString())
            setProperty("mangaLayout", settings.mangaLayout.name)
            setProperty("mangaFitWidth", settings.mangaFitWidth.toString())
            setProperty("mangaZoom", settings.mangaZoom.toString())
            setProperty("uiLanguage", settings.uiLanguage.name)
            settings.holidayTheme?.let { snapshot ->
                setProperty("holidayEndDate", snapshot.endDate.toString())
                setProperty("holidayPreviousCss", snapshot.previousCss)
                setProperty("holidayPreviousLanguage", snapshot.previousLanguage.name)
                setProperty("holidayAppliedCss", snapshot.appliedCss)
                setProperty("holidayRestoreCss", snapshot.restoreCss.toString())
                setProperty("holidayRestoreLanguage", snapshot.restoreLanguage.toString())
            }
            setProperty("expSmartDownloads", settings.expSmartDownloads.toString())
            setProperty("expSmartDownloadsFast4K", settings.expSmartDownloadsFast4K.toString())
            setProperty("expSmartDownloadsStartAfter", settings.expSmartDownloadsStartAfter.toString())
            setProperty("autoDetectEnabled", settings.autoDetectEnabled.toString())
            setProperty("autoDetectDirectories", settings.autoDetectDirectories.joinToString("\n"))
            setProperty("autoDetectSettleSeconds", settings.autoDetectSettleSeconds.toString())
            setProperty("dnsProvider", settings.dnsProvider)
            setProperty("proxyMode", settings.proxyMode)
            setProperty("proxyKind", settings.proxyKind)
            setProperty("proxyHost", settings.proxyHost)
            setProperty("proxyPort", settings.proxyPort.toString())
            setProperty("proxyUsername", settings.proxyUsername)
            setProperty("expProxyOnRateLimit", settings.expProxyOnRateLimit.toString())
        }
        val target = file.absoluteFile
        val parent = target.parentFile ?: throw IllegalStateException("Settings file has no parent: $target")
        Files.createDirectories(parent.toPath())
        val temporary = File(parent, "${target.name}.${UUID.randomUUID()}.tmp")
        try {
            temporary.outputStream().use { properties.store(it, null) }
            try {
                Files.move(
                    temporary.toPath(),
                    target.toPath(),
                    StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING,
                )
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temporary.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
            }
        } catch (failure: Exception) {
            settingsLogger.warn(failure) { "Could not persist app settings." }
            throw failure
        } finally {
            Files.deleteIfExists(temporary.toPath())
        }
    }

    private fun AppSettings.validated(): AppSettings = copy(
        mangaPort = mangaPort.takeIf { it in 1..65535 } ?: 4567,
        mangaZoom = mangaZoom.coerceIn(50, 250),
        mangaSource = mangaSource.trim().take(128),
        mangaMatches = mangaMatches.filter { it.matches(Regex("""\d{1,5}:-?\d{1,19}:-?\d{1,19}:\d{1,10}""")) }.takeLast(100),
        mangaIndex = mangaIndex.trim().take(2048),
        audio = if (audio == "dub") "dub" else "sub",
        preferredAudioLanguage = preferredAudioLanguage?.let { AudioLanguages.parse(it)?.code }
            ?: deviceAudioLanguage(),
        subtitleLanguage = subtitleLanguage.takeIf { it in supportedSubtitleLanguages } ?: "en",
        playbackBufferSize = playbackBufferSize.takeIf { it in bufferSizes } ?: "auto",
        gpuAcceleration = gpuAcceleration.takeIf { it in gpuAccelerationModes } ?: "auto",
        contentScale = contentScale.takeIf { it in contentScales } ?: "fit",
        screenshotResolution = screenshotResolution.takeIf { it in screenshotResolutions } ?: "native",
        skipButtonSeconds = skipButtonSeconds.coerceIn(10, 180),
        streamingDownloadMiB = streamingDownloadMiB.takeIf { it in streamingDownloadOptions } ?: 0,
        aniListSubmitPercent = aniListSubmitPercent.coerceIn(10, 100),
        volume = volume.coerceIn(0, 100),
        subtitleScale = subtitleScale.takeIf(Float::isFinite)?.coerceIn(0.5f, 2f) ?: 1f,
        captionFont = captionFont.trim().take(128).ifBlank { "sans-serif" }
            .let { if (it.equals("SansSerif", ignoreCase = true)) "sans-serif" else it },
        buttonColor = validColor(buttonColor, "#87D66A"),
        backgroundColor = validColor(backgroundColor, "#0A0F0A"),
        animeCardColor = validColor(animeCardColor, "#111A11"),
        downloadProgressColor = validColor(downloadProgressColor, "#87D66A"),
        checkboxColor = validColor(checkboxColor, "#87D66A"),
        checkboxTickColor = validColor(checkboxTickColor, "#0A0F0A"),
        sidebarIconBackgroundColor = validColor(sidebarIconBackgroundColor, "#1A261A"),
        themeCss = themeCss.take(20_000),
        sidebarIconShape = sidebarIconShape.takeIf { it in sidebarShapes } ?: "rounded",
        appFont = appFont.takeIf { it in fontFamilies } ?: "SansSerif",
        themeMode = themeMode.takeIf { it in themeModes } ?: "DEFAULT",
        playerControlLayout = playerControlLayout.takeIf { it in setOf("classic", "compact", "bottom") } ?: "classic",
        playerControlsTimeoutSeconds = playerControlsTimeoutSeconds.coerceIn(1, 10),
        autoplayCountdownSeconds = autoplayCountdownSeconds.coerceIn(1, 30),
        hiddenShortcuts = hiddenShortcuts.take(256),
        seriesPlaybackPreferences = seriesPlaybackPreferences.takeIf { it.length <= 131072 }.orEmpty(),
        seriesSubtitleOffsets = seriesSubtitleOffsets.takeIf { it.length <= 8192 }.orEmpty(),
        browsePresets = browsePresets.takeIf { it.length <= 16_384 }.orEmpty(),
        browseView = browseView.takeIf { it in setOf("SMALL", "MEDIUM", "LARGE", "LIST") } ?: "MEDIUM",
        wallpaperPath = wallpaperPath.take(4096),
        wallpaperBlur = wallpaperBlur.takeIf(Float::isFinite)?.coerceIn(0f, 32f) ?: 8f,
        wallpaperDim = wallpaperDim.takeIf(Float::isFinite)?.coerceIn(0f, 1f) ?: .55f,
        lastSeenVersion = lastSeenVersion.take(80),
        releaseNotesVersion = releaseNotesVersion.take(80),
        releaseNotes = releaseNotes.take(12_000),
        auroraSpeed = auroraSpeed.takeIf(Float::isFinite)?.coerceIn(.25f, 2f) ?: 1f,
        auroraIntensity = auroraIntensity.takeIf(Float::isFinite)?.coerceIn(0f, 1.5f) ?: 1f,
        scrollbarVisibility = scrollbarVisibility.takeIf { it in scrollbarVisibilities } ?: "AUTOMATIC",
        scrollAnimationDuration = scrollAnimationDuration.takeIf { it in scrollAnimationDurations } ?: "NORMAL",
        glassBlurIntensity = glassBlurIntensity.takeIf(Float::isFinite)?.coerceIn(0.5f, 2f) ?: 1f,
        glassTransparency = glassTransparency.takeIf(Float::isFinite)?.coerceIn(0.25f, 0.85f) ?: 0.5f,
        glassHighlightIntensity = glassHighlightIntensity.takeIf(Float::isFinite)?.coerceIn(0f, 1.5f) ?: 1f,
        captionFontFile = captionFontFile.take(2048),
        appFontFile = appFontFile.take(2048),
        downloadDirectory = downloadDirectory?.let { runCatching { Path.of(it).toAbsolutePath().normalize().toString() }.getOrNull() },
        preferredResolution = preferredResolution.takeIf { it in resolutionChoices } ?: "auto",
        episodeCheckIntervalMinutes = episodeCheckIntervalMinutes.takeIf { it in setOf(15, 30, 60) } ?: 15,
        discordApplicationId = discordApplicationId.filter(Char::isDigit).take(20),
        homeSectionOrder = HomeSection.normalizeOrder(homeSectionOrder),
        hiddenHomeSections = hiddenHomeSections.intersect(HomeSection.entries.toSet()),
        captionTextColor = validColor(captionTextColor, "#FFFFFF"),
        captionTextOpacity = captionTextOpacity.takeIf(Float::isFinite)?.coerceIn(0f, 1f) ?: 1f,
        captionBackgroundColor = validColor(captionBackgroundColor, "#000000"),
        captionBackgroundOpacity = captionBackgroundOpacity.takeIf(Float::isFinite)?.coerceIn(0f, 1f) ?: 0f,
        captionEdgeStyle = captionEdgeStyle.takeIf { it in captionEdgeStyles } ?: "outline",
        captionVerticalPosition = captionVerticalPosition.takeIf { it in captionVerticalPositions } ?: "bottom",
        captionVerticalOffset = captionVerticalOffset.takeIf(Float::isFinite)?.coerceIn(0f, 30f) ?: 3f,
        captionAlignment = captionAlignment.takeIf { it in captionAlignments } ?: "center",
        captionPreset = captionPreset.takeIf { it in captionPresets } ?: "custom",
        keyBindings = keyBindings.withPlayerDefaults(),
        trackingProvider = trackingProvider.takeIf { it in setOf("AUTO", "ANI_LIST", "MY_ANIME_LIST") } ?: "AUTO",
        currentStreak = currentStreak.coerceAtLeast(0),
        longestStreak = longestStreak.coerceAtLeast(currentStreak.coerceAtLeast(0)),
        lastOpenedDate = lastOpenedDate.takeIf { runCatching { LocalDate.parse(it) }.isSuccess }.orEmpty(),
        expSmartDownloadsStartAfter = expSmartDownloadsStartAfter.coerceIn(0, 3),
        expSmartDownloadsFast4K = expSmartDownloadsFast4K && expSmartDownloads,
        dnsProvider = me.enivzoy.anilife.core.net.DnsProvider.parse(dnsProvider).id,
        proxyMode = proxyMode.takeIf { it in setOf("direct", "system", "manual") } ?: "direct",
        proxyKind = proxyKind.takeIf { it in setOf("http", "socks5", "socks4") } ?: "socks5",
        proxyHost = proxyHost.trim().take(255),
        proxyPort = proxyPort.coerceIn(1, 65535),
        proxyUsername = proxyUsername.trim().take(255),
        autoDetectDirectories = autoDetectDirectories
            .map { it.trim() }
            .filter(String::isNotBlank)
            .mapNotNull { runCatching { Path.of(it).toAbsolutePath().normalize().toString() }.getOrNull() }
            .distinct(),
        autoDetectSettleSeconds = autoDetectSettleSeconds.coerceIn(10, 600),
    )

    companion object {
        val bufferSizes = listOf("auto", "small", "medium", "large")
        val contentScales = listOf("fit", "crop", "fill")
        val screenshotResolutions = listOf("native", "4k", "8k")
        val resolutionChoices = setOf("auto", "1080p", "720p", "480p", "360p")
        val supportedSubtitleLanguages = listOf("en", "ja", "es", "pt", "fr", "de", "it", "ru", "ar", "zh", "none")
        val fontFamilies = listOf("SansSerif", "Serif", "Monospaced", "Cursive")
        val themeModes = setOf("DEFAULT", "FROSTED_GLASS", "LIQUID_GLASS")
        val scrollbarVisibilities = setOf("AUTOMATIC", "ALWAYS", "HIDDEN")
        val scrollAnimationDurations = setOf("SHORT", "NORMAL", "LONG")
        val captionEdgeStyles = setOf("none", "outline", "shadow")
        val captionVerticalPositions = setOf("top", "bottom")
        val captionAlignments = setOf("left", "center", "right")
        val captionPresets = setOf("classic", "boxed", "cinema", "high-contrast", "custom")
        val sidebarShapes = listOf("rounded", "circle", "rectangular")
        private fun validColor(value: String, fallback: String): String =
            value.trim().uppercase().takeIf { it.matches(Regex("#[0-9A-F]{6}([0-9A-F]{2})?")) } ?: fallback

        private fun parseDirectories(value: String?): List<String> =
            value.orEmpty().split('\n')
                .map(String::trim)
                .filter(String::isNotBlank)

        private fun settingsFile(): File {
            return File(portableUserDataDirectory(), "settings.properties")
        }
    }
}

private fun parseServerAudioKinds(value: String?): Set<String> =
    value.orEmpty().split('|').map { it.trim().lowercase() }
        .filter { it == "sub" || it == "dub" }.toSet()

private fun parseServerLanguages(value: String?): Set<String> =
    value.orEmpty().split('|').map(String::trim).filter(String::isNotBlank).toSet()

