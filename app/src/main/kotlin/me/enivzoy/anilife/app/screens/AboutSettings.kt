package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Forum
import androidx.compose.material.icons.rounded.Public
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.data.DefaultPlayerKeyBindings
import me.enivzoy.anilife.app.data.PlayerAction
import me.enivzoy.anilife.app.ui.*

@Composable
internal fun AboutSettings(currentVersion: String, settings: AppSettings) {
    val handler = LocalUriHandler.current
    var linkError by remember { mutableStateOf(false) }
    fun open(uri: String) {
        linkError = try {
            handler.openUri(uri)
            false
        } catch (_: Exception) {
            true
        }
    }

    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val wide = maxWidth >= 760.dp
        val linksFit = maxWidth >= 650.dp
        val compact = maxWidth < 540.dp
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            val shape = RoundedCornerShape(20.dp)
            Row(
                Modifier.fillMaxWidth().clip(shape)
                    .then(if (compact) Modifier.background(AniLifeColors.Card)
                        else Modifier.moonlitBackdrop(AniLifeColors.Card, AniLifeColors.Primary))
                    .border(1.dp, AniLifeColors.Border, shape)
                    .padding(if (compact) 16.dp else 26.dp),
                horizontalArrangement = Arrangement.spacedBy(if (compact) 12.dp else 22.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val iconShape = RoundedCornerShape(if (compact) 16.dp else 24.dp)
                Image(
                    SettingsArtwork.logo, null,
                    Modifier.size(if (compact) 66.dp else 100.dp).clip(iconShape)
                        .border(1.dp, AniLifeColors.Border, iconShape),
                )
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    Text("AniLife", style = MaterialTheme.typography.displaySmall, color = AniLifeColors.Foreground)
                    Text(uiText(UiText.ABOUT_VERSION, currentVersion),
                        Modifier.background(AniLifeColors.Primary.copy(alpha = .12f), CircleShape)
                            .padding(horizontal = 11.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium, color = AniLifeColors.Primary)
                    Text(uiText(UiText.ABOUT_DESCRIPTION),
                        Modifier.fillMaxWidth(if (compact) 1f else .57f),
                        style = MaterialTheme.typography.bodyMedium, color = AniLifeColors.Foreground)
                }
            }
            AboutColumns(linksFit) { modifier ->
                LinkButton(modifier, Icons.Rounded.Public, uiText(UiText.ABOUT_WEBSITE), "anilife.cc") {
                    open("https://anilife.cc")
                }
                LinkButton(modifier, Icons.Rounded.Forum, uiText(UiText.ABOUT_DISCORD), uiText(UiText.ABOUT_COMMUNITY)) {
                    open("https://discord.gg/C3EUYzdfZZ")
                }
                LinkButton(modifier, Icons.Rounded.Star, "GitHub", uiText(UiText.ABOUT_STAR)) {
                    open("https://github.com/anilifecommunity/kotlindesktop")
                }
            }
            if (linkError) Text(uiText(UiText.ABOUT_LINK_ERROR), color = AniLifeColors.Destructive)

            Column(Modifier.padding(top = 10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(uiText(UiText.ABOUT_SHORTCUT_HEADING), style = MaterialTheme.typography.headlineSmall,
                    color = AniLifeColors.Foreground)
                Text(uiText(UiText.ABOUT_SHORTCUT_HELP), style = MaterialTheme.typography.bodyMedium,
                    color = AniLifeColors.MutedForeground)
            }
            AboutColumns(wide) { modifier ->
                shortcutGroups.forEach { (title, actions) ->
                    ShortcutGroup(modifier, title, actions, settings)
                }
            }
            Row(Modifier.align(Alignment.CenterHorizontally).padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                Icon(Icons.Rounded.Favorite, null, Modifier.size(14.dp), tint = AniLifeColors.Primary)
                Text(uiText(UiText.ABOUT_LOVE), color = AniLifeColors.MutedForeground,
                    style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun AboutColumns(wide: Boolean, content: @Composable (Modifier) -> Unit) {
    if (wide) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            content(Modifier.weight(1f).fillMaxHeight())
        }
    } else {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { content(Modifier.fillMaxWidth()) }
    }
}

@Composable
private fun LinkButton(modifier: Modifier, icon: ImageVector, title: String, subtitle: String, onClick: () -> Unit) {
    GlassButton(onClick, modifier, shape = RoundedCornerShape(15.dp), containerColor = AniLifeColors.Card) {
        Icon(icon, null, Modifier.size(23.dp), tint = AniLifeColors.Primary)
        Column(Modifier.weight(1f).padding(start = 4.dp, top = 4.dp, bottom = 4.dp)) {
            Text(title, style = MaterialTheme.typography.labelLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = AniLifeColors.MutedForeground)
        }
        Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(16.dp), tint = AniLifeColors.MutedForeground)
    }
}

private val shortcutGroups = PlayerAction.entries.groupBy {
    when (it) {
        PlayerAction.PLAY_PAUSE, PlayerAction.FULLSCREEN, PlayerAction.TOGGLE_PIP,
        PlayerAction.SPEED_UP, PlayerAction.SPEED_DOWN, PlayerAction.TAKE_SCREENSHOT -> UiText.ABOUT_PLAYBACK
        PlayerAction.SEEK_FORWARD_5, PlayerAction.SEEK_BACKWARD_5, PlayerAction.SEEK_FORWARD_10,
        PlayerAction.SEEK_BACKWARD_10, PlayerAction.FRAME_STEP_FORWARD, PlayerAction.FRAME_STEP_BACKWARD -> UiText.ABOUT_NAVIGATION
        PlayerAction.VOLUME_UP, PlayerAction.VOLUME_DOWN, PlayerAction.MUTE,
        PlayerAction.SUBTITLE_DELAY_LATER, PlayerAction.SUBTITLE_DELAY_EARLIER -> UiText.ABOUT_AUDIO
    }
}

@Composable
private fun ShortcutGroup(modifier: Modifier, title: UiText, actions: List<PlayerAction>, settings: AppSettings) {
    val shape = RoundedCornerShape(16.dp)
    val cap = RoundedCornerShape(7.dp)
    Column(modifier.background(AniLifeColors.Card.copy(alpha = .65f), shape)
        .border(1.dp, AniLifeColors.Border, shape).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(uiText(title), color = AniLifeColors.Primary, style = MaterialTheme.typography.titleMedium)
        Box(Modifier.fillMaxWidth().height(1.dp).background(AniLifeColors.Border))
        actions.forEach { action ->
            val key = settings.keyBindings[action] ?: DefaultPlayerKeyBindings.getValue(action)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(uiText(playerActionText(action)), Modifier.weight(1f),
                    color = AniLifeColors.Foreground, fontSize = 13.sp, lineHeight = 18.sp)
                Box(Modifier.widthIn(min = 32.dp, max = 100.dp).background(AniLifeColors.Muted, cap)
                    .border(1.dp, AniLifeColors.Border, cap).padding(horizontal = 9.dp, vertical = 5.dp),
                    contentAlignment = Alignment.Center) {
                    Text(playerKeyText(key, LocalUiLanguage.current), color = AniLifeColors.Foreground,
                        style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
}
