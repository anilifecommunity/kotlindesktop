package me.enivzoy.anilife.app.readers.light

import androidx.compose.runtime.Composable
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.data.DesktopReader
import me.enivzoy.anilife.app.readers.text.NovelReader

internal class Plugin : DesktopReader {
    @Composable
    override fun Content(settings: AppSettings, update: ((AppSettings) -> AppSettings) -> Unit, back: () -> Unit) {
        NovelReader(settings.copy(expLightNovels = true, expWebNovels = false), back)
    }
}
