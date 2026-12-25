package me.enivzoy.anilife.app

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.WindowPosition
import androidx.compose.ui.window.WindowPlacement
import androidx.compose.ui.window.Tray
import androidx.compose.ui.window.isTraySupported
import androidx.compose.ui.window.rememberTrayState
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import io.github.oshai.kotlinlogging.KotlinLogging
import me.enivzoy.anilife.core.diagnostics.ActionBreadcrumbs
import me.enivzoy.anilife.core.diagnostics.DiagnosticsPaths
import me.enivzoy.anilife.app.ui.AniLifeColors
import me.enivzoy.anilife.app.ui.AniLifeIcon
import me.enivzoy.anilife.app.ui.AniLifeTheme
import me.enivzoy.anilife.app.ui.GlassHost
import me.enivzoy.anilife.app.ui.GlassShowcase
import me.enivzoy.anilife.app.ui.ProvideHighRefresh
import me.enivzoy.anilife.app.ui.FrameProbe
import me.enivzoy.anilife.app.data.AppSettingsStore
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.data.NetworkSettingsController
import me.enivzoy.anilife.app.data.TrackingAccount
import me.enivzoy.anilife.app.ui.DopaminePopup
import me.enivzoy.anilife.app.ui.DopaminePopupState
import me.enivzoy.anilife.core.net.StreakConfigManager
import me.enivzoy.anilife.core.util.SecureTime
import me.enivzoy.anilife.core.util.StreakManager
import me.enivzoy.anilife.app.data.DiagnosticLogging
import me.enivzoy.anilife.app.data.DesktopNotifications
import me.enivzoy.anilife.app.data.DesktopNotificationSink
import me.enivzoy.anilife.app.data.DependencyManager
import me.enivzoy.anilife.app.data.DirectMediaDownloader
import me.enivzoy.anilife.app.data.ExtensionIndexer
import me.enivzoy.anilife.app.data.PortableUserDataMigration
import me.enivzoy.anilife.app.data.Updater
import me.enivzoy.anilife.app.data.SavedWindow
import me.enivzoy.anilife.app.data.SingleInstance
import me.enivzoy.anilife.app.data.WindowStateStore
import me.enivzoy.anilife.app.data.dependencyDirectory
import me.enivzoy.anilife.app.data.legacyDependencyDirectory
import me.enivzoy.anilife.app.data.migrateLegacyDependencyDirectory
import me.enivzoy.anilife.app.data.migrateMachineData
import me.enivzoy.anilife.app.data.restoreWindowBounds
import me.enivzoy.anilife.app.screens.PlayerWindowState
import me.enivzoy.anilife.app.screens.SetupScreen
import java.awt.Color
import java.io.File
import java.io.IOException
import java.awt.Dimension
import java.awt.EventQueue
import java.awt.GraphicsEnvironment
import java.awt.Rectangle
import java.awt.Toolkit
import java.awt.geom.AffineTransform
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.util.Properties

private val logger = KotlinLogging.logger {}

internal fun forwardedJvmProperties(properties: Properties): List<String> =
    properties.stringPropertyNames()
        .filter {
            it.startsWith("compose.") || it.startsWith("jpackage.") ||
                it == "file.encoding" || it == "skiko.library.path" || it == "AniLife.mpv.library" ||
                it == "anilife.ui.forceEnglish" || it == "skiko.renderApi"
        }
        .map { "-D$it=${properties.getProperty(it)}" }

/** Temporary hook for the development glass showcase; never enabled in normal runs. */
private fun showcaseRequested(): Boolean =
    System.getProperty("anilife.glassShowcase") == "true" ||
        System.getenv("ANILIFE_GLASS_SHOWCASE") == "1"

/** Skip dependency setup for development when the managed runtimes are already installed. */
private fun skipSetup(): Boolean =
    System.getProperty("anilife.skipSetup") == "true" ||
        System.getenv("ANILIFE_SKIP_SETUP") == "1"

// Skiko reads its renderer when the first Compose surface is created. Respect
// explicit launch overrides and keep mpv's video decoding preference independent.
internal fun configureUiRenderer(enabled: Boolean, properties: Properties, environmentApi: String?) {
    if (enabled && environmentApi.isNullOrBlank() && properties.getProperty("skiko.renderApi").isNullOrBlank()) {
        properties.setProperty("skiko.renderApi", "SOFTWARE_COMPAT")
    }
}

fun main() {
    val instance = if (System.getenv("ANILIFE_ALLOW_MULTIPLE") == "1") {
        null
    } else {
        SingleInstance.acquire(appDataDirectory()) { restoreMainWindow() } ?: return
    }
    val roaming = System.getenv("APPDATA")?.takeIf(String::isNotBlank)?.let(::File)
    val local = System.getenv("LOCALAPPDATA")?.takeIf(String::isNotBlank)?.let(::File)
    // Install this before opening stores or migrating data so an early failure is logged and
    // reported instead of dying silently.
    installFatalExceptionHandler()
    runCatching { DiagnosticsPaths.ensure() }
    val splash = showStartupSplash()
    try {
        PortableUserDataMigration.migrate()
        if (roaming != null && local != null) {
            migrateMachineData(File(roaming, "AniLife").toPath(), File(local, "AniLife").toPath())
        }
    } catch (failure: IOException) {
        instance?.close()
        logger.error(failure) { "Couldn't migrate AniLife data." }
        javax.swing.JOptionPane.showMessageDialog(
            null,
            "AniLife couldn't copy its data to the new location. Your original files were kept.\n\n${failure.message}",
            "AniLife startup error",
            javax.swing.JOptionPane.ERROR_MESSAGE,
        )
        return
    } finally {
        EventQueue.invokeLater { runCatching { splash?.dispose() } }
    }
    val settingsStore = AppSettingsStore()
    val startupSettings = settingsStore.settings.value
    configureUiRenderer(startupSettings.softwareUiRendering, System.getProperties(), System.getenv("SKIKO_RENDER_API"))
    NetworkSettingsController.prepare(startupSettings)
    DiagnosticLogging.syncWith(settingsStore.settings.value)
    DiagnosticLogging.logSessionContext(settingsStore.settings.value, Updater.currentVersion())
    runCatching { DiagnosticsPaths.ensure() }
    try {
        DirectMediaDownloader.ensureDownloadDirectory()
    } catch (failure: IOException) {
        instance?.close()
        logger.error(failure) { "Couldn't create the default download folder." }
        javax.swing.JOptionPane.showMessageDialog(
            null,
            "AniLife couldn't create the download folder:\n${DirectMediaDownloader.defaultDownloadDirectory()}\n\n${failure.message}",
            "AniLife startup error",
            javax.swing.JOptionPane.ERROR_MESSAGE,
        )
        return
    }
    // Moving legacy binaries is best-effort: a locked DLL or a cross-volume copy must not make
    // every future launch fail before the window exists.
    val dependencySplash = showStartupSplash()
    try {
        runCatching {
            migrateLegacyDependencyDirectory(
                legacyDependencyDirectory(
                    System.getenv("APPDATA")?.takeIf(String::isNotBlank)?.let(::File),
                    File(System.getProperty("user.home")),
                ),
                dependencyDirectory(),
            )
        }.onFailure { failure ->
            logger.warn(failure) { "Legacy dependency migration skipped; continuing with the new runtime directory." }
        }
    } finally {
        EventQueue.invokeLater { runCatching { dependencySplash?.dispose() } }
    }
    // The managed copy is only a default: an explicit -DAniLife.mpv.library always wins.
    if (System.getProperty("AniLife.mpv.library").isNullOrBlank()) {
        File(dependencyDirectory(), "mpv/libmpv-2.dll").takeIf(File::isFile)?.let {
            System.setProperty("AniLife.mpv.library", it.absolutePath)
        }
    }
    if (relaunchWithSetupJre { instance?.close() }) return
    instance?.let { acquired -> Runtime.getRuntime().addShutdownHook(Thread { acquired.close() }) }
    val windowStateStore = WindowStateStore()
    val savedWindow = windowStateStore.read()
    ExtensionIndexer.start()
    application {
    val setupScope = rememberCoroutineScope()
    val dependencyManager = remember { DependencyManager(setupScope, dependencyDirectory()) }
    val appSettings by settingsStore.settings.collectAsState()
    var dopaminePopup by remember { mutableStateOf<DopaminePopupState?>(null) }
    LaunchedEffect(appSettings.effectiveDiagnosticsEnabled) {
        DiagnosticLogging.syncWith(appSettings)
    }
    LaunchedEffect(settingsStore) {
        var first = true
        combine(
            settingsStore.settings.distinctUntilChanged(NetworkSettingsController::sameNetwork),
            NetworkSettingsController.passwordRevision,
        ) { settings, revision -> settings to revision }.collectLatest { (current, revision) ->
            val initial = first
            first = false
            if (initial && revision == 0L && NetworkSettingsController.sameNetwork(startupSettings, current)) return@collectLatest
            delay(400)
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                NetworkSettingsController.apply(current)
            }
        }
    }
    LaunchedEffect(Unit) {
        StreakConfigManager.ensureLoaded()
    }
    LaunchedEffect(Unit) {
        val today = SecureTime.today()
        val before = settingsStore.settings.value
        val update = StreakManager.update(
            today = today,
            lastOpenedDate = before.lastOpenedDate,
            currentStreak = before.currentStreak,
            longestStreak = before.longestStreak,
        )
        if (update.current != before.currentStreak ||
            update.longest != before.longestStreak ||
            update.lastOpenedDate != before.lastOpenedDate
        ) {
            settingsStore.update {
                it.copy(
                    currentStreak = update.current,
                    longestStreak = update.longest,
                    lastOpenedDate = update.lastOpenedDate,
                )
            }
        }
        if (before.dopamineEnabled && update.newDay) {
            StreakConfigManager.ensureLoaded()
            dopaminePopup = DopaminePopupState(
                streak = update.current,
                longest = update.longest,
                username = TrackingAccount.identity.value?.name ?: "AniLife user",
            )
        }
    }

    val availableScreens = remember { screenBounds() }
    val restoredBounds = remember { restoreWindowBounds(savedWindow, availableScreens) }
    val state = rememberWindowState(
        placement = if (savedWindow?.maximized == true && restoredBounds != null) {
            WindowPlacement.Maximized
        } else {
            WindowPlacement.Floating
        },
        size = restoredBounds?.let { DpSize(it.width.dp, it.height.dp) } ?: initialWindowSize(),
        position = restoredBounds?.let { WindowPosition(it.x.dp, it.y.dp) } ?: WindowPosition(Alignment.Center),
    )
    // Keep the main composition (and its playback engine) alive, but remove the
    // full-size frame from the taskbar while the independent PiP window is visible.
    val playerWindow = remember { PlayerWindowState() }
    val previousPlacement = remember { androidx.compose.runtime.mutableStateOf(state.placement) }
    val windowedBounds = remember { androidx.compose.runtime.mutableStateOf<Rectangle?>(null) }
    val windowedWorkArea = remember { androidx.compose.runtime.mutableStateOf<Rectangle?>(null) }
    val windowedStyle = remember { androidx.compose.runtime.mutableStateOf<Long?>(null) }
    val windowedScale = remember { androidx.compose.runtime.mutableStateOf<AffineTransform?>(null) }
    val icon = remember { loadWindowIcon() }
    val trayState = rememberTrayState()
    val traySupported = remember { isTraySupported }
    var isQuitting by remember { mutableStateOf(false) }

    DisposableEffect(traySupported, trayState) {
        DesktopNotifications.attach(
            if (traySupported) {
                DesktopNotificationSink { title, message ->
                    trayState.sendNotification(androidx.compose.ui.window.Notification(title = title, message = message))
                }
            } else {
                null
            },
        )
        onDispose { DesktopNotifications.attach(null) }
    }

    if (traySupported) {
        Tray(
            state = trayState,
            icon = trayIcon(),
            tooltip = "AniLife",
            onAction = {
                restoreMainWindow()
            },
            menu = {
                Item("Open AniLife", onClick = {
                    restoreMainWindow()
                })
                Separator()
                Item("Exit", onClick = {
                    isQuitting = true
                    exitApplication()
                })
            },
        )
    }

    Window(
        onCloseRequest = {
            if (closeActionFor(appSettings, traySupported, isQuitting) == CloseAction.HideToTray) {
                hideToTray()
                trayState.sendNotification(
                    androidx.compose.ui.window.Notification(
                        title = "AniLife is still running",
                        message = "AniLife was minimized to the system tray.",
                    ),
                )
            } else {
                exitApplication()
            }
        },
        title = "AniLife",
        visible = !playerWindow.pipMode.value,
        onPreviewKeyEvent = playerWindow.keys::preview,
        state = state,
        icon = icon,
    ) {
        FrameProbe()
        DisposableEffect(window) {
            val handle = MainWindowHandle(window, playerWindow)
            mainWindow = handle
            onDispose { if (mainWindow === handle) mainWindow = null }
        }
        LaunchedEffect(state) {
            snapshotFlow { listOf(state.placement, state.position, state.size, state.isMinimized) }
                .collectLatest {
                    if (state.isMinimized || windowedStyle.value != null) return@collectLatest
                    if (state.placement == WindowPlacement.Fullscreen) return@collectLatest
                    delay(500)
                    if (state.isMinimized || windowedStyle.value != null) return@collectLatest
                    if (state.placement == WindowPlacement.Fullscreen) return@collectLatest
                    val bounds = window.bounds
                    if (bounds.width <= 0 || bounds.height <= 0) return@collectLatest
                    val saved = SavedWindow(
                        bounds.x, bounds.y, bounds.width, bounds.height,
                        maximized = state.placement == WindowPlacement.Maximized,
                    )
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        windowStateStore.write(saved)
                    }
                }
        }
        LaunchedEffect(
            appSettings.themeMode,
            appSettings.themeCss,
            appSettings.backgroundColor,
            appSettings.animeCardColor,
            appSettings.buttonColor,
            appSettings.downloadProgressColor,
            appSettings.checkboxColor,
            appSettings.checkboxTickColor,
            appSettings.sidebarIconBackgroundColor,
            appSettings.appearanceEffect,
            appSettings.visualEffectsEnabled,
        ) {
            window.minimumSize = minimumWindowSize()
            AniLifeColors.update(appSettings)
            val background = awtColor(AniLifeColors.Background)
            window.background = background
            window.contentPane.background = background
            window.rootPane.background = background
            applyDarkTitleBar(window)
        }
        AniLifeTheme(appSettings) {
            GlassHost {
                ProvideHighRefresh(
                    enabled = appSettings.highRefreshRateUi,
                    reducedMotion = appSettings.reducedMotion,
                ) {
                    var setupComplete by remember { mutableStateOf<Boolean?>(null) }
                    LaunchedEffect(dependencyManager) {
                        setupComplete = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            dependencyManager.configurePaths()
                            dependencyManager.isSetupComplete() || skipSetup()
                        }
                    }
                    if (setupComplete == null) {
                        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            androidx.compose.material3.CircularProgressIndicator()
                        }
                    } else if (setupComplete == false) {
                        SetupScreen(
                            manager = dependencyManager,
                            onContinue = {
                                setupScope.launch {
                                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                                        dependencyManager.configurePaths()
                                    }
                                    setupComplete = true
                                }
                            },
                        )
                    } else if (showcaseRequested()) {
                        GlassShowcase()
                    } else AniLifeApp(settingsStore = settingsStore, onPlayerFullscreen = { fullscreen ->
                    val isWindows = System.getProperty("os.name").orEmpty().lowercase().contains("windows")
                    if (isWindows) {
                        if (fullscreen && windowedStyle.value == null) {
                            if (state.placement != WindowPlacement.Fullscreen) previousPlacement.value = state.placement
                            val configuration = window.graphicsConfiguration
                            windowedBounds.value = Rectangle(window.bounds)
                            windowedWorkArea.value = usableScreenBounds(configuration)
                            windowedScale.value = configuration.defaultTransform
                            val hwnd = Native.getWindowPointer(window)
                            val style = WindowsWindowApi.INSTANCE.GetWindowLongPtrW(hwnd, GWL_STYLE)
                            check(style != 0L) { "Couldn't read the window style for fullscreen mode." }
                            windowedStyle.value = style
                            val borderlessStyle = (style and WS_OVERLAPPEDWINDOW.inv()) or WS_POPUP
                            check(WindowsWindowApi.INSTANCE.SetWindowLongPtrW(hwnd, GWL_STYLE, borderlessStyle) != 0L) {
                                "Couldn't remove the window frame for fullscreen mode."
                            }
                            val bounds = window.graphicsConfiguration.bounds
                            val scale = window.graphicsConfiguration.defaultTransform
                            check(
                                WindowsWindowApi.INSTANCE.SetWindowPos(
                                    hwnd,
                                    null,
                                    (bounds.x * scale.scaleX).toInt(),
                                    (bounds.y * scale.scaleY).toInt(),
                                    (bounds.width * scale.scaleX).toInt(),
                                    (bounds.height * scale.scaleY).toInt(),
                                    SWP_FRAMECHANGED or SWP_NOOWNERZORDER or SWP_NOZORDER,
                                ) != 0,
                            ) { "Couldn't resize the window to the display bounds." }
                        } else if (!fullscreen && windowedStyle.value != null) {
                            val hwnd = Native.getWindowPointer(window)
                            val style = windowedStyle.value!!
                            check(WindowsWindowApi.INSTANCE.SetWindowLongPtrW(hwnd, GWL_STYLE, style) != 0L) {
                                "Couldn't restore the window frame."
                            }
                            if (previousPlacement.value == WindowPlacement.Maximized) {
                                check(
                                    WindowsWindowApi.INSTANCE.SetWindowPos(
                                        hwnd,
                                        null,
                                        0,
                                        0,
                                        0,
                                        0,
                                        SWP_FRAMECHANGED or SWP_NOMOVE or SWP_NOSIZE or SWP_NOOWNERZORDER or SWP_NOZORDER,
                                    ) != 0,
                                ) { "Couldn't restore the maximized window frame." }
                                WindowsWindowApi.INSTANCE.ShowWindow(hwnd, SW_RESTORE)
                                WindowsWindowApi.INSTANCE.ShowWindow(hwnd, SW_MAXIMIZE)
                            } else {
                                val bounds = fitWindowBoundsToWorkArea(
                                    requireNotNull(windowedBounds.value),
                                    requireNotNull(windowedWorkArea.value),
                                )
                                val scale = requireNotNull(windowedScale.value)
                                check(
                                    WindowsWindowApi.INSTANCE.SetWindowPos(
                                        hwnd,
                                        null,
                                        (bounds.x * scale.scaleX).toInt(),
                                        (bounds.y * scale.scaleY).toInt(),
                                        (bounds.width * scale.scaleX).toInt(),
                                        (bounds.height * scale.scaleY).toInt(),
                                        SWP_FRAMECHANGED or SWP_NOOWNERZORDER or SWP_NOZORDER,
                                    ) != 0,
                                ) { "Couldn't restore the window size." }
                            }
                            windowedBounds.value = null
                            windowedWorkArea.value = null
                            windowedStyle.value = null
                            windowedScale.value = null
                            state.placement = previousPlacement.value
                        }
                    } else if (fullscreen) {
                        if (state.placement != WindowPlacement.Fullscreen) previousPlacement.value = state.placement
                        state.placement = WindowPlacement.Fullscreen
                    } else if (state.placement == WindowPlacement.Fullscreen) {
                        state.placement = previousPlacement.value.takeUnless { it == WindowPlacement.Fullscreen }
                            ?: WindowPlacement.Floating
                    }
            }, playerWindow = playerWindow, onExitApplication = ::exitApplication)
                    }
                    dopaminePopup?.let { popup ->
                        DopaminePopup(popup, onDismiss = { dopaminePopup = null })
                    }
                }
            }
        }
    }
}

private fun installFatalExceptionHandler() {
    val previous = Thread.getDefaultUncaughtExceptionHandler()
    Thread.setDefaultUncaughtExceptionHandler { thread, throwable ->
        runCatching {
            logger.error(throwable) { "FATAL uncaught exception on ${thread.name}" }
            if (throwable is OutOfMemoryError) ActionBreadcrumbs.dump()
            previous?.uncaughtException(thread, throwable) ?: throwable.printStackTrace()
            // A GUI build has no console; without this dialog the app can vanish silently.
            if (throwable !is OutOfMemoryError) {
                EventQueue.invokeLater {
                    runCatching {
                        javax.swing.JOptionPane.showMessageDialog(
                            null,
                            "AniLife hit an unexpected error and may be unstable.\n\n" +
                                "${throwable.message ?: throwable::class.java.simpleName}\n\n" +
                                "Logs: ${DiagnosticsPaths.logs}",
                            "AniLife error",
                            javax.swing.JOptionPane.ERROR_MESSAGE,
                        )
                    }
                }
            }
        }
    }
}

private fun relaunchWithSetupJre(beforeRelaunch: () -> Unit): Boolean {
    if (System.getProperty("AniLife.usingSetupJre") == "true") return false
    val launcher = System.getProperty("jpackage.app-path") ?: return false
    val directory = dependencyDirectory()
    val java = File(directory, "jre/bin/java.exe")
    if (!File(directory, "use-jre").isFile || !java.isFile) return false
    val classpath = System.getProperty("java.class.path")?.takeIf(String::isNotBlank) ?: return false
    val appDir = File(launcher).parentFile.resolve("app")
    val forwarded = forwardedJvmProperties(System.getProperties())
    val command = buildList {
        add(java.absolutePath)
        add("-DAniLife.usingSetupJre=true")
        add("-DAniLife.install.dir=${File(launcher).parentFile.absolutePath}")
        addAll(forwarded)
        add("-Djava.library.path=${appDir.absolutePath}")
        add("-cp")
        add(classpath)
        add("me.enivzoy.anilife.app.MainKt")
    }
    beforeRelaunch()
    ProcessBuilder(command).inheritIO().start()
    return true
}

private class MainWindowHandle(val window: java.awt.Window, val playerWindow: PlayerWindowState)

@Volatile
private var mainWindow: MainWindowHandle? = null

private fun appDataDirectory(): File {
    val base = System.getenv("LOCALAPPDATA")?.takeIf(String::isNotBlank)?.let(::File)
        ?: File(System.getProperty("user.home"), ".local/share")
    return File(base, "AniLife")
}

private fun screenBounds(): List<Rectangle> =
    GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.map {
        usableScreenBounds(it.defaultConfiguration)
    }

private fun usableScreenBounds(configuration: java.awt.GraphicsConfiguration): Rectangle {
    val bounds = configuration.bounds
    val insets = Toolkit.getDefaultToolkit().getScreenInsets(configuration)
    return Rectangle(
        bounds.x + insets.left,
        bounds.y + insets.top,
        bounds.width - insets.left - insets.right,
        bounds.height - insets.top - insets.bottom,
    )
}

internal fun fitWindowBoundsToWorkArea(bounds: Rectangle, workArea: Rectangle): Rectangle {
    val width = bounds.width.coerceAtMost(workArea.width)
    val height = bounds.height.coerceAtMost(workArea.height)
    return Rectangle(
        bounds.x.coerceIn(workArea.x, workArea.x + workArea.width - width),
        bounds.y.coerceIn(workArea.y, workArea.y + workArea.height - height),
        width,
        height,
    )
}

 
private fun initialWindowSize(): DpSize {
    val configuration = GraphicsEnvironment.getLocalGraphicsEnvironment()
        .defaultScreenDevice
        .defaultConfiguration
    val density = configuration.defaultTransform.scaleX.takeIf { it > 0.0 } ?: 1.0
    val screen = Toolkit.getDefaultToolkit().screenSize
    val workArea = usableScreenBounds(configuration)
    val availableWidth = (workArea.width / density).coerceAtLeast(1.0)
    val availableHeight = (workArea.height / density).coerceAtLeast(1.0)
    val width = ((screen.width / density - 48.0).coerceIn(800.0, 1280.0)).coerceAtMost(availableWidth)
    val height = ((screen.height / density - 96.0).coerceIn(480.0, 760.0)).coerceAtMost(availableHeight)
    return DpSize(width.dp, height.dp)
}

private fun minimumWindowSize(): Dimension {
    val configuration = GraphicsEnvironment.getLocalGraphicsEnvironment()
        .defaultScreenDevice
        .defaultConfiguration
    val workArea = usableScreenBounds(configuration)
    return Dimension(
        800.coerceAtMost(workArea.width).coerceAtLeast(1),
        480.coerceAtMost(workArea.height).coerceAtLeast(1),
    )
}

 
internal enum class CloseAction { HideToTray, Quit }

internal fun closeActionFor(settings: AppSettings, traySupported: Boolean, quitting: Boolean): CloseAction =
    if (settings.minimizeToTray && traySupported && !quitting) CloseAction.HideToTray else CloseAction.Quit

private fun hideToTray() {
    EventQueue.invokeLater { mainWindow?.window?.isVisible = false }
}

private fun restoreMainWindow() {
    EventQueue.invokeLater {
        val handle = mainWindow ?: return@invokeLater
        handle.playerWindow.pipMode.value = false
        val window = handle.window
        if (window is javax.swing.JFrame && window.state == javax.swing.JFrame.ICONIFIED) {
            window.state = javax.swing.JFrame.NORMAL
        }
        window.isVisible = true
        window.toFront()
        window.requestFocus()
    }
}

internal fun trayIcon(): Painter =
    AniLifeIcon.load(32)?.let(::BitmapPainter) ?: ColorPainter(androidx.compose.ui.graphics.Color(0xFF87D66A))

private fun loadWindowIcon(): BitmapPainter? = AniLifeIcon.load(64)?.let(::BitmapPainter)

 
private fun awtColor(color: androidx.compose.ui.graphics.Color) =
    Color(color.red, color.green, color.blue)

private fun showStartupSplash(): java.awt.Window? {
    if (GraphicsEnvironment.isHeadless()) return null
    return runCatching {
        var created: java.awt.Window? = null
        EventQueue.invokeAndWait {
            val window = javax.swing.JWindow()
            val panel = javax.swing.JPanel(java.awt.BorderLayout())
            panel.background = Color(0x0A0F0A)
            val label = javax.swing.JLabel("AniLife", javax.swing.SwingConstants.CENTER)
            label.foreground = Color(0x87D66A)
            label.font = label.font.deriveFont(java.awt.Font.BOLD, 28f)
            panel.add(label, java.awt.BorderLayout.CENTER)
            window.contentPane = panel
            window.setSize(360, 180)
            window.setLocationRelativeTo(null)
            window.isAlwaysOnTop = true
            window.isVisible = true
            created = window
        }
        created
    }.getOrNull()
}

private fun applyDarkTitleBar(window: java.awt.Window) {
    val dwm = dwmApi ?: return
    runCatching {
        val hwnd = Native.getWindowPointer(window)
        val enabled = Memory(4).apply { setInt(0, 1) }
        if (dwm.DwmSetWindowAttribute(hwnd, 20, enabled, 4) != 0) {
            dwm.DwmSetWindowAttribute(hwnd, 19, enabled, 4)
        }
    }
}

private val dwmApi: DwmApi? by lazy {
    if (!System.getProperty("os.name").orEmpty().lowercase().contains("windows")) return@lazy null
    runCatching { Native.load("dwmapi", DwmApi::class.java) }.getOrNull()
}

interface DwmApi : Library {
    fun DwmSetWindowAttribute(hwnd: Pointer, attribute: Int, value: Pointer, size: Int): Int
}

private interface WindowsWindowApi : Library {
    fun GetWindowLongPtrW(hwnd: Pointer, index: Int): Long
    fun SetWindowLongPtrW(hwnd: Pointer, index: Int, value: Long): Long
    fun SetWindowPos(hwnd: Pointer, insertAfter: Pointer?, x: Int, y: Int, width: Int, height: Int, flags: Int): Int
    fun ShowWindow(hwnd: Pointer, command: Int): Int

    companion object {
        val INSTANCE: WindowsWindowApi = Native.load("user32", WindowsWindowApi::class.java)
    }
}

private const val GWL_STYLE = -16
private const val WS_POPUP = 0x80000000L
private const val WS_OVERLAPPEDWINDOW = 0x00CF0000L
private const val SWP_NOOWNERZORDER = 0x0200
private const val SWP_FRAMECHANGED = 0x0020
private const val SWP_NOZORDER = 0x0004
private const val SWP_NOMOVE = 0x0002
private const val SWP_NOSIZE = 0x0001
private const val SW_RESTORE = 9
private const val SW_MAXIMIZE = 3

