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
import androidx.compose.foundation.layout.BoxScope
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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.dropShadow
import androidx.compose.ui.graphics.shadow.Shadow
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
import com.kashif_e.backdrop.backdrops.layerBackdrop
import com.kashif_e.backdrop.backdrops.rememberLayerBackdrop
import me.enivzoy.anilife.app.ui.theme.LocalAppearance
import me.enivzoy.anilife.core.model.AnimeCard

 



@Composable
fun AnimePosterCard(
    anime: AnimeCard,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp? = 160.dp,
    upscaled: Boolean = false,
    onEditEntry: (() -> Unit)? = null,
) = AnimePosterTile(anime, onClick, modifier, width, upscaled, onEditEntry)

@OptIn(ExperimentalComposeUiApi::class)
internal fun Modifier.posterContext(onMenu: (IntOffset) -> Unit): Modifier =
    onPointerEvent(PointerEventType.Press, PointerEventPass.Initial) { event ->
        if (event.buttons.isSecondaryPressed) {
            val position = event.changes.first().position
            onMenu(IntOffset(position.x.toInt(), position.y.toInt()))
            event.changes.forEach { it.consume() }
        }
    }.onPreviewKeyEvent { event ->
        if (event.type == KeyEventType.KeyDown && event.isShiftPressed && event.key == Key.F10) {
            onMenu(IntOffset.Zero)
            true
        } else false
    }

@Composable
internal fun AnimePosterTile(
    anime: AnimeCard,
    onClick: () -> Unit,
    modifier: Modifier,
    width: Dp? = null,
    upscaled: Boolean = false,
    onEditEntry: (() -> Unit)? = null,
    preview: Boolean = false,
    hoverTint: Color? = null,
    overlay: (@Composable BoxScope.() -> Unit)? = null,
) {
    var menuAt by remember(anime.id) { mutableStateOf<IntOffset?>(null) }
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val zoom by rememberAppFloat(if (hovered) 1.035f else 1f, useSpring = false, durationMillis = 180)
    val ring by animateColorAsState(
        if (hovered) AniLifeColors.Ring.copy(alpha = if (hoverTint == null) .75f else .58f) else Color.Transparent,
        appTween(180),
        label = "poster-ring",
    )
    val shape = RoundedCornerShape(8.dp)
    val tint = remember(anime.color) { parseAnimeColor(anime.color) }

    Column(
        modifier = modifier
            .then(if (width != null) Modifier.width(width) else Modifier)
            .coverAnchor(anime, onClick, menuAt == null)
            // The cover clips its own contents. Clipping the whole tile cuts off its halo.
            .then(if (hoverTint == null) Modifier.clip(RoundedCornerShape(10.dp)) else Modifier)
            .posterContext { menuAt = it }
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .pointerHoverIcon(PointerIcon.Hand),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(2f / 3f)
                .then(
                    if (hoverTint != null && hoverTint.alpha > 0f && ring.alpha > 0f) {
                        Modifier.dropShadow(shape, Shadow(radius = 8.dp, color = hoverTint.copy(alpha = ring.alpha * .8f)))
                    } else Modifier,
                )
                .clip(shape)
                .background(tint)
                .then(if (ring.alpha > 0f) Modifier.edgeOutline(if (hoverTint == null) 2.dp else 1.dp, 8.dp, ring) else Modifier),
        ) {
            // Attach a sampling layer only to the inspected poster. Keep the image in the
            // same composition slot so hovering never restarts artwork requests.
            val backdrop = if (preview && isGlassTheme && !LocalAppearance.current.performanceMode) {
                rememberLayerBackdrop()
            } else null
            RemoteImage(
                url = anime.cover,
                contentDescription = anime.title,
                modifier = Modifier
                    .fillMaxSize()
                    .then(if (backdrop != null) Modifier.layerBackdrop(backdrop) else Modifier)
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
            if (nextAiring != null && !preview) {
                NextAiringTag(nextAiring, Modifier.align(Alignment.BottomEnd).padding(6.dp))
            }
            if (upscaled) {
                UpscaledTag(Modifier.align(Alignment.BottomStart).padding(6.dp))
            }
            if (overlay != null) {
                CompositionLocalProvider(LocalGlassBackdrop provides backdrop) { overlay() }
            }
            menuAt?.let { anchor ->
                Box(Modifier.offset { anchor }) {
                    PosterActions(anime, onClick, onEditEntry) { menuAt = null }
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
internal fun PosterActions(anime: AnimeCard, onOpen: () -> Unit, onEdit: (() -> Unit)?, dismiss: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    var copyFailed by remember { mutableStateOf(false) }
    val commands = LocalCoverCommands.current
    fun run(action: CoverAction) {
        dismiss()
        commands?.perform(action, anime)
    }
    AppDropdownMenu(expanded = true, onDismissRequest = dismiss) {
        if (commands != null) {
            if (anime.status != "NOT_YET_RELEASED" && anime.status != "CANCELLED") {
                PosterAction(UiText.COVER_WATCH, Icons.Rounded.PlayArrow) { run(CoverAction.Watch) }
            }
            if (!commands.cave && !commands.settings.caveIncognito && !anime.isAdult) {
                PosterAction(UiText.COVER_READ, Icons.AutoMirrored.Rounded.MenuBook) { run(CoverAction.Read) }
            }
        }
        if (onEdit != null) {
            PosterAction(UiText.DETAIL_EDIT, Icons.Rounded.Edit) { dismiss(); onEdit() }
        } else if (commands != null) {
            if (commands.listed(anime)) PosterAction(UiText.DETAIL_EDIT, Icons.Rounded.Edit) { run(CoverAction.Edit) }
            else PosterAction(UiText.COVER_ADD, Icons.Rounded.Add) { run(CoverAction.Add) }
        }
        PosterAction(UiText.POSTER_OPEN, Icons.Rounded.Info) { dismiss(); onOpen() }
        PosterAction(UiText.POSTER_COPY, Icons.Rounded.ContentCopy) {
            try {
                clipboard.setText(AnnotatedString(anime.title))
                dismiss()
            } catch (_: IllegalStateException) {
                copyFailed = true
            }
        }
        if (commands != null && !commands.settings.offlineMode) {
            PosterAction(UiText.COVER_REFRESH, Icons.Rounded.Refresh) { run(CoverAction.Refresh) }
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

