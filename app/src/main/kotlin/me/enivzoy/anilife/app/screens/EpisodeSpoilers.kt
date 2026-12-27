package me.enivzoy.anilife.app.screens

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.unit.dp
import me.enivzoy.anilife.app.ui.GlassIconButton
import me.enivzoy.anilife.app.ui.LocalSpoilerProtection
import me.enivzoy.anilife.app.ui.UiText
import me.enivzoy.anilife.app.ui.uiText

/** Revealing one list never changes the saved preference or another list. */
internal class EpisodeSpoilers(private val enabled: Boolean) {
    private var revealed by mutableStateOf(false)
    val hidden get() = enabled && !revealed

    @Composable
    fun Toggle() {
        if (!enabled) return
        GlassIconButton(
            icon = if (hidden) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
            contentDescription = uiText(if (hidden) UiText.SHOW_SPOILERS else UiText.HIDE_SPOILERS),
            size = 34.dp,
            alwaysGlass = true,
            onClick = { revealed = !revealed },
        )
    }
}

@Composable
internal fun rememberEpisodeSpoilers(key: Any? = Unit): EpisodeSpoilers {
    val enabled = LocalSpoilerProtection.current
    return remember(enabled, key) { EpisodeSpoilers(enabled) }
}

internal fun Modifier.episodeArtwork(hidden: Boolean): Modifier = if (hidden) blur(18.dp) else this
