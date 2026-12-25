package me.enivzoy.anilife.app

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.enivzoy.anilife.app.data.AniListRepository
import me.enivzoy.anilife.app.data.AnimeVideoProviders
import me.enivzoy.anilife.app.data.AppSettingsStore
import me.enivzoy.anilife.app.data.CaveContinueStoreInstance
import me.enivzoy.anilife.app.data.ContinueStoreInstance
import me.enivzoy.anilife.app.data.LocalDownloadsStore
import me.enivzoy.anilife.app.data.LocalLibraryStore
import me.enivzoy.anilife.app.data.NoticeStoreInstance
import me.enivzoy.anilife.app.data.SeriesAudioPreferenceStoreInstance
import me.enivzoy.anilife.app.ui.ErrorPanel
import me.enivzoy.anilife.app.ui.LoadState
import me.enivzoy.anilife.app.ui.loadState

// Constructors read and sometimes reconcile files. Publish a single ready set so a screen
// cannot write an empty initial value over an index that is still loading.
internal class StartupStores(settings: AppSettingsStore, providers: AnimeVideoProviders) {
    val repository = AniListRepository(
        titleLanguage = settings.settings.value.titleLanguage,
        videoProviders = providers,
    )
    val caveLibrary = LocalLibraryStore.cave()
    val caveDownloads = LocalDownloadsStore.cave()
    val history = ContinueStoreInstance
    val caveHistory = CaveContinueStoreInstance
    val audioPreferences = SeriesAudioPreferenceStoreInstance
    val notices = NoticeStoreInstance
}

@Composable
internal fun rememberStartupStores(settings: AppSettingsStore, providers: AnimeVideoProviders): StartupStores? {
    var attempt by remember { mutableIntStateOf(0) }
    var state by remember(settings, providers, attempt) { mutableStateOf<LoadState<StartupStores>>(LoadState.Loading) }
    LaunchedEffect(settings, providers, attempt) {
        state = loadState { withContext(Dispatchers.IO) { StartupStores(settings, providers) } }
    }
    when (val result = state) {
        is LoadState.Ready -> return result.value
        is LoadState.Failed -> ErrorPanel(result.message, onRetry = { attempt++ })
        LoadState.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
    }
    return null
}
