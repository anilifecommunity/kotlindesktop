package me.enivzoy.anilife.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.TooltipArea
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.enivzoy.anilife.core.model.AnimeCard

 



@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun AnimePosterCard(
    anime: AnimeCard,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp? = 160.dp,
    upscaled: Boolean = false,
    onEditEntry: (() -> Unit)? = null,
) {
    var menuAt by remember(anime.id) { mutableStateOf<IntOffset?>(null) }
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val zoom by rememberAppFloat(if (hovered) 1.035f else 1f, useSpring = false, durationMillis = 180)
    val ring by animateColorAsState(
        if (hovered) AniLifeColors.Ring.copy(alpha = 0.75f) else Color.Transparent,
        appTween(180),
        label = "poster-ring",
    )
    val shape = RoundedCornerShape(8.dp)
    val tint = remember(anime.color) { parseAnimeColor(anime.color) }

    Column(
        modifier = modifier
            .then(if (width != null) Modifier.width(width) else Modifier)
            .clip(RoundedCornerShape(10.dp))
            .onPointerEvent(PointerEventType.Press, PointerEventPass.Initial) { event ->
                if (event.buttons.isSecondaryPressed) {
                    val position = event.changes.first().position
                    menuAt = IntOffset(position.x.toInt(), position.y.toInt())
                    event.changes.forEach { it.consume() }
                }
            }
            .onPreviewKeyEvent { event ->
                if (event.type == KeyEventType.KeyDown && event.isShiftPressed && event.key == Key.F10) {
                    menuAt = IntOffset.Zero
                    true
                } else false
            }
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .pointerHoverIcon(PointerIcon.Hand),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .clip(shape)
                .background(tint)
                .then(if (ring.alpha > 0f) Modifier.edgeOutline(2.dp, 8.dp, ring) else Modifier),
        ) {
            RemoteImage(
                url = anime.cover,
                contentDescription = anime.title,
                modifier = Modifier
                    .fillMaxSize()
                    .drawWithContent {
                        scale(zoom) { this@drawWithContent.drawContent() }
                    },
                placeholderColor = tint,
            )
            val score = anime.score
            if (score != null) {
                ScoreTag(score, Modifier.align(Alignment.TopEnd).padding(6.dp))
            }
            if (anime.isAdult) {
                AdultTag(Modifier.align(Alignment.TopStart).padding(6.dp))
            }
            val nextAiring = anime.nextAiring
            if (nextAiring != null) {
                NextAiringTag(nextAiring, Modifier.align(Alignment.BottomEnd).padding(6.dp))
            }
            if (upscaled) {
                UpscaledTag(Modifier.align(Alignment.BottomStart).padding(6.dp))
            }
            menuAt?.let { anchor ->
                Box(Modifier.offset { anchor }) {
                    PosterActions(anime.title, onClick, onEditEntry) { menuAt = null }
                }
            }
        }
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            PosterTitle(anime.title, menuAt == null)
            Text(
                text = cardMeta(anime, LocalUiLanguage.current),
                color = AniLifeColors.MutedForeground,
                fontSize = 12.sp,
                lineHeight = 16.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PosterTitle(title: String, showTooltip: Boolean) {
    var clipped by remember(title) { mutableStateOf(false) }
    val label: @Composable () -> Unit = {
        Text(
            text = title,
            color = AniLifeColors.Foreground,
            fontSize = 14.sp,
            lineHeight = 18.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            minLines = 2,
            overflow = TextOverflow.Ellipsis,
            onTextLayout = { clipped = it.hasVisualOverflow },
        )
    }
    if (clipped && showTooltip) {
        TooltipArea(tooltip = {
            Text(
                title,
                Modifier.widthIn(max = 320.dp).clip(RoundedCornerShape(8.dp))
                    .background(AniLifeColors.Card.copy(alpha = 1f))
                    .border(1.dp, AniLifeColors.Border, RoundedCornerShape(8.dp))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                color = AniLifeColors.CardForeground,
                fontSize = 13.sp,
                lineHeight = 18.sp,
            )
        }) { label() }
    } else label()
}

@Composable
private fun PosterActions(title: String, onOpen: () -> Unit, onEdit: (() -> Unit)?, dismiss: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    var copyFailed by remember { mutableStateOf(false) }
    AppDropdownMenu(expanded = true, onDismissRequest = dismiss) {
        if (onEdit != null) PosterAction(UiText.DETAIL_EDIT, Icons.Rounded.Edit) { dismiss(); onEdit() }
        PosterAction(UiText.POSTER_OPEN, Icons.Rounded.Info) { dismiss(); onOpen() }
        PosterAction(UiText.POSTER_COPY, Icons.Rounded.ContentCopy) {
            try {
                clipboard.setText(AnnotatedString(title))
                dismiss()
            } catch (_: IllegalStateException) {
                copyFailed = true
            }
        }
        if (copyFailed) Text(uiText(UiText.POSTER_COPY_FAILED), Modifier.padding(12.dp), fontSize = 12.sp, color = AniLifeColors.Destructive)
    }
}

@Composable
private fun PosterAction(label: UiText, icon: ImageVector, onClick: () -> Unit) {
    DropdownMenuItem(
        modifier = Modifier.height(36.dp),
        text = { Text(uiText(label), color = AniLifeColors.CardForeground, fontSize = 13.sp) },
        leadingIcon = { Icon(icon, null, Modifier.size(16.dp), tint = AniLifeColors.MutedForeground) },
        onClick = onClick,
    )
}

@Composable
fun PosterSkeleton(modifier: Modifier = Modifier, width: Dp? = 160.dp) {
    Column(
        modifier = modifier.then(if (width != null) Modifier.width(width) else Modifier),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Shimmer(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f),
            shape = RoundedCornerShape(8.dp),
        )
        Shimmer(
            modifier = Modifier
                .fillMaxWidth(0.8f)
                .height(14.dp),
            shape = RoundedCornerShape(4.dp),
        )
        Shimmer(
            modifier = Modifier
                .fillMaxWidth(0.55f)
                .height(11.dp),
            shape = RoundedCornerShape(4.dp),
        )
        Spacer(Modifier.height(2.dp))
    }
}

