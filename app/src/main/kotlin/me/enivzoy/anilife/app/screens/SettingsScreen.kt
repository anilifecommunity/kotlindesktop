package me.enivzoy.anilife.app.screens

import me.enivzoy.anilife.app.data.portableUserDataDirectory
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material.icons.rounded.CheckCircle
import me.enivzoy.anilife.app.ui.GlassButton
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import me.enivzoy.anilife.app.ui.AppDropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import me.enivzoy.anilife.core.net.DnsProvider
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.launch
import kotlin.math.roundToInt
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.hoverable
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isAltPressed
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.IconButton
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.semantics.heading
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.data.NetworkSettingsController
import me.enivzoy.anilife.app.data.ServerPreference
import me.enivzoy.anilife.app.data.ServerPriorityMode
import me.enivzoy.anilife.app.data.orderedServerPreferences
import me.enivzoy.anilife.app.data.applyChineseNewYear
import me.enivzoy.anilife.app.data.chooseTheme
import me.enivzoy.anilife.app.data.chooseUiLanguage
import me.enivzoy.anilife.app.data.AniListRepository
import me.enivzoy.anilife.app.data.AppBackup
import me.enivzoy.anilife.app.data.RecoveryPoint
import me.enivzoy.anilife.app.data.recoveryCopies
import me.enivzoy.anilife.app.data.AppSettingsStore
import me.enivzoy.anilife.app.data.AppearanceEffect
import me.enivzoy.anilife.app.data.RecommendedSetting
import me.enivzoy.anilife.app.data.applyRecommendedSettings
import me.enivzoy.anilife.app.data.UpdateChannel
import me.enivzoy.anilife.app.data.BackgroundMode
import me.enivzoy.anilife.app.data.AutoDetectCandidate
import me.enivzoy.anilife.app.data.AutoDetectScan
import me.enivzoy.anilife.app.data.AutoDetectService
import me.enivzoy.anilife.app.data.AutoDetectStatus
import me.enivzoy.anilife.app.data.AutoDetectSkipReason
import me.enivzoy.anilife.app.data.AutoDetectSkipped
import me.enivzoy.anilife.app.data.BackupDocument
import me.enivzoy.anilife.app.data.BackupSettings
import me.enivzoy.anilife.app.data.selectedSections
import me.enivzoy.anilife.app.data.streamingDownloadOptions
import me.enivzoy.anilife.app.data.DataTransfer
import me.enivzoy.anilife.app.data.RestoreSummary
import me.enivzoy.anilife.app.data.MalImportSummary
import me.enivzoy.anilife.app.data.AccountTransferNotice
import me.enivzoy.anilife.app.data.DirectMediaDownloader
import me.enivzoy.anilife.app.data.RecapStoreInstance
import me.enivzoy.anilife.app.data.RecapSummary
import me.enivzoy.anilife.app.data.YtDlp
import me.enivzoy.anilife.app.data.DiscordPresenceState
import me.enivzoy.anilife.app.data.DiscordPresenceStatus
import me.enivzoy.anilife.app.data.DefaultPlayerKeyBindings
import me.enivzoy.anilife.app.data.PlayerAction
import me.enivzoy.anilife.app.data.isBindablePlayerKey
import me.enivzoy.anilife.app.data.rebindPlayerKey
import me.enivzoy.anilife.app.data.ANILIFE_ICON_URL
import me.enivzoy.anilife.app.data.DownloadJob
import me.enivzoy.anilife.app.ui.AniLifeColors
import me.enivzoy.anilife.app.ui.ArtworkBackdrop
import me.enivzoy.anilife.app.ui.AmbientWallpaper
import me.enivzoy.anilife.app.ui.GlassShapes
import me.enivzoy.anilife.app.ui.frostedTransition
import me.enivzoy.anilife.app.ui.isGlassTheme
import me.enivzoy.anilife.app.ui.theme.glassStyle
import me.enivzoy.anilife.app.ui.GlassSelectionColumn
import me.enivzoy.anilife.app.ui.glassAnchor
import me.enivzoy.anilife.app.ui.liquidSpring
import me.enivzoy.anilife.app.ui.isLiquidGlass
import me.enivzoy.anilife.app.ui.DiscordProfilePreview
import me.enivzoy.anilife.app.ui.appEnter
import me.enivzoy.anilife.app.ui.PageScrollbar
import me.enivzoy.anilife.app.ui.ThemeEditor
import me.enivzoy.anilife.app.ui.RemoteTheme
import me.enivzoy.anilife.app.ui.RemoteThemeSource
import me.enivzoy.anilife.app.ui.UiLanguage
import me.enivzoy.anilife.app.ui.LocalUiLanguage
import me.enivzoy.anilife.app.ui.UiText
import me.enivzoy.anilife.app.ui.uiText
import me.enivzoy.anilife.app.ui.effectText
import me.enivzoy.anilife.app.ui.playerActionText
import me.enivzoy.anilife.app.ui.playerKeyText
import me.enivzoy.anilife.app.ui.updateChannelText
import me.enivzoy.anilife.app.ui.caveIcon
import me.enivzoy.anilife.app.ui.englishOverrideEnabled
import me.enivzoy.anilife.app.ui.fetchRemoteTheme
import me.enivzoy.anilife.app.ui.glassSurface
import me.enivzoy.anilife.app.ui.edgeOutline
import me.enivzoy.anilife.app.ui.theme.LocalAppearance
import me.enivzoy.anilife.app.ui.theme.ScrollAnimationDuration
import me.enivzoy.anilife.app.ui.theme.ScrollbarVisibility
import me.enivzoy.anilife.app.ui.theme.ThemeMode
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import javax.swing.JFileChooser
import javax.swing.filechooser.FileNameExtensionFilter

internal sealed interface UpdateCheckStatus {
    data object Checking : UpdateCheckStatus
    data class UpToDate(val version: String) : UpdateCheckStatus
    data class Failed(val detail: String?) : UpdateCheckStatus
}

@Composable
internal fun updateCheckText(status: UpdateCheckStatus): String = when (status) {
    UpdateCheckStatus.Checking -> uiText(UiText.APP_CHECKING_STATUS)
    is UpdateCheckStatus.UpToDate -> uiText(UiText.APP_UP_TO_DATE, status.version)
    is UpdateCheckStatus.Failed -> uiText(UiText.APP_CHECK_FAILED, status.detail ?: uiText(UiText.APP_UNKNOWN_ERROR))
}

/**
 * Settings, laid out as a sidebar of pages and a scrolling panel of rows. Every control maps to a
 * real [AppSettings] field; rows for engines that are not ported yet stay out of the list.
 */
@Composable
internal fun SettingsScreen(
    settings: AppSettings,
    caveMode: Boolean = false,
    repository: AniListRepository,
    videoProviders: me.enivzoy.anilife.app.data.AnimeVideoProviders,
    discordState: DiscordPresenceState,
    onSettingsChange: ((AppSettings) -> AppSettings) -> Unit,
    onDiscordConnect: () -> Unit,
    currentVersion: String = "unknown",
    updateCheckStatus: UpdateCheckStatus? = null,
    checkingForUpdates: Boolean = false,
    onCheckForUpdates: () -> Unit = {},
    autoDetect: AutoDetectService? = null,
    autoDetectScan: AutoDetectScan? = null,
    autoDetectRunning: Boolean = false,
    autoDetectStatus: AutoDetectStatus? = null,
    releaseNotifier: me.enivzoy.anilife.app.data.ReleaseNotifier? = null,
    modifier: Modifier = Modifier,
    downloadJobs: StateFlow<List<DownloadJob>>? = null,
) {
    var page by remember { mutableStateOf(SettingsPage.Player) }
    var jumpTo by remember { mutableStateOf<PlayerSection?>(null) }
    var query by remember { mutableStateOf("") }
    var favoritesOpen by remember { mutableStateOf(false) }
    var appearancePresetTarget by remember { mutableStateOf<RemoteThemeSource?>(null) }
    var listeningForAction by remember { mutableStateOf<PlayerAction?>(null) }
    var shortcutMessage by remember { mutableStateOf<ShortcutMessage?>(null) }

    LaunchedEffect(caveMode) {
        if (!page.visibleInMode(caveMode)) page = SettingsPage.Player
    }
    val language = LocalUiLanguage.current
    val filtering = favoritesOpen || query.isNotBlank()
    val favorites = remember(settings.favoriteSettings) { favoriteSettingIds(settings.favoriteSettings) }
    val results = remember(query, caveMode, language, favoritesOpen, favorites) {
        searchSettings(query, caveMode, language, if (favoritesOpen) favorites else null)
    }

    Box(
        Modifier.fillMaxSize().onPreviewKeyEvent { event ->
            val target = listeningForAction ?: return@onPreviewKeyEvent false
            if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent true
            if (event.key == Key.Escape) {
                listeningForAction = null
                shortcutMessage = null
                return@onPreviewKeyEvent true
            }
            if (event.isCtrlPressed || event.isAltPressed || event.isMetaPressed || !event.key.isBindablePlayerKey()) {
                return@onPreviewKeyEvent true
            }
            val rebind = rebindPlayerKey(settings.keyBindings, target, event.key)
            onSettingsChange { current -> current.copy(keyBindings = rebind.bindings) }
            shortcutMessage = ShortcutMessage(event.key, target, rebind.conflictWith)
            listeningForAction = null
            true
        }
    ) {
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val compact = maxWidth < 880.dp
            val settingsSidebarWidth = (maxWidth * 0.26f).coerceIn(176.dp, 256.dp)
            val inset = if (compact) 14.dp else 24.dp
            val glass = isGlassTheme
            Row(modifier.fillMaxSize()) {
                SettingsSidebar(
                    page = page,
                    query = query,
                    caveMode = caveMode,
                    width = settingsSidebarWidth,
                    favoritesOpen = favoritesOpen,
                    onFavorites = {
                        listeningForAction = null
                        favoritesOpen = !favoritesOpen
                        query = ""
                    },
                    onQueryChange = {
                        listeningForAction = null
                        favoritesOpen = false
                        query = it
                    },
                    onSelect = {
                        listeningForAction = null
                        appearancePresetTarget = null
                        page = it
                        favoritesOpen = false
                        query = ""
                    },
                )
                if (!glass) Box(Modifier.width(1.dp).fillMaxHeight().background(AniLifeColors.SettingsDivider))
                Column(Modifier.weight(1f).fillMaxHeight()) {
                    val playerPage = page == SettingsPage.Player && !filtering
                    val offsets = remember(playerPage) { mutableStateMapOf<PlayerSection, Int>() }
                    SettingsHeader(
                        inset = inset,
                        onJump = if (playerPage) ({ jumpTo = it }) else null,
                        title = when {
                            favoritesOpen -> uiText(UiText.SETTINGS_FAVORITES)
                            filtering -> uiText(UiText.SEARCH_RESULTS)
                            else -> uiText(page.titleKey)
                        },
                        subtitle = if (favoritesOpen) {
                            uiText(UiText.SETTINGS_FAVORITES_HELP)
                        } else if (!filtering) {
                            uiText(page.subtitleKey)
                        } else {
                            uiText(if (results.size == 1) UiText.SETTINGS_SEARCH_ONE else UiText.SETTINGS_SEARCH_MANY, results.size, query.trim())
                        },
                    )
                    val settingsScrollState = rememberScrollState()
                    LaunchedEffect(page, filtering, favoritesOpen) {
                        if (page != SettingsPage.Appearance || appearancePresetTarget == null) settingsScrollState.scrollTo(0)
                    }
                    LaunchedEffect(playerPage, jumpTo) {
                        val target = jumpTo ?: return@LaunchedEffect
                        if (playerPage) {
                            val y = snapshotFlow { offsets[target] }.first { it != null }
                            settingsScrollState.scrollTo(requireNotNull(y))
                        }
                        jumpTo = null
                    }
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        Column(
                            Modifier.fillMaxSize()
                                .padding(start = 4.dp, end = 8.dp)
                                .then(
                                    if (glass) {
                                        val shape = if (isLiquidGlass) RoundedCornerShape(24.dp) else GlassShapes.grouped
                                        Modifier.padding(end = 8.dp, bottom = 14.dp).clip(shape).glassSurface(shape)
                                    } else {
                                        val shape = RoundedCornerShape(topStart = 18.dp, topEnd = 18.dp)
                                        Modifier.clip(shape).background(AniLifeColors.SettingsPanel)
                                            .edgeOutline(1.dp, 18.dp, AniLifeColors.SettingsBorder, topOnly = true)
                                    },
                                )
                                .verticalScroll(settingsScrollState)
                                .padding(horizontal = inset, vertical = 8.dp),
                        ) {
                            if (filtering) {
                                SearchResults(results, favorites, favoritesOpen, onFavorite = { entry ->
                                    onSettingsChange { current ->
                                        current.copy(favoriteSettings = toggleSettingFavorite(current.favoriteSettings, entry))
                                    }
                                }) {
                                    appearancePresetTarget = null
                                    page = it.page
                                    jumpTo = it.playerSection
                                    favoritesOpen = false
                                    query = ""
                                }
                            } else {
                                when (page) {
                                    SettingsPage.Recommended -> RecommendedSettingsPage(
                                        settings = settings,
                                        caveMode = caveMode,
                                        onSettingsChange = onSettingsChange,
                                        onOpenPage = { page = it },
                                        onOpenPreset = { source ->
                                            appearancePresetTarget = source
                                            page = SettingsPage.Appearance
                                        },
                                    )
                                    SettingsPage.Player -> PlayerSettings(
                                        settings = settings,
                                        onSettingsChange = onSettingsChange,
                                        listeningForAction = listeningForAction,
                                        onListen = { listeningForAction = it },
                                        shortcutMessage = shortcutMessage,
                                        anchor = { section ->
                                            Modifier.onPlaced { offsets[section] = it.positionInParent().y.toInt() }
                                        },
                                    )
                                    SettingsPage.Cave -> CaveSettings(settings, onSettingsChange)
                                    SettingsPage.Subtitles -> SubtitleSettings(settings, onSettingsChange)
                                    SettingsPage.Downloads -> DownloadSettings(
                                        settings = settings,
                                        onSettingsChange = onSettingsChange,
                                        autoDetect = autoDetect,
                                        autoDetectScan = autoDetectScan,
                                        autoDetectRunning = autoDetectRunning,
                                        autoDetectStatus = autoDetectStatus,
                                    )
                                    SettingsPage.Servers -> ServerSettings(settings, videoProviders, onSettingsChange)
                                    SettingsPage.Accounts -> AccountSettings(
                                        settings = settings,
                                        discordState = discordState,
                                        onSettingsChange = onSettingsChange,
                                        onDiscordConnect = onDiscordConnect,
                                    )
                                    SettingsPage.Notifications -> NotificationSettings(settings, onSettingsChange, releaseNotifier, caveMode)
                                    SettingsPage.Content -> ContentSettings(settings, onSettingsChange)
                                    SettingsPage.Appearance -> AppearanceSettings(settings, onSettingsChange, appearancePresetTarget) { appearancePresetTarget = null }
                                    SettingsPage.Data -> DataSettings(settings, onSettingsChange, repository)
                                    SettingsPage.Diagnostics -> DiagnosticsSettings(settings, onSettingsChange, currentVersion, downloadJobs)
                                    SettingsPage.App -> AppSettingsPage(
                                        settings = settings,
                                        onSettingsChange = onSettingsChange,
                                        currentVersion = currentVersion,
                                        updateCheckStatus = updateCheckStatus,
                                        checkingForUpdates = checkingForUpdates,
                                        onCheckForUpdates = onCheckForUpdates,
                                    )
                                    SettingsPage.About -> AboutSettings(currentVersion, settings)
                                }
                            }
                            Spacer(Modifier.height(12.dp))
                        }
                        PageScrollbar(
                            rememberScrollbarAdapter(settingsScrollState),
                            Modifier.align(Alignment.CenterEnd),
                        )
                    }
                }
            }
        }
        listeningForAction?.let { target ->
            Box(
                Modifier.align(Alignment.BottomCenter)
                    .padding(24.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(AniLifeColors.Card)
                    .border(1.dp, AniLifeColors.Border, RoundedCornerShape(12.dp))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            ) {
                Text(
                    uiText(UiText.SETTING_BIND_KEY, uiText(playerActionText(target))),
                    color = AniLifeColors.Foreground,
                    fontSize = 13.sp,
                )
            }
        }
    }
}

internal enum class SettingsPage(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val keywords: String,
) {
    Recommended("Recommended", "Suggested settings and their trade-offs", Icons.Rounded.Star, "suggested recommendations apply all"),
    Player("Player", "Playback, skipping, and how the player looks", Icons.Rounded.PlayCircle, "audio dubbed sub resume autoplay skip volume picture gpu hardware decoding performance"),
    Cave("The Cave", "Cave appearance and sound", caveIcon, "cave disco music"),
    Subtitles("Subtitles", "Captions, language, and text size", Icons.Rounded.Subtitles, "captions subtitles language text size"),
    Downloads("Downloads", "Where episodes are saved", Icons.Rounded.Download, "folder directory storage path"),
    Servers("Servers", "The video providers AniLife plays through", Icons.Rounded.Dns, "providers streaming wasm servers extensions"),
    Accounts("Accounts & sync", "Discord presence and list sync", Icons.Rounded.Sync, "discord rich presence myanimelist mal account"),
    Notifications("Notifications", "Release and episode alerts", Icons.Rounded.Notifications, "alerts reminders episodes releases"),
    Content("Content", "Titles and what the app opens with", Icons.Rounded.VideoLibrary, "title language romaji english native"),
    Appearance("Appearance", "Themes, colors, typography and motion", Icons.Rounded.Palette, "css theme colors palette font typeface editor"),
    Data("Data", "Backups, MyAnimeList files, and storage", Icons.Rounded.Storage, "buffer memory cache storage backup restore export import xml json"),
    Diagnostics("Diagnostics", "Local logs and troubleshooting", Icons.Rounded.Info, "logs diagnostic troubleshooting debug support report"),
    App("App", "Updates and startup", Icons.Rounded.Apps, "updates version release startup intro splash"),
    About("About", "Version, community links and player shortcuts", Icons.Rounded.Info, "app version metadata player providers credits links website discord shortcuts repository"),
    ;

    val titleKey: UiText get() = when (this) {
        Recommended -> UiText.RECOMMENDED
        Player -> UiText.PLAYER
        Cave -> UiText.CAVE
        Subtitles -> UiText.SUBTITLES
        Downloads -> UiText.DOWNLOADS
        Servers -> UiText.SERVERS
        Accounts -> UiText.ACCOUNTS
        Notifications -> UiText.NOTIFICATIONS
        Content -> UiText.CONTENT
        Appearance -> UiText.APPEARANCE
        Data -> UiText.DATA
        Diagnostics -> UiText.DIAGNOSTICS
        App -> UiText.APP
        About -> UiText.ABOUT
    }

    val subtitleKey: UiText get() = when (this) {
        Recommended -> UiText.SETTINGS_RECOMMENDED_DESCRIPTION
        Player -> UiText.SETTINGS_PLAYER_DESCRIPTION
        Cave -> UiText.SETTINGS_CAVE_DESCRIPTION
        Subtitles -> UiText.SETTINGS_SUBTITLES_DESCRIPTION
        Downloads -> UiText.SETTINGS_DOWNLOADS_DESCRIPTION
        Servers -> UiText.SETTINGS_SERVERS_DESCRIPTION
        Accounts -> UiText.ACCOUNT_SUBTITLE
        Notifications -> UiText.SETTINGS_NOTIFICATIONS_DESCRIPTION
        Content -> UiText.SETTINGS_CONTENT_DESCRIPTION
        Appearance -> UiText.SETTINGS_APPEARANCE_DESCRIPTION
        Data -> UiText.SETTINGS_DATA_DESCRIPTION
        Diagnostics -> UiText.SETTINGS_DIAGNOSTICS_DESCRIPTION
        App -> UiText.SETTINGS_APP_DESCRIPTION
        About -> UiText.SETTINGS_ABOUT_DESCRIPTION
    }
}

internal enum class PlayerSection(val title: UiText) {
    Playback(UiText.SETTING_PLAYBACK),
    Next(UiText.SETTING_NEXT),
    Streaming(UiText.SETTING_STREAM),
    Controls(UiText.SETTING_CONTROLS),
    Skipping(UiText.SETTING_SKIPPING),
    Picture(UiText.SETTING_PICTURE),
    Shortcuts(UiText.ABOUT_SHORTCUT_HEADING),
    Performance(UiText.SETTING_PERFORMANCE),
}

internal data class SettingSearchEntry(
    val label: String,
    val page: SettingsPage,
    val keywords: String,
    val display: UiText,
) {
    val playerSection: PlayerSection? get() = if (page != SettingsPage.Player) null else when (display) {
        UiText.SETTING_AUTOPLAY, UiText.PLAYER_COUNTDOWN, UiText.PLAYER_FILLER -> PlayerSection.Next
        UiText.PLAYER_AUTO_QUALITY, UiText.PLAYER_NORMALIZE, UiText.PLAYER_SERIES, UiText.SETTINGS_SEARCH_VOLUME -> PlayerSection.Streaming
        UiText.PLAYER_AMBIENT, UiText.PLAYER_BUTTONS, UiText.PLAYER_TIMEOUT, UiText.SETTING_PAUSE_DETAILS -> PlayerSection.Controls
        UiText.SETTING_SKIP, UiText.SETTING_SKIP_LENGTH, UiText.SETTING_SKIP_INTRO,
        UiText.SETTING_SKIP_OUTRO -> PlayerSection.Skipping
        UiText.SETTING_SCREEN_SIZE, UiText.SETTING_SCREENSHOT -> PlayerSection.Picture
        UiText.ABOUT_SHORTCUT_HEADING -> PlayerSection.Shortcuts
        UiText.SETTING_GPU, UiText.SETTING_MPV_BUFFER -> PlayerSection.Performance
        else -> PlayerSection.Playback
    }
}

private fun SettingsPage.visibleInMode(caveMode: Boolean): Boolean = when (this) {
    SettingsPage.Cave -> caveMode
    SettingsPage.Servers, SettingsPage.Accounts, SettingsPage.Data, SettingsPage.Downloads -> !caveMode
    else -> true
}

internal fun favoriteSettingIds(value: String): Set<String> = value.split(',').filter(String::isNotBlank).toSet()

internal fun toggleSettingFavorite(value: String, entry: SettingSearchEntry): String {
    val current = favoriteSettingIds(value)
    val id = entry.display.name
    return (if (id in current) current - id else current + id).joinToString(",")
}

internal fun searchSettings(
    query: String,
    caveMode: Boolean,
    language: UiLanguage,
    favorites: Set<String>? = null,
): List<SettingSearchEntry> {
    if (query.isBlank() && favorites == null) return emptyList()
    val words = query.trim().split(Regex("\\s+"))
    return settingSearchEntries.filter { entry ->
        (favorites == null || entry.display.name in favorites) &&
            entry.page.visibleInMode(caveMode) &&
            words.all { word ->
                entry.label.contains(word, true) || entry.keywords.contains(word, true) ||
                    entry.page.title.contains(word, true) || entry.display.inLanguage(language).contains(word, true) ||
                    entry.page.titleKey.inLanguage(language).contains(word, true)
            }
    }
}

private val settingSearchEntries = listOf(
    SettingSearchEntry("Recommended settings", SettingsPage.Recommended, "suggested recommendations apply all", UiText.SETTINGS_SEARCH_RECOMMENDED),
    SettingSearchEntry("Smart downloads", SettingsPage.App, "experimental automatic next episode download", UiText.RECOMMENDED_SMART),
    SettingSearchEntry("Offline playback", SettingsPage.Downloads, "offline mode local chapters", UiText.OFFLINE_MODE),
    SettingSearchEntry("Compact interface", SettingsPage.Appearance, "compact size density", UiText.COMPACT_UI),
    SettingSearchEntry("Sidebar shortcuts", SettingsPage.Appearance, "sidebar navigation hide buttons", UiText.SHORTCUTS_SIDEBAR),
    SettingSearchEntry("Activity indicator", SettingsPage.Appearance, "pill downloads music", UiText.ACTIVITY_PILL),
    SettingSearchEntry("Recommendations", SettingsPage.Appearance, "watch history recommendations", UiText.WATCH_SUGGESTIONS),
    SettingSearchEntry("Session recovery", SettingsPage.Data, "crash restore resume", UiText.SESSION_RESTORE),
    SettingSearchEntry("Recently viewed", SettingsPage.Data, "clear recent anime history privacy browsing", UiText.RECENT_ANIME),
    SettingSearchEntry("Export diagnostics", SettingsPage.Diagnostics, "report runtime memory", UiText.DIAG_EXPORT),
    SettingSearchEntry("Anime hover previews", SettingsPage.Appearance, "cover poster hover trailer preview banner", UiText.COVER_PREVIEWS),
    SettingSearchEntry("Performance mode", SettingsPage.Appearance, "performance hardware low power", UiText.PERFORMANCE_MODE),
    SettingSearchEntry("Wallpaper", SettingsPage.Appearance, "image background blur dim artwork adaptive", UiText.APPEARANCE_IMAGE),
    SettingSearchEntry("DNS provider", SettingsPage.App, "network cloudflare google quad9 dns over https privacy", UiText.DNS_PROVIDER),
    SettingSearchEntry("Test connection", SettingsPage.App, "network latency anilist extindex", UiText.NET_TEST),
    SettingSearchEntry("Proxy", SettingsPage.App, "network socks4 socks5 http proxy rate limit", UiText.PROXY),
    SettingSearchEntry("Menu Ambience", SettingsPage.App, "experimental relaxing music background soundtrack", UiText.APP_AMBIENCE),
    SettingSearchEntry("Manga", SettingsPage.App, "experimental reader suwayomi extensions", UiText.MANGA),
    SettingSearchEntry("Readers", SettingsPage.App, "experimental plugin import local comics cbz zip epub web novels light novels webnovels lightnovels", UiText.NOVELS),
    SettingSearchEntry("Interface language", SettingsPage.App, "experimental chinese english translation preview", UiText.INTERFACE_LANGUAGE),
    SettingSearchEntry("Default audio", SettingsPage.Player, "playback version audio sub dubbed language track", UiText.SETTING_AUDIO_DEFAULT),
    SettingSearchEntry("Ambient cinema", SettingsPage.Player, "video color letterbox glow", UiText.PLAYER_AMBIENT),
    SettingSearchEntry("Player buttons", SettingsPage.Player, "toolbar layout reorder hide customize", UiText.PLAYER_BUTTONS),
    SettingSearchEntry("Hide controls after", SettingsPage.Player, "timeout delay seconds", UiText.PLAYER_TIMEOUT),
    SettingSearchEntry("Automatic backups", SettingsPage.Data, "local recovery copies restore update", UiText.AUTO_BACKUPS),
    SettingSearchEntry("Resume where you left off", SettingsPage.Player, "continue progress resume", UiText.RECOMMENDED_RESUME),
    SettingSearchEntry("Start playback in fullscreen", SettingsPage.Player, "fullscreen window border player", UiText.SETTING_FULLSCREEN),
    SettingSearchEntry("Autoplay next episode", SettingsPage.Player, "next episode autoplay", UiText.SETTING_AUTOPLAY),
    SettingSearchEntry("Autoplay countdown", SettingsPage.Player, "next episode timer", UiText.PLAYER_COUNTDOWN),
    SettingSearchEntry("Skip filler during autoplay", SettingsPage.Player, "next episode", UiText.PLAYER_FILLER),
    SettingSearchEntry("Submit AniList progress", SettingsPage.Player, "watched percent threshold", UiText.SETTING_SUBMIT),
    SettingSearchEntry("Lower quality on slow connections", SettingsPage.Player, "adaptive resolution streaming", UiText.PLAYER_AUTO_QUALITY),
    SettingSearchEntry("Normalize volume", SettingsPage.Player, "audio sound", UiText.PLAYER_NORMALIZE),
    SettingSearchEntry("Remember speed, audio and subtitles per series", SettingsPage.Player, "preferences delay", UiText.PLAYER_SERIES),
    SettingSearchEntry("Screenshot resolution", SettingsPage.Player, "capture 4K 8K", UiText.SETTING_SCREENSHOT),
    SettingSearchEntry("Pause details", SettingsPage.Player, "overlay", UiText.SETTING_PAUSE_DETAILS),
    SettingSearchEntry("Skip button", SettingsPage.Player, "opening ending intro outro forward", UiText.SETTING_SKIP),
    SettingSearchEntry("Skip button length", SettingsPage.Player, "seconds duration skip", UiText.SETTING_SKIP_LENGTH),
    SettingSearchEntry("Skip intro and recap automatically", SettingsPage.Player, "intro outro recap opening skip auto", UiText.SETTING_SKIP_INTRO),
    SettingSearchEntry("Skip outro automatically", SettingsPage.Player, "intro outro recap ending skip auto", UiText.SETTING_SKIP_OUTRO),
    SettingSearchEntry("Screen size", SettingsPage.Player, "fit crop fill scaling display", UiText.SETTING_SCREEN_SIZE),
    SettingSearchEntry("Player volume", SettingsPage.Player, "audio sound volume", UiText.SETTINGS_SEARCH_VOLUME),
    SettingSearchEntry("Keyboard shortcuts", SettingsPage.Player, "keys binding rebind shortcuts pause seek volume fullscreen", UiText.ABOUT_SHORTCUT_HEADING),
    SettingSearchEntry("GPU acceleration", SettingsPage.Player, "hardware decoding gpu graphics card cpu decoder performance", UiText.SETTING_GPU),
    SettingSearchEntry("Software UI rendering", SettingsPage.Appearance, "graphics gpu checkerboard stripes artifacts glitches compatibility", UiText.APPEARANCE_SOFTWARE_UI),
    SettingSearchEntry("Extended mpv buffering", SettingsPage.Player, "stream cache reconnect memory buffering", UiText.SETTING_MPV_BUFFER),
    SettingSearchEntry("Screen fade transitions", SettingsPage.Appearance, "animation transitions cut instant gpu", UiText.APPEARANCE_FADE),
    SettingSearchEntry("Stable scroll keys", SettingsPage.Appearance, "list keys poster grid scrolling performance", UiText.APPEARANCE_SCROLL_KEYS),
    SettingSearchEntry("Debounced search", SettingsPage.App, "search typing pause anilist debounce", UiText.RECOMMENDED_SEARCH),
    SettingSearchEntry("Disk image cache", SettingsPage.Data, "poster artwork cache disk storage images", UiText.DATA_CACHE),
    SettingSearchEntry("Diagnostic logging", SettingsPage.Diagnostics, "logs diagnostic troubleshooting debug support report", UiText.DIAGNOSTIC_LOGGING),
    SettingSearchEntry("Disco mode", SettingsPage.Cave, "animation colors", UiText.CAVE_DISCO),
    SettingSearchEntry("Music", SettingsPage.Cave, "sound soundtrack", UiText.CAVE_MUSIC),
    SettingSearchEntry("Incognito", SettingsPage.Cave, "privacy history progress discord logs", UiText.CAVE_INCOGNITO),
    SettingSearchEntry("Show captions by default", SettingsPage.Subtitles, "captions subtitles text default", UiText.CAPTION_DEFAULT),
    SettingSearchEntry("Preferred caption language", SettingsPage.Subtitles, "captions subtitles language", UiText.CAPTION_LANGUAGE),
    SettingSearchEntry("Caption size", SettingsPage.Subtitles, "captions subtitles text scale size", UiText.SETTINGS_SEARCH_CAPTION_SIZE),
    SettingSearchEntry("Download folder", SettingsPage.Downloads, "directory location path storage", UiText.DL_SETTING_FOLDER),
    SettingSearchEntry("Generated recaps", SettingsPage.Downloads, "yt-dlp clear recap cache", UiText.DL_SETTING_RECAPS),
    SettingSearchEntry("Auto-detect downloads", SettingsPage.Downloads, "watch folder monitor auto import scan detect library", UiText.DL_SETTING_AUTO),
    SettingSearchEntry("Watched folders", SettingsPage.Downloads, "auto detect watch directory downloads inbox", UiText.SETTINGS_SEARCH_WATCHED),
    SettingSearchEntry("Wait before importing", SettingsPage.Downloads, "settle delay finish complete quiet auto detect", UiText.DL_SETTING_WAIT),
    SettingSearchEntry("Video providers", SettingsPage.Servers, "providers servers streaming wasm extensions", UiText.SETTINGS_SEARCH_PROVIDERS),
    SettingSearchEntry("Discord Rich Presence", SettingsPage.Accounts, "discord activity status watching idle connect", UiText.SETTINGS_SEARCH_DISCORD),
    SettingSearchEntry("Episode notices", SettingsPage.Notifications, "airing release notifications check interval", UiText.NOTICE_SETTINGS_EPISODES),
    SettingSearchEntry("Download notices", SettingsPage.Notifications, "download alerts success failure", UiText.NOTICE_SETTINGS_DOWNLOADS),
    SettingSearchEntry("Desktop pop-ups", SettingsPage.Notifications, "notifications privacy hide playback quiet", UiText.NOTICE_SETTINGS_DESKTOP),
    SettingSearchEntry("Title display language", SettingsPage.Content, "anime name title romaji english native", UiText.TITLE_LANGUAGE),
    SettingSearchEntry("Spoiler protection", SettingsPage.Content, "spoilers hide unwatched episode titles blur thumbnails tags", UiText.SPOILER_PROTECTION),
    SettingSearchEntry("High Refresh Rate UI", SettingsPage.Appearance, "120fps animation frame rate smooth refresh", UiText.RECOMMENDED_REFRESH),
    SettingSearchEntry("Appearance theme", SettingsPage.Appearance, "default frosted glass liquid glass christmas theme mode look preview", UiText.SETTINGS_SEARCH_THEME),
    SettingSearchEntry("Background", SettingsPage.Appearance, "aurora speed intensity motion wallpaper still solid theme colors", UiText.APPEARANCE_BACKGROUND),
    SettingSearchEntry("Effects", SettingsPage.Appearance, "snow snowfall disco rain cloud lantern bird insect leaves petals stars bubbles fireflies animation overlay", UiText.APPEARANCE_EFFECTS),
    SettingSearchEntry("Smooth scrolling", SettingsPage.Appearance, "scroll animation programmatic jump fling", UiText.APPEARANCE_SMOOTH),
    SettingSearchEntry("Scrollbar visibility", SettingsPage.Appearance, "scrollbar automatic always hidden rounded thumb", UiText.APPEARANCE_SCROLLBAR),
    SettingSearchEntry("Scroll animation duration", SettingsPage.Appearance, "scroll speed short normal long", UiText.APPEARANCE_SCROLL_DURATION),
    SettingSearchEntry("Reduced motion", SettingsPage.Appearance, "accessibility animation off no motion", UiText.APPEARANCE_REDUCED),
    SettingSearchEntry("Glass customization", SettingsPage.Appearance, "blur transparency highlight edge reflections", UiText.APPEARANCE_GLASS),
    SettingSearchEntry("App font", SettingsPage.Appearance, "font typeface text sans serif mono", UiText.APPEARANCE_FONT),
    SettingSearchEntry("Theme colors", SettingsPage.Appearance, "css theme colors palette editor custom look style", UiText.APPEARANCE_THEME_COLORS),
    SettingSearchEntry("Holiday preset", SettingsPage.Appearance, "seasonal recommendation holiday spring summer autumn winter", UiText.PRESET_HOLIDAY),
    SettingSearchEntry("Community preset", SettingsPage.Appearance, "community recommendation theme colors", UiText.PRESET_COMMUNITY),
    SettingSearchEntry("Playback buffer", SettingsPage.Data, "stream buffering memory", UiText.DATA_BUFFER),
    SettingSearchEntry("Back up to a file", SettingsPage.Data, "backup save export library settings json", UiText.DATA_BACKUP),
    SettingSearchEntry("Restore from a backup", SettingsPage.Data, "restore import backup android json", UiText.DATA_RESTORE),
    SettingSearchEntry("Export MyAnimeList XML", SettingsPage.Data, "mal export xml list", UiText.DATA_EXPORT),
    SettingSearchEntry("Import MyAnimeList XML", SettingsPage.Data, "mal import xml list", UiText.DATA_IMPORT),
    SettingSearchEntry("Dopamine", SettingsPage.App, "streak flex privileges daily", UiText.APP_DOPAMINE),
    SettingSearchEntry("Play startup intro", SettingsPage.App, "animation splash opening startup", UiText.APP_INTRO),
    SettingSearchEntry("Minimize to System Tray", SettingsPage.App, "tray close window minimize background", UiText.APP_TRAY),
    SettingSearchEntry("Update channel", SettingsPage.App, "release testing pre-release hotfix candidate updates", UiText.APP_CHANNEL),
    SettingSearchEntry("Check for updates on launch", SettingsPage.App, "automatic updates release startup", UiText.RECOMMENDED_UPDATES),
    SettingSearchEntry("Check for updates now", SettingsPage.App, "update version release check", UiText.SETTINGS_SEARCH_CHECK),
    SettingSearchEntry("About AniLife", SettingsPage.About, "app version metadata player credits links website discord shortcuts repository", UiText.SETTINGS_SEARCH_ABOUT),
)

@Composable
private fun SettingsSidebar(
    page: SettingsPage,
    query: String,
    favoritesOpen: Boolean,
    onFavorites: () -> Unit,
    caveMode: Boolean,
    width: Dp,
    onQueryChange: (String) -> Unit,
    onSelect: (SettingsPage) -> Unit,
) {
    val pageScrollState = rememberScrollState()
    val narrow = width < 220.dp
    val navInset = if (narrow) 8.dp else 16.dp
    Column(
        Modifier.width(width)
            .fillMaxHeight()
            .padding(top = 18.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 24.dp, end = navInset), verticalAlignment = Alignment.CenterVertically) {
            Text(
                uiText(UiText.SETTINGS),
                color = AniLifeColors.Foreground,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            FavoriteButton(favoritesOpen, uiText(UiText.SETTINGS_FAVORITES), onFavorites)
        }
        Spacer(Modifier.height(12.dp))
        SidebarSearch(query = query, onQueryChange = onQueryChange, inset = navInset)
        Spacer(Modifier.height(12.dp))
        GlassSelectionColumn(
            Modifier.weight(1f)
                .fillMaxWidth()
                .verticalScroll(pageScrollState)
                .padding(horizontal = navInset, vertical = 2.dp),
            lensHeight = 40.dp,
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            SettingsPage.entries.filter { it.visibleInMode(caveMode) }.forEach { entry ->
                val selected = entry == page && query.isBlank() && !favoritesOpen
                val requester = remember(entry) { BringIntoViewRequester() }
                LaunchedEffect(selected) {
                    if (selected) requester.bringIntoView()
                }
                Row(
                    Modifier.fillMaxWidth().bringIntoViewRequester(requester)
                        .height(40.dp)
                        .clip(if (isLiquidGlass) CircleShape else RoundedCornerShape(10.dp))
                        .then(
                            if (isGlassTheme && selected) Modifier.glassAnchor()
                            else Modifier.background(if (selected) AniLifeColors.SettingsSelected else Color.Transparent),
                        )
                        .clickable { onSelect(entry) }
                        .pointerHoverIcon(PointerIcon.Hand)
                        .padding(horizontal = if (narrow) 9.dp else 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        entry.icon,
                        contentDescription = null,
                        tint = if (selected) AniLifeColors.SettingsSelectedForeground else AniLifeColors.MutedForeground,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(if (narrow) 8.dp else 12.dp))
                    Text(
                        uiText(entry.titleKey),
                        color = if (selected) AniLifeColors.SettingsSelectedForeground else AniLifeColors.MutedForeground,
                        fontSize = if (narrow) 13.sp else 14.sp,
                        fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                    )
                }
            }
        }
    }
}

@Composable
private fun SidebarSearch(query: String, onQueryChange: (String) -> Unit, inset: Dp) {
    Row(
        Modifier.padding(horizontal = inset)
            .fillMaxWidth()
            .height(38.dp)
            .then(
                if (isGlassTheme) Modifier.glassSurface(if (isLiquidGlass) CircleShape else GlassShapes.control)
                else Modifier.clip(RoundedCornerShape(8.dp)).background(AniLifeColors.SettingsControl)
                    .border(1.dp, AniLifeColors.SettingsControlBorder, RoundedCornerShape(8.dp)),
            )
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Rounded.Search,
            contentDescription = uiText(UiText.SEARCH_SETTINGS),
            tint = AniLifeColors.MutedForeground,
            modifier = Modifier.size(16.dp),
        )
        Spacer(Modifier.width(8.dp))
        BasicTextField(
            value = query,
            onValueChange = onQueryChange,
            singleLine = true,
            textStyle = TextStyle(color = AniLifeColors.Foreground, fontSize = 13.sp),
            cursorBrush = SolidColor(AniLifeColors.Foreground),
            modifier = Modifier.weight(1f),
            decorationBox = { inner ->
                Box {
                    if (query.isBlank()) {
                        Text(uiText(UiText.SEARCH_SETTINGS), color = AniLifeColors.MutedForeground, fontSize = 13.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    inner()
                }
            },
        )
        if (query.isNotEmpty()) {
            IconButton(onClick = { onQueryChange("") }, modifier = Modifier.size(26.dp)) {
                Icon(Icons.Rounded.Close, uiText(UiText.CLEAR_SEARCH), Modifier.size(15.dp), tint = AniLifeColors.Foreground)
            }
        }
    }
}

@Composable
private fun SettingsHeader(title: String, subtitle: String, inset: Dp, onJump: ((PlayerSection) -> Unit)?) {
    Row(
        Modifier.fillMaxWidth().padding(start = inset + 4.dp, end = 18.dp, top = 16.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, color = AniLifeColors.Foreground, fontSize = 22.sp, fontWeight = FontWeight.SemiBold)
            Text(subtitle, color = AniLifeColors.MutedForeground, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (onJump != null) {
            var expanded by remember { mutableStateOf(false) }
            Box {
                GlassButton(onClick = { expanded = true }, compact = true) {
                    Text(uiText(UiText.SETTING_JUMP), fontSize = 13.sp)
                    Icon(Icons.Rounded.ExpandMore, null, Modifier.size(16.dp))
                }
                AppDropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                    PlayerSection.entries.forEach { section ->
                        DropdownMenuItem(
                            text = { Text(uiText(section.title), fontSize = 13.sp) },
                            onClick = { expanded = false; onJump(section) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FavoriteButton(active: Boolean, label: String, onClick: () -> Unit) {
    IconButton(onClick, Modifier.size(32.dp).pointerHoverIcon(PointerIcon.Hand)) {
        Icon(Icons.Rounded.Star, label, Modifier.size(19.dp),
            tint = if (active) AniLifeColors.Primary else AniLifeColors.MutedForeground.copy(alpha = 0.6f))
    }
}

@Composable
private fun SearchResults(
    results: List<SettingSearchEntry>,
    favorites: Set<String>,
    favoritesOpen: Boolean,
    onFavorite: (SettingSearchEntry) -> Unit,
    onOpen: (SettingSearchEntry) -> Unit,
) {
    if (results.isEmpty()) {
        Text(
            if (favoritesOpen) uiText(UiText.SETTINGS_FAVORITES_EMPTY) else uiText(UiText.SETTINGS_SEARCH_EMPTY),
            color = AniLifeColors.MutedForeground,
            fontSize = 13.sp,
            modifier = Modifier.padding(vertical = 12.dp),
        )
        return
    }
    results.forEach { result ->
        Row(
            Modifier.fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .clickable { onOpen(result) }
                .pointerHoverIcon(PointerIcon.Hand)
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(result.page.icon, null, Modifier.size(18.dp), tint = AniLifeColors.MutedForeground)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(if (LocalUiLanguage.current == UiLanguage.ENGLISH) result.label else uiText(result.display), color = AniLifeColors.Foreground, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                val section = result.playerSection
                val path = uiText(result.page.titleKey) + if (section == null) "" else "  /  " + uiText(section.title)
                Text(path, color = AniLifeColors.MutedForeground, fontSize = 12.sp)
            }
            val starred = result.display.name in favorites
            val label = if (LocalUiLanguage.current == UiLanguage.ENGLISH) result.label else uiText(result.display)
            FavoriteButton(starred, uiText(if (starred) UiText.SETTINGS_UNSTAR else UiText.SETTINGS_STAR, label)) {
                onFavorite(result)
            }
            Icon(
                Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = AniLifeColors.MutedForeground,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

internal data class Recommendation(
    val setting: RecommendedSetting,
    val title: UiText,
    val description: UiText,
    val page: SettingsPage,
    val location: UiText,
)

internal val recommendations = listOf(
    Recommendation(RecommendedSetting.SMART_DOWNLOADS, UiText.RECOMMENDED_SMART, UiText.RECOMMENDED_SMART_HELP,
        SettingsPage.App, UiText.RECOMMENDED_LOCATION_EXPERIMENTAL),
    Recommendation(RecommendedSetting.HIGH_REFRESH_RATE_UI, UiText.RECOMMENDED_REFRESH, UiText.RECOMMENDED_REFRESH_HELP,
        SettingsPage.Appearance, UiText.RECOMMENDED_LOCATION_MOTION),
    Recommendation(RecommendedSetting.RESUME_PLAYBACK, UiText.RECOMMENDED_RESUME, UiText.RECOMMENDED_RESUME_HELP,
        SettingsPage.Player, UiText.PLAYER),
    Recommendation(RecommendedSetting.CHECK_UPDATES, UiText.RECOMMENDED_UPDATES, UiText.RECOMMENDED_UPDATES_HELP,
        SettingsPage.App, UiText.RECOMMENDED_LOCATION_UPDATES),
    Recommendation(RecommendedSetting.DEBOUNCED_SEARCH, UiText.RECOMMENDED_SEARCH, UiText.RECOMMENDED_SEARCH_HELP,
        SettingsPage.App, UiText.RECOMMENDED_LOCATION_SEARCH),
)

@Composable
internal fun RecommendedSettingsPage(
    settings: AppSettings,
    caveMode: Boolean,
    onSettingsChange: ((AppSettings) -> AppSettings) -> Unit,
    onOpenPage: (SettingsPage) -> Unit,
    onOpenPreset: (RemoteThemeSource) -> Unit,
) {
    var pendingConfirmation by remember { mutableStateOf(false) }
    var applyAll by remember { mutableStateOf(false) }
    SettingsSection(uiText(UiText.RECOMMENDED_SECTION)) {
        SettingsNote(uiText(UiText.RECOMMENDED_NOTE))
        if (caveMode) SettingsNote(uiText(UiText.RECOMMENDED_CAVE_NOTE))
        SettingsRow(uiText(UiText.RECOMMENDED_APPLY_ALL), uiText(UiText.RECOMMENDED_APPLY_HELP)) {
            SettingsButton(uiText(UiText.RECOMMENDED_APPLY_ALL), enabled = recommendations.any { !it.setting.isEnabled(settings) }) {
                applyAll = true
                pendingConfirmation = true
            }
        }
        recommendations.forEach { recommendation ->
            SettingsRow(uiText(recommendation.title), uiText(UiText.RECOMMENDED_ROW_HELP, uiText(recommendation.description), uiText(recommendation.location))) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SettingsButton(uiText(UiText.RECOMMENDED_OPEN, uiText(recommendation.page.titleKey))) { onOpenPage(recommendation.page) }
                    SettingsSwitch(recommendation.setting.isEnabled(settings)) { enabled ->
                        if (recommendation.setting == RecommendedSetting.SMART_DOWNLOADS && enabled) {
                            applyAll = false
                            pendingConfirmation = true
                        } else {
                            onSettingsChange { recommendation.setting.setEnabled(it, enabled) }
                        }
                    }
                }
            }
        }
    }
    SettingsSection(uiText(UiText.RECOMMENDED_PRESETS)) {
        SettingsNote(uiText(UiText.RECOMMENDED_PRESETS_HELP))
        RemoteThemeSource.entries.forEach { source ->
            RemotePresetLoader(source, onSettingsChange, onOpenAppearance = { onOpenPreset(source) })
        }
    }
    if (pendingConfirmation) {
        AlertDialog(
            onDismissRequest = { pendingConfirmation = false },
            modifier = Modifier.appEnter(),
            containerColor = AniLifeColors.Card,
            titleContentColor = AniLifeColors.Foreground,
            textContentColor = AniLifeColors.MutedForeground,
            title = { Text(uiText(if (applyAll) UiText.RECOMMENDED_CONFIRM_ALL else UiText.RECOMMENDED_CONFIRM_SMART), fontWeight = FontWeight.SemiBold) },
            text = {
                Text(
                    uiText(UiText.RECOMMENDED_WARNING) + " " + uiText(if (applyAll) UiText.RECOMMENDED_WARNING_ALL else UiText.RECOMMENDED_WARNING_SINGLE),
                    fontSize = 14.sp,
                    lineHeight = 21.sp,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onSettingsChange { current ->
                        if (applyAll) applyRecommendedSettings(current) else RecommendedSetting.SMART_DOWNLOADS.setEnabled(current, true)
                    }
                    pendingConfirmation = false
                }) { Text(uiText(if (applyAll) UiText.RECOMMENDED_APPLY_ALL else UiText.RECOMMENDED_ENABLE), color = AniLifeColors.Primary) }
            },
            dismissButton = {
                TextButton(onClick = { pendingConfirmation = false }) { Text(uiText(UiText.CANCEL), color = AniLifeColors.MutedForeground) }
            },
        )
    }
}

internal data class ShortcutMessage(val key: Key, val action: PlayerAction, val conflict: PlayerAction?)

@Composable
internal fun PlayerSettings(
    settings: AppSettings,
    onSettingsChange: ((AppSettings) -> AppSettings) -> Unit,
    listeningForAction: PlayerAction?,
    onListen: (PlayerAction?) -> Unit,
    shortcutMessage: ShortcutMessage?,
    anchor: (PlayerSection) -> Modifier = { Modifier },
) {
    SettingsSection(uiText(PlayerSection.Playback.title), anchor(PlayerSection.Playback)) {
        SettingsRow(
            uiText(UiText.SETTING_AUDIO_DEFAULT),
            uiText(UiText.SETTING_PLAYBACK_HELP),
        ) {
            SettingsSegmented(
                choices = listOf("sub" to uiText(UiText.SETTING_SUBTITLED), "dub" to uiText(UiText.SETTING_DUBBED)),
                selected = settings.audio,
                onSelect = { value -> onSettingsChange { it.copy(audio = value) } },
            )
        }
        SettingsRow(
            uiText(UiText.RECOMMENDED_RESUME),
            uiText(UiText.SETTING_RESUME_HELP),
        ) {
            SettingsSwitch(settings.resumePlayback) { enabled -> onSettingsChange { it.copy(resumePlayback = enabled) } }
        }
        SettingsRow(
            uiText(UiText.SETTING_FULLSCREEN),
            uiText(UiText.SETTING_FULLSCREEN_HELP),
        ) {
            SettingsSwitch(settings.fullscreenOnPlayback) { enabled -> onSettingsChange { it.copy(fullscreenOnPlayback = enabled) } }
        }
        SettingsRow(
            uiText(UiText.SETTING_SUBMIT),
            uiText(UiText.SETTING_SUBMIT_HELP),
        ) {
            SettingsStepper(
                value = settings.aniListSubmitPercent,
                valueLabel = "${settings.aniListSubmitPercent}%",
                range = 10..100,
                step = 5,
                onChange = { value -> onSettingsChange { it.copy(aniListSubmitPercent = value) } },
            )
        }
    }
    PlayerCustomizationSettings(settings, anchor, onSettingsChange)
    SettingsSection(uiText(PlayerSection.Skipping.title), anchor(PlayerSection.Skipping)) {
        SettingsRow(
            uiText(UiText.SETTING_SKIP),
            uiText(UiText.SETTING_SKIP_HELP),
        ) {
            SettingsSwitch(settings.showSkipButton) { enabled -> onSettingsChange { it.copy(showSkipButton = enabled) } }
        }
        if (settings.showSkipButton) {
            SettingsRow(
                uiText(UiText.SETTING_SKIP_LENGTH),
                uiText(UiText.SETTING_SKIP_LENGTH_HELP),
            ) {
                SettingsStepper(
                    value = settings.skipButtonSeconds,
                    valueLabel = uiText(UiText.SETTING_SECONDS, settings.skipButtonSeconds),
                    range = 10..180,
                    step = 5,
                    onChange = { value -> onSettingsChange { it.copy(skipButtonSeconds = value) } },
                )
            }
        }
        SettingsRow(
            uiText(UiText.SETTING_SKIP_INTRO),
            uiText(UiText.SETTING_SKIP_INTRO_HELP),
        ) {
            SettingsSwitch(settings.autoSkipIntro) { enabled -> onSettingsChange { it.copy(autoSkipIntro = enabled) } }
        }
        SettingsRow(
            uiText(UiText.SETTING_SKIP_OUTRO),
            uiText(UiText.SETTING_SKIP_OUTRO_HELP),
        ) {
            SettingsSwitch(settings.autoSkipOutro) { enabled -> onSettingsChange { it.copy(autoSkipOutro = enabled) } }
        }
    }
    SettingsSection(uiText(PlayerSection.Picture.title), anchor(PlayerSection.Picture)) {
        SettingsRow(
            uiText(UiText.SETTING_SCREEN_SIZE),
            uiText(UiText.SETTING_SCREEN_SIZE_HELP),
        ) {
            SettingsSegmented(
                choices = listOf("fit" to uiText(UiText.SETTING_FIT), "crop" to uiText(UiText.SETTING_CROP), "fill" to uiText(UiText.SETTING_FILL)),
                selected = settings.contentScale,
                onSelect = { value -> onSettingsChange { it.copy(contentScale = value) } },
            )
        }
        SettingsRow(
            uiText(UiText.SETTING_SCREENSHOT),
            uiText(UiText.SETTING_SCREENSHOT_HELP),
        ) {
            SettingsSegmented(
                choices = listOf("native" to uiText(UiText.SETTING_NATIVE), "4k" to "4K", "8k" to "8K"),
                selected = settings.screenshotResolution,
                onSelect = { value -> onSettingsChange { it.copy(screenshotResolution = value) } },
            )
        }
    }
    KeyboardShortcutsSection(
        modifier = anchor(PlayerSection.Shortcuts),
        bindings = settings.keyBindings,
        listeningForAction = listeningForAction,
        onListen = onListen,
        message = shortcutMessage,
        onBindingsChange = { bindings -> onSettingsChange { it.copy(keyBindings = bindings) } },
    )
    SettingsSection(uiText(PlayerSection.Performance.title), anchor(PlayerSection.Performance)) {
        SettingsRow(
            uiText(UiText.SETTING_GPU),
            uiText(UiText.SETTING_GPU_HELP),
        ) {
            SettingsSegmented(
                choices = listOf("auto" to uiText(UiText.SETTING_AUTO), "off" to uiText(UiText.SETTING_OFF)),
                selected = settings.gpuAcceleration,
                onSelect = { value -> onSettingsChange { it.copy(gpuAcceleration = value) } },
            )
        }
        SettingsRow(
            uiText(UiText.SETTING_MPV_BUFFER),
            uiText(UiText.SETTING_MPV_BUFFER_HELP),
        ) {
            SettingsSwitch(settings.expMpvBuffering) { enabled -> onSettingsChange { it.copy(expMpvBuffering = enabled) } }
        }
    }
}

@Composable
private fun KeyboardShortcutsSection(
    modifier: Modifier,
    bindings: Map<PlayerAction, Key>,
    listeningForAction: PlayerAction?,
    onListen: (PlayerAction?) -> Unit,
    message: ShortcutMessage?,
    onBindingsChange: (Map<PlayerAction, Key>) -> Unit,
) {
    SettingsSection(uiText(PlayerSection.Shortcuts.title), modifier) {
        SettingsNote(uiText(UiText.SHORTCUT_HELP))
        val shape = RoundedCornerShape(12.dp)
        val shortcutListState = rememberLazyListState()
        Box(
            Modifier.fillMaxWidth()
                .height(324.dp)
                .clip(shape)
                .background(AniLifeColors.SettingsControl)
                .border(1.dp, AniLifeColors.SettingsControlBorder, shape)
                .padding(horizontal = 12.dp, vertical = 4.dp),
        ) {
            LazyColumn(Modifier.fillMaxSize(), state = shortcutListState) {
                PlayerAction.entries.forEach { action ->
                    item(key = action.name) {
                        ShortcutBindingRow(
                            action = action,
                            key = bindings[action] ?: DefaultPlayerKeyBindings.getValue(action),
                            listening = listeningForAction == action,
                            onListen = onListen,
                        )
                    }
                }
            }
            PageScrollbar(shortcutListState, Modifier.align(Alignment.CenterEnd))
        }
        Row(
            Modifier.fillMaxWidth().padding(top = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            SettingsButton(uiText(UiText.SHORTCUT_RESTORE)) { onBindingsChange(DefaultPlayerKeyBindings) }
            if (message != null) {
                val text = uiText(UiText.SHORTCUT_SAVED, playerKeyText(message.key, LocalUiLanguage.current), uiText(playerActionText(message.action))) +
                    (message.conflict?.let { uiText(UiText.SHORTCUT_SWAPPED, uiText(playerActionText(it))) } ?: "")
                Text(text, color = AniLifeColors.MutedForeground, fontSize = 12.sp)
            }
        }
    }
}

@Composable
private fun ShortcutBindingRow(
    action: PlayerAction,
    key: Key,
    listening: Boolean,
    onListen: (PlayerAction?) -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            uiText(playerActionText(action)),
            Modifier.weight(1f).padding(end = 12.dp),
            color = AniLifeColors.Foreground,
            fontSize = 13.sp,
        )
        ShortcutBadge(if (listening) "..." else playerKeyText(key, LocalUiLanguage.current))
        Spacer(Modifier.width(10.dp))
        SettingsButton(uiText(if (listening) UiText.SHORTCUT_LISTENING else UiText.SHORTCUT_CHANGE)) {
            onListen(if (listening) null else action)
        }
    }
}

@Composable
private fun ShortcutBadge(label: String) {
    val shape = RoundedCornerShape(7.dp)
    Text(
        label,
        Modifier.clip(shape)
            .background(AniLifeColors.Background)
            .border(1.dp, AniLifeColors.Border, shape)
            .padding(horizontal = 9.dp, vertical = 5.dp),
        color = AniLifeColors.Foreground,
        fontSize = 11.sp,
        fontWeight = FontWeight.SemiBold,
        maxLines = 1,
    )
}

@Composable
internal fun SubtitleSettings(settings: AppSettings, onSettingsChange: ((AppSettings) -> AppSettings) -> Unit) {
    var fontError by remember { mutableStateOf<UiText?>(null) }
    val importTitle = uiText(UiText.CAPTION_IMPORT_TITLE)
    val fontFilesLabel = uiText(UiText.CAPTION_FONT_FILES)
    val fontImportScope = rememberCoroutineScope()

    fun updateCaption(transform: (AppSettings) -> AppSettings) {
        onSettingsChange { transform(it).copy(captionPreset = "custom") }
    }

    fun importCustomFont() {
        val chooser = JFileChooser().apply {
            dialogTitle = importTitle
            isAcceptAllFileFilterUsed = false
            fileFilter = FileNameExtensionFilter(fontFilesLabel, "ttf", "otf")
        }
        if (chooser.showOpenDialog(null) != JFileChooser.APPROVE_OPTION) return
        val source = chooser.selectedFile
        fontImportScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    require(source.length() <= 20L * 1024L * 1024L) { "Font files must be 20 MB or smaller." }
                    val family = java.awt.Font.createFont(java.awt.Font.TRUETYPE_FONT, source).family
                    val directory = captionFontsDirectory()
                    if (!directory.exists() && !directory.mkdirs()) {
                        throw IllegalStateException("Couldn't create the custom fonts folder.")
                    }
                    val imported = File(directory, source.name)
                    if (source.canonicalFile != imported.canonicalFile) {
                        Files.copy(source.toPath(), imported.toPath(), StandardCopyOption.REPLACE_EXISTING)
                    }
                    family to imported.absolutePath
                }
            }
            result.onSuccess { (family, path) ->
                updateCaption { it.copy(captionFont = family, captionFontFile = path) }
                fontError = null
            }.onFailure {
                fontError = UiText.CAPTION_FONT_ERROR
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        Text(uiText(UiText.CAPTION_APPEARANCE), color = AniLifeColors.Foreground, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Text(
            uiText(UiText.CAPTION_HELP),
            color = AniLifeColors.MutedForeground,
            fontSize = 12.sp,
        )
        SubtitlePreview(settings)
        SettingsSegmented(
            choices = listOf(
                "classic" to uiText(UiText.CAPTION_CLASSIC),
                "boxed" to uiText(UiText.CAPTION_BOXED),
                "cinema" to uiText(UiText.CAPTION_CINEMA),
                "high-contrast" to uiText(UiText.CAPTION_CONTRAST),
            ),
            selected = settings.captionPreset.takeIf { it != "custom" },
            onSelect = { preset -> onSettingsChange { applyCaptionPreset(it, preset) } },
        )

        Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CaptionControlHeader(uiText(UiText.CAPTION_FONT), settings.captionFont)
                captionFontOptions.chunked(3).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        row.forEach { (label, family) ->
                            CaptionOptionButton(
                                modifier = Modifier.weight(1f),
                                label = uiText(label),
                                selected = settings.captionFont.equals(family, ignoreCase = true),
                                onClick = {
                                    updateCaption { it.copy(captionFont = family, captionFontFile = "") }
                                },
                            )
                        }
                    }
                }
                SettingsButton(uiText(UiText.CAPTION_IMPORT), onClick = ::importCustomFont)
                fontError?.let { Text(uiText(it), color = AniLifeColors.Destructive, fontSize = 11.sp) }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CaptionControlHeader(uiText(UiText.CAPTION_SIZE), "${(settings.subtitleScale * 100).toInt()}%")
                CaptionSlider(
                    value = settings.subtitleScale,
                    range = 0.5f..2f,
                    valueLabel = "${(settings.subtitleScale * 100).toInt()}%",
                    onChange = { value -> updateCaption { it.copy(subtitleScale = value) } },
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SettingsButton("A−") {
                        updateCaption { it.copy(subtitleScale = (it.subtitleScale - 0.1f).coerceAtLeast(0.5f)) }
                    }
                    SettingsButton("A+") {
                        updateCaption { it.copy(subtitleScale = (it.subtitleScale + 0.1f).coerceAtMost(2f)) }
                    }
                }
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CaptionControlHeader(uiText(UiText.CAPTION_TEXT_COLOR), uiText(UiText.CAPTION_OPACITY, (settings.captionTextOpacity * 100).toInt()))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    captionTextColors.forEach { color ->
                        CaptionColorSwatch(
                            color = color,
                            selected = settings.captionTextColor.equals(color, ignoreCase = true),
                            description = uiText(UiText.CAPTION_TEXT_SWATCH, color),
                            onClick = { updateCaption { it.copy(captionTextColor = color) } },
                        )
                    }
                }
                CaptionSlider(
                    value = settings.captionTextOpacity,
                    range = 0f..1f,
                    valueLabel = "${(settings.captionTextOpacity * 100).toInt()}%",
                    onChange = { value -> updateCaption { it.copy(captionTextOpacity = value) } },
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CaptionControlHeader(
                    uiText(UiText.CAPTION_BACKGROUND),
                    if (settings.captionBackgroundOpacity <= 0f) uiText(UiText.EFFECT_NONE)
                    else uiText(UiText.CAPTION_OPACITY, (settings.captionBackgroundOpacity * 100).toInt()),
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SettingsButton(uiText(UiText.EFFECT_NONE)) {
                        updateCaption { it.copy(captionBackgroundOpacity = 0f) }
                    }
                    captionBackgroundColors.forEach { color ->
                        CaptionColorSwatch(
                            color = color,
                            selected = settings.captionBackgroundOpacity > 0f &&
                                settings.captionBackgroundColor.equals(color, ignoreCase = true),
                            description = uiText(UiText.CAPTION_BACKGROUND_SWATCH, color),
                            onClick = {
                                updateCaption {
                                    it.copy(
                                        captionBackgroundColor = color,
                                        captionBackgroundOpacity = it.captionBackgroundOpacity.takeIf { alpha -> alpha > 0f } ?: 0.55f,
                                    )
                                }
                            },
                        )
                    }
                }
                CaptionSlider(
                    value = settings.captionBackgroundOpacity,
                    range = 0f..1f,
                    valueLabel = "${(settings.captionBackgroundOpacity * 100).toInt()}%",
                    onChange = { value -> updateCaption { it.copy(captionBackgroundOpacity = value) } },
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val edge = when (settings.captionEdgeStyle) {
                    "none" -> uiText(UiText.EFFECT_NONE)
                    "outline" -> uiText(UiText.CAPTION_OUTLINE)
                    "shadow" -> uiText(UiText.CAPTION_SHADOW)
                    else -> settings.captionEdgeStyle.replaceFirstChar(Char::uppercase)
                }
                CaptionControlHeader(uiText(UiText.CAPTION_EDGE), edge)
                SettingsSegmented(
                    choices = listOf("none" to uiText(UiText.EFFECT_NONE), "outline" to uiText(UiText.CAPTION_OUTLINE), "shadow" to uiText(UiText.CAPTION_SHADOW)),
                    selected = settings.captionEdgeStyle,
                    onSelect = { value -> updateCaption { it.copy(captionEdgeStyle = value) } },
                )
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                CaptionControlHeader(
                    uiText(UiText.CAPTION_POSITION),
                    when (settings.captionVerticalPosition) {
                        "top" -> uiText(UiText.CAPTION_FROM_TOP, settings.captionVerticalOffset.toInt())
                        "bottom" -> uiText(UiText.CAPTION_FROM_BOTTOM, settings.captionVerticalOffset.toInt())
                        else -> "${settings.captionVerticalOffset.toInt()}% from the ${settings.captionVerticalPosition}"
                    },
                )
                SettingsSegmented(
                    choices = listOf("bottom" to uiText(UiText.CAPTION_BOTTOM), "top" to uiText(UiText.CAPTION_TOP)),
                    selected = settings.captionVerticalPosition,
                    onSelect = { value -> updateCaption { it.copy(captionVerticalPosition = value) } },
                )
                CaptionSlider(
                    value = settings.captionVerticalOffset,
                    range = 0f..30f,
                    valueLabel = "${settings.captionVerticalOffset.toInt()}%",
                    onChange = { value -> updateCaption { it.copy(captionVerticalOffset = value) } },
                )
                SettingsSegmented(
                    choices = listOf("left" to "←", "center" to uiText(UiText.CAPTION_CENTER), "right" to "→"),
                    selected = settings.captionAlignment,
                    onSelect = { value -> updateCaption { it.copy(captionAlignment = value) } },
                )
            }
        }

        SettingsSection(uiText(UiText.SETTING_PLAYBACK)) {
            SettingsRow(
                uiText(UiText.CAPTION_DEFAULT),
                uiText(UiText.CAPTION_DEFAULT_HELP),
            ) {
                SettingsSwitch(settings.subtitlesByDefault) {
                    enabled -> onSettingsChange { it.copy(subtitlesByDefault = enabled) }
                }
            }
            SettingsRow(
                uiText(UiText.CAPTION_LANGUAGE),
                uiText(UiText.CAPTION_LANGUAGE_HELP),
            ) {
                SettingsDropdown(
                    choices = listOf(
                        "en" to uiText(UiText.CAPTION_ENGLISH),
                        "ja" to uiText(UiText.CAPTION_JAPANESE),
                        "es" to uiText(UiText.CAPTION_SPANISH),
                        "pt" to uiText(UiText.CAPTION_PORTUGUESE),
                        "fr" to uiText(UiText.CAPTION_FRENCH),
                        "de" to uiText(UiText.CAPTION_GERMAN),
                        "it" to uiText(UiText.CAPTION_ITALIAN),
                        "ru" to uiText(UiText.CAPTION_RUSSIAN),
                        "ar" to uiText(UiText.CAPTION_ARABIC),
                        "zh" to uiText(UiText.CAPTION_CHINESE),
                        "none" to uiText(UiText.CAPTION_NO_PREFERENCE),
                    ),
                    selected = settings.subtitleLanguage,
                    onSelect = { value -> onSettingsChange { it.copy(subtitleLanguage = value) } },
                )
            }
        }
    }
}

private val captionFontOptions = listOf(
    UiText.CAPTION_SANS to "sans-serif",
    UiText.CAPTION_SERIF to "serif",
    UiText.CAPTION_MONO to "monospace",
    UiText.CAPTION_NARROW to "Arial Narrow",
    UiText.CAPTION_CASUAL to "Comic Sans MS",
    UiText.CAPTION_SCRIPT to "cursive",
)

private val captionTextColors = listOf("#FFFFFF", "#FFEB3B", "#4DD0E1", "#81C784", "#FF80AB")
private val captionBackgroundColors = listOf("#000000", "#424242", "#0B2848", "#FFFFFF")

private fun captionFontsDirectory(): File {
    return File(portableUserDataDirectory(), "fonts")
}

private fun applyCaptionPreset(settings: AppSettings, preset: String): AppSettings = when (preset) {
    "classic" -> settings.copy(
        captionPreset = preset,
        captionFont = "sans-serif",
        captionFontFile = "",
        subtitleScale = 1f,
        captionTextColor = "#FFFFFF",
        captionTextOpacity = 1f,
        captionBackgroundColor = "#000000",
        captionBackgroundOpacity = 0f,
        captionEdgeStyle = "outline",
        captionVerticalPosition = "bottom",
        captionVerticalOffset = 3f,
        captionAlignment = "center",
    )
    "boxed" -> settings.copy(
        captionPreset = preset,
        captionFont = "sans-serif",
        captionFontFile = "",
        subtitleScale = 1f,
        captionTextColor = "#FFFFFF",
        captionTextOpacity = 1f,
        captionBackgroundColor = "#000000",
        captionBackgroundOpacity = 0.65f,
        captionEdgeStyle = "none",
        captionVerticalPosition = "bottom",
        captionVerticalOffset = 3f,
        captionAlignment = "center",
    )
    "cinema" -> settings.copy(
        captionPreset = preset,
        captionFont = "serif",
        captionFontFile = "",
        subtitleScale = 1f,
        captionTextColor = "#FFF4DC",
        captionTextOpacity = 1f,
        captionBackgroundColor = "#000000",
        captionBackgroundOpacity = 0f,
        captionEdgeStyle = "shadow",
        captionVerticalPosition = "bottom",
        captionVerticalOffset = 8f,
        captionAlignment = "center",
    )
    "high-contrast" -> settings.copy(
        captionPreset = preset,
        captionFont = "sans-serif",
        captionFontFile = "",
        subtitleScale = 1.1f,
        captionTextColor = "#FFFF00",
        captionTextOpacity = 1f,
        captionBackgroundColor = "#000000",
        captionBackgroundOpacity = 0.9f,
        captionEdgeStyle = "none",
        captionVerticalPosition = "bottom",
        captionVerticalOffset = 4f,
        captionAlignment = "center",
    )
    else -> settings.copy(captionPreset = "custom")
}

@Composable
private fun CaptionControlHeader(title: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, Modifier.weight(1f), color = AniLifeColors.Foreground, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
        Text(value, color = AniLifeColors.MutedForeground, fontSize = 11.sp, maxLines = 1)
    }
}

@Composable
private fun CaptionOptionButton(
    modifier: Modifier,
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier.clip(shape)
            .background(if (selected) AniLifeColors.Primary else Color.Transparent)
            .border(1.dp, if (selected) AniLifeColors.Primary else AniLifeColors.Border, shape)
            .clickable(onClick = onClick)
            .padding(vertical = 7.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            label,
            color = if (selected) AniLifeColors.PrimaryForeground else AniLifeColors.Foreground,
            fontSize = 11.sp,
            maxLines = 1,
        )
    }
}

@Composable
private fun CaptionColorSwatch(
    color: String,
    selected: Boolean,
    description: String,
    onClick: () -> Unit,
) {
    Box(
        Modifier.size(28.dp)
            .clip(CircleShape)
            .background(captionColor(color, 1f))
            .border(if (selected) 2.dp else 1.dp, if (selected) AniLifeColors.Primary else AniLifeColors.Border, CircleShape)
            .semantics { contentDescription = description }
            .selectable(selected, role = Role.RadioButton, onClick = onClick),
    )
}

@Composable
private fun CaptionSlider(
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    valueLabel: String,
    onChange: (Float) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Slider(
            value = value,
            onValueChange = { onChange(it.coerceIn(range)) },
            valueRange = range,
            modifier = Modifier.weight(1f),
            colors = SliderDefaults.colors(
                thumbColor = AniLifeColors.Primary,
                activeTrackColor = AniLifeColors.Primary,
                inactiveTrackColor = AniLifeColors.Muted,
                activeTickColor = Color.Transparent,
                inactiveTickColor = Color.Transparent,
            ),
        )
        Text(valueLabel, color = AniLifeColors.MutedForeground, fontSize = 11.sp, modifier = Modifier.padding(start = 8.dp))
    }
}

@Composable
private fun SubtitlePreview(settings: AppSettings) {
    val style = settings.subtitleAppearance
    val fontFamily = remember(style.fontFamily, style.fontFile) {
        captionPreviewFontFamily(style.fontFamily, style.fontFile)
    }
    val contentAlignment = when (style.verticalPosition) {
        "top" -> when (style.alignment) {
            "left" -> Alignment.TopStart
            "right" -> Alignment.TopEnd
            else -> Alignment.TopCenter
        }
        else -> when (style.alignment) {
            "left" -> Alignment.BottomStart
            "right" -> Alignment.BottomEnd
            else -> Alignment.BottomCenter
        }
    }
    val textAlignment = when (style.alignment) {
        "left" -> TextAlign.Start
        "right" -> TextAlign.End
        else -> TextAlign.Center
    }
    val sample = uiText(UiText.CAPTION_SAMPLE)
    val shadow = when (style.edgeStyle) {
        "none" -> null
        "shadow" -> Shadow(Color.Black.copy(alpha = 0.9f), Offset(2f, 2f), 4f)
        else -> Shadow(Color.Black.copy(alpha = 0.95f), Offset(0f, 1f), 2f)
    }
    val outerShape = RoundedCornerShape(14.dp)

    BoxWithConstraints(
        Modifier.fillMaxWidth()
            .aspectRatio(16f / 7f)
            .clip(outerShape)
            .background(
                Brush.linearGradient(
                    listOf(Color(0xFF12203A), Color(0xFF60445F), Color(0xFF162B39)),
                ),
            ),
    ) {
        val topInset = if (style.verticalPosition == "top") maxHeight * style.verticalOffset / 100f else 0.dp
        val bottomInset = if (style.verticalPosition == "bottom") maxHeight * style.verticalOffset / 100f else 0.dp
        Box(
            Modifier.fillMaxSize().padding(
                start = 18.dp,
                end = 18.dp,
                top = topInset,
                bottom = bottomInset,
            ),
            contentAlignment = contentAlignment,
        ) {
            Text(
                sample,
                Modifier.widthIn(max = 480.dp)
                    .clip(RoundedCornerShape(6.dp))
                    .background(captionColor(style.backgroundColor, style.backgroundOpacity))
                    .padding(horizontal = 8.dp, vertical = 5.dp),
                style = TextStyle(
                    color = captionColor(style.textColor, style.textOpacity),
                    fontFamily = fontFamily,
                    fontSize = (18f * style.scale).sp,
                    textAlign = textAlignment,
                    shadow = shadow,
                ),
                lineHeight = (22f * style.scale).sp,
            )
        }
        Text(
            uiText(UiText.CAPTION_PREVIEW),
            Modifier.align(Alignment.TopStart).padding(10.dp),
            color = Color.White.copy(alpha = 0.7f),
            fontSize = 10.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}

private fun captionPreviewFontFamily(fontFamily: String, fontFile: String): FontFamily {
    if (fontFile.isNotBlank()) {
        val file = File(fontFile)
        if (file.isFile) runCatching { FontFamily(Font(file)) }.getOrNull()?.let { return it }
    }
    return when (fontFamily.lowercase()) {
        "serif" -> FontFamily.Serif
        "monospace" -> FontFamily.Monospace
        "cursive" -> FontFamily.Cursive
        else -> FontFamily.SansSerif
    }
}

private fun captionColor(hex: String, opacity: Float): Color {
    val rgb = hex.removePrefix("#").takeLast(6).toLongOrNull(16) ?: 0xFFFFFFL
    return Color(0xFF000000L or rgb).copy(alpha = opacity.coerceIn(0f, 1f))
}

internal data class SettingsFeedback(val key: UiText, val arguments: List<Any> = emptyList())

@Composable
private fun feedbackText(feedback: SettingsFeedback): String = uiText(
    feedback.key,
    *feedback.arguments.map { if (it is UiText) uiText(it) else it }.toTypedArray(),
)

@Composable
private fun DownloadSettings(
    settings: AppSettings,
    onSettingsChange: ((AppSettings) -> AppSettings) -> Unit,
    autoDetect: AutoDetectService?,
    autoDetectScan: AutoDetectScan?,
    autoDetectRunning: Boolean,
    autoDetectStatus: AutoDetectStatus?,
) {
    val scope = rememberCoroutineScope()
    var recapSummary by remember { mutableStateOf<RecapSummary?>(null) }
    var recapMessage by remember { mutableStateOf<SettingsFeedback?>(null) }
    var recapFailed by remember { mutableIntStateOf(0) }
    var clearingRecaps by remember { mutableStateOf(false) }
    var confirmClearRecaps by remember { mutableStateOf(false) }
    var ytDlpStatus by remember { mutableStateOf<SettingsFeedback?>(null) }
    var updatingYtDlp by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        try {
            recapSummary = withContext(Dispatchers.IO) { RecapStoreInstance.summary() }
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            recapMessage = SettingsFeedback(UiText.DL_SETTING_RECAP_LOAD_ERROR, listOf(failure.message ?: UiText.SERVER_UNKNOWN_ERROR))
        }
    }
    val defaultDirectory = DirectMediaDownloader.defaultDownloadDirectory().toFile()
    val selectedDirectory = settings.downloadDirectory?.let(::File) ?: defaultDirectory
    val chooseDownloadTitle = uiText(UiText.DL_SETTING_CHOOSE_TITLE)
    SettingsSectionTitle(uiText(UiText.SETTING_FILES))
    SettingsRow(uiText(UiText.OFFLINE_MODE), uiText(UiText.OFFLINE_HELP)) {
        SettingsSwitch(settings.offlineMode) { enabled -> onSettingsChange { it.copy(offlineMode = enabled) } }
    }
    SettingsRow(
        shelfText("Download speed while streaming", "在线播放时的下载速度"),
        shelfText("Limit TurboDL and compatibility downloads per engine while a video plays online. Pausing or leaving restores full speed. External FFmpeg transfers are unaffected.",
            "在线播放时按下载引擎限速。暂停或退出播放器后恢复全速。外部 FFmpeg 传输不受影响。"),
    ) {
        SettingsDropdown(
            choices = streamingDownloadOptions.map { it.toString() to if (it == 0) shelfText("Unlimited", "不限速") else "$it MiB/s" },
            selected = settings.streamingDownloadMiB.toString(),
            onSelect = { value -> onSettingsChange { it.copy(streamingDownloadMiB = value.toInt()) } },
        )
    }
    DownloadStorageCleanup()
    SettingsRow(
        uiText(UiText.DL_SETTING_FOLDER),
        selectedDirectory.absolutePath,
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SettingsButton(uiText(UiText.DL_SETTING_CHOOSE)) {
                val chooser = javax.swing.JFileChooser().apply {
                    fileSelectionMode = javax.swing.JFileChooser.DIRECTORIES_ONLY
                    dialogTitle = chooseDownloadTitle
                }
                if (chooser.showOpenDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) {
                    val selected = chooser.selectedFile
                    if (selected != null) {
                        onSettingsChange {
                            it.copy(downloadDirectory = selected.toPath().toAbsolutePath().normalize().toString())
                        }
                    }
                }
            }
            if (settings.downloadDirectory != null) {
                SettingsButton(uiText(UiText.DL_SETTING_DEFAULT)) { onSettingsChange { it.copy(downloadDirectory = null) } }
            }
        }
    }
    SettingsNote(uiText(UiText.DL_SETTING_URL_HELP))
    SettingsSectionTitle(uiText(UiText.SETTING_RECAP_TOOLS))
    SettingsRow(
        uiText(UiText.DL_SETTING_RECAPS),
        recapSummary?.let {
            if (it.count == 0) uiText(UiText.DL_SETTING_RECAPS_EMPTY)
            else if (LocalUiLanguage.current == UiLanguage.ENGLISH) it.label()
            else uiText(UiText.DL_SETTING_RECAP_COUNT, it.count, it.sizeLabel())
        } ?: uiText(if (recapMessage == null) UiText.DL_SETTING_RECAPS_LOADING else UiText.DL_SETTING_RECAPS_UNAVAILABLE),
    ) {
        SettingsButton(
            uiText(if (clearingRecaps) UiText.DL_SETTING_RECAPS_CLEARING else UiText.DL_SETTING_RECAPS_CLEAR),
            enabled = !clearingRecaps && (recapSummary?.count ?: 0) > 0,
        ) {
            confirmClearRecaps = true
        }
    }
    if (confirmClearRecaps) {
        AlertDialog(
            onDismissRequest = { confirmClearRecaps = false },
            containerColor = AniLifeColors.Card,
            titleContentColor = AniLifeColors.Foreground,
            textContentColor = AniLifeColors.MutedForeground,
            title = { Text(uiText(UiText.DL_SETTING_RECAPS_CONFIRM)) },
            text = { Text(uiText(UiText.DL_SETTING_RECAPS_WARNING, recapSummary?.count ?: 0)) },
            dismissButton = { TextButton(onClick = { confirmClearRecaps = false }) { Text(uiText(UiText.CANCEL)) } },
            confirmButton = {
                TextButton(onClick = {
                    confirmClearRecaps = false
                    clearingRecaps = true
                    scope.launch {
                        try {
                            val result = withContext(Dispatchers.IO) { RecapStoreInstance.clear() }
                            recapSummary = withContext(Dispatchers.IO) { RecapStoreInstance.summary() }
                            recapMessage = SettingsFeedback(UiText.DL_SETTING_RECAP_REMOVED, listOf(result.count))
                            recapFailed = result.failed
                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            recapFailed = 0
                            recapMessage = SettingsFeedback(UiText.DL_SETTING_RECAP_CLEAR_ERROR, listOf(failure.message ?: UiText.SERVER_UNKNOWN_ERROR))
                        } finally {
                            clearingRecaps = false
                        }
                    }
                }) { Text(uiText(UiText.DL_SETTING_RECAPS_DELETE)) }
            },
        )
    }
    recapMessage?.let { message ->
        SettingsNote(feedbackText(message) + if (recapFailed > 0) uiText(UiText.DL_SETTING_RECAP_FAILED, recapFailed) else "")
    }
    SettingsRow(
        "yt-dlp",
        ytDlpStatus?.let { feedbackText(it) } ?: uiText(UiText.DL_SETTING_YTDLP_HELP),
    ) {
        SettingsButton(uiText(if (updatingYtDlp) UiText.DL_SETTING_YTDLP_UPDATING else UiText.DL_SETTING_YTDLP_UPDATE), enabled = !updatingYtDlp) {
            updatingYtDlp = true
            ytDlpStatus = SettingsFeedback(UiText.DL_SETTING_YTDLP_CHECKING)
            scope.launch {
                ytDlpStatus = try {
                    val file = YtDlp.update()
                    val version = YtDlp.installedVersion()
                    SettingsFeedback(UiText.DL_SETTING_YTDLP_INSTALLED, listOf(version ?: "yt-dlp", file.absolutePath))
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    SettingsFeedback(UiText.DL_SETTING_YTDLP_FAILED, listOf(failure.message ?: UiText.SERVER_UNKNOWN_ERROR))
                } finally {
                    updatingYtDlp = false
                }
            }
        }
    }
    Spacer(Modifier.height(6.dp))
    AutoDetectSettings(
        settings = settings,
        onSettingsChange = onSettingsChange,
        autoDetect = autoDetect,
        autoDetectScan = autoDetectScan,
        autoDetectRunning = autoDetectRunning,
        autoDetectStatus = autoDetectStatus,
    )
}

@Composable
internal fun autoDetectStatusText(status: AutoDetectStatus): String = when (status) {
    AutoDetectStatus.NoFolders -> uiText(UiText.DL_STATUS_NO_FOLDERS)
    is AutoDetectStatus.Watching -> uiText(if (status.folders == 1) UiText.DL_STATUS_WATCH_ONE else UiText.DL_STATUS_WATCH_MANY, status.folders)
    is AutoDetectStatus.Failed -> uiText(UiText.DL_STATUS_FAILED, status.detail)
    is AutoDetectStatus.Summary -> listOfNotNull(
        if (status.ready > 0) uiText(UiText.DL_STATUS_READY, status.ready) else null,
        if (status.confirmation > 0) uiText(UiText.DL_STATUS_CONFIRM, status.confirmation) else null,
        if (status.pending > 0) uiText(UiText.DL_STATUS_PENDING, status.pending) else null,
    ).joinToString(", ")
}

@Composable
internal fun autoDetectSkippedText(skipped: AutoDetectSkipped): String = when (skipped.reason) {
    AutoDetectSkipReason.NEXT_SCAN -> uiText(UiText.DL_SKIP_NEXT, skipped.name)
    AutoDetectSkipReason.UNAVAILABLE -> uiText(UiText.DL_SKIP_UNAVAILABLE, skipped.name, skipped.detail.orEmpty())
    AutoDetectSkipReason.NO_MATCH -> uiText(UiText.DL_SKIP_NO_MATCH, skipped.name, skipped.detail.orEmpty())
    AutoDetectSkipReason.NO_VIDEO -> uiText(UiText.DL_SKIP_NO_VIDEO, skipped.name)
    AutoDetectSkipReason.NO_EPISODE_NUMBER -> uiText(UiText.DL_SKIP_NO_NUMBER, skipped.name)
    AutoDetectSkipReason.NO_EPISODES -> uiText(UiText.DL_SKIP_NO_EPISODES, skipped.name)
    AutoDetectSkipReason.UNREADABLE -> uiText(UiText.DL_SKIP_UNREADABLE, skipped.name)
}

@Composable
private fun AutoDetectSettings(
    settings: AppSettings,
    onSettingsChange: ((AppSettings) -> AppSettings) -> Unit,
    autoDetect: AutoDetectService?,
    autoDetectScan: AutoDetectScan?,
    autoDetectRunning: Boolean,
    autoDetectStatus: AutoDetectStatus?,
) {
    val scope = rememberCoroutineScope()
    var message by remember { mutableStateOf<SettingsFeedback?>(null) }
    val chooseWatchTitle = uiText(UiText.DL_SETTING_WATCH_TITLE)
    Column(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(AniLifeColors.Card)
            .border(1.dp, AniLifeColors.Border, RoundedCornerShape(16.dp))
            .padding(horizontal = 18.dp, vertical = 6.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(top = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Icon(Icons.Rounded.FolderOpen, contentDescription = null, tint = AniLifeColors.Primary)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    uiText(UiText.DL_SETTING_AUTO),
                    color = AniLifeColors.Foreground,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    uiText(UiText.DL_SETTING_AUTO_HELP),
                    color = AniLifeColors.MutedForeground,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                )
            }
            SettingsSwitch(settings.autoDetectEnabled) { enabled ->
                onSettingsChange { it.copy(autoDetectEnabled = enabled) }
            }
        }
        settings.autoDetectDirectories.forEach { directory ->
            SettingsRow(uiText(UiText.DL_SETTING_WATCHED), directory) {
                SettingsButton(uiText(UiText.DL_SETTING_REMOVE)) {
                    onSettingsChange { current ->
                        current.copy(autoDetectDirectories = current.autoDetectDirectories - directory)
                    }
                }
            }
        }
        SettingsRow(
            uiText(if (settings.autoDetectDirectories.isEmpty()) UiText.DL_SETTING_NO_FOLDERS else UiText.DL_SETTING_ADD_FOLDER),
            if (settings.autoDetectDirectories.isEmpty()) {
                uiText(UiText.DL_SETTING_FOLDER_HELP)
            } else {
                null
            },
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SettingsButton(uiText(UiText.DL_SETTING_CHOOSE)) {
                    val chooser = javax.swing.JFileChooser().apply {
                        fileSelectionMode = javax.swing.JFileChooser.DIRECTORIES_ONLY
                        dialogTitle = chooseWatchTitle
                    }
                    if (chooser.showOpenDialog(null) == javax.swing.JFileChooser.APPROVE_OPTION) {
                        val selected = chooser.selectedFile
                        if (selected != null) {
                            val path = selected.toPath().toAbsolutePath().normalize().toString()
                            onSettingsChange { current ->
                                current.copy(autoDetectDirectories = (current.autoDetectDirectories + path).distinct())
                            }
                        }
                    }
                }
                if (settings.autoDetectEnabled && autoDetect != null) {
                    SettingsButton(uiText(UiText.DL_SETTING_SCAN)) {
                        scope.launch {
                            val result = try {
                                autoDetect.scanOnce()
                            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                message = SettingsFeedback(UiText.DL_SETTING_SCAN_FAILED, listOf(failure.message?.takeIf(String::isNotBlank) ?: UiText.SERVER_UNKNOWN_ERROR))
                                return@launch
                            }
                            message = if (result.detected.isEmpty()) {
                                SettingsFeedback(UiText.DL_SETTING_SCAN_EMPTY)
                            } else {
                                SettingsFeedback(UiText.DL_SETTING_SCAN_RESULT, listOf(result.ready.size, result.needsConfirmation.size))
                            }
                        }
                    }
                }
            }
        }
        SettingsRow(
            uiText(UiText.DL_SETTING_WAIT),
            uiText(UiText.DL_SETTING_WAIT_HELP),
        ) {
            SettingsStepper(
                value = settings.autoDetectSettleSeconds,
                valueLabel = uiText(UiText.DL_SETTING_SECONDS, settings.autoDetectSettleSeconds),
                range = 10..600,
                step = 15,
            ) { onSettingsChange { current -> current.copy(autoDetectSettleSeconds = it) } }
        }
        val status = when {
            autoDetectStatus != null -> autoDetectStatusText(autoDetectStatus)
            autoDetectRunning -> uiText(UiText.DL_SETTING_WATCHING)
            settings.autoDetectEnabled -> uiText(UiText.DL_SETTING_ADD_TO_WATCH)
            else -> uiText(UiText.DL_SETTING_OFF)
        }
        Row(
            Modifier.fillMaxWidth().padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Box(
                Modifier.size(8.dp).clip(CircleShape).background(
                    when {
                        autoDetectRunning -> AniLifeColors.Success
                        settings.autoDetectEnabled -> AniLifeColors.Warning
                        else -> AniLifeColors.MutedForeground
                    },
                ),
            )
            Text(status, color = AniLifeColors.MutedForeground, fontSize = 12.sp, lineHeight = 17.sp)
        }
        message?.let { text ->
            Text(feedbackText(text), color = AniLifeColors.Primary, fontSize = 12.sp, modifier = Modifier.padding(bottom = 10.dp))
        }
        val folders = autoDetectScan?.folders.orEmpty()
        if (folders.isNotEmpty() && autoDetect != null) {
            Text(
                uiText(UiText.DL_SETTING_DETECTED),
                color = AniLifeColors.Foreground,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                modifier = Modifier.padding(top = 6.dp, bottom = 6.dp),
            )
            folders.forEach { folder ->
                AutoDetectRow(
                    folder = folder,
                    onImport = { index ->
                        scope.launch {
                            try {
                                val outcome = autoDetect.importChosen(folder, index)
                                message = if (outcome.importedEpisodes > 0) {
                                    SettingsFeedback(UiText.DL_SETTING_ADDED, listOf(outcome.importedEpisodes, folder.matches.getOrNull(index)?.anime?.title ?: folder.folderName))
                                } else {
                                    SettingsFeedback(UiText.DL_SETTING_NOTHING, listOf(folder.folderName))
                                }
                            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                throw cancelled
                            } catch (failure: Exception) {
                                message = SettingsFeedback(UiText.DL_SETTING_IMPORT_FAILED, listOf(failure.message?.takeIf(String::isNotBlank) ?: UiText.SERVER_UNKNOWN_ERROR))
                            }
                        }
                    },
                    onIgnore = { autoDetect.ignore(folder.path) },
                )
            }
        }
        val skipped = autoDetectScan?.skipped.orEmpty()
        if (skipped.isNotEmpty()) {
            Text(
                skipped.take(3).map { autoDetectSkippedText(it) }.joinToString("\n"),
                color = AniLifeColors.MutedForeground,
                fontSize = 11.sp,
                lineHeight = 16.sp,
                modifier = Modifier.padding(bottom = 10.dp),
            )
        }
        val ignored = autoDetectScan?.ignored.orEmpty()
        if (ignored.isNotEmpty() && autoDetect != null) {
            SettingsRow(
                uiText(UiText.DL_SETTING_IGNORED),
                uiText(if (ignored.size == 1) UiText.DL_SETTING_IGNORED_ONE else UiText.DL_SETTING_IGNORED_MANY, ignored.size),
            ) {
                SettingsButton(uiText(UiText.DL_SETTING_RESTORE_ALL)) { ignored.forEach(autoDetect::unignore) }
            }
        }
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun AutoDetectRow(
    folder: AutoDetectCandidate,
    onImport: (Int) -> Unit,
    onIgnore: () -> Unit,
) {
    var expanded by remember(folder.path) { mutableStateOf(false) }
    var choice by remember(folder.path) { mutableIntStateOf(0) }
    val selected = folder.matches.getOrNull(choice) ?: folder.bestMatch
    Row(
        Modifier.fillMaxWidth().padding(vertical = 6.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(AniLifeColors.SurfaceVariant)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                folder.folderName,
                color = AniLifeColors.MutedForeground,
                fontSize = 11.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                selected?.anime?.title ?: uiText(UiText.DL_SETTING_NO_MATCH),
                color = AniLifeColors.Foreground,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            val detail = listOfNotNull(
                uiText(if (folder.episodes.size == 1) UiText.DL_SETTING_EPISODE_ONE else UiText.DL_SETTING_EPISODES, folder.episodes.size),
                selected?.let { uiText(UiText.DL_SETTING_MATCH, "%.0f".format(it.score * 100)) },
                if (!folder.settled) uiText(UiText.DL_SETTING_DOWNLOADING) else null,
                if (folder.needsConfirmation && folder.matches.size > 1) uiText(UiText.DL_SETTING_PICK_TITLE) else null,
            ).joinToString(" · ")
            Text(detail, color = AniLifeColors.MutedForeground, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (folder.matches.size > 1) {
            Box {
                SettingsButton(uiText(UiText.DL_SETTING_CHOOSE_MATCH)) { expanded = true }
                AppDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                    folder.matches.forEachIndexed { index, match ->
                        DropdownMenuItem(
                            text = { Text("${match.anime.title} · ${"%.0f".format(match.score * 100)}%", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            onClick = {
                                choice = index
                                expanded = false
                            },
                        )
                    }
                }
            }
        }
        SettingsButton(uiText(UiText.DL_SETTING_ADD), enabled = folder.settled && selected != null) { onImport(choice) }
        SettingsButton(uiText(UiText.DL_SETTING_IGNORE)) { onIgnore() }
    }
}

@Composable
private fun CaveSettings(
    settings: AppSettings,
    onSettingsChange: ((AppSettings) -> AppSettings) -> Unit,
) {
    SettingsNote(uiText(UiText.CAVE_INCOGNITO_WARNING))
    SettingsRow(uiText(UiText.CAVE_INCOGNITO), uiText(UiText.CAVE_INCOGNITO_HELP)) {
        SettingsSwitch(settings.caveIncognito) { enabled -> onSettingsChange { it.copy(caveIncognito = enabled) } }
    }
    SettingsRow(uiText(UiText.CAVE_DISCO), uiText(UiText.CAVE_DISCO_HELP)) {
        SettingsSwitch(settings.caveDiscoMode) { enabled -> onSettingsChange { it.copy(caveDiscoMode = enabled) } }
    }
    SettingsRow(uiText(UiText.CAVE_MUSIC), uiText(UiText.CAVE_MUSIC_HELP)) {
        SettingsSwitch(settings.caveMusic) { enabled -> onSettingsChange { it.copy(caveMusic = enabled) } }
    }
    SettingsSection(uiText(UiText.CAVE_PROVIDERS)) {
        SettingsNote(uiText(UiText.CAVE_PROVIDERS_HELP))
    }
    SettingsSection(uiText(UiText.CAVE_SERVERS)) {
        SettingsNote(uiText(UiText.CAVE_SERVERS_HELP))
        if (settings.caveServerPriority.isEmpty()) SettingsNote(uiText(UiText.CAVE_SERVERS_EMPTY))
        settings.caveServerPriority.forEachIndexed { index, item ->
            val activeIndex = settings.caveServerPriority.filter { it.enabled }.indexOf(item)
            val rank = if (!item.enabled) UiText.SERVER_DISABLED else listOf(UiText.SERVER_PRIMARY, UiText.SERVER_SECONDARY, UiText.SERVER_TERTIARY).getOrNull(activeIndex) ?: UiText.SERVER_ACTIVE
            SettingsRow("${item.provider} / ${item.server}", "${uiText(rank)} · ${serverAudioSummary(item, LocalUiLanguage.current)}") {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    SettingsSwitch(item.enabled) { enabled ->
                        onSettingsChange { current -> current.copy(caveServerPriority = current.caveServerPriority.map { if (it.provider == item.provider && it.server == item.server) it.copy(enabled = enabled) else it }) }
                    }
                    SettingsButton("↑", enabled = index > 0) {
                        onSettingsChange { current ->
                            val rows = current.caveServerPriority.toMutableList()
                            val from = rows.indexOfFirst { it.provider == item.provider && it.server == item.server }
                            if (from > 0) rows.add(from - 1, rows.removeAt(from))
                            current.copy(caveServerPriority = rows)
                        }
                    }
                    SettingsButton("↓", enabled = index < settings.caveServerPriority.lastIndex) {
                        onSettingsChange { current ->
                            val rows = current.caveServerPriority.toMutableList()
                            val from = rows.indexOfFirst { it.provider == item.provider && it.server == item.server }
                            if (from >= 0 && from < rows.lastIndex) rows.add(from + 1, rows.removeAt(from))
                            current.copy(caveServerPriority = rows)
                        }
                    }
                }
            }
        }
    }
}

internal fun serverAudioSummary(preference: ServerPreference, language: UiLanguage): String {
    val audio = when {
        "sub" in preference.audioKinds && "dub" in preference.audioKinds -> UiText.SERVER_SUB_DUB
        "dub" in preference.audioKinds -> UiText.SERVER_DUB
        "sub" in preference.audioKinds -> UiText.SERVER_SUB
        else -> return UiText.CAVE_AUDIO_UNDISCOVERED.inLanguage(language)
    }
    val languages = preference.languages.sorted().joinToString(", ").ifBlank { UiText.CAVE_LANGUAGE_UNKNOWN.inLanguage(language) }
    return "${audio.inLanguage(language)} · $languages"
}

@Composable
private fun ServerSettings(
    settings: AppSettings,
    providers: me.enivzoy.anilife.app.data.AnimeVideoProviders,
    onSettingsChange: ((AppSettings) -> AppSettings) -> Unit,
) {
    val scope = rememberCoroutineScope()
    var discovering by remember { mutableStateOf(false) }
    var discoveryMessage by remember { mutableStateOf<UiText?>(null) }
    var discoveryError by remember { mutableStateOf<String?>(null) }
    fun discover() {
        if (discovering) return
        discovering = true
        discoveryMessage = null
        discoveryError = null
        scope.launch {
            try {
                val samples = listOf(Triple(20L, 20L, "Naruto"), Triple(21L, 21L, "One Piece"), Triple(1535L, 1535L, "Death Note"))
                var found = 0
                for ((id, mal, title) in samples) {
                    for (dub in listOf(false, true)) {
                        found += providers.sources(id, mal, listOf(title), 1.0, dub, adult = false).size
                    }
                }
                discoveryMessage = if (found == 0) UiText.SERVER_DISCOVERY_EMPTY else UiText.SERVER_DISCOVERY_DONE
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                discoveryError = failure.message
                discoveryMessage = UiText.SERVER_DISCOVERY_FAILED
            } finally {
                discovering = false
            }
        }
    }
    LaunchedEffect(Unit) {
        if (settings.serverPriority.isEmpty() || settings.serverPriority.all { it.audioKinds.isEmpty() }) discover()
    }
    ServerBrowser(settings, onSettingsChange) {
        SettingsButton(uiText(if (discovering) UiText.SERVER_DISCOVERING else UiText.SERVER_DISCOVER_BUTTON), enabled = !discovering) { discover() }
    }
    discoveryMessage?.let { key ->
        SettingsNote(if (key == UiText.SERVER_DISCOVERY_FAILED) uiText(key, discoveryError ?: uiText(UiText.SERVER_UNKNOWN_ERROR)) else uiText(key))
    }
    Text(
        uiText(UiText.SERVER_DISCOVERY_NOTE),
        color = AniLifeColors.MutedForeground, fontSize = 11.sp, modifier = Modifier.padding(top = 8.dp),
    )
}

@Composable
private fun AccountSettings(
    settings: AppSettings,
    discordState: DiscordPresenceState,
    onSettingsChange: ((AppSettings) -> AppSettings) -> Unit,
    onDiscordConnect: () -> Unit,
) {
    SettingsRow(
        "Discord Rich Presence",
        uiText(UiText.ACCOUNT_PRESENCE_DESCRIPTION),
    ) {
        SettingsSwitch(settings.discordPresenceEnabled) { enabled ->
            onSettingsChange { it.copy(discordPresenceEnabled = enabled) }
        }
    }
    Text(
        text = uiText(UiText.ACCOUNT_PREVIEW_DESCRIPTION),
        color = AniLifeColors.MutedForeground,
        fontSize = 12.sp,
        modifier = Modifier.padding(top = 6.dp, bottom = 10.dp),
    )
    DiscordProfilePreview(
        displayName = discordState.accountName ?: "FleurdelysLover",
        username = discordState.username ?: "witherbl_de",
        avatarUrl = discordState.avatarUrl,
        activityDetails = "On S01E11",
        activityArtworkUrl = ANILIFE_ICON_URL,
    )
    Spacer(Modifier.height(12.dp))
    Row(Modifier.fillMaxWidth().padding(bottom = 14.dp)) {
        DiscordConnectionRow(
            state = discordState,
            enabled = settings.discordPresenceEnabled,
            onConnect = onDiscordConnect,
        )
    }
    TrackingProviderSetting(settings.trackingProvider) { value -> onSettingsChange { it.copy(trackingProvider = value) } }
    SettingsNote(uiText(UiText.ACCOUNT_TRACKING_NOTE))
}

@Composable
internal fun TrackingProviderSetting(selected: String, onSelect: (String) -> Unit) {
    SettingsRow(uiText(UiText.ACCOUNT_TRACKING_PROVIDER), uiText(UiText.ACCOUNT_TRACKING_DESCRIPTION)) {
        SettingsSegmented(
            choices = listOf("AUTO" to uiText(UiText.ACCOUNT_TRACKING_AUTO), "ANI_LIST" to "AniList", "MY_ANIME_LIST" to "MyAnimeList"),
            selected = selected,
            onSelect = onSelect,
        )
    }
}

internal fun notificationTestStatusKey(result: me.enivzoy.anilife.app.data.DesktopNotificationResult?): UiText = when (result) {
    null -> UiText.NOTICE_SETTINGS_TEST_HELP
    me.enivzoy.anilife.app.data.DesktopNotificationResult.Sent -> UiText.NOTICE_SETTINGS_SENT
    me.enivzoy.anilife.app.data.DesktopNotificationResult.Unsupported -> UiText.NOTICE_SETTINGS_UNSUPPORTED
    me.enivzoy.anilife.app.data.DesktopNotificationResult.Disabled -> UiText.NOTICE_SETTINGS_DISABLED
    me.enivzoy.anilife.app.data.DesktopNotificationResult.PrivateSuppressed -> UiText.NOTICE_SETTINGS_PRIVATE
    me.enivzoy.anilife.app.data.DesktopNotificationResult.Failed -> UiText.NOTICE_SETTINGS_TEST_FAILED
}

@Composable
internal fun NotificationSettings(
    settings: AppSettings,
    onSettingsChange: ((AppSettings) -> AppSettings) -> Unit,
    notifier: me.enivzoy.anilife.app.data.ReleaseNotifier?,
    caveMode: Boolean,
) {
    val scope = rememberCoroutineScope()
    val status = notifier?.status?.collectAsState()?.value
    var testStatus by remember { mutableStateOf<me.enivzoy.anilife.app.data.DesktopNotificationResult?>(null) }
    SettingsSectionTitle(uiText(UiText.SETTING_FEED))
    SettingsRow(uiText(UiText.NOTICE_SETTINGS_EPISODES), uiText(UiText.NOTICE_SETTINGS_EPISODES_HELP)) {
        SettingsSwitch(settings.episodeNotifications) { value -> onSettingsChange { it.copy(episodeNotifications = value) } }
    }
    SettingsNote(uiText(UiText.NOTICE_SETTINGS_INTRO))
    SettingsRow(uiText(UiText.NOTICE_SETTINGS_RUNNING), uiText(UiText.NOTICE_SETTINGS_RUNNING_HELP)) {
        SettingsSwitch(settings.backgroundEpisodeChecks) { value -> onSettingsChange { it.copy(backgroundEpisodeChecks = value) } }
    }
    SettingsRow(uiText(UiText.NOTICE_SETTINGS_INTERVAL), uiText(UiText.NOTICE_SETTINGS_INTERVAL_HELP)) {
        SettingsSegmented(listOf("15", "30", "60").map { it to uiText(UiText.NOTICE_SETTINGS_MINUTES, it) }, settings.episodeCheckIntervalMinutes.toString()) { value ->
            onSettingsChange { it.copy(episodeCheckIntervalMinutes = value.toInt()) }
        }
    }
    val language = LocalUiLanguage.current
    val lastCheck = status?.lastSuccess?.takeIf { it > 0 }?.let {
        val formatter = if (language == UiLanguage.SIMPLIFIED_CHINESE) {
            java.time.format.DateTimeFormatter.ofPattern("M月d日 HH:mm", java.util.Locale.SIMPLIFIED_CHINESE)
        } else {
            java.time.format.DateTimeFormatter.ofPattern("d MMM HH:mm")
        }
        java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.systemDefault()).format(formatter)
    }
    SettingsRow(uiText(UiText.NOTICE_SETTINGS_CHECK), when {
        caveMode -> uiText(UiText.NOTICE_SETTINGS_UNAVAILABLE)
        status?.checking == true -> uiText(UiText.NOTICE_SETTINGS_CHECKING)
        status?.failed == true -> uiText(UiText.NOTICE_SETTINGS_FAILED) + (lastCheck?.let { uiText(UiText.NOTICE_SETTINGS_PREVIOUS, it) } ?: "")
        lastCheck != null -> uiText(UiText.NOTICE_SETTINGS_SUCCESS, lastCheck, status?.added ?: 0)
        else -> uiText(UiText.NOTICE_SETTINGS_NONE)
    }) {
        SettingsButton(uiText(UiText.NOTICE_SETTINGS_CHECK_NOW), enabled = notifier != null && settings.episodeNotifications && !caveMode && status?.checking != true) {
            scope.launch {
                try { notifier?.check() } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
                catch (_: Exception) { /* The notifier exposes the failure in its status. */ }
            }
        }
    }
    SettingsRow(uiText(UiText.NOTICE_SETTINGS_DOWNLOADS), uiText(UiText.NOTICE_SETTINGS_DOWNLOADS_HELP)) {
        SettingsSwitch(settings.downloadNotifications) { value -> onSettingsChange { it.copy(downloadNotifications = value) } }
    }
    SettingsSectionTitle(uiText(UiText.SETTING_SYSTEM_ALERTS))
    SettingsRow(uiText(UiText.NOTICE_SETTINGS_DESKTOP), uiText(UiText.NOTICE_SETTINGS_DESKTOP_HELP)) {
        SettingsSwitch(settings.desktopNotifications) { value -> onSettingsChange { it.copy(desktopNotifications = value) } }
    }
    SettingsRow(uiText(UiText.NOTICE_SETTINGS_HIDE), uiText(UiText.NOTICE_SETTINGS_HIDE_HELP)) {
        SettingsSwitch(settings.hideDesktopNotificationDetails) { value -> onSettingsChange { it.copy(hideDesktopNotificationDetails = value) } }
    }
    SettingsRow(uiText(UiText.NOTICE_SETTINGS_QUIET), uiText(UiText.NOTICE_SETTINGS_QUIET_HELP)) {
        SettingsSwitch(settings.muteNotificationsDuringPlayback) { value -> onSettingsChange { it.copy(muteNotificationsDuringPlayback = value) } }
    }
    SettingsRow(uiText(UiText.NOTICE_SETTINGS_TEST), uiText(notificationTestStatusKey(testStatus))) {
        SettingsButton(uiText(UiText.NOTICE_SETTINGS_TEST_BUTTON), enabled = settings.desktopNotifications && !caveMode) {
            testStatus = me.enivzoy.anilife.app.data.DesktopNotifications.notify(me.enivzoy.anilife.app.data.DesktopNotificationRequest())
        }
    }
    SettingsNote(uiText(UiText.NOTICE_SETTINGS_FOOTER))
}

@Composable
private fun ContentSettings(settings: AppSettings, onSettingsChange: ((AppSettings) -> AppSettings) -> Unit) {
    SettingsRow(
        uiText(UiText.TITLE_LANGUAGE),
        uiText(UiText.TITLE_LANGUAGE_DESCRIPTION),
    ) {
        SettingsSegmented(
            choices = listOf("english" to uiText(UiText.TITLE_ENGLISH), "romaji" to uiText(UiText.TITLE_ROMAJI), "native" to uiText(UiText.TITLE_NATIVE)),
            selected = settings.titleLanguage,
            onSelect = { value -> onSettingsChange { it.copy(titleLanguage = value) } },
        )
    }
    SettingsRow(uiText(UiText.SPOILER_PROTECTION), uiText(UiText.SPOILER_HELP)) {
        SettingsSwitch(settings.spoilerProtection) { enabled ->
            onSettingsChange { it.copy(spoilerProtection = enabled) }
        }
    }
    SettingsRow(uiText(UiText.SETTINGS_DISCO_DISCO), uiText(UiText.SETTINGS_DISCO_HELP)) {
        SettingsSwitch(settings.showDiscoButton) { enabled ->
            onSettingsChange { it.copy(showDiscoButton = enabled) }
        }
    }
    SettingsRow(
        uiText(UiText.SETTINGS_STRICT_FILTER),
        uiText(UiText.SETTINGS_STRICT_FILTER_HELP),
    ) {
        SettingsSwitch(settings.strictFilter) { enabled ->
            onSettingsChange { it.copy(strictFilter = enabled) }
        }
    }
}

internal fun applyConfirmedRemotePreset(
    settings: AppSettings,
    source: RemoteThemeSource,
    theme: RemoteTheme,
    today: java.time.LocalDate,
): AppSettings {
    val holiday = theme.chineseNewYear.takeIf { source == RemoteThemeSource.HOLIDAY }
    if (holiday != null) {
        require(today in holiday.startDate..holiday.endDate) { "The scheduled holiday is no longer active. Load the preset again." }
        return settings.applyChineseNewYear(theme.stylesheet(), holiday.endDate, today)
    }
    return settings.chooseTheme(theme.stylesheet())
}

@Composable
internal fun RemotePresetLoader(
    source: RemoteThemeSource,
    onSettingsChange: ((AppSettings) -> AppSettings) -> Unit,
    onOpenAppearance: (() -> Unit)? = null,
    onApplied: () -> Unit = {},
    loadTheme: suspend (RemoteThemeSource) -> RemoteTheme? = ::fetchRemoteTheme,
) {
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(false) }
    var themeError by remember { mutableStateOf<Pair<UiText, String?>?>(null) }
    var themeNotice by remember { mutableStateOf<UiText?>(null) }
    var pendingTheme by remember { mutableStateOf<RemoteTheme?>(null) }
    val sourceName = uiText(if (source == RemoteThemeSource.HOLIDAY) UiText.PRESET_SOURCE_HOLIDAY else UiText.PRESET_SOURCE_COMMUNITY)
    SettingsRow(
        uiText(if (source == RemoteThemeSource.HOLIDAY) UiText.PRESET_HOLIDAY else UiText.PRESET_COMMUNITY),
        uiText(if (source == RemoteThemeSource.HOLIDAY) UiText.PRESET_HOLIDAY_HELP else UiText.PRESET_COMMUNITY_HELP),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (onOpenAppearance != null) SettingsButton(uiText(UiText.PRESET_OPEN_APPEARANCE), onClick = onOpenAppearance)
            SettingsButton(uiText(if (loading) UiText.PRESET_LOADING else UiText.PRESET_LOAD), enabled = !loading) {
                loading = true
                themeError = null
                themeNotice = null
                scope.launch {
                    try {
                        val theme = loadTheme(source)
                        if (theme == null) {
                            pendingTheme = null
                            themeNotice = UiText.PRESET_NO_HOLIDAY
                        } else {
                            pendingTheme = theme
                        }
                    } catch (failure: java.io.IOException) {
                        themeError = UiText.PRESET_LOAD_FAILED to failure.message
                    } catch (failure: IllegalArgumentException) {
                        themeError = UiText.PRESET_INVALID to failure.message
                    } finally {
                        loading = false
                    }
                }
            }
        }
    }
    themeNotice?.let { message -> Text(uiText(message), color = AniLifeColors.MutedForeground, fontSize = 12.sp) }
    themeError?.let { (key, detail) ->
        val message = if (key == UiText.PRESET_EXPIRED) uiText(key) else uiText(key, sourceName, detail.toString())
        Text(message, color = AniLifeColors.Destructive, fontSize = 12.sp)
    }
    pendingTheme?.let { theme ->
        AlertDialog(
            onDismissRequest = { pendingTheme = null },
            modifier = Modifier.appEnter(),
            containerColor = AniLifeColors.Card,
            titleContentColor = AniLifeColors.Foreground,
            textContentColor = AniLifeColors.MutedForeground,
            title = { Text(uiText(UiText.PRESET_CONFIRM, theme.preset.name)) },
            text = {
                val holiday = theme.chineseNewYear.takeIf { source == RemoteThemeSource.HOLIDAY }
                val details = if (holiday != null) "\n\n" + uiText(UiText.PRESET_HOLIDAY_WARNING, holiday.endDate) else ""
                Text(theme.preset.description + "\n\n" + uiText(UiText.PRESET_CONFIRM_HELP, uiText(effectText(theme.effect))) + details)
            },
            confirmButton = {
                TextButton(onClick = {
                    val holiday = theme.chineseNewYear.takeIf { source == RemoteThemeSource.HOLIDAY }
                    val today = java.time.LocalDate.now()
                    if (holiday != null && today !in holiday.startDate..holiday.endDate) {
                        themeError = UiText.PRESET_EXPIRED to null
                    } else {
                        onSettingsChange { settings -> applyConfirmedRemotePreset(settings, source, theme, today) }
                        onApplied()
                    }
                    pendingTheme = null
                }) { Text(uiText(UiText.PRESET_APPLY), color = AniLifeColors.Primary) }
            },
            dismissButton = {
                TextButton(onClick = { pendingTheme = null }) { Text(uiText(UiText.CANCEL), color = AniLifeColors.MutedForeground) }
            },
        )
    }
}

@Composable
internal fun AppearanceSettings(
    settings: AppSettings,
    onSettingsChange: ((AppSettings) -> AppSettings) -> Unit,
    presetTarget: RemoteThemeSource?,
    onPresetTargetReached: () -> Unit,
) {
    val themeMode = ThemeMode.fromStorage(settings.themeMode)
    var presetReplacementVersion by remember { mutableIntStateOf(0) }
    val holidayRequester = remember { BringIntoViewRequester() }
    val communityRequester = remember { BringIntoViewRequester() }
    var holidayPositioned by remember { mutableStateOf(false) }
    var communityPositioned by remember { mutableStateOf(false) }
    LaunchedEffect(presetTarget, holidayPositioned, communityPositioned) {
        val ready = when (presetTarget) {
            RemoteThemeSource.HOLIDAY -> holidayPositioned
            RemoteThemeSource.COMMUNITY -> communityPositioned
            null -> false
        }
        if (ready) {
            (if (presetTarget == RemoteThemeSource.HOLIDAY) holidayRequester else communityRequester).bringIntoView()
            onPresetTargetReached()
        }
    }

    SettingsSection(uiText(UiText.APPEARANCE_THEME)) {
        SettingsNote(uiText(UiText.APPEARANCE_THEME_HELP))
        BoxWithConstraints(Modifier.fillMaxWidth().padding(top = 8.dp)) {
            val stacked = maxWidth < 450.dp
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ThemeMode.entries.forEach { mode ->
                    ThemePreviewCard(
                        mode = mode,
                        selected = mode == themeMode,
                        modifier = if (stacked) Modifier.fillMaxWidth() else Modifier.weight(1f),
                        onClick = { onSettingsChange { it.copy(themeMode = mode.storageKey) } },
                    )
                }
            }
        }
    }
    SettingsRow(uiText(UiText.APPEARANCE_BACKGROUND), uiText(UiText.APPEARANCE_BACKGROUND_HELP)) {
        SettingsDropdown(
            choices = listOf(
                BackgroundMode.AURORA.name to uiText(UiText.APPEARANCE_AURORA),
                BackgroundMode.STILL.name to uiText(UiText.APPEARANCE_STILL),
                BackgroundMode.SOLID.name to uiText(UiText.APPEARANCE_SOLID),
                BackgroundMode.IMAGE.name to uiText(UiText.APPEARANCE_IMAGE),
            ),
            selected = settings.backgroundMode.name,
            onSelect = { mode -> onSettingsChange { it.copy(backgroundMode = BackgroundMode.parse(mode)) } },
        )
    }
    if (settings.backgroundMode == BackgroundMode.AURORA) {
        SettingsRow(uiText(UiText.APPEARANCE_AURORA_SPEED)) {
            SettingsSliderRow(settings.auroraSpeed, .25f..2f, "${(settings.auroraSpeed * 100).roundToInt()}%") { speed ->
                onSettingsChange { it.copy(auroraSpeed = speed) }
            }
        }
    }
    if (settings.backgroundMode == BackgroundMode.AURORA || settings.backgroundMode == BackgroundMode.STILL) {
        SettingsRow(uiText(UiText.APPEARANCE_AURORA_INTENSITY)) {
            SettingsSliderRow(settings.auroraIntensity, 0f..1.5f, "${(settings.auroraIntensity * 100).roundToInt()}%") { intensity ->
                onSettingsChange { it.copy(auroraIntensity = intensity) }
            }
        }
    }
    WallpaperSettings(settings, onSettingsChange)
    TypefaceSettings(settings, onSettingsChange)
    SettingsSection(uiText(UiText.APPEARANCE)) {
        SettingsRow(uiText(UiText.COMPACT_UI)) {
            SettingsSwitch(settings.compactInterface) { on -> onSettingsChange { it.copy(compactInterface = on) } }
        }
        SettingsRow(uiText(UiText.ACTIVITY_PILL)) {
            SettingsSwitch(settings.activityPill) { on -> onSettingsChange { it.copy(activityPill = on) } }
        }
        SettingsRow(uiText(UiText.WATCH_SUGGESTIONS)) {
            SettingsSwitch(settings.historySuggestions) { on -> onSettingsChange { it.copy(historySuggestions = on) } }
        }
        var editing by remember { mutableStateOf(false) }
        SettingsRow(uiText(UiText.SHORTCUTS_SIDEBAR)) {
            SettingsButton(uiText(if (editing) UiText.DONE else UiText.PLAYER_EDIT)) { editing = !editing }
        }
        if (editing) {
            val shortcuts = listOfNotNull(
                UiText.BROWSE, UiText.SCHEDULE, UiText.LIBRARY,
                UiText.MANGA_LIBRARY.takeIf { settings.expManga },
                UiText.NOVELS.takeIf { settings.readersEnabled },
                UiText.DOWNLOADS, UiText.PROVIDERS, UiText.SPOTIFY, UiText.RANDOM_PICK,
            )
            val hidden = settings.hiddenShortcuts.split(',')
            for (shortcut in shortcuts) {
                SettingsRow(uiText(shortcut)) {
                    SettingsSwitch(shortcut.name !in hidden) { visible ->
                        onSettingsChange {
                            val updated = it.hiddenShortcuts.split(',').filter(String::isNotBlank).toMutableSet()
                            if (visible) updated.remove(shortcut.name) else updated.add(shortcut.name)
                            it.copy(hiddenShortcuts = updated.joinToString(","))
                        }
                    }
                }
            }
        }
    }
    SettingsSection(uiText(UiText.APPEARANCE_THEME_COLORS)) {
        ThemeEditor(
            css = settings.themeCss,
            onChange = { css -> onSettingsChange { it.chooseTheme(css) } },
            replacementVersion = presetReplacementVersion,
            onEditStarted = { onSettingsChange { it.chooseTheme(it.themeCss) } },
        )
    }

    SettingsSection(uiText(UiText.APPEARANCE_MOTION)) {
        SettingsRow(uiText(UiText.COVER_PREVIEWS), uiText(UiText.COVER_HELP)) {
            SettingsSwitch(settings.coverPreviews) { enabled -> onSettingsChange { it.copy(coverPreviews = enabled) } }
        }
        SettingsRow(uiText(UiText.PERFORMANCE_MODE), uiText(UiText.PERFORMANCE_HELP)) {
            SettingsSwitch(settings.performanceMode) { enabled -> onSettingsChange { it.copy(performanceMode = enabled) } }
        }
        SettingsRow(
            uiText(UiText.RECOMMENDED_REFRESH),
            uiText(UiText.APPEARANCE_REFRESH_HELP),
        ) {
            SettingsSwitch(settings.highRefreshRateUi) { enabled ->
                onSettingsChange { it.copy(highRefreshRateUi = enabled) }
            }
        }
        SettingsRow(
            uiText(UiText.APPEARANCE_REDUCED),
            uiText(UiText.APPEARANCE_REDUCED_HELP),
        ) {
            SettingsSwitch(settings.reducedMotion) { enabled ->
                onSettingsChange { it.copy(reducedMotion = enabled) }
            }
        }
        SettingsRow(
            uiText(UiText.APPEARANCE_SMOOTH),
            uiText(UiText.APPEARANCE_SMOOTH_HELP),
        ) {
            SettingsSwitch(settings.smoothScrolling) { enabled ->
                onSettingsChange { it.copy(smoothScrolling = enabled) }
            }
        }
        SettingsRow(
            uiText(UiText.APPEARANCE_FADE),
            uiText(UiText.APPEARANCE_FADE_HELP),
        ) {
            SettingsSwitch(settings.expFadeTransitions) { enabled ->
                onSettingsChange { it.copy(expFadeTransitions = enabled) }
            }
        }
        SettingsRow(
            uiText(UiText.APPEARANCE_SOFTWARE_UI),
            uiText(UiText.APPEARANCE_SOFTWARE_UI_HELP),
        ) {
            SettingsSwitch(settings.softwareUiRendering) { enabled ->
                onSettingsChange { it.copy(softwareUiRendering = enabled) }
            }
        }
        SettingsRow(
            uiText(UiText.APPEARANCE_SCROLL_KEYS),
            uiText(UiText.APPEARANCE_SCROLL_KEYS_HELP),
        ) {
            SettingsSwitch(settings.expHardwareScrolling) { enabled ->
                onSettingsChange { it.copy(expHardwareScrolling = enabled) }
            }
        }
        SettingsRow(
            uiText(UiText.APPEARANCE_SCROLLBAR),
            uiText(UiText.APPEARANCE_SCROLLBAR_HELP),
        ) {
            SettingsSegmented(
                choices = ScrollbarVisibility.entries.map { it.storageKey to uiText(when (it) {
                    ScrollbarVisibility.AUTOMATIC -> UiText.APPEARANCE_AUTOMATIC
                    ScrollbarVisibility.ALWAYS -> UiText.APPEARANCE_ALWAYS
                    ScrollbarVisibility.HIDDEN -> UiText.APPEARANCE_HIDDEN
                }) },
                selected = settings.scrollbarVisibility,
                onSelect = { value -> onSettingsChange { it.copy(scrollbarVisibility = value) } },
            )
        }
        SettingsRow(
            uiText(UiText.APPEARANCE_SCROLL_DURATION),
            uiText(UiText.APPEARANCE_SCROLL_DURATION_HELP),
        ) {
            SettingsSegmented(
                choices = ScrollAnimationDuration.entries.map { it.storageKey to uiText(when (it) {
                    ScrollAnimationDuration.SHORT -> UiText.APPEARANCE_SHORT
                    ScrollAnimationDuration.NORMAL -> UiText.APPEARANCE_NORMAL
                    ScrollAnimationDuration.LONG -> UiText.APPEARANCE_LONG
                }) },
                selected = settings.scrollAnimationDuration,
                onSelect = { value -> onSettingsChange { it.copy(scrollAnimationDuration = value) } },
            )
        }
    }

    if (themeMode == ThemeMode.FROSTED_GLASS || themeMode == ThemeMode.LIQUID_GLASS) {
        SettingsSection(uiText(UiText.APPEARANCE_GLASS)) {
            SettingsNote(uiText(UiText.APPEARANCE_GLASS_HELP))
            SettingsRow(uiText(UiText.APPEARANCE_BLUR), uiText(UiText.APPEARANCE_BLUR_HELP)) {
                SettingsSliderRow(
                    value = settings.glassBlurIntensity,
                    valueRange = 0.5f..2f,
                    valueLabel = "${(settings.glassBlurIntensity * 100).roundToInt()}%",
                    onChange = { value -> onSettingsChange { it.copy(glassBlurIntensity = value) } },
                )
            }
            SettingsRow(uiText(UiText.APPEARANCE_TRANSPARENCY), uiText(UiText.APPEARANCE_TRANSPARENCY_HELP)) {
                SettingsSliderRow(
                    value = settings.glassTransparency,
                    valueRange = 0.25f..0.85f,
                    valueLabel = "${(settings.glassTransparency * 100).roundToInt()}%",
                    onChange = { value -> onSettingsChange { it.copy(glassTransparency = value) } },
                )
            }
            // Edge highlights drive the liquid refraction shader, so they only apply to Liquid Glass.
            if (themeMode == ThemeMode.LIQUID_GLASS) {
                SettingsRow(uiText(UiText.APPEARANCE_HIGHLIGHTS), uiText(UiText.APPEARANCE_HIGHLIGHTS_HELP)) {
                    SettingsSliderRow(
                        value = settings.glassHighlightIntensity,
                        valueRange = 0f..1.5f,
                        valueLabel = "${(settings.glassHighlightIntensity * 100).roundToInt()}%",
                        onChange = { value -> onSettingsChange { it.copy(glassHighlightIntensity = value) } },
                    )
                }
            }
        }
    }

    Column(Modifier.fillMaxWidth().bringIntoViewRequester(holidayRequester).onGloballyPositioned { holidayPositioned = true }) {
        SettingsSection(uiText(UiText.PRESET_HOLIDAY)) {
            SettingsNote(uiText(UiText.APPEARANCE_HOLIDAY_HELP))
            RemotePresetLoader(RemoteThemeSource.HOLIDAY, onSettingsChange, onApplied = { presetReplacementVersion++ })
        }
    }
    Column(Modifier.fillMaxWidth().bringIntoViewRequester(communityRequester).onGloballyPositioned { communityPositioned = true }) {
        SettingsSection(uiText(UiText.PRESET_COMMUNITY)) {
            RemotePresetLoader(RemoteThemeSource.COMMUNITY, onSettingsChange, onApplied = { presetReplacementVersion++ })
        }
    }
    SettingsSection(uiText(UiText.APPEARANCE_EFFECTS)) {
        SettingsNote(uiText(UiText.APPEARANCE_EFFECTS_NOTE))
        SettingsRow(uiText(UiText.APPEARANCE_EFFECTS), uiText(UiText.APPEARANCE_EFFECTS_HELP)) {
            SettingsSwitch(settings.visualEffectsEnabled) { enabled ->
                onSettingsChange { it.copy(visualEffectsEnabled = enabled) }
            }
        }
        SettingsRow(uiText(UiText.APPEARANCE_OVERLAY), uiText(UiText.APPEARANCE_OVERLAY_HELP)) {
            SettingsDropdown(
                choices = AppearanceEffect.entries.map { it.name to uiText(effectText(it)) },
                selected = settings.appearanceEffect.name,
                onSelect = { value -> onSettingsChange { it.copy(appearanceEffect = AppearanceEffect.parse(value)) } },
            )
        }
    }
}

@Composable
private fun TypefaceSettings(settings: AppSettings, onSettingsChange: ((AppSettings) -> AppSettings) -> Unit) {
    val chooseFontTitle = uiText(UiText.APPEARANCE_CHOOSE_FONT)
    val fontFilesLabel = uiText(UiText.CAPTION_FONT_FILES)
    var fontError by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val custom = settings.appFontFile.isNotBlank()
    SettingsSection(uiText(UiText.APPEARANCE_TYPEFACE)) {
        BoxWithConstraints(
            Modifier.fillMaxWidth().padding(top = 8.dp)
                .background(AniLifeColors.Card.copy(alpha = .62f), RoundedCornerShape(16.dp))
                .border(1.dp, AniLifeColors.Border, RoundedCornerShape(16.dp)).padding(14.dp),
        ) {
            val stacked = maxWidth < if (custom) 660.dp else 550.dp
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(
                    if (stacked) Modifier.fillMaxWidth() else Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Text("Aa", color = AniLifeColors.Primary, fontSize = 30.sp, fontWeight = FontWeight.SemiBold)
                    Column(Modifier.weight(1f)) {
                        Text(if (custom) java.io.File(settings.appFontFile).name else uiText(UiText.APPEARANCE_FONT),
                            color = AniLifeColors.Foreground, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(uiText(if (custom) UiText.APPEARANCE_CUSTOM_FONT else UiText.APPEARANCE_CUSTOM_FONT_HELP),
                            color = AniLifeColors.MutedForeground, fontSize = 12.sp, lineHeight = 17.sp)
                    }
                }
                if (!custom) {
                    SettingsDropdown(
                        choices = AppSettingsStore.fontFamilies.map { it to uiText(fontLabel(it)) },
                        selected = settings.appFont,
                        onSelect = { value -> onSettingsChange { it.copy(appFont = value) } },
                    )
                } else {
                    GlassButton(onClick = { onSettingsChange { it.copy(appFontFile = "") } }) {
                        Text(uiText(UiText.APPEARANCE_CLEAR_FONT), fontSize = 13.sp)
                    }
                }
                GlassButton(
                    onClick = {
                        if (me.enivzoy.anilife.app.data.linuxHost()) {
                            // FileDialog uses GTK on Linux, independently of the Compose renderer.
                            fontError = false
                            val file = try {
                                val owner = java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow
                                val chooser = JFileChooser().apply {
                                    dialogTitle = chooseFontTitle
                                    isAcceptAllFileFilterUsed = false
                                    fileFilter = FileNameExtensionFilter(fontFilesLabel, "ttf", "otf")
                                }
                                if (chooser.showOpenDialog(owner) != JFileChooser.APPROVE_OPTION) return@GlassButton
                                chooser.selectedFile ?: return@GlassButton
                            } catch (_: Exception) {
                                fontError = true
                                return@GlassButton
                            }
                            scope.launch {
                                val valid = withContext(Dispatchers.IO) {
                                    runCatching { java.awt.Font.createFont(java.awt.Font.TRUETYPE_FONT, file) }.isSuccess
                                }
                                if (valid) onSettingsChange { it.copy(appFontFile = file.absolutePath) }
                                else fontError = true
                            }
                            return@GlassButton
                        }
                        val dialog = java.awt.FileDialog(null as java.awt.Frame?, chooseFontTitle, java.awt.FileDialog.LOAD)
                        try {
                            dialog.isVisible = true
                            dialog.file?.let { name ->
                                val file = java.io.File(dialog.directory, name)
                                onSettingsChange { it.copy(appFontFile = file.absolutePath) }
                            }
                        } finally {
                            dialog.dispose()
                        }
                    },
                    leadingIcon = Icons.Rounded.FolderOpen,
                    containerColor = AniLifeColors.SettingsControl,
                ) { Text(uiText(UiText.APPEARANCE_CHOOSE_FONT_FILE), fontSize = 13.sp) }
                if (fontError) Text(uiText(UiText.CAPTION_FONT_ERROR), color = AniLifeColors.Destructive)
            }
        }
    }
}

@Composable
private fun ThemePreviewCard(
    mode: ThemeMode,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val borderColor = if (selected) AniLifeColors.Primary else AniLifeColors.Border
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .border(if (selected) 2.dp else 1.dp, borderColor, RoundedCornerShape(12.dp))
            .background(AniLifeColors.Card)
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        val appearance = LocalAppearance.current
        CompositionLocalProvider(LocalAppearance provides appearance.copy(themeMode = mode)) {
            ArtworkBackdrop(
                modifier = Modifier.fillMaxWidth().height(68.dp).clip(RoundedCornerShape(8.dp)).background(AniLifeColors.Background),
                source = { AmbientWallpaper(mode.glassStyle) },
            ) {
                Box(
                    Modifier.padding(7.dp).size(width = 15.dp, height = 54.dp)
                        .then(
                            if (isGlassTheme) Modifier.glassSurface(if (isLiquidGlass) CircleShape else RoundedCornerShape(4.dp))
                            else Modifier.clip(RoundedCornerShape(4.dp)).background(AniLifeColors.Sidebar),
                        ),
                )
                Column(Modifier.align(Alignment.CenterStart).padding(start = 30.dp),
                    verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Box(Modifier.size(56.dp, 6.dp).background(AniLifeColors.Foreground.copy(alpha = .80f), CircleShape))
                    Box(Modifier.size(38.dp, 4.dp).background(AniLifeColors.MutedForeground, CircleShape))
                    Box(Modifier.size(29.dp, 11.dp).background(AniLifeColors.Primary, CircleShape))
                }
                Box(
                    Modifier.align(Alignment.BottomEnd).padding(7.dp)
                        .size(width = 44.dp, height = 24.dp)
                        .glassSurface(shape = if (isLiquidGlass) CircleShape else RoundedCornerShape(5.dp), alpha = 0.4f),
                )
            }
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(
                uiText(when (mode) {
                    ThemeMode.DEFAULT -> UiText.APPEARANCE_THEME_DEFAULT
                    ThemeMode.FROSTED_GLASS -> UiText.APPEARANCE_THEME_FROSTED
                    ThemeMode.LIQUID_GLASS -> UiText.APPEARANCE_THEME_LIQUID
                }),
                modifier = Modifier.weight(1f),
                color = if (selected) AniLifeColors.Primary else AniLifeColors.Foreground,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
            )
            if (selected) Icon(Icons.Rounded.CheckCircle, null, Modifier.size(17.dp), tint = AniLifeColors.Primary)
        }
    }
}

@Composable
internal fun backupDescription(document: BackupDocument): String {
    if (LocalUiLanguage.current == UiLanguage.ENGLISH) return document.describe()
    return listOfNotNull(
        document.settings.size.takeIf { it > 0 }?.let { uiText(UiText.DATA_COUNT_SETTINGS, it) },
        document.watchlist.size.takeIf { it > 0 }?.let { uiText(UiText.DATA_COUNT_SAVED, it) },
        document.customListCount.takeIf { it > 0 }?.let { uiText(UiText.DATA_COUNT_LISTS, it) },
        document.watchedCount.takeIf { it > 0 }?.let { uiText(UiText.DATA_COUNT_WATCHED, it) },
        document.history.size.takeIf { it > 0 }?.let { uiText(UiText.DATA_COUNT_HISTORY, it) },
        document.searchHistory.size.takeIf { it > 0 }?.let { uiText(UiText.DATA_COUNT_SEARCH, it) },
        document.loginServices.size.takeIf { it > 0 }?.let { uiText(UiText.DATA_COUNT_LOGINS, it) },
    ).joinToString(" · ").ifEmpty { uiText(UiText.DATA_COUNT_NOTHING) }
}

internal sealed interface DataResult {
    data object Empty : DataResult
    data class Message(val feedback: SettingsFeedback, val isError: Boolean = false) : DataResult
    data class ExternalError(val detail: String?) : DataResult
    data class Saved(val document: BackupDocument, val fileName: String) : DataResult
    data class Restored(val summary: RestoreSummary, val document: BackupDocument) : DataResult
    data class Exported(val count: Int, val fileName: String, val skipped: Int, val note: String?, val unavailableService: String?) : DataResult
    data class Imported(val summary: MalImportSummary) : DataResult
}

@Composable
private fun accountNoticeText(notice: AccountTransferNotice): String {
    if (notice.unreachable) return uiText(UiText.DATA_ACCOUNT_UNREACHABLE, notice.service)
    return listOfNotNull(
        if (notice.added > 0) uiText(UiText.DATA_ACCOUNT_ADDED, notice.added, notice.service) else null,
        if (notice.failed > 0) uiText(UiText.DATA_ACCOUNT_FAILED, notice.failed) else null,
        if (notice.withoutId > 0) uiText(UiText.DATA_ACCOUNT_NO_ID, notice.withoutId, notice.service) else null,
    ).joinToString(", ") + "."
}

@Composable
internal fun dataResultText(result: DataResult): String = when (result) {
    DataResult.Empty -> ""
    is DataResult.Message -> feedbackText(result.feedback)
    is DataResult.ExternalError -> result.detail ?: uiText(UiText.DATA_FAILED)
    is DataResult.Saved -> uiText(UiText.DATA_SAVED_RESULT, backupDescription(result.document), result.fileName)
    is DataResult.Restored -> {
        val summary = result.summary
        val description = if (LocalUiLanguage.current == UiLanguage.ENGLISH) summary.describe() else listOfNotNull(
            summary.settings.takeIf { it > 0 }?.let { uiText(UiText.DATA_COUNT_SETTINGS, it) },
            summary.watchlist.takeIf { it > 0 }?.let { uiText(UiText.DATA_COUNT_SAVED, it) },
            summary.history.takeIf { it > 0 }?.let { uiText(UiText.DATA_COUNT_HISTORY, it) },
        ).joinToString(" · ").ifEmpty { uiText(UiText.DATA_NOTHING_NEW) }
        val notRestored = if (LocalUiLanguage.current == UiLanguage.ENGLISH) summary.notRestored else listOfNotNull(
            (result.document.settings.size - summary.settings).takeIf { it > 0 }?.let { uiText(UiText.DATA_ANDROID_ONLY, it) },
            result.document.customListCount.takeIf { it > 0 }?.let { uiText(UiText.DATA_CUSTOM_LISTS, it) },
            result.document.watchedCount.takeIf { it > 0 }?.let { uiText(UiText.DATA_WATCHED_MARKS, it) },
            result.document.searchHistory.size.takeIf { it > 0 }?.let { uiText(UiText.DATA_RECENT_SEARCHES, it) },
            if (result.document.loginServices.isNotEmpty()) uiText(UiText.DATA_LOGINS_SKIPPED) else null,
        )
        val extras = buildList {
            if (notRestored.isNotEmpty()) add(uiText(UiText.DATA_NOT_CARRIED, notRestored.joinToString(", ")))
            if (summary.detailsUnavailable) add(uiText(UiText.DATA_DETAILS_UNAVAILABLE)) else addAll(summary.warnings)
            (summary.accountNotice?.let { accountNoticeText(it) } ?: summary.accountNote)?.let(::add)
        }
        (uiText(UiText.DATA_RESTORED_RESULT, description) + " " + extras.joinToString(" ")).trim()
    }
    is DataResult.Exported -> listOfNotNull(
        uiText(UiText.DATA_EXPORTED_RESULT, result.count, result.fileName),
        if (result.skipped > 0) uiText(UiText.DATA_EXPORT_SKIPPED, result.skipped) else null,
        result.unavailableService?.let { uiText(UiText.DATA_EXPORT_ACCOUNT_UNREACHABLE, it) } ?: result.note,
    ).joinToString(" ")
    is DataResult.Imported -> {
        val summary = result.summary
        val parts = listOfNotNull(
            uiText(UiText.DATA_IMPORTED_ADDED, summary.added),
            if (summary.alreadySaved > 0) uiText(UiText.DATA_IMPORTED_SAVED, summary.alreadySaved) else null,
            if (summary.unmatched > 0) uiText(UiText.DATA_IMPORTED_MISSING, summary.unmatched) else null,
        )
        listOfNotNull(uiText(UiText.DATA_IMPORTED_RESULT, summary.totalEntries, parts.joinToString(", ")), summary.accountNotice?.let { accountNoticeText(it) } ?: summary.accountNote).joinToString(" ")
    }
}

/** Backups and MyAnimeList files: the same four actions, and the same files, as the Android app's Data screen. */
@Composable
private fun DataSettings(
    settings: AppSettings,
    onSettingsChange: ((AppSettings) -> AppSettings) -> Unit,
    repository: AniListRepository,
) {
    val scope = rememberCoroutineScope()
    val latestSettings by rememberUpdatedState(settings)
    val transfer = remember(repository) { DataTransfer(repository, syncSaved = { latestSettings.syncSavedToAccount }) }
    var busy by remember { mutableStateOf<Pair<UiText, Pair<Int, Int>?>?>(null) }
    var result by remember { mutableStateOf<DataResult?>(null) }
    var pendingRestore by remember { mutableStateOf<BackupDocument?>(null) }
    var localRestore by remember { mutableStateOf(false) }
    val saveTitle = uiText(UiText.DATA_SAVE_TITLE)
    val chooseTitle = uiText(UiText.DATA_CHOOSE_TITLE)
    val exportTitle = uiText(UiText.DATA_EXPORT_TITLE)
    val importTitle = uiText(UiText.DATA_IMPORT_TITLE)

    fun run(label: UiText, work: suspend () -> DataResult) {
        busy = label to null
        result = null
        scope.launch {
            result = try {
                work()
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                DataResult.ExternalError(failure.message?.takeIf(String::isNotBlank))
            } finally {
                busy = null
            }
        }
    }

    fun progressLabel(prefix: UiText): (Int, Int) -> Unit = { done, total ->
        if (total > 0) busy = prefix to (done to total)
    }

    fun backUp() {
        val target = chooseDataFile(saveTitle, save = true, suggested = AppBackup.fileName(), extension = ".json") ?: return
        run(UiText.DATA_BUSY_BACKUP) {
            withContext(Dispatchers.IO) {
                val document = transfer.createBackup(settings)
                java.nio.file.Files.writeString(target, AppBackup.encode(document))
                DataResult.Saved(document, target.fileName.toString())
            }
        }
    }

    fun chooseBackup() {
        localRestore = false
        val source = chooseDataFile(chooseTitle, save = false) ?: return
        run(UiText.DATA_BUSY_READING) {
            val document = withContext(Dispatchers.IO) {
                if (java.nio.file.Files.size(source) > AppBackup.MAX_SOURCE_BYTES) null
                else AppBackup.decode(java.nio.file.Files.readString(source))
            } ?: return@run DataResult.Message(SettingsFeedback(UiText.DATA_BACKUP_TOO_LARGE), isError = true)
            pendingRestore = document
            DataResult.Empty
        }
    }

    fun restore(document: BackupDocument) {
        run(UiText.DATA_BUSY_RESTORING) {
            val importer = if (localRestore) DataTransfer(repository, syncSaved = { false }) else transfer
            val summary = importer.restore(document, applySettings = onSettingsChange, onProgress = progressLabel(UiText.DATA_BUSY_RESTORING))
            DataResult.Restored(summary, document)
        }
    }

    fun exportMal() {
        run(UiText.DATA_BUSY_EXPORTING) {
            val export = transfer.buildMalExport(progressLabel(UiText.DATA_BUSY_EXPORTING))
            if (export.exportedCount == 0) {
                return@run DataResult.Message(
                    if (export.skippedCount > 0) SettingsFeedback(UiText.DATA_EXPORT_NONE_IDS, listOf(export.skippedCount))
                    else SettingsFeedback(UiText.DATA_EXPORT_EMPTY),
                    isError = true,
                )
            }
            val target = chooseDataFile(exportTitle, save = true, suggested = export.fileName, extension = ".xml")
                ?: return@run DataResult.Message(SettingsFeedback(UiText.DATA_EXPORT_CANCELLED))
            withContext(Dispatchers.IO) { java.nio.file.Files.writeString(target, export.xml) }
            DataResult.Exported(export.exportedCount, target.fileName.toString(), export.skippedCount, export.note, export.unavailableService)
        }
    }

    fun importMal() {
        val source = chooseDataFile(importTitle, save = false) ?: return
        run(UiText.DATA_BUSY_IMPORTING) {
            val bytes = withContext(Dispatchers.IO) {
                if (java.nio.file.Files.size(source) > me.enivzoy.anilife.app.data.MalImport.MAX_SOURCE_BYTES) null
                else java.nio.file.Files.readAllBytes(source)
            } ?: return@run DataResult.Message(SettingsFeedback(UiText.DATA_MAL_TOO_LARGE), isError = true)
            val summary = transfer.importMalXml(bytes, progressLabel(UiText.DATA_BUSY_MATCHING))
            DataResult.Imported(summary)
        }
    }

    RecentAnimeSettings(settings, onSettingsChange)
    SettingsSection(uiText(UiText.DATA_BACKUP_SECTION)) {
        SettingsRow(uiText(UiText.SESSION_RESTORE)) {
            SettingsSwitch(settings.recoverSession) { on -> onSettingsChange { it.copy(recoverSession = on) } }
        }
        RecoverySettings(settings, onSettingsChange, busy == null) { point ->
            run(UiText.DATA_BUSY_READING) {
                try {
                    pendingRestore = withContext(Dispatchers.IO) { recoveryCopies.read(point) }
                    localRestore = true
                    DataResult.Empty
                } catch (cancelled: kotlinx.coroutines.CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    DataResult.Message(SettingsFeedback(UiText.RECOVERY_BAD), isError = true)
                }
            }
        }
        SettingsRow(
            uiText(UiText.DATA_BACKUP),
            uiText(UiText.DATA_BACKUP_HELP),
        ) { SettingsButton(text = uiText(UiText.DATA_BACKUP_BUTTON), enabled = busy == null, onClick = ::backUp) }
        SettingsRow(
            uiText(UiText.DATA_RESTORE),
            uiText(UiText.DATA_RESTORE_HELP),
        ) { SettingsButton(text = uiText(UiText.DATA_RESTORE_BUTTON), enabled = busy == null, onClick = ::chooseBackup) }
    }
    SettingsSection(uiText(UiText.DATA_SAVED_SECTION)) {
        SettingsRow(
            uiText(UiText.DATA_SAVED_SYNC),
            uiText(UiText.DATA_SAVED_SYNC_HELP),
        ) {
            SettingsSwitch(settings.syncSavedToAccount) { enabled ->
                onSettingsChange { it.copy(syncSavedToAccount = enabled) }
            }
        }
    }
    SettingsSection(uiText(UiText.DATA_MAL_SECTION)) {
        SettingsRow(
            uiText(UiText.DATA_EXPORT),
            uiText(UiText.DATA_EXPORT_HELP),
        ) { SettingsButton(text = uiText(UiText.DATA_EXPORT_BUTTON), enabled = busy == null, onClick = ::exportMal) }
        SettingsRow(
            uiText(UiText.DATA_IMPORT),
            uiText(UiText.DATA_IMPORT_HELP),
        ) { SettingsButton(text = uiText(UiText.DATA_IMPORT_BUTTON), enabled = busy == null, onClick = ::importMal) }
    }
    busy?.let { (label, progress) ->
        SettingsNote(uiText(label) + (progress?.let { " (${it.first}/${it.second})" } ?: "") + "…")
    }
    result?.takeIf { it != DataResult.Empty }?.let { outcome ->
        Text(
            dataResultText(outcome),
            color = if (outcome is DataResult.ExternalError || (outcome is DataResult.Message && outcome.isError)) AniLifeColors.Destructive else AniLifeColors.Primary,
            fontSize = 13.sp,
            lineHeight = 18.sp,
            modifier = Modifier.padding(vertical = 10.dp),
        )
    }

    SettingsSection(uiText(UiText.SETTING_PLAYBACK)) {
        SettingsRow(
            uiText(UiText.DATA_BUFFER),
            uiText(UiText.DATA_BUFFER_HELP),
        ) {
            SettingsSegmented(
                choices = listOf("auto" to uiText(UiText.SETTING_AUTO), "small" to uiText(UiText.DATA_SMALL), "medium" to uiText(UiText.DATA_MEDIUM), "large" to uiText(UiText.DATA_LARGE)),
                selected = settings.playbackBufferSize,
                onSelect = { value -> onSettingsChange { it.copy(playbackBufferSize = value) } },
            )
        }
    }
    SettingsSection(uiText(UiText.DATA_STORAGE)) {
        SettingsRow(
            uiText(UiText.DATA_CACHE),
            uiText(UiText.DATA_CACHE_HELP),
        ) {
            SettingsSwitch(settings.expImageCaching) { enabled -> onSettingsChange { it.copy(expImageCaching = enabled) } }
        }
    }
    SettingsNote(uiText(UiText.DATA_DOWNLOADS_HELP))

    pendingRestore?.let { document ->
        val settingsCount = remember(document) { BackupSettings.applyTo(AppSettings(), document.settings).second }
        val progressCount = remember(document) { document.history.count { !it.fromRemote } }
        var preferences by remember(document) { mutableStateOf(settingsCount > 0) }
        var saved by remember(document) { mutableStateOf(document.watchlist.isNotEmpty()) }
        var progress by remember(document) { mutableStateOf(progressCount > 0) }
        AlertDialog(
            onDismissRequest = { pendingRestore = null },
            modifier = Modifier.appEnter(),
            containerColor = AniLifeColors.Card,
            titleContentColor = AniLifeColors.Foreground,
            textContentColor = AniLifeColors.MutedForeground,
            title = { Text(uiText(UiText.DATA_RESTORE_CONFIRM), fontWeight = FontWeight.SemiBold) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    Text(uiText(UiText.DATA_RESTORE_CONFIRM_HELP, backupDescription(document)), fontSize = 14.sp, lineHeight = 21.sp)
                    SettingsRow(shelfText("Settings", "设置") + " ($settingsCount)") {
                        SettingsSwitch(preferences, enabled = settingsCount > 0) { preferences = it }
                    }
                    SettingsRow(shelfText("Saved anime", "已保存的动画") + " (${document.watchlist.size})") {
                        SettingsSwitch(saved, enabled = document.watchlist.isNotEmpty()) { saved = it }
                    }
                    SettingsRow(shelfText("Continue Watching", "继续观看") + " ($progressCount)") {
                        SettingsSwitch(progress, enabled = progressCount > 0) { progress = it }
                    }
                    if (settingsCount + document.watchlist.size + progressCount == 0) {
                        Text(shelfText("This backup has no compatible entries.", "此备份没有兼容的条目。"))
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = preferences || saved || progress,
                    onClick = {
                        pendingRestore = null
                        restore(document.selectedSections(preferences, saved, progress))
                    },
                ) {
                    Text(uiText(UiText.DATA_RESTORE_BUTTON), fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingRestore = null }) {
                    Text(uiText(UiText.CANCEL), color = AniLifeColors.MutedForeground)
                }
            },
        )
    }
}

/** A native open or save dialog; null when the viewer cancels. A save always ends in [extension]. */
private fun chooseDataFile(
    title: String,
    save: Boolean,
    suggested: String? = null,
    extension: String? = null,
): java.nio.file.Path? {
    val parent = java.awt.Frame()
    parent.isVisible = false
    val dialog = java.awt.FileDialog(parent, title, if (save) java.awt.FileDialog.SAVE else java.awt.FileDialog.LOAD)
    suggested?.let { dialog.file = it }
    dialog.isVisible = true
    val chosen = dialog.file?.let { name ->
        val named = if (save && extension != null && !name.endsWith(extension, ignoreCase = true)) name + extension else name
        File(dialog.directory, named)
    }
    parent.dispose()
    return chosen?.toPath()
}

@Composable
private fun AppSettingsPage(
    settings: AppSettings,
    onSettingsChange: ((AppSettings) -> AppSettings) -> Unit,
    currentVersion: String,
    updateCheckStatus: UpdateCheckStatus?,
    checkingForUpdates: Boolean,
    onCheckForUpdates: () -> Unit,
) {
    SettingsSection(uiText(UiText.APP_UPDATES)) {
        SettingsRow(
            uiText(UiText.APP_CHANNEL),
            uiText(UiText.APP_CHANNEL_HELP),
        ) {
            SettingsDropdown(
                choices = UpdateChannel.entries.map { it.name to uiText(updateChannelText(it)) },
                selected = settings.updateChannel.name,
                onSelect = { value ->
                    val channel = UpdateChannel.parse(value)
                    onSettingsChange { it.copy(updateChannel = channel) }
                },
            )
        }
        SettingsRow(
            uiText(UiText.RECOMMENDED_UPDATES),
            uiText(UiText.APP_UPDATES_LAUNCH_HELP),
        ) {
            SettingsSwitch(settings.checkUpdatesOnLaunch) { enabled ->
                onSettingsChange { it.copy(checkUpdatesOnLaunch = enabled) }
            }
        }
        SettingsRow(
            uiText(UiText.NOTICE_SETTINGS_CHECK_NOW),
            updateCheckStatus?.let { updateCheckText(it) } ?: uiText(UiText.APP_INSTALLED, currentVersion),
        ) {
            SettingsButton(
                text = uiText(if (checkingForUpdates) UiText.NOTICE_SETTINGS_CHECKING else UiText.APP_CHECK_UPDATES),
                enabled = !checkingForUpdates,
                onClick = onCheckForUpdates,
            )
        }
    }
    SettingsSection(uiText(UiText.APP_PREFERENCES)) {
        SettingsRow(
            uiText(UiText.APP_DOPAMINE),
            uiText(UiText.APP_DOPAMINE_HELP),
        ) {
            SettingsSwitch(settings.dopamineEnabled) { enabled ->
                onSettingsChange { it.copy(dopamineEnabled = enabled) }
            }
        }
    }
    SettingsSection(uiText(UiText.APP_STARTUP)) {
        SettingsRow(
            uiText(UiText.APP_INTRO),
            uiText(UiText.APP_INTRO_HELP),
        ) {
            SettingsSwitch(settings.playIntro) { enabled -> onSettingsChange { it.copy(playIntro = enabled) } }
        }
        SettingsRow(
            uiText(UiText.APP_TRAY),
            uiText(UiText.APP_TRAY_HELP),
        ) {
            SettingsSwitch(settings.minimizeToTray) { enabled ->
                onSettingsChange { it.copy(minimizeToTray = enabled) }
            }
        }
    }
    SettingsSection(uiText(UiText.APP_SEARCH)) {
        SettingsRow(
            uiText(UiText.RECOMMENDED_SEARCH),
            uiText(UiText.APP_SEARCH_HELP),
        ) {
            SettingsSwitch(settings.expDebouncedSearch) { enabled -> onSettingsChange { it.copy(expDebouncedSearch = enabled) } }
        }
    }

    SettingsSection(uiText(UiText.NETWORK)) {
        SettingsRow(uiText(UiText.DNS_PROVIDER), uiText(UiText.DNS_PROVIDER_HELP)) {
            SettingsDropdown(
                choices = listOf(DnsProvider.SYSTEM.id to "System default") +
                    DnsProvider.selectable.map { it.id to it.label },
                selected = settings.dnsProvider,
                onSelect = { value -> onSettingsChange { it.copy(dnsProvider = value) } },
            )
        }
        if (DnsProvider.parse(settings.dnsProvider).isFiltering) {
            SettingsNote(uiText(UiText.DNS_FILTERING_NOTE))
        }
        ConnectionCheck(settings)
    }

    Spacer(Modifier.height(26.dp))
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(7.dp)
                    .clip(CircleShape)
                    .background(AniLifeColors.Destructive),
            )
            Spacer(Modifier.width(8.dp))
            Text(
                uiText(UiText.EXPERIMENTAL),
                color = AniLifeColors.Destructive,
                fontSize = 15.sp,
                fontWeight = FontWeight.SemiBold,
            )
        }
        Box(
            Modifier.fillMaxWidth()
                .padding(top = 10.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(AniLifeColors.Destructive.copy(alpha = 0.10f))
                .border(1.dp, AniLifeColors.Destructive.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                .padding(14.dp),
        ) {
            Text(
                uiText(UiText.APP_EXPERIMENTAL_WARNING),
                color = AniLifeColors.Destructive,
                fontSize = 12.sp,
                lineHeight = 17.sp,
            )
        }
        SettingsRow(uiText(UiText.INTERFACE_LANGUAGE), uiText(UiText.LANGUAGE_DESCRIPTION)) {
            SettingsDropdown(
                choices = listOf(UiLanguage.ENGLISH.name to "English", UiLanguage.SIMPLIFIED_CHINESE.name to "简体中文"),
                selected = settings.uiLanguage.name,
                onSelect = { value -> onSettingsChange { it.chooseUiLanguage(UiLanguage.parse(value)) } },
            )
        }
        if (englishOverrideEnabled()) SettingsNote(uiText(UiText.LANGUAGE_FORCED))
        ExperimentalRow(uiText(UiText.MANGA), uiText(UiText.MANGA_HELP), settings.expManga) { enabled ->
            onSettingsChange { it.copy(expManga = enabled) }
        }
        if (settings.expManga) {
            ExperimentalRow(uiText(UiText.READING_CLEANUP), uiText(UiText.READING_CLEANUP_HELP), settings.mangaAutoCleanup) { on ->
                onSettingsChange { it.copy(mangaAutoCleanup = on) }
            }
        }
        ReaderSettings(settings, onSettingsChange)
        ExperimentalRow(
            title = uiText(UiText.APP_AMBIENCE),
            description = uiText(UiText.APP_AMBIENCE_HELP),
            checked = settings.expMenuAmbience,
        ) { enabled -> onSettingsChange { it.copy(expMenuAmbience = enabled) } }
        ExperimentalRow(
            title = uiText(UiText.APP_ASYNC),
            description = uiText(UiText.APP_ASYNC_HELP),
            checked = settings.expAsyncFetching,
        ) { enabled -> onSettingsChange { it.copy(expAsyncFetching = enabled) } }
        ExperimentalRow(
            title = uiText(UiText.APP_PAGINATION),
            description = uiText(UiText.APP_PAGINATION_HELP),
            checked = settings.expPagination,
        ) { enabled -> onSettingsChange { it.copy(expPagination = enabled) } }
        ExperimentalRow(
            title = uiText(UiText.APP_HOME_ROWS),
            description = uiText(UiText.APP_HOME_ROWS_HELP),
            checked = settings.expInfiniteHome,
        ) { enabled -> onSettingsChange { it.copy(expInfiniteHome = enabled) } }
        ExperimentalRow(
            title = uiText(UiText.APP_SERVER_SELECTION),
            description = uiText(UiText.APP_SERVER_SELECTION_HELP),
            checked = settings.expServerSelectionAvailability,
        ) { enabled -> onSettingsChange { it.copy(expServerSelectionAvailability = enabled) } }
        ExperimentalRow(
            title = uiText(UiText.PROXY),
            description = uiText(UiText.PROXY_HELP),
            checked = settings.proxyMode == "manual",
        ) { enabled -> onSettingsChange { it.copy(proxyMode = if (enabled) "manual" else "direct") } }
        if (settings.proxyMode == "manual") {
            var proxyPassword by remember { mutableStateOf("") }
            var proxyPasswordLoaded by remember { mutableStateOf(false) }
            LaunchedEffect(Unit) {
                proxyPassword = withContext(Dispatchers.IO) { NetworkSettingsController.readPassword() }
                proxyPasswordLoaded = true
            }
            SettingsRow(uiText(UiText.PROXY_TYPE)) {
                SettingsDropdown(
                    choices = listOf("socks5" to "SOCKS5", "socks4" to "SOCKS4", "http" to "HTTP"),
                    selected = settings.proxyKind,
                    onSelect = { value -> onSettingsChange { it.copy(proxyKind = value) } },
                )
            }
            SettingsRow(uiText(UiText.PROXY_HOST)) {
                OutlinedTextField(
                    value = settings.proxyHost,
                    onValueChange = { value -> onSettingsChange { it.copy(proxyHost = value.take(255)) } },
                    singleLine = true,
                    modifier = Modifier.width(240.dp),
                )
            }
            SettingsRow(uiText(UiText.PROXY_PORT)) {
                var draft by remember(settings.proxyPort) { mutableStateOf(settings.proxyPort.toString()) }
                OutlinedTextField(
                    value = draft,
                    onValueChange = { value ->
                        val digits = value.filter(Char::isDigit)
                        val port = digits.toIntOrNull()
                        if (digits.isEmpty()) draft = ""
                        else if (port != null && port in 1..65535) {
                            draft = digits
                            onSettingsChange { it.copy(proxyPort = port) }
                        }
                    },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.width(120.dp).onFocusChanged {
                        if (!it.isFocused) draft = settings.proxyPort.toString()
                    },
                )
            }
            SettingsRow(uiText(UiText.PROXY_USERNAME)) {
                OutlinedTextField(
                    value = settings.proxyUsername,
                    onValueChange = { value -> onSettingsChange { it.copy(proxyUsername = value.take(255)) } },
                    singleLine = true,
                    modifier = Modifier.width(240.dp),
                )
            }
            SettingsRow(uiText(UiText.PROXY_PASSWORD)) {
                OutlinedTextField(
                    value = proxyPassword,
                    enabled = proxyPasswordLoaded,
                    onValueChange = { value ->
                        if (value != proxyPassword) {
                            proxyPassword = value
                            NetworkSettingsController.savePassword(value)
                        }
                    },
                    singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.width(240.dp),
                )
            }
            ExperimentalRow(
                title = uiText(UiText.PROXY_RATE_LIMIT),
                description = uiText(UiText.PROXY_RATE_LIMIT_HELP),
                checked = settings.expProxyOnRateLimit,
            ) { enabled -> onSettingsChange { it.copy(expProxyOnRateLimit = enabled) } }
            if (settings.proxyHost.isBlank() || settings.proxyPort !in 1..65535) {
                SettingsNote(uiText(UiText.PROXY_CONFIG_REQUIRED))
            }
            SettingsNote(uiText(UiText.NETWORK_SAVED))
        }
        ExperimentalRow(
            title = uiText(UiText.RECOMMENDED_SMART),
            description = uiText(UiText.APP_SMART_HELP),
            checked = settings.expSmartDownloads,
        ) { enabled -> onSettingsChange { it.copy(expSmartDownloads = enabled) } }
        ExperimentalRow(
            title = uiText(UiText.APP_FAST4K),
            description = uiText(UiText.APP_FAST4K_HELP),
            checked = settings.expSmartDownloadsFast4K,
            enabled = settings.expSmartDownloads,
        ) { enabled -> onSettingsChange { it.copy(expSmartDownloadsFast4K = enabled) } }
        if (settings.expSmartDownloads) {
            SettingsRow(
                uiText(UiText.APP_DELETE_OLD),
                uiText(UiText.APP_DELETE_OLD_HELP),
            ) {
                SettingsStepper(
                    value = settings.expSmartDownloadsStartAfter,
                    valueLabel = if (settings.expSmartDownloadsStartAfter == 0) {
                        uiText(UiText.APP_NEVER)
                    } else {
                        uiText(UiText.APP_EPISODES, settings.expSmartDownloadsStartAfter)
                    },
                    range = 0..3,
                    step = 1,
                ) { value -> onSettingsChange { it.copy(expSmartDownloadsStartAfter = value) } }
            }
        }
    }
}

@Composable
private fun ExperimentalRow(
    title: String,
    description: String,
    checked: Boolean,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    SettingsRow(title, description) {
        SettingsSwitch(checked, enabled = enabled, onChange = onChange)
    }
}

@Composable
private fun DiagnosticsSettings(
    settings: AppSettings,
    onSettingsChange: ((AppSettings) -> AppSettings) -> Unit,
    currentVersion: String,
    downloadJobs: StateFlow<List<DownloadJob>>?,
) {
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf<UiText?>(null) }
    val title = uiText(UiText.DIAG_EXPORT)
    val locked = settings.diagnosticsLocked
    SettingsSection(uiText(UiText.DIAGNOSTICS)) {
        SettingsRow(
            uiText(UiText.DIAGNOSTIC_LOGGING),
            uiText(when {
                me.enivzoy.anilife.app.data.DiagnosticLogging.linuxPreview -> UiText.DIAGNOSTIC_LINUX_PREVIEW
                locked -> UiText.DIAGNOSTIC_REQUIRED
                else -> UiText.DIAGNOSTIC_HELP
            }),
        ) {
            SettingsSwitch(
                checked = settings.effectiveDiagnosticsEnabled,
                enabled = !locked,
            ) { enabled ->
                onSettingsChange { it.copy(diagnosticsEnabled = enabled) }
            }
        }
        SettingsRow(title, uiText(UiText.DIAG_HELP)) {
            SettingsButton(uiText(UiText.DATA_EXPORT_BUTTON), enabled = !saving) {
                val file = chooseDataFile(title, save = true, suggested = "AniLife-diagnostics.txt", extension = ".txt")
                    ?: return@SettingsButton
                saving = true
                result = null
                scope.launch {
                    try {
                        withContext(Dispatchers.IO) { Files.writeString(file, diagnosticSummary(settings, currentVersion)) }
                        result = UiText.DIAG_SAVED
                    } catch (cancelled: kotlinx.coroutines.CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        result = UiText.DATA_FAILED
                    } finally {
                        saving = false
                    }
                }
            }
        }
        result?.let { SettingsNote(uiText(it)) }
        SettingsNote(uiText(UiText.DIAGNOSTIC_PRIVACY))
        if (locked && !me.enivzoy.anilife.app.data.DiagnosticLogging.linuxPreview) {
            SettingsNote(uiText(UiText.DIAGNOSTIC_UNLOCK))
        }
        if (me.enivzoy.anilife.app.data.DiagnosticLogging.suppressedForSession) {
            SettingsNote(uiText(UiText.DIAGNOSTIC_PAUSED))
        }
    }
    LiveDiagnostics(downloadJobs)
}


private fun fontLabel(value: String): UiText = when (value) {
    "Serif" -> UiText.CAPTION_SERIF
    "Monospaced" -> UiText.CAPTION_MONO
    "Cursive" -> UiText.APPEARANCE_FONT_CURSIVE
    else -> UiText.CAPTION_SANS
}

@Composable
private fun RecoverySettings(
    settings: AppSettings,
    onSettingsChange: ((AppSettings) -> AppSettings) -> Unit,
    enabled: Boolean,
    onChoose: (RecoveryPoint) -> Unit,
) {
    val revision by recoveryCopies.revision.collectAsState()
    val failed by recoveryCopies.failed.collectAsState()
    var points by remember { mutableStateOf(emptyList<RecoveryPoint>()) }
    var expanded by remember { mutableStateOf(false) }
    LaunchedEffect(revision) {
        points = withContext(Dispatchers.IO) { recoveryCopies.list() }
    }
    SettingsRow(uiText(UiText.AUTO_BACKUPS), uiText(UiText.AUTO_BACKUPS_HELP)) {
        SettingsSwitch(settings.automaticBackups) { value -> onSettingsChange { it.copy(automaticBackups = value) } }
    }
    if (failed && settings.automaticBackups) SettingsNote(uiText(UiText.RECOVERY_FAILED))
    if (points.isEmpty()) return
    SettingsButton(uiText(UiText.RECOVERY_LIST) + " (" + points.size + ")") { expanded = !expanded }
    if (expanded) {
        val format = remember { java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT) }
        points.forEach { point ->
            SettingsRow(
                uiText(if (point.beforeUpdate) UiText.RECOVERY_UPDATE else UiText.RECOVERY_DAILY),
                format.format(java.util.Date(point.timestamp)),
            ) {
                SettingsButton(uiText(UiText.DATA_RESTORE_BUTTON), enabled) { onChoose(point) }
            }
        }
    }
}

@Composable
internal fun SettingsRow(
    title: String,
    description: String? = null,
    control: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val hovered = interaction.collectIsHoveredAsState()
    val highlight = AniLifeColors.Foreground.copy(alpha = 0.045f)
    Row(
        Modifier.fillMaxWidth()
            .hoverable(interaction)
            .drawBehind {
                if (hovered.value) {
                    val inset = 6.dp.toPx()
                    drawRoundRect(highlight, Offset(-inset, 0f), size.copy(width = size.width + 2 * inset),
                        CornerRadius(10.dp.toPx()))
                }
            }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(
            Modifier.weight(1f).padding(end = 16.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
        ) {
            Text(title, color = AniLifeColors.Foreground, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            if (description != null) {
                Text(description, color = AniLifeColors.MutedForeground, fontSize = 12.sp, lineHeight = 17.sp)
            }
        }
        control()
    }
}

@Composable
internal fun SettingsSection(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(modifier.fillMaxWidth()) {
        SettingsSectionTitle(title)
        content()
    }
}

@Composable
private fun SettingsSectionTitle(title: String) {
    Row(
        Modifier.fillMaxWidth().padding(top = 14.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            title,
            color = AniLifeColors.Primary,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.semantics { heading() },
        )
        Box(Modifier.weight(1f).height(1.dp).background(AniLifeColors.SettingsDivider))
    }
}

@Composable
internal fun SettingsNote(text: String) {
    Text(
        text,
        color = AniLifeColors.MutedForeground,
        fontSize = 12.sp,
        lineHeight = 17.sp,
        modifier = Modifier.padding(vertical = 10.dp),
    )
}

@Composable
private fun SettingsSegmented(
    choices: List<Pair<String, String>>,
    selected: String?,
    onSelect: (String) -> Unit,
) {
    val liquid = isLiquidGlass
    val shape = if (liquid) CircleShape else RoundedCornerShape(9.dp)
    Row(
        Modifier.clip(shape)
            .background(AniLifeColors.SettingsControl)
            .border(1.dp, AniLifeColors.SettingsControlBorder, shape)
            .padding(2.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        choices.forEach { (value, label) ->
            val active = value == selected
            Box(
                Modifier.clip(if (liquid) CircleShape else RoundedCornerShape(7.dp))
                    .background(if (active) AniLifeColors.SettingsControlActive else Color.Transparent)
                    .then(if (active) Modifier else Modifier.clickable { onSelect(value) })
                    .padding(horizontal = 13.dp, vertical = 6.dp),
            ) {
                Text(
                    label,
                    color = if (active) AniLifeColors.SettingsControlActiveForeground else AniLifeColors.MutedForeground,
                    fontSize = 12.sp,
                    fontWeight = if (active) FontWeight.Medium else FontWeight.Normal,
                )
            }
        }
    }
}

@Composable
internal fun SettingsSwitch(checked: Boolean, enabled: Boolean = true, modifier: Modifier = Modifier, onChange: (Boolean) -> Unit) {
    if (isGlassTheme) {
        val target = if (checked) 16f else 0f
        val leadState = if (isLiquidGlass) liquidSpring(target, stiffness = 950f, damping = 0.74f)
            else frostedTransition(target)
        val lead by leadState
        val tail by if (isLiquidGlass) liquidSpring(target, stiffness = 430f, damping = 0.78f) else leadState
        val track = AniLifeColors.SettingsControl
        val active = AniLifeColors.SettingsControlActive.copy(alpha = 0.85f)
        val shine = if (isLiquidGlass) LocalAppearance.current.glassHighlightIntensity else 0.64f
        Box(
            modifier.size(40.dp, 24.dp)
                .clip(CircleShape)
                .drawBehind {
                    val color = lerp(track, active, ((lead + tail) / 32f).coerceIn(0f, 1f))
                    drawRect(if (enabled) color else color.copy(alpha = color.alpha * 0.5f))
                }
                .border(1.dp, Color.White.copy(alpha = 0.23f * shine), CircleShape)
                .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
        ) {
            Box(
                Modifier.padding(2.dp).size(20.dp)
                    .graphicsLayer {
                        translationX = ((lead + tail) * 0.5f).dp.toPx()
                        val stretch = (kotlin.math.abs(lead - tail) / 20f).coerceAtMost(0.34f)
                        scaleX = 1f + stretch
                        scaleY = 1f - stretch * 0.42f
                    }
                    .background(
                        Brush.verticalGradient(
                            listOf(Color.White, Color.White.copy(alpha = if (enabled) 0.7f else 0.35f)),
                        ),
                        CircleShape,
                    )
                    .border(1.dp, Color.White.copy(alpha = 0.6f * shine), CircleShape),
            )
        }
        return
    }
    Box(
        modifier.width(34.dp)
            .height(20.dp)
            .clip(CircleShape)
            .background(
                if (checked) {
                    AniLifeColors.SettingsControlActive.copy(alpha = if (enabled) 1f else 0.55f)
                } else {
                    AniLifeColors.SettingsSwitchTrack.copy(alpha = if (enabled) 1f else 0.55f)
                },
            )
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange),
    ) {
        Box(
            Modifier.offset(x = if (checked) 16.dp else 2.dp, y = 2.dp)
                .size(16.dp)
                .clip(CircleShape)
                .background(
                    if (checked) {
                        AniLifeColors.SettingsControlActiveForeground.copy(alpha = if (enabled) 1f else 0.65f)
                    } else {
                        AniLifeColors.SettingsSwitchKnob.copy(alpha = if (enabled) 1f else 0.65f)
                    },
                ),
        )
    }
}

@Composable
internal fun SettingsStepper(
    value: Int,
    valueLabel: String,
    range: IntRange,
    step: Int,
    onChange: (Int) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(valueLabel, color = AniLifeColors.Foreground, fontSize = 13.sp)
        StepperButton("−", value > range.first) { onChange((value - step).coerceIn(range.first, range.last)) }
        StepperButton("+", value < range.last) { onChange((value + step).coerceIn(range.first, range.last)) }
    }
}

@Composable
private fun StepperButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(
        Modifier.size(28.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(AniLifeColors.SettingsControl)
            .border(1.dp, AniLifeColors.SettingsControlBorder, RoundedCornerShape(8.dp))
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .pointerHoverIcon(if (enabled) PointerIcon.Hand else PointerIcon.Default),
        contentAlignment = Alignment.Center,
    ) {
        Text(label, color = if (enabled) AniLifeColors.Foreground else AniLifeColors.MutedForeground, fontSize = 15.sp)
    }
}

@Composable
internal fun SettingsSliderRow(
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    valueLabel: String,
    onChange: (Float) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = valueRange,
            modifier = Modifier.width(180.dp),
            colors = SliderDefaults.colors(
                thumbColor = AniLifeColors.SettingsControlActive,
                activeTrackColor = AniLifeColors.SettingsControlActive,
                inactiveTrackColor = AniLifeColors.SettingsSwitchTrack,
                activeTickColor = Color.Transparent,
                inactiveTickColor = Color.Transparent,
            ),
        )
        Text(valueLabel, color = AniLifeColors.MutedForeground, fontSize = 12.sp, modifier = Modifier.width(46.dp))
    }
}

@Composable
internal fun SettingsDropdown(
    choices: List<Pair<String, String>>,
    selected: String,
    onSelect: (String) -> Unit,
) {
    val selectedLabel = choices.firstOrNull { it.first == selected }?.second ?: selected
    var expanded by remember { mutableStateOf(false) }
    Box {
        GlassButton(onClick = { expanded = true }, compact = true) {
            Text(selectedLabel, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            Icon(
                Icons.Rounded.ExpandMore,
                contentDescription = null,
                tint = AniLifeColors.MutedForeground,
                modifier = Modifier.size(16.dp),
            )
        }
        AppDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            choices.forEach { (value, label) ->
                DropdownMenuItem(
                    text = { Text(label, fontSize = 13.sp, fontWeight = if (value == selected) FontWeight.Bold else FontWeight.Normal) },
                    trailingIcon = if (value == selected) ({ Icon(Icons.Rounded.CheckCircle, null, Modifier.size(16.dp), tint = AniLifeColors.Primary) }) else null,
                    onClick = {
                        onSelect(value)
                        expanded = false
                    },
                )
            }
        }
    }
}

@Composable
internal fun SettingsButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    GlassButton(onClick = onClick, enabled = enabled, compact = true) {
        Text(text, fontSize = 12.sp)
    }
}



internal fun discordConnectionLabel(state: DiscordPresenceState, enabled: Boolean, language: UiLanguage): String = when {
    !enabled -> UiText.ACCOUNT_PRESENCE_OFF.inLanguage(language)
    state.status == DiscordPresenceStatus.Connected && state.accountName != null ->
        String.format(java.util.Locale.ROOT, UiText.ACCOUNT_CONNECTED_AS.inLanguage(language), state.accountName)
    state.status == DiscordPresenceStatus.Connected -> UiText.ACCOUNT_CONNECTED_DISCORD.inLanguage(language)
    state.status == DiscordPresenceStatus.Connecting -> UiText.ACCOUNT_CONNECTING_DISCORD.inLanguage(language)
    else -> UiText.ACCOUNT_DISCORD_UNAVAILABLE.inLanguage(language)
}

@Composable
internal fun DiscordConnectionRow(
    state: DiscordPresenceState,
    enabled: Boolean,
    onConnect: () -> Unit,
) {
    val label = discordConnectionLabel(state, enabled, me.enivzoy.anilife.app.ui.LocalUiLanguage.current)
    val dot = when {
        !enabled -> AniLifeColors.MutedForeground
        state.status == DiscordPresenceStatus.Connected -> AniLifeColors.Success
        state.status == DiscordPresenceStatus.Connecting -> AniLifeColors.Warning
        else -> AniLifeColors.Destructive
    }

    Row(
        modifier = Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(9.dp))
            .background(AniLifeColors.SettingsControl)
            .border(1.dp, AniLifeColors.SettingsControlBorder, RoundedCornerShape(9.dp))
            .padding(horizontal = 12.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(dot))
        Spacer(Modifier.width(8.dp))
        Text(label, color = AniLifeColors.MutedForeground, fontSize = 12.sp)
        Spacer(Modifier.weight(1f))
        SettingsButton(uiText(if (state.status == DiscordPresenceStatus.Connected) UiText.ACCOUNT_RECONNECT else UiText.ACCOUNT_CONNECT)) {
            onConnect()
        }
    }
}
