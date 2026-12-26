package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.data.BackgroundMode
import me.enivzoy.anilife.app.ui.AniLifeColors
import me.enivzoy.anilife.app.ui.LoadState
import me.enivzoy.anilife.app.ui.LocalWallpaper
import me.enivzoy.anilife.app.ui.UiText
import me.enivzoy.anilife.app.ui.uiText
import java.io.File
import javax.swing.JFileChooser
import javax.swing.filechooser.FileNameExtensionFilter
import kotlin.math.roundToInt

@Composable
internal fun WallpaperSettings(settings: AppSettings, update: ((AppSettings) -> AppSettings) -> Unit) {
    when (settings.backgroundMode) {
        BackgroundMode.SOLID -> return
        BackgroundMode.AURORA, BackgroundMode.STILL -> {
            SettingsRow(uiText(UiText.ARTWORK_COLORS), uiText(UiText.ARTWORK_COLORS_HELP)) {
                SettingsSwitch(settings.adaptiveArtwork) { enabled -> update { it.copy(adaptiveArtwork = enabled) } }
            }
        }
        BackgroundMode.IMAGE -> {
            val title = uiText(UiText.WALLPAPER_CHOOSE)
            val path = settings.wallpaperPath
            val session = LocalWallpaper.current
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Column(Modifier.weight(1f)) {
                    Text(File(path).name.ifBlank { uiText(UiText.WALLPAPER_EMPTY) }, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        color = AniLifeColors.Foreground, fontSize = 14.sp)
                    when {
                        path.isBlank() -> SettingsNote(uiText(UiText.WALLPAPER_HELP))
                        session?.photo is LoadState.Failed -> Text(uiText(UiText.WALLPAPER_ERROR), color = AniLifeColors.Destructive, fontSize = 12.sp)
                        session?.photo is LoadState.Loading -> SettingsNote(uiText(UiText.WALLPAPER_LOADING))
                        else -> SettingsNote(uiText(UiText.WALLPAPER_HELP))
                    }
                }
                if (path.isNotBlank()) {
                    if (session != null && session.photo is LoadState.Failed) {
                        SettingsButton(uiText(UiText.UPSCALE_RETRY)) { session.revision++ }
                    }
                    SettingsButton(uiText(UiText.DL_SETTING_REMOVE)) {
                        update { it.copy(wallpaperPath = "", backgroundMode = BackgroundMode.AURORA) }
                    }
                }
                SettingsButton(title) {
                    val chooser = JFileChooser().apply {
                        dialogTitle = title
                        fileFilter = FileNameExtensionFilter("PNG, JPEG", "png", "jpeg", "jpg")
                        isAcceptAllFileFilterUsed = false
                    }
                    if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) {
                        val selected = chooser.selectedFile.absolutePath
                        if (selected == path && session != null) session.revision++
                        else update { it.copy(wallpaperPath = selected) }
                    }
                }
            }
            SettingsRow(uiText(UiText.WALLPAPER_BLUR)) {
                SettingsSliderRow(settings.wallpaperBlur, 0f..32f, "${settings.wallpaperBlur.roundToInt()}") { radius ->
                    update { it.copy(wallpaperBlur = radius) }
                }
            }
            SettingsRow(uiText(UiText.WALLPAPER_DIM)) {
                SettingsSliderRow(settings.wallpaperDim, 0f..1f, "${(settings.wallpaperDim * 100).roundToInt()}%") { amount ->
                    update { it.copy(wallpaperDim = amount) }
                }
            }
        }
    }
}
