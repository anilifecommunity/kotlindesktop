package me.enivzoy.anilife.app.ui

import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.graphics.graphicsLayer
import me.enivzoy.anilife.app.player.VideoCanvas
import me.enivzoy.anilife.core.model.statusLabel
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.enivzoy.anilife.core.model.AnimeCard
import me.enivzoy.anilife.core.model.formatLabel
import me.enivzoy.anilife.core.model.seasonLabel
import kotlinx.coroutines.delay

 



@Composable
fun Hero(
    items: List<AnimeCard>,
    loading: Boolean,
    onOpen: (Long) -> Unit,
    modifier: Modifier = Modifier,
    synopsis: String? = null,
    loadedDetail: me.enivzoy.anilife.core.model.AnimeDetail? = null,
) {
    if (loading) {
        Shimmer(
            modifier = modifier
                .fillMaxWidth()
                .height(416.dp),
            shape = RoundedCornerShape(0.dp),
        )
        return
    }
    if (items.isEmpty()) return

    var index by remember(items) { mutableIntStateOf(0) }
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    var menuAt by remember { mutableStateOf<IntOffset?>(null) }
    val inspecting = hovered && LocalCoverPreviews.current != null
    LaunchedEffect(items.size, index, inspecting, menuAt) {
        if (items.size > 1 && !inspecting && menuAt == null) {
            delay(8_000)
            index = (index + 1) % items.size
        }
    }

    val current = items[index % items.size]
    val expanded = delayedCoverHover(current.id, inspecting && menuAt == null)
    val expansion by rememberAppFloat(if (expanded) 1f else 0f, useSpring = false, durationMillis = 240)
    val detail = if (expanded) loadedDetail?.takeIf { it.id == current.id } ?: rememberCoverDetail(current) else null
    val frames = rememberTrailerVideo(detail)
    val commands = LocalCoverCommands.current
    fun watch() {
        if (commands == null || current.status == "NOT_YET_RELEASED" || current.status == "CANCELLED") onOpen(current.id)
        else commands.perform(CoverAction.Watch, current)
    }
    val tint = remember(current.color) { parseAnimeColor(current.color) }
    val glass = isGlassTheme
    val liquid = isLiquidGlass
    val frame = if (glass) {
        modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, top = 14.dp)
            .height((300 + expansion * 38).dp).clip(if (liquid) RoundedCornerShape(30.dp) else GlassShapes.toolbar)
    } else {
        modifier.fillMaxWidth().height((240 + expansion * 38).dp).clipToBounds()
    }
    ArtworkBackdrop(
        modifier = frame.background(tint).hoverable(interaction).posterContext { menuAt = it },
        source = {
            Crossfade(targetState = current, animationSpec = appTween(900), label = "hero-artwork") { anime ->
                RemoteImage(
                    url = anime.banner ?: anime.cover,
                    contentDescription = anime.title,
                    modifier = Modifier.fillMaxSize().graphicsLayer { scaleX = 1f + expansion * .04f; scaleY = scaleX },
                    placeholderColor = parseAnimeColor(anime.color),
                    ambientArtwork = anime.id == current.id,
                )
            }
        },
    ) {
        if (frames != null) {
            VideoCanvas(frames, Modifier.align(Alignment.CenterEnd).fillMaxWidth(.55f)
                .padding(8.dp).clip(RoundedCornerShape(14.dp)).fillMaxSize())
        }
        menuAt?.let { at ->
            Box(Modifier.offset { at }) { PosterActions(current, { onOpen(current.id) }, null) { menuAt = null } }
        }
        if (!glass) HeroScrim()
        val info = if (glass) {
            Modifier.align(Alignment.CenterStart).then(if (frames != null) Modifier.fillMaxWidth(.45f) else Modifier)
                .padding(18.dp).widthIn(max = 490.dp)
                .glassSurface(shape = if (liquid) RoundedCornerShape(24.dp) else GlassShapes.grouped, alpha = 0.84f, elevation = 10.dp)
                .padding(horizontal = 22.dp, vertical = 16.dp)
        } else {
            Modifier.align(Alignment.BottomStart).then(if (frames != null) Modifier.fillMaxWidth(.45f) else Modifier)
                .padding(horizontal = 32.dp, vertical = 14.dp).widthIn(max = 680.dp)
        }
        Column(
            modifier = info,
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOfNotNull(
                    if (expanded) statusLabel(detail?.status ?: current.status) else null,
                    formatLabel(current.format),
                    seasonLabel(current.season, current.year),
                    current.score?.let { "${it.toInt()}%" },
                ).forEach { label ->
                    Chip(text = label, container = AniLifeColors.ChipOverlay)
                }
            }

            Text(
                text = current.title,
                color = AniLifeColors.Foreground,
                fontSize = if (glass) 30.sp else 34.sp,
                lineHeight = if (glass) 34.sp else 38.sp,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )

            if (current.genres.isNotEmpty()) {
                Text(
                    text = (current.genres + detail?.tags.orEmpty().filterNot { it in detail?.spoilerTags.orEmpty() }.take(2)).joinToString(" · "),
                    color = if (glass) AniLifeColors.Foreground.copy(alpha = 0.92f) else AniLifeColors.MutedForeground,
                    fontSize = 14.sp,
                    lineHeight = 20.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (!synopsis.isNullOrBlank()) {
                Text(
                    text = synopsis,
                    color = if (glass) AniLifeColors.Foreground.copy(alpha = 0.84f) else AniLifeColors.MutedForeground.copy(alpha = 0.85f),
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            if (glass) {
                Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    GlassButton(
                        onClick = { watch() },
                        shape = if (liquid) CircleShape else GlassShapes.control,
                        accent = true,
                        leadingIcon = Icons.Rounded.PlayArrow,
                    ) {
                        Text("Watch now", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                    GlassButton(
                        onClick = { onOpen(current.id) },
                        shape = if (liquid) CircleShape else GlassShapes.control,
                        leadingIcon = Icons.Rounded.Info,
                    ) {
                        Text("Details", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            } else Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = { watch() },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.height(44.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp, vertical = 0.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AniLifeColors.Primary,
                        contentColor = AniLifeColors.PrimaryForeground,
                    ),
                ) {
                    Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Watch now", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
                Button(
                    onClick = { onOpen(current.id) },
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.height(44.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp, vertical = 0.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AniLifeColors.Secondary,
                        contentColor = AniLifeColors.Foreground,
                    ),
                ) {
                    Icon(Icons.Rounded.Info, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Details", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            if (!glass || items.size > 1) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                items.forEachIndexed { i, item ->
                    val width by animateDpAsState(if (i == index) 32.dp else 16.dp, appTween(220), label = "hero-dot")
                    Box(
                        modifier = Modifier
                            .height(4.dp)
                            .width(width)
                            .clip(CircleShape)
                            .background(if (i == index) AniLifeColors.Primary else AniLifeColors.MutedForeground.copy(alpha = 0.4f))
                            .clickable { index = i }
                            .pointerHoverIcon(PointerIcon.Hand),
                    )
                }
            }
        }
    }
}

@Composable
private fun HeroScrim() {
    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.horizontalGradient(
                    0f to AniLifeColors.Background,
                    0.34f to AniLifeColors.Background.copy(alpha = 0.9f),
                    0.62f to AniLifeColors.Background.copy(alpha = 0.35f),
                    0.82f to AniLifeColors.Background.copy(alpha = 0f),
                ),
            ),
    )
    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0f to AniLifeColors.Background.copy(alpha = 0f),
                    0.55f to AniLifeColors.Background.copy(alpha = 0f),
                    1f to AniLifeColors.Background,
                ),
            ),
    )
}
