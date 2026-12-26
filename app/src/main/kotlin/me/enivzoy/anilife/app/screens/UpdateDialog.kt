package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import me.enivzoy.anilife.app.data.UpdateState
import me.enivzoy.anilife.app.data.Updater
import me.enivzoy.anilife.app.ui.AniLifeColors
import me.enivzoy.anilife.app.ui.GlassButton
import me.enivzoy.anilife.app.ui.PageScrollbar
import me.enivzoy.anilife.app.ui.SettingsArtwork
import me.enivzoy.anilife.app.ui.UiText
import me.enivzoy.anilife.app.ui.appEnter
import me.enivzoy.anilife.app.ui.uiText
import me.enivzoy.anilife.core.model.Update

@Composable
fun UpdateDialog(
    update: Update,
    state: UpdateState,
    onUpdate: () -> Unit,
    onLater: () -> Unit,
    onSkip: () -> Unit,
    onPause: (Boolean) -> Unit,
    onCancel: () -> Unit,
    onShareLogs: () -> Unit,
    shareNotice: Boolean,
) {
    Dialog(
        onDismissRequest = { if (!state.busy) onLater() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        UpdatePanel(update, state, onUpdate, onLater, onSkip, onPause, onCancel, onShareLogs, shareNotice)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun UpdatePanel(
    update: Update,
    state: UpdateState,
    onUpdate: () -> Unit,
    onLater: () -> Unit,
    onSkip: () -> Unit,
    onPause: (Boolean) -> Unit,
    onCancel: () -> Unit,
    onShareLogs: () -> Unit,
    shareNotice: Boolean,
) {
    val shape = RoundedCornerShape(24.dp)
    val current = remember { Updater.currentVersion() }
    val title = when (state) {
        UpdateState.Idle -> UiText.UPDATE_AVAILABLE
        is UpdateState.Downloading -> if (state.paused) UiText.UPDATE_PAUSED else UiText.UPDATE_DOWNLOADING
        UpdateState.Cancelling -> UiText.UPDATE_CANCELLING
        UpdateState.Installing -> UiText.UPDATE_INSTALLING
        is UpdateState.Failed -> UiText.UPDATE_FAILED
    }
    Column(
        Modifier.padding(16.dp).widthIn(max = 560.dp).heightIn(max = 570.dp).fillMaxWidth()
            .appEnter().clip(shape).background(AniLifeColors.Card)
            .border(1.dp, AniLifeColors.Border, shape).padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Image(SettingsArtwork.logo, null, Modifier.size(56.dp).clip(RoundedCornerShape(15.dp)))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(uiText(title), color = AniLifeColors.CardForeground, fontWeight = FontWeight.Bold, fontSize = 21.sp)
                val size = if (!state.busy && update.sizeBytes > 0) "  ·  ${formatSetupBytes(update.sizeBytes)}" else ""
                Text("$current  →  ${update.version}$size", color = AniLifeColors.MutedForeground, fontSize = 13.sp)
            }
        }

        when (state) {
            UpdateState.Idle -> if (update.changelog.isNotBlank()) {
                val scroll = rememberScrollState()
                val notes = remember(update.changelog) { releaseNotes(update.changelog) }
                Box(Modifier.fillMaxWidth().weight(1f, fill = false)
                    .background(AniLifeColors.Background.copy(alpha = .56f), RoundedCornerShape(14.dp))) {
                    Text(notes, Modifier.fillMaxWidth().verticalScroll(scroll).padding(16.dp),
                        color = AniLifeColors.Foreground, fontSize = 14.sp, lineHeight = 22.sp)
                    Box(Modifier.matchParentSize()) {
                        PageScrollbar(scroll, Modifier.align(Alignment.CenterEnd).fillMaxHeight())
                    }
                }
            }
            is UpdateState.Downloading -> {
                val progress = state.progress
                if (progress != null || state.paused) {
                    LinearProgressIndicator(
                        progress = { progress ?: 0f }, modifier = Modifier.fillMaxWidth().height(7.dp),
                        color = AniLifeColors.Primary, trackColor = AniLifeColors.Muted, strokeCap = StrokeCap.Round,
                    )
                } else {
                    LinearProgressIndicator(Modifier.fillMaxWidth(), color = AniLifeColors.Primary)
                }
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(formatUpdateProgress(state.bytes, state.total), color = AniLifeColors.Primary,
                        fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text(uiText(if (state.paused) UiText.UPDATE_PAUSED_HELP else UiText.UPDATE_VERIFY),
                        color = AniLifeColors.MutedForeground, fontSize = 13.sp)
                }
            }
            UpdateState.Installing, UpdateState.Cancelling -> {
                LinearProgressIndicator(Modifier.fillMaxWidth(), color = AniLifeColors.Primary)
                if (state == UpdateState.Installing) {
                    Text(uiText(UiText.UPDATE_HANDOFF), color = AniLifeColors.MutedForeground, fontSize = 14.sp)
                }
            }
            is UpdateState.Failed -> {
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(state.message, color = AniLifeColors.Destructive, fontSize = 14.sp)
                    if (shareNotice) Text(uiText(UiText.UPDATE_COPIED), color = AniLifeColors.MutedForeground, fontSize = 12.sp)
                }
            }
        }

        if (state is UpdateState.Downloading || !state.busy) {
            FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (state is UpdateState.Downloading) {
                    GlassButton(onClick = onCancel, containerColor = AniLifeColors.Muted) {
                        Text(uiText(UiText.UPDATE_CANCEL), fontSize = 13.sp)
                    }
                    GlassButton(onClick = { onPause(!state.paused) }, accent = true,
                        containerColor = AniLifeColors.Primary, foregroundColor = AniLifeColors.PrimaryForeground,
                        leadingIcon = if (state.paused) Icons.Rounded.PlayArrow else Icons.Rounded.Pause) {
                        Text(uiText(if (state.paused) UiText.UPDATE_RESUME else UiText.UPDATE_PAUSE), fontSize = 13.sp)
                    }
                } else {
                    if (state is UpdateState.Failed) {
                        GlassButton(onClick = onShareLogs) { Text(uiText(UiText.UPDATE_SHARE), fontSize = 13.sp) }
                    } else {
                        GlassButton(onClick = onSkip) { Text(uiText(UiText.UPDATE_SKIP), fontSize = 13.sp) }
                    }
                    GlassButton(onClick = onLater, containerColor = AniLifeColors.Muted) {
                        Text(uiText(UiText.UPDATE_LATER), fontSize = 13.sp)
                    }
                    GlassButton(onClick = onUpdate, accent = true, leadingIcon = Icons.Rounded.Download,
                        containerColor = AniLifeColors.Primary, foregroundColor = AniLifeColors.PrimaryForeground) {
                        Text(uiText(if (state is UpdateState.Failed) UiText.ERROR_TRY_AGAIN else UiText.UPDATE_NOW),
                            fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

private val heading = Regex("^#{1,6} +")
private val bullet = Regex("^[-*+] +")
private val inlineStyle = Regex("""\*\*([^*]+)\*\*|__([^_]+)__|`([^`]+)`""")

// Keep release notes local and inert. Format the common GitHub headings, lists, bold and code spans.
internal fun releaseNotes(markdown: String) = buildAnnotatedString {
    for (line in markdown.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }) {
        val isTitle = heading.containsMatchIn(line)
        if (length > 0) append(if (isTitle) "\n\n" else "\n")
        val text = line.replaceFirst(heading, "").replaceFirst(bullet, "• ")
        withStyle(if (isTitle) SpanStyle(fontSize = 16.sp, fontWeight = FontWeight.Bold) else SpanStyle()) {
            var offset = 0
            for (match in inlineStyle.findAll(text)) {
                append(text.substring(offset, match.range.first))
                val code = match.groups[3]?.value
                if (code != null) withStyle(SpanStyle(fontFamily = FontFamily.Monospace)) { append(code) }
                else withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(match.groupValues[1] + match.groupValues[2]) }
                offset = match.range.last + 1
            }
            append(text.substring(offset))
        }
    }
}

internal fun formatUpdateProgress(bytes: Long, total: Long?): String =
    if (total != null && total > 0L) {
        "${bytes * 100 / total}% (${formatSetupBytes(bytes)} / ${formatSetupBytes(total)})"
    } else {
        formatSetupBytes(bytes)
    }
