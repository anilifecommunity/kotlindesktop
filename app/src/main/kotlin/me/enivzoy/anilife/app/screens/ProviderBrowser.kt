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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Icon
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
import me.enivzoy.anilife.app.data.BrowserGrid
import me.enivzoy.anilife.app.data.ImportedProviderState
import me.enivzoy.anilife.app.data.ImportedProviderStatus
import me.enivzoy.anilife.app.data.ImportedWasmProvider
import me.enivzoy.anilife.app.ui.AniLifeColors
import me.enivzoy.anilife.app.ui.UiText
import me.enivzoy.anilife.app.ui.uiText

private fun providerStateText(state: ImportedProviderState): UiText = when (state) {
	ImportedProviderState.Ready -> UiText.PROVIDER_READY
	ImportedProviderState.Unsupported -> UiText.PROVIDER_UNSUPPORTED
	ImportedProviderState.Invalid -> UiText.PROVIDER_INVALID
}

internal fun filterProviders(providers: List<ImportedProviderStatus>, query: String, state: ImportedProviderState?): List<ImportedProviderStatus> =
	providers.filter { it.module.name.contains(query.trim(), ignoreCase = true) && (state == null || it.state == state) }

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProviderBrowser(
	providers: List<ImportedProviderStatus>,
	gridDensity: String,
	onGridChange: (String) -> Unit,
	onRemove: (ImportedProviderStatus) -> Unit,
	removeEnabled: Boolean = true,
) {
	var query by remember { mutableStateOf("") }
	var filter by remember { mutableStateOf("all") }
	var page by remember { mutableIntStateOf(0) }
	var selected by remember { mutableStateOf<ImportedWasmProvider?>(null) }
	var confirming by remember { mutableStateOf(false) }
	val state = ImportedProviderState.entries.firstOrNull { it.name == filter }
	val filtered = remember(providers, query, state) { filterProviders(providers, query, state) }
	val density = BrowserGrid.parse(gridDensity)
	val selectedItem = providers.firstOrNull { it.module == selected }

	Text(uiText(UiText.PROVIDER_INSTALLED_COUNT, providers.size), color = AniLifeColors.Foreground, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
	Text(uiText(UiText.PROVIDER_VALIDATION_HELP), color = AniLifeColors.MutedForeground, fontSize = 12.sp)
	val searchDescription = uiText(UiText.PROVIDER_SEARCH)
	FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
		BasicTextField(value = query, onValueChange = { query = it; page = 0 }, singleLine = true,
			textStyle = TextStyle(color = AniLifeColors.Foreground, fontSize = 12.sp), cursorBrush = SolidColor(AniLifeColors.Primary),
			modifier = Modifier.widthIn(min = 160.dp, max = 210.dp).clip(RoundedCornerShape(8.dp)).background(AniLifeColors.SettingsControl)
				.border(1.dp, AniLifeColors.SettingsControlBorder, RoundedCornerShape(8.dp)).semantics { contentDescription = searchDescription }.padding(horizontal = 10.dp, vertical = 9.dp),
			decorationBox = { inner -> Box { if (query.isEmpty()) Text(uiText(UiText.PROVIDER_SEARCH_PLACEHOLDER), color = AniLifeColors.MutedForeground, fontSize = 12.sp); inner() } })
		SettingsDropdown(listOf("all" to uiText(UiText.PROVIDER_ALL_STATUSES), "Ready" to uiText(UiText.PROVIDER_READY), "Unsupported" to uiText(UiText.PROVIDER_UNSUPPORTED), "Invalid" to uiText(UiText.PROVIDER_INVALID)), filter) { filter = it; page = 0 }
		BrowserGridControls(density) { value -> page = 0; onGridChange(value.toString()) }
	}
	Text(uiText(UiText.PROVIDER_MATCH_COUNT, filtered.size), color = AniLifeColors.MutedForeground, fontSize = 12.sp)
	BoxWithConstraints(Modifier.fillMaxWidth()) {
		val columns = browserGridColumns(density.columns, maxWidth.value, 180f)
		val pageSize = columns * density.rows
		val currentPage = serverPageIndex(page, filtered.size, pageSize)
		LaunchedEffect(currentPage) { page = currentPage }
		Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
			if (filtered.isEmpty()) Text(uiText(UiText.PROVIDER_NO_MATCHES), color = AniLifeColors.MutedForeground, fontSize = 12.sp)
			filtered.drop(currentPage * pageSize).take(pageSize).chunked(columns).forEach { row ->
				Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
					row.forEach { status ->
						val inspectLabel = uiText(UiText.PROVIDER_INSPECT, status.module.name)
						Column(Modifier.weight(1f).clip(RoundedCornerShape(8.dp)).background(AniLifeColors.SettingsControl)
							.border(1.dp, AniLifeColors.SettingsControlBorder, RoundedCornerShape(8.dp))
							.clickable(role = Role.Button, onClickLabel = inspectLabel) { selected = status.module; confirming = false }
							.padding(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
							Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
								Text(status.module.name, color = AniLifeColors.Foreground, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
								Box(Modifier.size(32.dp), contentAlignment = Alignment.Center) {
									Icon(Icons.Outlined.Info, contentDescription = null, tint = AniLifeColors.MutedForeground, modifier = Modifier.size(16.dp))
								}
							}
							Text(uiText(UiText.PROVIDER_IMPORTED_SIZE, status.module.sizeBytes / 1024), color = AniLifeColors.MutedForeground, fontSize = 11.sp)
							Text(uiText(providerStateText(status.state)), color = if (status.state == ImportedProviderState.Ready) AniLifeColors.Primary else AniLifeColors.Destructive, fontSize = 11.sp)
						}
					}
					repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
				}
			}
			Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
				SettingsButton(uiText(UiText.PREVIOUS), enabled = currentPage > 0) { page = currentPage - 1 }
				Text("${currentPage + 1} / ${serverPageCount(filtered.size, pageSize)}", color = AniLifeColors.MutedForeground, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 10.dp))
				SettingsButton(uiText(UiText.NEXT), enabled = currentPage + 1 < serverPageCount(filtered.size, pageSize)) { page = currentPage + 1 }
			}
		}
	}
	if (selected != null) {
		InspectorDrawer(uiText(UiText.PROVIDER_INSPECTOR), { selected = null; confirming = false }) {
			if (selectedItem == null) {
				Text(uiText(UiText.PROVIDER_MISSING), color = AniLifeColors.MutedForeground, fontSize = 12.sp)
			} else {
				InspectorCard {
					InspectorSectionTitle(uiText(UiText.PROVIDER_MODULE))
					Text(selectedItem.module.name, color = AniLifeColors.Foreground, fontWeight = FontWeight.SemiBold, fontSize = 16.sp)
					InspectorDetail(uiText(UiText.PROVIDER_SOURCE), uiText(UiText.PROVIDER_IMPORTED))
					InspectorDetail(uiText(UiText.PROVIDER_SIZE), "${selectedItem.module.sizeBytes / 1024} KB")
				}
				InspectorSectionTitle(uiText(UiText.PROVIDER_VALIDATION))
				InspectorCard {
					InspectorDetail(uiText(UiText.PROVIDER_STATUS), uiText(providerStateText(selectedItem.state)))
					selectedItem.reason?.takeIf { it.isNotBlank() }?.let { Text(it, color = AniLifeColors.MutedForeground, fontSize = 12.sp) }
					Text(uiText(UiText.PROVIDER_READY_HELP), color = AniLifeColors.MutedForeground, fontSize = 11.sp)
				}
				ProviderHealthCard(selectedItem.module.name)
				InspectorSectionTitle(uiText(UiText.PROVIDER_MANAGE))
				if (confirming) {
					Text(uiText(UiText.PROVIDER_REMOVE_CONFIRM), color = AniLifeColors.Foreground, fontSize = 12.sp)
					Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
						SettingsButton(uiText(UiText.PROVIDER_CONFIRM_REMOVE), enabled = removeEnabled) { onRemove(selectedItem); selected = null; confirming = false }
						SettingsButton(uiText(UiText.CANCEL)) { confirming = false }
					}
				} else {
					SettingsButton(uiText(UiText.PROVIDER_REMOVE), enabled = removeEnabled) { confirming = true }
				}
			}
		}
	}
}
