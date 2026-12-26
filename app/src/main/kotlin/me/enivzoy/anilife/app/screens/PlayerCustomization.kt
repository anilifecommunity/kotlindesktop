package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.ui.UiText
import me.enivzoy.anilife.app.ui.uiText

internal enum class PlayerButton(val id: String, val label: UiText, val optional: Boolean = true) {
    SKIP("skip", UiText.SETTING_SKIP),
    SOURCES("sources", UiText.PLAYER_SOURCES),
    EPISODES("episodes", UiText.PLAYER_EPISODES),
    AUDIO("audio", UiText.PLAYER_AUDIO),
    SUBTITLES("subtitles", UiText.SUBTITLES),
    SETTINGS("settings", UiText.SETTINGS, optional = false),
    FULLSCREEN("fullscreen", UiText.SHORTCUT_FULLSCREEN, optional = false),
}

// Keep new controls reachable even when the saved layout predates them.
internal fun playerButtons(order: String, hidden: String = ""): List<PlayerButton> {
    val known = PlayerButton.entries.associateBy { it.id }
    val ordered = order.split(',').mapNotNull { known[it.trim()] }
    val excluded = hidden.split(',').map { it.trim() }.toSet()
    return (ordered + PlayerButton.entries).distinct().filterNot { it.optional && it.id in excluded }
}

internal fun AppSettings.movePlayerButton(button: PlayerButton, delta: Int): AppSettings {
    val items = playerButtons(playerButtonOrder).toMutableList()
    val from = items.indexOf(button)
    val to = from + delta
    if (to !in items.indices) return this
    items.add(to, items.removeAt(from))
    return copy(playerButtonOrder = items.joinToString(",") { it.id })
}

internal fun AppSettings.showPlayerButton(button: PlayerButton, show: Boolean): AppSettings {
    if (!button.optional) return this
    val hidden = playerHiddenButtons.split(',').map { it.trim() }.filter { it.isNotBlank() }.toSet()
    return copy(playerHiddenButtons = (if (show) hidden - button.id else hidden + button.id).joinToString(","))
}

internal val AppSettings.cinemaEnabled: Boolean
    get() = ambientCinema && visualEffectsEnabled && !performanceMode

@Composable
internal fun PlayerCustomizationSettings(
    settings: AppSettings,
    anchor: (PlayerSection) -> Modifier = { Modifier },
    onSettingsChange: ((AppSettings) -> AppSettings) -> Unit,
) {
    SettingsSection(uiText(PlayerSection.Next.title), anchor(PlayerSection.Next)) {
        SettingsRow(
            uiText(UiText.SETTING_AUTOPLAY),
            uiText(UiText.SETTING_AUTOPLAY_HELP),
        ) {
            SettingsSwitch(settings.autoplayNextEpisode) { enabled -> onSettingsChange { it.copy(autoplayNextEpisode = enabled) } }
        }
        val countdown = settings.autoplayCountdownSeconds.coerceIn(1, 30)
        SettingsRow(uiText(UiText.PLAYER_COUNTDOWN)) {
            SettingsStepper(countdown, uiText(UiText.DL_SETTING_SECONDS, countdown), 1..30, 1) { seconds ->
                onSettingsChange { it.copy(autoplayCountdownSeconds = seconds) }
            }
        }
        SettingsRow(uiText(UiText.PLAYER_FILLER), uiText(UiText.PLAYER_FILLER_HELP)) {
            SettingsSwitch(settings.autoSkipFiller) { enabled -> onSettingsChange { it.copy(autoSkipFiller = enabled) } }
        }
    }
    SettingsSection(uiText(PlayerSection.Streaming.title), anchor(PlayerSection.Streaming)) {
        SettingsRow(
            uiText(UiText.SETTING_VOLUME),
            uiText(UiText.SETTING_VOLUME_HELP),
        ) {
            SettingsSliderRow(
                value = settings.volume.toFloat(),
                valueRange = 0f..100f,
                valueLabel = "${settings.volume}%",
                onChange = { value -> onSettingsChange { it.copy(volume = value.toInt()) } },
            )
        }
        SettingsRow(uiText(UiText.PLAYER_AUTO_QUALITY), uiText(UiText.PLAYER_AUTO_QUALITY_HELP)) {
            SettingsSwitch(settings.autoQualityOnSlowConnections) { enabled ->
                onSettingsChange { it.copy(autoQualityOnSlowConnections = enabled) }
            }
        }
        SettingsRow(uiText(UiText.PLAYER_NORMALIZE)) {
            SettingsSwitch(settings.normalizeVolume) { enabled -> onSettingsChange { it.copy(normalizeVolume = enabled) } }
        }
        SettingsRow(uiText(UiText.PLAYER_SERIES), uiText(UiText.PLAYER_SERIES_HELP)) {
            SettingsSwitch(settings.rememberSeriesPlayback) { enabled ->
                onSettingsChange { it.copy(rememberSeriesPlayback = enabled) }
            }
        }
    }
    SettingsSection(uiText(PlayerSection.Controls.title), anchor(PlayerSection.Controls)) {
        SettingsRow(
            uiText(UiText.SETTING_PAUSE_DETAILS),
            uiText(UiText.SETTING_PAUSE_DETAILS_HELP),
        ) {
            SettingsSwitch(settings.pauseDetails) { enabled -> onSettingsChange { it.copy(pauseDetails = enabled) } }
        }
        PlayerLayoutSettings(settings, onSettingsChange)
    }
}

@Composable
private fun PlayerLayoutSettings(settings: AppSettings, onSettingsChange: ((AppSettings) -> AppSettings) -> Unit) {
    SettingsNote(uiText(UiText.PLAYER_GESTURES))
    val ambientLabel = uiText(UiText.PLAYER_AMBIENT)
    SettingsRow(ambientLabel, uiText(UiText.PLAYER_AMBIENT_HELP)) {
        SettingsSwitch(settings.ambientCinema, modifier = Modifier.semantics { contentDescription = ambientLabel }) { enabled ->
            onSettingsChange { it.copy(ambientCinema = enabled) }
        }
    }
    SettingsRow(uiText(UiText.PLAYER_TIMEOUT), uiText(UiText.PLAYER_TIMEOUT_HELP)) {
        val timeout = settings.playerControlsTimeoutSeconds.coerceIn(1, 10)
        SettingsStepper(timeout, uiText(UiText.DL_SETTING_SECONDS, timeout), 1..10, 1) { seconds ->
            onSettingsChange { it.copy(playerControlsTimeoutSeconds = seconds) }
        }
    }
    var editing by remember { mutableStateOf(false) }
    SettingsRow(uiText(UiText.PLAYER_BUTTONS), uiText(UiText.PLAYER_BUTTONS_HELP)) {
        SettingsButton(uiText(if (editing) UiText.DONE else UiText.PLAYER_EDIT)) { editing = !editing }
    }
    if (!editing) return
    val order = playerButtons(settings.playerButtonOrder)
    val active = playerButtons(settings.playerButtonOrder, settings.playerHiddenButtons)
    order.forEachIndexed { index, button ->
        key(button) {
            val label = uiText(button.label)
            SettingsRow(label) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = { onSettingsChange { it.movePlayerButton(button, -1) } },
                        enabled = index > 0,
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(Icons.Rounded.KeyboardArrowUp, uiText(UiText.MOVE_UP, label))
                    }
                    IconButton(
                        onClick = { onSettingsChange { it.movePlayerButton(button, 1) } },
                        enabled = index < order.lastIndex,
                        modifier = Modifier.size(36.dp),
                    ) {
                        Icon(Icons.Rounded.KeyboardArrowDown, uiText(UiText.MOVE_DOWN, label))
                    }
                    SettingsSwitch(
                        checked = button in active,
                        enabled = button.optional,
                        modifier = Modifier.padding(start = 12.dp).semantics { contentDescription = label },
                    ) { show -> onSettingsChange { it.showPlayerButton(button, show) } }
                }
            }
        }
    }
    SettingsButton(uiText(UiText.RESET)) {
        onSettingsChange { it.copy(playerButtonOrder = "", playerHiddenButtons = "") }
    }
}
