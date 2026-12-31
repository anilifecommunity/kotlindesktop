package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ClearAll
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Explore
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.HighQuality
import androidx.compose.material.icons.automirrored.rounded.FactCheck
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt
import me.enivzoy.anilife.app.ui.AniLifeColors
import me.enivzoy.anilife.app.ui.AppDropdownMenu
import me.enivzoy.anilife.app.ui.GlassButton
import me.enivzoy.anilife.app.ui.GlassIconButton
import me.enivzoy.anilife.app.ui.GlassShapes
import me.enivzoy.anilife.app.ui.GlassTabBar
import me.enivzoy.anilife.app.ui.LocalUiLanguage
import me.enivzoy.anilife.app.ui.UiLanguage
import me.enivzoy.anilife.app.ui.UiText
import me.enivzoy.anilife.app.ui.adaptiveGlass
import me.enivzoy.anilife.app.ui.uiText

@Composable
internal fun DownloadsHeader(tab: Int, queueLabel: String, onSelect: (Int) -> Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 14.dp)) {
        val narrow = maxWidth < 500.dp
        val compact = maxWidth < 625.dp
        val tabs = listOf(uiText(UiText.LIBRARY), uiText(UiText.DOWNLOAD_UPSCALE), queueLabel)
        val title = @Composable {
            Text(uiText(UiText.DOWNLOADS), color = AniLifeColors.Foreground,
                fontSize = if (compact) 23.sp else 28.sp, fontWeight = FontWeight.ExtraBold)
        }
        if (narrow) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                title()
                GlassTabBar(tabs, tab, shape = GlassShapes.pill, onSelect = onSelect)
            }
        } else {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                title()
                Spacer(Modifier.weight(1f))
                GlassTabBar(tabs, tab, Modifier.width(if (compact) 310.dp else 390.dp),
                    shape = GlassShapes.pill, onSelect = onSelect)
            }
        }
    }
}

internal data class DownloadSpace(val free: Long, val total: Long) {
    val available = if (total > 0L) (free.toFloat() / total).coerceIn(0f, 1f) else null
}

@Composable
internal fun DownloadStorage(description: String, space: DownloadSpace?, onChange: () -> Unit) {
    val shape = GlassShapes.grouped
    BoxWithConstraints(
        Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 10.dp)
            .clip(shape).background(AniLifeColors.Card.copy(alpha = 0.62f))
            .border(1.dp, AniLifeColors.Border, shape).padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        val fraction = space?.available?.takeIf { maxWidth >= 760.dp }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Rounded.FolderOpen, null, Modifier.size(20.dp), tint = AniLifeColors.Primary)
            Text(description, modifier = Modifier.weight(1f), color = AniLifeColors.Foreground,
                fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (fraction != null) {
                val percent = (fraction * 100).roundToInt()
                Text(
                    if (LocalUiLanguage.current == UiLanguage.SIMPLIFIED_CHINESE) "磁盘剩余 $percent%" else "$percent% free",
                    color = AniLifeColors.MutedForeground, fontSize = 12.sp,
                )
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = Modifier.width(112.dp).height(5.dp).clip(CircleShape),
                    color = AniLifeColors.Primary, trackColor = AniLifeColors.Muted,
                )
            }
            GlassButton(onClick = onChange, compact = true, shape = GlassShapes.pill,
                leadingIcon = Icons.Rounded.Edit, containerColor = AniLifeColors.Muted) {
                Text(uiText(UiText.DOWNLOAD_CHANGE), fontSize = 13.sp)
            }
        }
    }
}

private data class DownloadTool(val title: String, val icon: ImageVector, val enabled: Boolean, val invoke: () -> Unit)

@Composable
internal fun DownloadTools(
    autoDetect: (() -> Unit)?,
    onImport: () -> Unit,
    onDirect: () -> Unit,
    onUpscale: (() -> Unit)?,
    onClear: (() -> Unit)?,
    audioTrack: String,
    onAudioChange: (String) -> Unit,
    actionsEnabled: Boolean,
    downloadsEnabled: Boolean,
    onCheckFiles: (() -> Unit)? = null,
) {
    val check = onCheckFiles?.let { DownloadTool(shelfText("Check files", "检查文件"), Icons.AutoMirrored.Rounded.FactCheck, actionsEnabled, it) }
    val portable = DownloadTool(uiText(UiText.DOWNLOAD_IMPORT), Icons.Rounded.FileUpload, actionsEnabled, onImport)
    val direct = DownloadTool(uiText(UiText.DOWNLOAD_DIRECT_URL), Icons.Rounded.Link, actionsEnabled && downloadsEnabled, onDirect)
    val upscale = onUpscale?.let { DownloadTool(uiText(UiText.DOWNLOAD_UPSCALE), Icons.Rounded.HighQuality, actionsEnabled, it) }
    val clear = onClear?.let { DownloadTool(uiText(UiText.DOWNLOAD_CLEAR_FINISHED), Icons.Rounded.ClearAll, true, it) }
    val audio = DownloadTool(uiText(UiText.DOWNLOAD_AUDIO, audioTrack.uppercase()), Icons.Rounded.GraphicEq, true) {
        onAudioChange(if (audioTrack == "sub") "dub" else "sub")
    }
    BoxWithConstraints(Modifier.fillMaxWidth().padding(horizontal = 32.dp, vertical = 8.dp)) {
        val usable = maxWidth / LocalDensity.current.fontScale.coerceAtLeast(1f)
        val wide = usable >= 880.dp
        val medium = usable >= 620.dp || autoDetect == null && usable >= 450.dp
        val showAudio = usable >= 370.dp || autoDetect == null
        val showCheck = usable >= 1040.dp
        val overflow = listOfNotNull(check.takeUnless { showCheck }, portable.takeUnless { medium }, direct.takeUnless { medium },
            upscale.takeUnless { wide }, clear.takeUnless { wide }, audio.takeUnless { showAudio })
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (autoDetect != null) {
                DownloadToolButton(DownloadTool(uiText(UiText.DOWNLOAD_AUTO_DETECT),
                    Icons.Rounded.AutoAwesome, actionsEnabled, autoDetect), primary = true)
            }
            if (medium) {
                DownloadToolButton(portable)
                DownloadToolButton(direct)
            }
            if (wide && upscale != null) DownloadToolButton(upscale)
            if (showCheck && check != null) DownloadToolButton(check)
            Spacer(Modifier.weight(1f))
            if (showAudio) DownloadToolButton(audio)
            if (wide && clear != null) DownloadToolButton(clear)
            if (overflow.isNotEmpty()) DownloadOverflow(overflow)
        }
    }
}

@Composable
private fun DownloadToolButton(tool: DownloadTool, primary: Boolean = false) {
    GlassButton(
        onClick = tool.invoke, leadingIcon = tool.icon, shape = GlassShapes.pill,
        enabled = tool.enabled, accent = primary,
        containerColor = if (primary) AniLifeColors.Primary else AniLifeColors.Card,
        foregroundColor = if (primary) AniLifeColors.PrimaryForeground else null,
    ) { Text(tool.title, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1) }
}

@Composable
private fun DownloadOverflow(tools: List<DownloadTool>) {
    var open by remember { mutableStateOf(false) }
    Box {
        GlassIconButton(
            onClick = { open = true }, icon = Icons.Rounded.MoreVert, shape = GlassShapes.pill, alwaysGlass = true,
            contentDescription = if (LocalUiLanguage.current == UiLanguage.SIMPLIFIED_CHINESE) "更多下载操作" else "More download actions",
        )
        AppDropdownMenu(open, onDismissRequest = { open = false }) {
            tools.forEach { tool ->
                DropdownMenuItem(
                    text = { Text(tool.title) }, leadingIcon = { Icon(tool.icon, null, Modifier.size(18.dp)) },
                    enabled = tool.enabled, onClick = {
                        open = false
                        tool.invoke()
                    },
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DownloadsWelcome(actionsEnabled: Boolean, onAutoDetect: () -> Unit, browseEnabled: Boolean, onBrowse: () -> Unit) {
    val shape = GlassShapes.panel
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(16.dp)
            .widthIn(max = 496.dp).clip(shape).background(AniLifeColors.Card.copy(alpha = 0.72f))
            .adaptiveGlass(shape).border(1.dp, AniLifeColors.Border, shape).padding(22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(Modifier.size(48.dp).background(AniLifeColors.Primary.copy(alpha = 0.12f), CircleShape),
            contentAlignment = Alignment.Center) {
            Icon(Icons.Rounded.Download, null, tint = AniLifeColors.Primary, modifier = Modifier.size(24.dp))
        }
        Text(uiText(UiText.DOWNLOAD_EMPTY), color = AniLifeColors.Foreground,
            fontSize = 20.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center)
        Text(uiText(UiText.DOWNLOAD_EMPTY_HELP), color = AniLifeColors.MutedForeground, fontSize = 13.sp,
            lineHeight = 19.sp, textAlign = TextAlign.Center)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            DownloadToolButton(DownloadTool(uiText(UiText.DOWNLOAD_AUTO_DETECT),
                Icons.Rounded.AutoAwesome, actionsEnabled, onAutoDetect), primary = true)
            DownloadToolButton(DownloadTool(uiText(UiText.BROWSE), Icons.Rounded.Explore, browseEnabled, onBrowse))
        }
    }
}
