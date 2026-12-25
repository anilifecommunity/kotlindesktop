package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.draganddrop.dragAndDropTarget
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Extension
import androidx.compose.material.icons.rounded.ExtensionOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draganddrop.DragAndDropEvent
import androidx.compose.ui.draganddrop.DragAndDropTarget
import androidx.compose.ui.draganddrop.awtTransferable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.data.ExtensionIndexer
import me.enivzoy.anilife.app.data.ImportedProviderStatus
import me.enivzoy.anilife.app.data.ProviderCatalog
import me.enivzoy.anilife.app.ui.AniLifeColors
import me.enivzoy.anilife.app.ui.GlassChoiceRow
import me.enivzoy.anilife.app.ui.PageScrollbar
import me.enivzoy.anilife.app.ui.UiText
import me.enivzoy.anilife.app.ui.uiText
import java.io.File

/**
 * Anime modules and optional manga repositories share the ExtIndex status gate.
 *
 * AniLife ships with none; a fresh install shows the empty state until a module is added.
 */
@OptIn(ExperimentalFoundationApi::class, ExperimentalComposeUiApi::class, ExperimentalLayoutApi::class)
@Composable
fun ProvidersScreen(
    catalog: ProviderCatalog,
    settings: AppSettings,
    onSettingsChange: ((AppSettings) -> AppSettings) -> Unit,
    modifier: Modifier = Modifier,
    startManga: Boolean = false,
) {
    var mangaTab by remember(settings.expManga) { mutableStateOf(startManga && settings.expManga) }
    var droppedIndex by remember { mutableStateOf<File?>(null) }
    val mangaDisabled = uiText(UiText.MANGA_DISABLED)
    val indexError = uiText(UiText.MANGA_INDEX_ERROR)
    var imported by remember { mutableStateOf<List<ImportedProviderStatus>>(emptyList()) }
    var loading by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var reload by remember { mutableIntStateOf(0) }
    var importErrors by remember { mutableStateOf<List<String>>(emptyList()) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val indexSyncing by ExtensionIndexer.syncing.collectAsState()
    val indexEnabled by ExtensionIndexer.enabled.collectAsState()
    val indexChecked by ExtensionIndexer.checked.collectAsState()

    fun importFiles(files: List<File>): Boolean {
        if (files.isEmpty() || editing || !indexEnabled || indexSyncing || loading) return false
        editing = true
        importErrors = emptyList()
        scope.launch {
            try {
                val (indexes, modules) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    files.partition { it.extension.equals("pb", true) || it.isDirectory }
                }
                if (!ExtensionIndexer.isProviderSystemEnabled) return@launch
                val errors = mutableListOf<String>()
                if (indexes.isNotEmpty()) {
                    when {
                        !settings.expManga -> errors += mangaDisabled
                        indexes.size > 1 -> errors += indexError
                        else -> {
                            droppedIndex = indexes.single()
                            mangaTab = true
                        }
                    }
                }
                if (modules.isNotEmpty()) {
                    errors += importProviderFiles(modules, catalog)
                    reload++
                }
                importErrors = errors
            } finally {
                editing = false
            }
        }
        return true
    }

    fun syncAndRefresh() {
        importErrors = emptyList()
        scope.launch { ExtensionIndexer.sync() }
    }

    val dropTarget = remember(catalog, settings.expManga, mangaDisabled, indexError) {
        object : DragAndDropTarget {
            override fun onDrop(event: DragAndDropEvent): Boolean =
                importFiles(droppedProviderFiles(event.awtTransferable))
        }
    }

    LaunchedEffect(Unit) {
        ExtensionIndexer.sync()
    }

    // A sync completion and a local edit each invalidate the same inventory. Keep one
    // cancellable load instead of launching two independent validations on Refresh.
    LaunchedEffect(catalog, indexSyncing, indexEnabled, reload) {
        if (indexSyncing || ExtensionIndexer.syncing.value || !indexEnabled) return@LaunchedEffect
        loading = true
        error = null
        try {
            imported = catalog.importedWithStatus()
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = failure.message ?: "Couldn't read the providers."
        } finally {
            loading = false
        }
    }

    val busy = loading || editing || indexSyncing
    val scrollState = androidx.compose.runtime.key(mangaTab) { rememberScrollState() }
    Box(modifier.fillMaxSize()) {
    Column(
        Modifier
            .fillMaxSize()
            .dragAndDropTarget(shouldStartDragAndDrop = { indexEnabled && !busy }, target = dropTarget)
            .verticalScroll(scrollState)
            .padding(horizontal = 32.dp, vertical = 30.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                Icons.Rounded.Extension,
                contentDescription = null,
                tint = AniLifeColors.Foreground,
                modifier = Modifier.size(32.dp),
            )
            Spacer(Modifier.width(13.dp))
            Column {
                Text(uiText(UiText.PROVIDERS), color = AniLifeColors.Foreground, fontSize = 29.sp, lineHeight = 35.sp, fontWeight = FontWeight.Bold)
                Text(
                    uiText(if (settings.expManga) UiText.MANGA_EXT_INFO else UiText.PROVIDER_SCREEN_DESCRIPTION),
                    color = AniLifeColors.MutedForeground,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                )
            }
        }

        if (settings.expManga) {
            GlassChoiceRow(2, if (mangaTab) 1 else 0, 36.dp, { mangaTab = it == 1 },
                Modifier.widthIn(max = 420.dp)) { index, selected ->
                Text(uiText(if (index == 0) UiText.PROFILE_ANIME else UiText.MANGA),
                    color = if (selected) AniLifeColors.Foreground else AniLifeColors.MutedForeground)
            }
        }
        if (indexChecked && !indexEnabled) {
            Column(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(AniLifeColors.Destructive.copy(alpha = 0.12f))
                    .border(1.dp, AniLifeColors.Destructive.copy(alpha = 0.45f), RoundedCornerShape(12.dp))
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    uiText(UiText.PROVIDER_DISABLED),
                    color = AniLifeColors.Destructive,
                    fontSize = 13.sp,
                    lineHeight = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        if (!indexChecked || indexSyncing) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(color = AniLifeColors.MutedForeground, modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text(
                    uiText(if (indexSyncing) UiText.PROVIDER_CHECKING else UiText.PROVIDER_LOADING_STATUS),
                    color = AniLifeColors.MutedForeground,
                    fontSize = 12.sp,
                )
            }
        }

        if (loading || editing) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(color = AniLifeColors.Foreground, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(12.dp))
                Text(uiText(UiText.PROVIDER_LOADING), color = AniLifeColors.MutedForeground, fontSize = 13.sp, lineHeight = 18.sp)
            }
        }

        if (importErrors.isNotEmpty()) {
            Text(importErrors.joinToString("\n"), color = AniLifeColors.Destructive, fontSize = 13.sp, lineHeight = 18.sp)
        }
        error?.let { message ->
            Text(message, color = AniLifeColors.Destructive, fontSize = 13.sp, lineHeight = 18.sp)
        }

        if (indexEnabled && mangaTab) {
            MangaProviders(settings, onSettingsChange, droppedIndex, onRefresh = ::syncAndRefresh)
        } else if (indexChecked && (!busy || imported.isNotEmpty())) {
            if (indexChecked && !indexEnabled) {
                Column(
                    Modifier.fillMaxWidth().padding(top = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        Icons.Rounded.ExtensionOff,
                        contentDescription = null,
                        tint = AniLifeColors.Destructive,
                        modifier = Modifier.size(52.dp),
                    )
                    Text(
                        uiText(UiText.PROVIDER_DISABLED_DETAIL),
                        color = AniLifeColors.MutedForeground,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.widthIn(max = 460.dp),
                    )
                    OutlinedButton(enabled = !busy, onClick = { syncAndRefresh() }) {
                        Text(uiText(UiText.PROVIDER_RECHECK), fontSize = 14.sp, lineHeight = 18.sp)
                    }
                }
            } else if (imported.isEmpty()) {
                Column(
                    Modifier.fillMaxWidth().padding(top = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        Icons.Rounded.ExtensionOff,
                        contentDescription = null,
                        tint = AniLifeColors.MutedForeground,
                        modifier = Modifier.size(52.dp),
                    )
                    Text(uiText(UiText.PROVIDER_EMPTY), color = AniLifeColors.Foreground, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    Text(
                        uiText(UiText.PROVIDER_EMPTY_DETAIL),
                        color = AniLifeColors.MutedForeground,
                        fontSize = 13.sp,
                        lineHeight = 19.sp,
                        textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                        modifier = Modifier.widthIn(max = 460.dp),
                    )
                    Button(
                        onClick = { importFiles(chooseProviderFiles(settings.expManga)) },
                        enabled = indexEnabled && !busy,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AniLifeColors.Primary,
                            contentColor = AniLifeColors.PrimaryForeground,
                        ),
                    ) {
                        Text(uiText(UiText.PROVIDER_IMPORT), fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(enabled = !busy, onClick = { syncAndRefresh() }) {
                        Text(uiText(UiText.REFRESH), fontSize = 14.sp, lineHeight = 18.sp)
                    }
                }
            } else {
                fun removeProvider(status: ImportedProviderStatus) {
                    editing = true
                    importErrors = emptyList()
                    scope.launch {
                        try {
                            catalog.remove(status.module)
                            reload++
                        } catch (cancelled: kotlinx.coroutines.CancellationException) {
                            throw cancelled
                        } catch (failure: Exception) {
                            error = failure.message ?: "Couldn't remove the provider."
                        } finally {
                            editing = false
                        }
                    }
                }
                ProviderBrowser(
                    imported, settings.providerGridDensity,
                    onGridChange = { density -> onSettingsChange { it.copy(providerGridDensity = density) } },
                    onRemove = ::removeProvider,
                    removeEnabled = !busy,
                )
                Text(
                    uiText(UiText.PROVIDER_LIMITS),
                    color = AniLifeColors.MutedForeground, fontSize = 12.sp, lineHeight = 17.sp,
                )

                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = { importFiles(chooseProviderFiles(settings.expManga)) },
                        enabled = indexEnabled && !busy,
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AniLifeColors.Primary,
                            contentColor = AniLifeColors.PrimaryForeground,
                        ),
                    ) {
                        Text(uiText(UiText.PROVIDER_IMPORT), fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(enabled = !busy, onClick = { syncAndRefresh() }) {
                        Text(uiText(UiText.REFRESH), fontSize = 14.sp, lineHeight = 18.sp)
                    }
                }

                Text(
                    uiText(UiText.PROVIDER_SANDBOX),
                    color = AniLifeColors.MutedForeground,
                    fontSize = 12.sp,
                    lineHeight = 17.sp,
                )
            }
        }
    }
    PageScrollbar(scrollState, Modifier.align(Alignment.CenterEnd))
    }
}
