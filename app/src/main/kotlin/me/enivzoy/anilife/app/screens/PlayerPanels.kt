package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Subtitles
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.enivzoy.anilife.app.data.AnimeEpisode
import me.enivzoy.anilife.app.data.AnimeSubtitleSource
import me.enivzoy.anilife.app.data.AnimeVideoSource
import me.enivzoy.anilife.app.data.AudioLanguages
import me.enivzoy.anilife.app.player.PlayerAudioChoice
import me.enivzoy.anilife.app.player.PlayerSubtitleTrack
import me.enivzoy.anilife.app.player.detectedLanguage
import me.enivzoy.anilife.app.ui.AniLifeColors
import me.enivzoy.anilife.app.ui.PageScrollbar
import me.enivzoy.anilife.app.ui.RemoteImage
import me.enivzoy.anilife.app.ui.UiText
import me.enivzoy.anilife.app.ui.uiText
import me.enivzoy.anilife.app.ui.scroll.rememberScrollController

@Composable
internal fun PlayerPanelLayer(
    panel: String?,
    onDismiss: () -> Unit,
    sources: List<AnimeVideoSource>,
    selectedSourceUrl: String?,
    canFindMore: Boolean,
    searchingServers: Boolean,
    serverSearchStatus: String?,
    onFindMore: () -> Unit,
    onCancelFindMore: () -> Unit,
    subtitles: List<PlayerSubtitleTrack>,
    subtitleSources: List<AnimeSubtitleSource>,
    audioChoices: List<PlayerAudioChoice>,
    audioResolving: Boolean,
    audioError: String?,
    episodes: List<AnimeEpisode>,
    currentEpisode: Double?,
    posterUrl: String?,
    volume: Float,
    onVolumeChange: (Float) -> Unit,
    speed: Float,
    onSpeedChange: (Float) -> Unit,
    screenSize: String,
    onScreenSizeChange: (String) -> Unit,
    resolution: String,
    onResolutionChange: (String) -> Unit,
    autoplayNext: Boolean,
    onAutoplayNextChange: (Boolean) -> Unit,
    onAudioChoice: (PlayerAudioChoice) -> Unit,
    onSourceSelect: (AnimeVideoSource) -> Unit,
    onEpisodeSelect: (Double) -> Unit,
    onSubtitleSelect: (Int?, AnimeSubtitleSource?) -> Unit,
    controlLayout: String = "classic",
    onControlLayoutChange: (String) -> Unit = {},
    subtitleDelay: Double = 0.0,
    onSubtitleDelay: (Double) -> Unit = {},
    sleepRemaining: Int = 0,
    onSleepTimer: (Int) -> Unit = {},
    sleepEpisodes: Int = 0,
    onSleepEpisodes: (Int) -> Unit = {},
    showStats: Boolean = false,
    onToggleStats: () -> Unit = {},
) {
    if (panel == null) return
    val title = uiText(panelTitleKey(panel))
    val closeLabel = uiText(UiText.PLAYER_CLOSE_PANEL, title)
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.52f)).clickable(onClick = onDismiss)) {
        Column(
            Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(420.dp)
                .background(Color(0xFF101010), RoundedCornerShape(topStart = 18.dp, bottomStart = 18.dp))
                .border(1.dp, Color.White.copy(alpha = 0.08f), RoundedCornerShape(topStart = 18.dp, bottomStart = 18.dp))
                .clickable(enabled = false) { }
                .padding(horizontal = 18.dp, vertical = 16.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(uiText(UiText.PLAYER_NOW_PLAYING), color = AniLifeColors.MutedForeground, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.8.sp)
                    Text(title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Rounded.Close, contentDescription = closeLabel, tint = AniLifeColors.MutedForeground)
                }
            }
            Spacer(Modifier.height(12.dp))
            when (panel) {
                "sources" -> SourcesPanel(sources, selectedSourceUrl, subtitles, canFindMore, searchingServers, serverSearchStatus, onFindMore, onCancelFindMore, onSourceSelect)
                "audio" -> AudioPanel(audioChoices, audioResolving, audioError, onAudioChoice)
                "episodes" -> EpisodesPanel(episodes, currentEpisode, posterUrl, onEpisodeSelect)
                "subtitles" -> SubtitlesPanel(subtitles, subtitleSources, onSubtitleSelect, subtitleDelay, onSubtitleDelay)
                "settings" -> Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
                    SettingsPanel(volume, onVolumeChange, speed, onSpeedChange, screenSize, onScreenSizeChange,
                        resolution, onResolutionChange, autoplayNext, onAutoplayNextChange, controlLayout, onControlLayoutChange,
                        sleepRemaining, onSleepTimer, sleepEpisodes, onSleepEpisodes, showStats, onToggleStats)
                }
            }
        }
    }
}

@Composable
private fun ColumnScope.SourcesPanel(
    sources: List<AnimeVideoSource>,
    selectedUrl: String?,
    subtitles: List<PlayerSubtitleTrack>,
    canFindMore: Boolean,
    searching: Boolean,
    status: String?,
    onFindMore: () -> Unit,
    onCancel: () -> Unit,
    onSelect: (AnimeVideoSource) -> Unit,
) {
    if (canFindMore) {
        OutlinedButton(onClick = if (searching) onCancel else onFindMore) {
            Text(uiText(if (searching) UiText.PLAYER_CANCEL_SEARCH else UiText.PLAYER_FIND_SERVERS))
        }
        status?.let { Text(it, color = AniLifeColors.MutedForeground, fontSize = 12.sp, modifier = Modifier.padding(vertical = 6.dp)) }
    }
    if (sources.isEmpty()) {
        EmptyPanelMessage(uiText(UiText.PLAYER_NO_SERVERS))
        return
    }
    val grouped = sources.groupBy { it.audioKindLabel to it.resolvedLanguage }
    val sourceListState = rememberLazyListState()
    Box(Modifier.weight(1f)) {
        LazyColumn(Modifier.fillMaxSize(), state = sourceListState, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            grouped.forEach { (audio, langSources) ->
                val (kind, language) = audio
                item(key = "audio-$kind-$language") {
                    Text(
                        "$kind · $language".uppercase(),
                        color = AniLifeColors.MutedForeground,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        letterSpacing = 1.5.sp,
                        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp),
                    )
                }
                items(langSources, key = { "${it.provider}:${it.server}:${it.audio}:${it.url}" }) { source ->
                    val selected = source.url == selectedUrl
                    val available = source.subtitles.map(AnimeSubtitleSource::label).distinct().ifEmpty { if (selected) subtitles.map(PlayerSubtitleTrack::label).distinct() else emptyList() }
                    val playing = uiText(UiText.PLAYER_PLAYING_SOURCE)
                    val subtitleDescription = if (available.isEmpty()) uiText(UiText.PLAYER_SUB_UNKNOWN) else uiText(UiText.PLAYER_SUB_LIST, available.joinToString(", "))
                    PanelChoice(
                        title = listOf(source.provider, source.server).filter(String::isNotBlank).joinToString(" · "),
                        subtitle = buildString {
                            if (selected) append("$playing · ")
                            append(subtitleDescription)
                            source.quality?.let { append(" · $it") }
                        },
                        badges = listOf(
                            PanelBadge(
                                source.audioKindLabel.uppercase(),
                                if (source.audioKindLabel.contains("Dub", true)) Color(0xFFF5C451) else Color(0xFF7DD3A8),
                            ),
                            PanelBadge(source.resolvedLanguage, Color.White.copy(alpha = 0.72f)),
                        ),
                        selected = selected,
                        onClick = { onSelect(source) },
                    )
                }
            }
        }
        PageScrollbar(sourceListState, Modifier.align(Alignment.CenterEnd))
    }
}

@Composable
private fun ColumnScope.AudioPanel(
    choices: List<PlayerAudioChoice>,
    resolving: Boolean,
    error: String?,
    onSelect: (PlayerAudioChoice) -> Unit,
) {
    if (choices.isEmpty() && !resolving) {
        EmptyPanelMessage(uiText(UiText.PLAYER_NO_AUDIO))
        error?.let { Message(it) }
        return
    }
    val single = choices.size == 1
    val listState = rememberLazyListState()
    Box(Modifier.weight(1f)) {
        LazyColumn(Modifier.fillMaxSize(), state = listState, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(choices, key = { choice ->
                choice.embeddedTrackId?.let { "track-$it" }
                    ?: "source-${choice.source?.url ?: choice.language.key}-${choice.source?.audio ?: ""}-${choice.language.key}"
            }) { choice ->
                val detail = choice.detail ?: when {
                    single && !resolving -> uiText(UiText.PLAYER_SINGLE_AUDIO)
                    choice.embedded -> uiText(UiText.PLAYER_EMBEDDED_AUDIO)
                    else -> uiText(UiText.PLAYER_STREAM)
                }
                PanelChoice(
                    title = choice.label,
                    subtitle = if (choice.selected) "${uiText(UiText.PLAYER_PLAYING_SOURCE)} · $detail" else detail,
                    selected = choice.selected,
                    onClick = { onSelect(choice) },
                )
            }
            if (resolving) item(key = "audio-resolving") {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(Modifier.size(14.dp), color = AniLifeColors.MutedForeground, strokeWidth = 2.dp)
                    Text(uiText(UiText.PLAYER_CHECK_AUDIO), color = AniLifeColors.MutedForeground, fontSize = 12.sp)
                }
            }
            if (choices.any { !it.language.known }) item(key = "audio-language-note") {
                Text(uiText(UiText.PLAYER_LANGUAGE_UNKNOWN), color = AniLifeColors.MutedForeground, fontSize = 12.sp,
                    modifier = Modifier.padding(vertical = 8.dp))
            }
            error?.let { message -> item(key = "audio-error") { Message(message) } }
        }
        PageScrollbar(listState, Modifier.align(Alignment.CenterEnd))
    }
}

@Composable
private fun ColumnScope.EpisodesPanel(
    episodes: List<AnimeEpisode>,
    current: Double?,
    posterUrl: String?,
    onSelect: (Double) -> Unit,
) {
    val spoilers = rememberEpisodeSpoilers(current)
    spoilers.Toggle()
    val listState = rememberLazyListState()
    val controller = rememberScrollController()
    LaunchedEffect(episodes, current) {
        val index = episodes.indexOfFirst { it.number == current }
        if (index >= 0) controller.scrollToItem(listState, index)
    }
    if (episodes.isEmpty()) EmptyPanelMessage(uiText(UiText.PLAYER_NO_EPISODES))
    else Box(Modifier.weight(1f)) {
        LazyColumn(Modifier.fillMaxSize(), state = listState, verticalArrangement = Arrangement.spacedBy(7.dp)) {
            items(episodes, key = { it.number }) { episode ->
                val selected = episode.number == current
                val hidden = spoilers.hidden && (current == null || episode.number >= current)
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                        .background(if (selected) Color(0xFF303034) else Color(0xFF1A1A1A))
                        .border(if (selected) 1.dp else 0.dp, if (selected) Color.White.copy(alpha = 0.55f) else Color.Transparent, RoundedCornerShape(12.dp))
                        .clickable { onSelect(episode.number) }
                        .padding(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(formatEpisodeNumber(episode.number), Modifier.width(28.dp), color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Box(Modifier.size(width = 80.dp, height = 46.dp).clip(RoundedCornerShape(8.dp)).background(Color(0xFF2B2B2B))) {
                        RemoteImage(episode.thumbnail ?: posterUrl.orEmpty(), null, Modifier.fillMaxSize().episodeArtwork(hidden), placeholderColor = Color(0xFF2B2B2B))
                        if (selected) Icon(Icons.Rounded.Check, null, Modifier.align(Alignment.Center), tint = Color.White)
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(episode.title?.takeUnless { hidden || it.isBlank() } ?: uiText(UiText.PLAYER_EPISODE, formatEpisodeNumber(episode.number)), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (selected) Text(uiText(UiText.PLAYER_PLAYING), color = AniLifeColors.MutedForeground, fontSize = 11.sp)
                    }
                }
            }
        }
        PageScrollbar(listState, Modifier.align(Alignment.CenterEnd))
    }
}

@Composable
private fun ColumnScope.SubtitlesPanel(
    tracks: List<PlayerSubtitleTrack>,
    serverSubtitles: List<AnimeSubtitleSource>,
    onSelect: (Int?, AnimeSubtitleSource?) -> Unit,
    delaySeconds: Double,
    onDelay: (Double) -> Unit,
) {
    PanelSection(uiText(UiText.PLAYER_DELAY), String.format(java.util.Locale.ROOT, "%+.1f s", delaySeconds))
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(-0.5, -0.1, 0.0, 0.1, 0.5).forEach { delta ->
            val label = if (delta == 0.0) uiText(UiText.RESET) else String.format(java.util.Locale.ROOT, "%+.1f", delta)
            Box(
                Modifier.weight(1f).clip(CircleShape).background(Color.White.copy(alpha = 0.09f))
                    .clickable { onDelay(if (delta == 0.0) 0.0 else delaySeconds + delta) }.height(32.dp),
                contentAlignment = Alignment.Center,
            ) { Text(label, color = Color.White, fontSize = 12.sp) }
        }
    }
    Text(uiText(UiText.SUBTITLES).uppercase(), color = AniLifeColors.MutedForeground, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
    Spacer(Modifier.height(8.dp))
    val subtitleListState = rememberLazyListState()
    Box(Modifier.weight(1f)) {
        LazyColumn(Modifier.fillMaxSize(), state = subtitleListState, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            item(key = "subtitles-off") {
                PanelChoice(uiText(UiText.PLAYER_OFF), uiText(UiText.PLAYER_SUBTITLES_OFF), selected = tracks.none(PlayerSubtitleTrack::selected), onClick = { onSelect(null, null) })
            }
            items(tracks, key = PlayerSubtitleTrack::id) { track ->
                val fromServer = serverSubtitles.any { it.label.equals(track.label, ignoreCase = true) }
                val origin = uiText(when {
                    fromServer -> UiText.PLAYER_SUB_SERVER
                    track.external -> UiText.PLAYER_SUB_EXTERNAL
                    else -> UiText.PLAYER_SUB_EMBEDDED
                })
                PanelChoice(
                    title = track.label,
                    subtitle = buildString {
                        append(origin)
                        track.language?.let { append(" · $it") }
                    },
                    selected = track.selected,
                    onClick = { onSelect(track.id, null) },
                )
            }
            val unlisted = serverSubtitles.filterNot { source -> tracks.any { it.external && it.externalFilename == source.url } }
            items(unlisted, key = { "provider:${it.url}" }) { source ->
                PanelChoice(
                    title = source.label,
                    subtitle = uiText(UiText.PLAYER_SUB_AVAILABLE, source.detectedLanguage ?: source.language),
                    selected = false,
                    onClick = { onSelect(null, source) },
                )
            }
            if (tracks.isEmpty() && serverSubtitles.isEmpty()) item {
                EmptyPanelMessage(uiText(UiText.PLAYER_NO_SUBTITLES))
            }
        }
        PageScrollbar(subtitleListState, Modifier.align(Alignment.CenterEnd))
    }
}

@Composable
private fun SettingsPanel(
    volume: Float,
    onVolumeChange: (Float) -> Unit,
    speed: Float,
    onSpeedChange: (Float) -> Unit,
    screenSize: String,
    onScreenSizeChange: (String) -> Unit,
    resolution: String,
    onResolutionChange: (String) -> Unit,
    autoplayNext: Boolean,
    onAutoplayNextChange: (Boolean) -> Unit,
    controlLayout: String,
    onControlLayoutChange: (String) -> Unit,
    sleepRemaining: Int,
    onSleepTimer: (Int) -> Unit,
    sleepEpisodes: Int,
    onSleepEpisodes: (Int) -> Unit,
    showStats: Boolean,
    onToggleStats: () -> Unit,
) {
    PanelSection(uiText(UiText.PLAYER_VOLUME), "${volume.toInt()}%")
    Slider(value = volume, onValueChange = onVolumeChange, valueRange = 0f..100f)
    Spacer(Modifier.height(12.dp))
    PanelSection(uiText(UiText.PLAYER_SPEED), "${speed}×")
    Slider(value = speed, onValueChange = onSpeedChange, valueRange = 0.25f..3f)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        listOf(0.75f, 1f, 1.25f, 1.5f, 2f).forEach { value ->
            Text("${value}×", Modifier.clip(CircleShape).clickable { onSpeedChange(value) }.padding(horizontal = 7.dp, vertical = 5.dp), color = if (speed == value) Color.White else AniLifeColors.MutedForeground, fontSize = 11.sp)
        }
    }
    Spacer(Modifier.height(20.dp))
    PanelSection(uiText(UiText.PLAYER_SLEEP), when {
        sleepEpisodes == 1 -> uiText(UiText.PLAYER_AFTER_CURRENT)
        sleepEpisodes > 1 -> uiText(UiText.PLAYER_AFTER_EPISODES, sleepEpisodes)
        sleepRemaining > 0 -> "${sleepRemaining}m"
        else -> uiText(UiText.PLAYER_OFF)
    })
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        listOf(0, 15, 30, 60, 90).forEach { minutes ->
            Box(
                Modifier.weight(1f).clip(CircleShape).background(Color.White.copy(alpha = 0.09f))
                    .clickable { onSleepTimer(minutes) }.height(32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(if (minutes == 0) uiText(UiText.PLAYER_OFF) else "${minutes}m", color = Color.White, fontSize = 12.sp)
            }
        }
    }
    Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (count in 1..3) {
            val label = if (count == 1) uiText(UiText.PLAYER_AFTER_CURRENT) else uiText(UiText.PLAYER_AFTER_EPISODES, count)
            Box(
                Modifier.weight(if (count == 1) 1.35f else 1f).clip(CircleShape)
                    .background(Color.White.copy(alpha = if (sleepEpisodes == count) 0.23f else 0.09f))
                    .selectable(sleepEpisodes == count, role = Role.RadioButton, onClick = { onSleepEpisodes(count) })
                    .padding(vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) { Text(label, color = Color.White, fontSize = 11.sp) }
        }
    }
    Spacer(Modifier.height(20.dp))
    PanelSection(uiText(UiText.PLAYER_LAYOUT))
    Row(Modifier.fillMaxWidth().selectableGroup().clip(CircleShape).background(Color(0xFF1A1A1A)).padding(4.dp)) {
        listOf("classic" to UiText.PLAYER_CLASSIC, "compact" to UiText.PLAYER_COMPACT, "bottom" to UiText.PLAYER_BOTTOM)
            .forEach { (layout, label) ->
                val selected = controlLayout == layout
                Box(
                    Modifier.weight(1f).clip(CircleShape).background(if (selected) Color(0xFF343434) else Color.Transparent)
                        .selectable(selected, role = Role.RadioButton, onClick = { onControlLayoutChange(layout) })
                        .padding(vertical = 9.dp),
                    contentAlignment = Alignment.Center,
                ) { Text(uiText(label), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
            }
    }
    Spacer(Modifier.height(20.dp))
    PanelSection(uiText(UiText.PLAYER_SCREEN_SIZE))
    Row(Modifier.fillMaxWidth().clip(CircleShape).background(Color(0xFF1A1A1A)).padding(4.dp)) {
        listOf("fit" to UiText.PLAYER_FIT, "crop" to UiText.PLAYER_CROP, "fill" to UiText.PLAYER_FILL).forEach { (value, label) ->
            Box(
                Modifier.weight(1f).clip(CircleShape).background(if (screenSize == value) Color(0xFF343434) else Color.Transparent)
                    .clickable { onScreenSizeChange(value) }.padding(vertical = 9.dp),
                contentAlignment = Alignment.Center,
            ) { Text(uiText(label), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold) }
        }
    }
    Spacer(Modifier.height(20.dp))
    PanelSection(uiText(UiText.PLAYER_RESOLUTION), if (resolution == "auto") uiText(UiText.PLAYER_AUTO) else resolution.replaceFirstChar { it.uppercase() })
    Row(Modifier.fillMaxWidth().clip(CircleShape).background(Color(0xFF1A1A1A)).padding(4.dp)) {
        listOf("auto" to "Auto", "1080p" to "1080p", "720p" to "720p", "480p" to "480p", "360p" to "360p").forEach { (value, label) ->
            Box(
                Modifier.weight(1f).clip(CircleShape).background(if (resolution == value) Color(0xFF343434) else Color.Transparent)
                    .clickable { onResolutionChange(value) }.padding(vertical = 8.dp),
                contentAlignment = Alignment.Center,
            ) { Text(if (value == "auto") uiText(UiText.PLAYER_AUTO) else label, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.SemiBold) }
        }
    }
    Spacer(Modifier.height(20.dp))
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFF1A1A1A)).padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(uiText(UiText.PLAYER_AUTOPLAY), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Text(uiText(UiText.PLAYER_AUTOPLAY_HELP), color = AniLifeColors.MutedForeground, fontSize = 10.sp)
        }
        Switch(checked = autoplayNext, onCheckedChange = onAutoplayNextChange)
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(uiText(UiText.PLAYER_STATS), Modifier.weight(1f).clickable(onClick = onToggleStats).padding(vertical = 10.dp), color = Color.White, fontSize = 13.sp)
        Switch(checked = showStats, onCheckedChange = { onToggleStats() })
    }
}

@Composable
private fun PanelSection(label: String, value: String? = null) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = AniLifeColors.MutedForeground, fontSize = 10.sp, fontWeight = FontWeight.Bold, letterSpacing = 1.5.sp)
        value?.let { Text(it, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold) }
    }
}

private data class PanelBadge(val text: String, val color: Color)

@Composable
private fun PanelChoice(
    title: String,
    subtitle: String,
    selected: Boolean,
    onClick: () -> Unit,
    badges: List<PanelBadge> = emptyList(),
) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
            .background(if (selected) Color(0xFF303034) else Color(0xFF191919))
            .clickable(onClick = onClick).padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (badges.isNotEmpty()) {
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    badges.forEach { badge ->
                        Text(
                            badge.text,
                            Modifier.clip(CircleShape).background(badge.color.copy(alpha = 0.14f))
                                .padding(horizontal = 6.dp, vertical = 1.dp),
                            color = badge.color,
                            fontSize = 9.sp,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                        )
                    }
                }
            }
            Text(subtitle, color = AniLifeColors.MutedForeground, fontSize = 10.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Spacer(Modifier.width(8.dp))
        Box(Modifier.size(18.dp).border(1.dp, if (selected) Color.White else Color.White.copy(alpha = 0.36f), CircleShape), contentAlignment = Alignment.Center) {
            if (selected) Box(Modifier.size(10.dp).clip(CircleShape).background(Color.White))
        }
    }
}

@Composable
private fun EmptyPanelMessage(message: String) {
    Text(message, Modifier.fillMaxWidth().padding(vertical = 12.dp), color = AniLifeColors.MutedForeground, fontSize = 12.sp, lineHeight = 18.sp)
}

@Composable
private fun Message(message: String) {
    Text(
        message,
        Modifier.fillMaxWidth().padding(vertical = 8.dp)
            .clip(RoundedCornerShape(10.dp)).background(Color(0xFF2A1515))
            .padding(horizontal = 11.dp, vertical = 9.dp),
        color = Color(0xFFFFB4AB),
        fontSize = 11.sp,
        lineHeight = 15.sp,
    )
}

internal fun panelTitleKey(panel: String): UiText = when (panel) {
    "sources" -> UiText.PLAYER_SOURCES
    "audio" -> UiText.PLAYER_AUDIO
    "episodes" -> UiText.PLAYER_EPISODES
    "subtitles" -> UiText.SUBTITLES
    else -> UiText.SETTINGS
}
