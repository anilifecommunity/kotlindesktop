package me.enivzoy.anilife.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.TextButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import me.enivzoy.anilife.core.model.RecapVideo

@Composable
fun RecapSelectorDialog(
    synopsis: String?,
    videos: List<RecapVideo>,
    page: Int,
    exhausted: Boolean,
    loading: Boolean,
    loadingText: String,
    error: String?,
    searchFailed: Boolean,
    mashupStatus: String?,
    mashupBusy: Boolean,
    mashupOutput: String?,
    mashupAvailable: Boolean,
    onCreateMashup: () -> Unit,
    onCancelMashup: () -> Unit,
    onPlayMashup: () -> Unit,
    onRetry: () -> Unit,
    onUpdateYtDlp: () -> Unit,
    onSkip: () -> Unit,
    onDismiss: () -> Unit,
    onVideoSelected: (RecapVideo) -> Unit,
) {
    val shape = RoundedCornerShape(topStart = 16.dp, bottomStart = 16.dp)
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.CenterEnd) {
            Column(
                Modifier.widthIn(max = 600.dp).fillMaxWidth().fillMaxHeight()
                    .clip(shape).background(AniLifeColors.Card).border(1.dp, AniLifeColors.Border, shape)
                    .appEnter(),
            ) {
                Row(Modifier.fillMaxWidth().padding(start = 22.dp, end = 10.dp, top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Recaps", color = AniLifeColors.Foreground, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, "Close recap selector", tint = AniLifeColors.MutedForeground) }
                }
                Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Series synopsis", color = AniLifeColors.Foreground, fontWeight = FontWeight.SemiBold)
                    Text(synopsis?.replace(remember { Regex("<[^>]*>") }, " ")?.replace(remember { Regex("\\s+") }, " ")?.trim()?.takeIf(String::isNotBlank) ?: "No synopsis available.", color = AniLifeColors.MutedForeground, fontSize = 13.sp)
                    Text("YouTube recaps", color = AniLifeColors.Foreground, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 12.dp))
                    Text("Results are provided by YouTube and may not match this series. Select a video to play it.", color = AniLifeColors.MutedForeground, fontSize = 12.sp)
                    if (loading) {
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(color = AniLifeColors.Primary, modifier = Modifier.height(20.dp).width(20.dp))
                            Text(loadingText, color = AniLifeColors.MutedForeground, fontSize = 13.sp)
                        }
                    } else if (error != null) {
                        Text(error, color = AniLifeColors.Destructive, fontSize = 13.sp)
                        TextButton(onClick = onRetry) { Text(if (searchFailed) "Retry search" else "Back to results", color = AniLifeColors.Primary) }
                    } else if (exhausted) {
                        Text("Anime may not have Recaps made for it", color = AniLifeColors.MutedForeground)
                    } else {
                        val shown = recapPage(videos, page)
                        if (shown.isEmpty()) Text("No full-season recaps between 20 minutes and 4 hours were found.", color = AniLifeColors.MutedForeground)
                        shown.forEach { video -> RecapRow(video) { onVideoSelected(video) } }
                        val remaining = remainingRecapPages(videos.size, page)
                        if (remaining > 0) {
                            TextButton(onClick = onSkip) { Text("More results ($remaining remaining)", color = AniLifeColors.Primary) }
                        }
                    }
                    if (!loading) {
                        TextButton(onClick = onUpdateYtDlp) { Text("Update yt-dlp and retry search", color = AniLifeColors.Primary) }
                    }
                    Text("Episode mashup", color = AniLifeColors.Foreground, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 12.dp))
                    Text("Download the season and create a recap with CC0 music and four normal-speed moments per episode. Requires FFmpeg, substantial storage and time.", color = AniLifeColors.MutedForeground, fontSize = 12.sp)
                    if (!mashupAvailable) Text("Mashups are unavailable in The Cave.", color = AniLifeColors.MutedForeground, fontSize = 12.sp)
                    mashupStatus?.let { Text(it, color = AniLifeColors.MutedForeground, fontSize = 13.sp) }
                    mashupOutput?.let { Text("Saved: $it", color = AniLifeColors.MutedForeground, fontSize = 12.sp) }
                    if (mashupBusy) {
                        TextButton(onClick = onCancelMashup) { Text("Cancel mashup", color = AniLifeColors.Primary) }
                    } else {
                        if (mashupAvailable) TextButton(onClick = onCreateMashup) { Text("Create mashup", color = AniLifeColors.Primary) }
                        if (mashupOutput != null) TextButton(onClick = onPlayMashup) { Text("Play mashup", color = AniLifeColors.Primary) }
                    }
                }
            }
        }
    }
}

internal fun recapPage(videos: List<RecapVideo>, page: Int): List<RecapVideo> =
    videos.drop(page.coerceIn(0, 3) * 5).take(5)

internal fun nextRecapPage(page: Int): Int? = if (page in 0..2) page + 1 else null

internal fun remainingRecapPages(size: Int, page: Int): Int =
    ((size.coerceIn(0, 20) + 4) / 5 - page.coerceIn(0, 3) - 1).coerceAtLeast(0)

@Composable
private fun RecapRow(video: RecapVideo, onClick: () -> Unit) {
    val interaction = remember(video.id) { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    Row(
        Modifier.fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(if (hovered) AniLifeColors.CardHover else Color.Transparent)
            .border(1.dp, if (hovered) AniLifeColors.Border else Color.Transparent, RoundedCornerShape(12.dp))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .pointerHoverIcon(PointerIcon.Hand)
            .padding(10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RemoteImage(
            url = video.thumbnailUrl,
            contentDescription = video.title,
            modifier = Modifier.width(160.dp).height(90.dp).clip(RoundedCornerShape(8.dp)),
        )
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Text(
                video.title,
                color = AniLifeColors.Foreground,
                fontSize = 14.sp,
                lineHeight = 19.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(video.channelName, color = AniLifeColors.MutedForeground, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text("Duration: ${formatRecapDuration(video.durationSeconds)}", color = AniLifeColors.MutedForeground, fontSize = 12.sp)
        }
    }
}

internal fun formatRecapDuration(seconds: Long): String {
    val safe = seconds.coerceAtLeast(0)
    val hours = safe / 3600
    val minutes = (safe % 3600) / 60
    val remainder = safe % 60
    return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, remainder)
    else "%d:%02d".format(minutes, remainder)
}
