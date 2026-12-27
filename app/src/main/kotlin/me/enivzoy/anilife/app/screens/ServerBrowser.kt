package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.data.BrowserGrid
import me.enivzoy.anilife.app.data.ServerPreference
import me.enivzoy.anilife.app.data.ServerPriorityMode
import me.enivzoy.anilife.app.data.orderedServerPreferences
import me.enivzoy.anilife.app.ui.AniLifeColors
import me.enivzoy.anilife.app.ui.UiText
import me.enivzoy.anilife.app.ui.uiText

@Composable
internal fun BrowserGridControls(grid: BrowserGrid, onChange: (BrowserGrid) -> Unit) {
	val columnLabels = (1..5).map { "$it" to uiText(if (it == 1) UiText.GRID_COLUMN else UiText.GRID_COLUMNS, it) }
	val rowLabels = (1..6).map { "$it" to uiText(if (it == 1) UiText.GRID_ROW else UiText.GRID_ROWS, it) }
	SettingsDropdown(columnLabels, grid.columns.toString()) {
		onChange(grid.copy(columns = it.toInt()))
	}
	SettingsDropdown(rowLabels, grid.rows.toString()) {
		onChange(grid.copy(rows = it.toInt()))
	}
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ServerBrowser(
	settings: AppSettings,
	onSettingsChange: ((AppSettings) -> AppSettings) -> Unit,
	discoveryAction: @Composable () -> Unit,
) {
	var query by remember { mutableStateOf("") }
	var filter by remember { mutableStateOf("all") }
	var audioFilter by remember { mutableStateOf("all") }
	var page by remember { mutableIntStateOf(0) }
	var selected by remember { mutableStateOf<ServerKey?>(null) }
	var inspectorOpen by remember { mutableStateOf(false) }
	var message by remember { mutableStateOf<UiText?>(null) }
	LaunchedEffect(settings.serverPriorityMode) { page = 0 }
	val ordered = remember(settings.serverPriority, settings.serverPriorityMode) {
		orderedServerPreferences(settings.serverPriority, settings.serverPriorityMode)
	}
	val items = remember(ordered, query, filter, audioFilter) { splitServerBrowserItems(ordered, query, filter, audioFilter) }
	val filtering = query.isNotBlank() || filter != "all" || audioFilter != "all"
	val matchingPodium = items.podium.count { serverMatches(it, query, filter, audioFilter) }
	val density = BrowserGrid.parse(settings.serverGridDensity)
	val selectedItem = ordered.firstOrNull { it.provider == selected?.provider && it.server == selected?.server }
	fun inspect(key: ServerKey) { selected = key; inspectorOpen = true; message = null }
	fun close() { inspectorOpen = false; message = null }

	FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
		Text(uiText(UiText.SERVER_PRIORITY), color = AniLifeColors.Foreground, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(vertical = 8.dp))
		SettingsDropdown(listOf("MANUAL" to uiText(UiText.SERVER_MANUAL), "PREFER_SUB_DUB" to uiText(UiText.SERVER_AUTO_BOTH), "PREFER_SUB" to uiText(UiText.SERVER_AUTO_SUB)), settings.serverPriorityMode.name) { value ->
			page = 0
			onSettingsChange { it.copy(serverPriorityMode = ServerPriorityMode.valueOf(value)) }
		}
		discoveryAction()
		SettingsButton(uiText(UiText.SERVER_INSPECTOR_BUTTON)) { inspectorOpen = true; message = null }
	}
	Text(uiText(UiText.SERVER_ORDER_HELP), color = AniLifeColors.MutedForeground, fontSize = 11.sp, modifier = Modifier.padding(top = 4.dp, bottom = 8.dp))
	Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).border(1.dp, AniLifeColors.SettingsControlBorder, RoundedCornerShape(10.dp)).padding(8.dp)) {
		Text(uiText(UiText.SERVER_PODIUM), color = AniLifeColors.MutedForeground, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, modifier = Modifier.padding(bottom = 6.dp))
		BoxWithConstraints(Modifier.fillMaxWidth()) {
			if (maxWidth < 400.dp) {
				Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
					repeat(3) { index ->
						val item = items.podium.getOrNull(index)
						PodiumSlot(index, item, filtering && item != null && serverMatches(item, query, filter, audioFilter), ::inspect)
					}
				}
			} else {
				Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
					repeat(3) { index ->
						val item = items.podium.getOrNull(index)
						Box(Modifier.weight(1f)) { PodiumSlot(index, item, filtering && item != null && serverMatches(item, query, filter, audioFilter), ::inspect) }
					}
				}
			}
		}
	}
	val searchDescription = uiText(UiText.SERVER_SEARCH_DESCRIPTION)
	FlowRow(Modifier.fillMaxWidth().padding(top = 10.dp, bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
		BasicTextField(
			value = query, onValueChange = { query = it; page = 0 }, singleLine = true,
			textStyle = TextStyle(color = AniLifeColors.Foreground, fontSize = 12.sp), cursorBrush = SolidColor(AniLifeColors.Primary),
			modifier = Modifier.widthIn(min = 160.dp, max = 210.dp).clip(RoundedCornerShape(8.dp)).background(AniLifeColors.SettingsControl)
				.border(1.dp, AniLifeColors.SettingsControlBorder, RoundedCornerShape(8.dp)).semantics { contentDescription = searchDescription }.padding(horizontal = 10.dp, vertical = 9.dp),
			decorationBox = { inner -> Box { if (query.isEmpty()) Text(uiText(UiText.SERVER_SEARCH_PLACEHOLDER), color = AniLifeColors.MutedForeground, fontSize = 12.sp); inner() } },
		)
		SettingsDropdown(listOf("all" to uiText(UiText.SERVER_ALL), "enabled" to uiText(UiText.SERVER_ENABLED), "disabled" to uiText(UiText.SERVER_DISABLED)), filter) { filter = it; page = 0 }
		SettingsDropdown(listOf("all" to uiText(UiText.SERVER_ALL_AUDIO), "sub" to uiText(UiText.SERVER_SUB), "dub" to uiText(UiText.SERVER_DUB), "both" to uiText(UiText.SERVER_SUB_DUB), "unknown" to uiText(UiText.SERVER_UNKNOWN_AUDIO)), audioFilter) { audioFilter = it; page = 0 }
		BrowserGridControls(density) { value -> page = 0; onSettingsChange { it.copy(serverGridDensity = value.toString()) } }
	}
	Text(uiText(UiText.SERVER_FALLBACK_COUNT, items.fallback.size) + if (filtering && matchingPodium > 0) uiText(UiText.SERVER_PODIUM_MATCH_COUNT, matchingPodium) else "", color = AniLifeColors.Foreground, fontWeight = FontWeight.SemiBold, fontSize = 12.sp, modifier = Modifier.padding(bottom = 6.dp))
	BoxWithConstraints(Modifier.fillMaxWidth()) {
		val columns = browserGridColumns(density.columns, maxWidth.value, 145f)
		val pageSize = columns * density.rows
		val currentPage = serverPageIndex(page, items.fallback.size, pageSize)
		LaunchedEffect(currentPage) { page = currentPage }
		val pageItems = items.fallback.drop(currentPage * pageSize).take(pageSize)
		Column {
			if (ordered.isEmpty()) SettingsNote(uiText(UiText.SERVER_EMPTY))
			else if (items.fallback.isEmpty()) SettingsNote(uiText(if (filtering && matchingPodium > 0) UiText.SERVER_PODIUM_MATCHES else if (filtering) UiText.SERVER_NO_MATCHES else UiText.SERVER_NO_FALLBACK))
			pageItems.chunked(columns).forEach { row ->
				Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
					row.forEach { item ->
						Box(Modifier.weight(1f)) { ServerCard(item, ordered.indexOf(item) + 1) { inspect(ServerKey(item.provider, item.server)) } }
					}
					repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
				}
			}
			Row(Modifier.fillMaxWidth().padding(top = 2.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
				SettingsButton(uiText(UiText.PREVIOUS), enabled = currentPage > 0) { page = currentPage - 1 }
				Text("${currentPage + 1} / ${serverPageCount(items.fallback.size, pageSize)}", color = AniLifeColors.MutedForeground, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 10.dp))
				SettingsButton(uiText(UiText.NEXT), enabled = currentPage + 1 < serverPageCount(items.fallback.size, pageSize)) { page = currentPage + 1 }
			}
		}
	}
	if (inspectorOpen) {
		InspectorDrawer(uiText(UiText.SERVER_INSPECTOR), ::close) {
			InspectorContent(selectedItem, ordered, settings, message, { message = it }, onSettingsChange)
		}
	}
}

@Composable
private fun PodiumSlot(index: Int, item: ServerPreference?, matches: Boolean, select: (ServerKey) -> Unit) {
	val title = uiText(listOf(UiText.SERVER_PRIMARY, UiText.SERVER_SECONDARY, UiText.SERVER_TERTIARY)[index])
	val inspectLabel = item?.let { uiText(UiText.SERVER_INSPECT_RANK, title, it.server) }
	val inspectHint = uiText(UiText.SERVER_INSPECT)
	val accent = listOf(AniLifeColors.Primary, AniLifeColors.Success, AniLifeColors.Warning)[index]
	Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp)).background(AniLifeColors.SettingsControl)
		.border(1.dp, if (matches) AniLifeColors.Primary else AniLifeColors.SettingsControlBorder, RoundedCornerShape(8.dp))
		.then(if (item != null) Modifier.clickable(role = Role.Button, onClickLabel = inspectLabel) { select(ServerKey(item.provider, item.server)) } else Modifier)
		.padding(8.dp)) {
		Text("${listOf("P", "S", "T")[index]}  $title" + if (matches) " · ${uiText(UiText.SERVER_MATCH)}" else "", color = accent, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, maxLines = 1)
		Text(item?.server ?: uiText(UiText.SERVER_UNASSIGNED), color = AniLifeColors.Foreground, fontWeight = FontWeight.Medium, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp)
		Text(item?.let { "${it.provider} · $inspectHint" } ?: uiText(UiText.SERVER_NONE_ENABLED), color = AniLifeColors.MutedForeground, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 11.sp)
	}
}

@Composable
private fun ServerCard(item: ServerPreference, ordinal: Int, select: () -> Unit) {
	val audio = uiText(serverAudioText(item))
	val inspectLabel = uiText(UiText.SERVER_INSPECT_PAIR, item.provider, item.server)
	Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
		.background(if (item.enabled) AniLifeColors.SettingsControl else AniLifeColors.Card)
		.border(1.dp, AniLifeColors.SettingsControlBorder, RoundedCornerShape(8.dp))
		.clickable(role = Role.Button, onClickLabel = inspectLabel, onClick = select).padding(7.dp)) {
		Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
			ServerBadge("#$ordinal")
			Text(item.server, color = AniLifeColors.Foreground, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp)
		}
		Text(item.provider, color = AniLifeColors.MutedForeground, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 11.sp)
		Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
			ServerBadge(audio)
			Text(listOfNotNull(if (!item.enabled) uiText(UiText.SERVER_DISABLED) else null, if (item.pinnedPosition != null) uiText(UiText.SERVER_PINNED) else null).joinToString(" "), color = AniLifeColors.MutedForeground, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 11.sp)
		}
	}
}

private fun serverAudioText(item: ServerPreference): UiText = when {
	"sub" in item.audioKinds && "dub" in item.audioKinds -> UiText.SERVER_SUB_DUB
	"sub" in item.audioKinds -> UiText.SERVER_SUB
	"dub" in item.audioKinds -> UiText.SERVER_DUB
	else -> UiText.SERVER_UNKNOWN
}

@Composable
private fun ServerBadge(label: String) {
	Text(label, color = AniLifeColors.Primary, fontSize = 10.sp, maxLines = 1,
		modifier = Modifier.clip(RoundedCornerShape(4.dp)).background(AniLifeColors.Muted).padding(horizontal = 4.dp, vertical = 1.dp))
}

@Composable
internal fun InspectorContent(
	item: ServerPreference?,
	ordered: List<ServerPreference>,
	settings: AppSettings,
	message: UiText?,
	setMessage: (UiText?) -> Unit,
	onSettingsChange: ((AppSettings) -> AppSettings) -> Unit,
) {
	if (item == null) {
		Text(uiText(UiText.SERVER_CHOOSE_INSPECT), color = AniLifeColors.MutedForeground, fontSize = 12.sp)
		return
	}
	val key = ServerKey(item.provider, item.server)
	val rank = ordered.filter { it.enabled }.indexOfFirst { it.provider == key.provider && it.server == key.server }
	val rankKey = listOf(UiText.SERVER_PRIMARY, UiText.SERVER_SECONDARY, UiText.SERVER_TERTIARY).getOrNull(rank) ?: UiText.SERVER_FALLBACK
	val unknown = uiText(UiText.SERVER_UNKNOWN)
	InspectorCard {
		InspectorSectionTitle(uiText(UiText.SERVER_RANK))
		Text(if (rank < 0) uiText(UiText.SERVER_UNRANKED) else "#${rank + 1} · ${uiText(rankKey)}", color = AniLifeColors.Primary, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
		Text(item.server, color = AniLifeColors.Foreground, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
		InspectorDetail(uiText(UiText.SERVER_PROVIDER), item.provider)
	}
	InspectorSectionTitle(uiText(UiText.SERVER_DISCOVERY))
	InspectorCard {
		InspectorDetail(uiText(UiText.PROVIDER_STATUS), uiText(if (item.audioKinds.isEmpty()) UiText.SERVER_NOT_OBSERVED else UiText.SERVER_OBSERVED))
		InspectorDetail(uiText(UiText.SERVER_AUDIO_TRACKS), uiText(serverAudioText(item)))
		InspectorDetail(uiText(UiText.SERVER_LANGUAGES), item.languages.sorted().joinToString(", ").ifBlank { unknown })
		Text(uiText(UiText.SERVER_OBSERVATION_HELP), color = AniLifeColors.MutedForeground, fontSize = 11.sp)
	}
	ProviderHealthCard(item.provider)
	val playbackLabel = uiText(UiText.SERVER_PLAYBACK_ACCESSIBLE)
	val pinLabel = uiText(UiText.SERVER_PIN)
	InspectorCard {
		Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
			Column(Modifier.weight(1f)) {
				Text(uiText(UiText.SERVER_PLAYBACK_ENABLED), color = AniLifeColors.Foreground, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
				Text(uiText(UiText.SERVER_PLAYBACK_HELP), color = AniLifeColors.MutedForeground, fontSize = 11.sp)
			}
			SettingsSwitch(item.enabled, modifier = Modifier.semantics { contentDescription = playbackLabel }) { enabled -> onSettingsChange { current -> current.copy(serverPriority = current.serverPriority.map { if (it.provider == key.provider && it.server == key.server) it.copy(enabled = enabled) else it }) } }
		}
		Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
			Column(Modifier.weight(1f)) {
				Text(pinLabel, color = AniLifeColors.Foreground, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
				Text(uiText(UiText.SERVER_PIN_HELP), color = AniLifeColors.MutedForeground, fontSize = 11.sp)
			}
			SettingsSwitch(item.pinnedPosition != null, modifier = Modifier.semantics { contentDescription = pinLabel }) {
				if (toggleServerPin(settings.serverPriority, settings.serverPriorityMode, key) == null) {
					setMessage(UiText.SERVER_PIN_ERROR)
				} else {
					onSettingsChange { current -> toggleServerPin(current.serverPriority, current.serverPriorityMode, key)?.let { current.copy(serverPriority = it) } ?: current }
					setMessage(null)
				}
			}
		}
	}
	InspectorSectionTitle(uiText(UiText.SERVER_FINE_TUNE))
	Text(uiText(UiText.SERVER_MOVE_HELP), color = AniLifeColors.MutedForeground, fontSize = 11.sp)
	Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
		SettingsButton(uiText(UiText.SERVER_MOVE_EARLIER), enabled = settings.serverPriorityMode == ServerPriorityMode.MANUAL && item.pinnedPosition == null && moveUnpinnedServer(settings.serverPriority, key, -1) != ordered) {
			onSettingsChange { current -> current.copy(serverPriority = moveUnpinnedServer(current.serverPriority, key, -1)) }
		}
		SettingsButton(uiText(UiText.SERVER_MOVE_LATER), enabled = settings.serverPriorityMode == ServerPriorityMode.MANUAL && item.pinnedPosition == null && moveUnpinnedServer(settings.serverPriority, key, 1) != ordered) {
			onSettingsChange { current -> current.copy(serverPriority = moveUnpinnedServer(current.serverPriority, key, 1)) }
		}
	}
	InspectorSectionTitle(uiText(UiText.SERVER_ASSIGN_TIER))
	Text(uiText(UiText.SERVER_ASSIGN_HELP), color = AniLifeColors.MutedForeground, fontSize = 11.sp)
	listOf(UiText.SERVER_PRIMARY, UiText.SERVER_SECONDARY, UiText.SERVER_TERTIARY).forEachIndexed { index, tier ->
		val label = "${uiText(tier)} (${listOf("P", "S", "T")[index]})"
		val setLabel = uiText(UiText.SERVER_SET_TIER, label)
		val active = rank == index
		Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(8.dp))
			.background(if (active) AniLifeColors.SettingsControlActive else AniLifeColors.SettingsControl)
			.border(1.dp, if (active) AniLifeColors.Primary else AniLifeColors.SettingsControlBorder, RoundedCornerShape(8.dp))
			.clickable(role = Role.Button, onClickLabel = setLabel) {
				if (setServerRank(settings.serverPriority, key, index) == null) setMessage(UiText.SERVER_ASSIGN_ERROR)
				else {
					onSettingsChange { current -> setServerRank(current.serverPriority, key, index)?.let { current.copy(serverPriority = it, serverPriorityMode = ServerPriorityMode.MANUAL) } ?: current }
					setMessage(null)
				}
			}.padding(10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
			Text(setLabel, color = if (active) AniLifeColors.SettingsControlActiveForeground else AniLifeColors.Foreground, fontSize = 12.sp)
			Text(uiText(if (active) UiText.SERVER_ACTIVE else UiText.SERVER_ASSIGN), color = if (active) AniLifeColors.SettingsControlActiveForeground else AniLifeColors.MutedForeground, fontSize = 11.sp)
		}
	}
	message?.let { Text(uiText(it), color = AniLifeColors.Destructive, fontSize = 12.sp) }
}
