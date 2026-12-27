package me.enivzoy.anilife.app

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import me.enivzoy.anilife.app.data.AniListRepository
import me.enivzoy.anilife.app.data.AnimeVideoProviders
import me.enivzoy.anilife.app.data.AppSettingsStore
import me.enivzoy.anilife.app.data.CaveContinueStoreInstance
import me.enivzoy.anilife.app.data.ContinueStoreInstance
import me.enivzoy.anilife.app.data.DependencyManager
import me.enivzoy.anilife.app.data.LocalDownloadsStore
import me.enivzoy.anilife.app.data.LocalLibraryStore
import me.enivzoy.anilife.app.data.NoticeStoreInstance
import me.enivzoy.anilife.app.data.SeriesAudioPreferenceStoreInstance
import me.enivzoy.anilife.app.data.YtDlp
import me.enivzoy.anilife.app.ui.LoadState
import me.enivzoy.anilife.app.ui.loadState

// Constructors read and sometimes reconcile files. Publish a single ready set so a screen
// cannot write an empty initial value over an index that is still loading.
internal class StartupStores(settings: AppSettingsStore) {
    val providers = createVideoProviders(settings)
    val repository = AniListRepository(
        titleLanguage = settings.settings.value.titleLanguage,
        videoProviders = providers,
    )
    val caveLibrary = LocalLibraryStore.cave()
    val caveDownloads = LocalDownloadsStore.cave()
    val history = ContinueStoreInstance
    val caveHistory = CaveContinueStoreInstance
    val audioPreferences = SeriesAudioPreferenceStoreInstance
    val performance = me.enivzoy.anilife.app.data.SeriesProviderPerformanceStoreInstance
    val notices = NoticeStoreInstance
    val updater = me.enivzoy.anilife.app.data.Updater()
}

private fun createVideoProviders(settingsStore: AppSettingsStore) =
    AnimeVideoProviders(
        providerPriority = {
            val current = settingsStore.settings.value
            me.enivzoy.anilife.app.data.orderedServerPreferences(current.serverPriority, current.serverPriorityMode)
                .filter { it.enabled }.map { it.provider }.distinct()
        },
        serverPreferences = { settingsStore.settings.value.serverPriority },
        maxSources = 4,
        maxLookupMillis = 30_000L,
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

internal sealed interface StartupTarget {
    data object Setup : StartupTarget
    data object Showcase : StartupTarget
    class Home(val stores: StartupStores) : StartupTarget
}

// Begin before Compose creates the window. Keep setup and store reads on the same worker
// so they don't wait for a frame or block the UI thread between stages.
internal class DesktopStartup(
    private val scope: CoroutineScope,
    private val settings: AppSettingsStore,
    private val dependencies: DependencyManager,
    private val skipSetup: Boolean,
    private val showcase: Boolean,
) {
    private val progress = MutableStateFlow<LoadState<StartupTarget>>(LoadState.Loading)
    val state = progress.asStateFlow()

    init {
        load()
    }

    fun retry() {
        val current = state.value
        if (current !is LoadState.Loading && progress.compareAndSet(current, LoadState.Loading)) load()
    }

    private fun load() {
        scope.launch {
            progress.value = loadState {
                dependencies.configurePaths()
                if (!dependencies.isSetupComplete() && !skipSetup) return@loadState StartupTarget.Setup
                if (showcase) return@loadState StartupTarget.Showcase
                if (!skipSetup) scope.launch(Dispatchers.IO) { YtDlp.prepareLinuxRuntime() }
                val stores = StartupStores(settings)
                stores.repository.setContentFilter(disco = false, strict = settings.settings.value.strictFilter)
                stores.repository.loadCachedHome()
                StartupTarget.Home(stores)
            }
        }
    }
}
