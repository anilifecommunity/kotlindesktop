package me.enivzoy.anilife.app.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.data.HomeSection
import me.enivzoy.anilife.app.data.allowRecentAnime
import me.enivzoy.anilife.app.data.recentAnimeStore
import me.enivzoy.anilife.app.ui.UiText
import me.enivzoy.anilife.app.ui.uiText
import me.enivzoy.anilife.core.model.AnimeCard

@Composable
internal fun RecordRecentAnime(card: AnimeCard, settings: AppSettings?, caveMode: Boolean) {
    if (settings == null || !settings.allowRecentAnime(caveMode)) return
    LaunchedEffect(card.id) { recentAnimeStore.record(card, settings, caveMode) }
}

@Composable
internal fun rememberRecentAnime(settings: AppSettings, caveMode: Boolean): List<AnimeCard> {
    if (!settings.allowRecentAnime(caveMode) || HomeSection.RECENTLY_VIEWED in settings.hiddenHomeSections) return emptyList()
    return produceState<List<AnimeCard>>(emptyList(), settings.titleLanguage) {
        value = recentAnimeStore.list(settings, caveMode)
    }.value
}

@Composable
internal fun RecentAnimeSettings(settings: AppSettings, onSettingsChange: ((AppSettings) -> AppSettings) -> Unit) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var cleared by remember { mutableStateOf<Boolean?>(null) }
    val paused = settings.caveIncognito || !settings.historySuggestions
    SettingsRow(uiText(UiText.RECENT_ANIME), uiText(if (paused) UiText.RECENT_ANIME_PAUSED else UiText.RECENT_ANIME_HELP)) {
        SettingsSwitch(settings.rememberRecentAnime) { enabled -> onSettingsChange { it.copy(rememberRecentAnime = enabled) } }
    }
    val message = when (cleared) {
        true -> UiText.RECENT_ANIME_CLEARED
        false -> UiText.RECENT_ANIME_ERROR
        null -> UiText.RECENT_ANIME_CLEAR_HELP
    }
    SettingsRow(uiText(UiText.RECENT_ANIME_CLEAR), uiText(message)) {
        SettingsButton(uiText(UiText.UPSCALE_CLEAR), enabled = !busy && cleared != true) {
            busy = true
            scope.launch {
                try {
                    cleared = recentAnimeStore.clear()
                } finally {
                    busy = false
                }
            }
        }
    }
}
