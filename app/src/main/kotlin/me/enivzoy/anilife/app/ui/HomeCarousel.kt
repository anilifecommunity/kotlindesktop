package me.enivzoy.anilife.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.gestures.scrollBy
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import me.enivzoy.anilife.app.ui.scroll.rememberScrollController

internal const val HOME_PAGE_SIZE = 21
internal const val HOME_PAGE_LIMIT = 3

@Composable
internal fun <T> HomeCarousel(
	title: String,
	items: List<T>,
	itemKey: (T) -> Any,
	state: LazyListState,
	infinite: Boolean,
	page: Int,
	availablePages: Int,
	onPage: (Int) -> Unit,
	onItemVisible: (Int) -> Unit = {},
	showHandle: Boolean = true,
	handleModifier: Modifier = Modifier,
	rowModifier: Modifier = Modifier,
	dragSource: Boolean = false,
	onPreview: (ImageBitmap) -> Unit = {},
	itemContent: @Composable (T) -> Unit,
) {
	val scope = rememberCoroutineScope()
	val layer = rememberGraphicsLayer()
	LaunchedEffect(dragSource) {
		if (dragSource) {
			withFrameNanos { }
			onPreview(layer.toImageBitmap())
		}
	}
	val controller = rememberScrollController()
	LaunchedEffect(state, items) {
		androidx.compose.runtime.snapshotFlow { state.firstVisibleItemIndex }
			.collect { onItemVisible(it) }
	}
	fun jump(direction: Int) {
		val viewport = state.layoutInfo.viewportSize.width.toFloat().takeIf { it > 0 } ?: 900f
		scope.launch { controller.scrollBy(state, direction * viewport * 0.85f) }
	}
	Column(rowModifier.fillMaxWidth().graphicsLayer { alpha = if (dragSource) 0.35f else 1f }.then(if (dragSource) {
		Modifier.drawWithContent {
			layer.record { this@drawWithContent.drawContent() }
			drawLayer(layer)
		}
	} else Modifier), verticalArrangement = Arrangement.spacedBy(12.dp)) {
		Row(Modifier.fillMaxWidth().padding(horizontal = 32.dp), verticalAlignment = Alignment.CenterVertically) {
			if (showHandle) {
				Box(handleModifier.size(28.dp).pointerHoverIcon(PointerIcon.Hand), contentAlignment = Alignment.Center) {
					Icon(Icons.Rounded.DragHandle, uiText(UiText.HOME_DRAG_SECTION, title), tint = AniLifeColors.MutedForeground, modifier = Modifier.size(18.dp))
				}
				Spacer(Modifier.size(6.dp))
			}
			Text(title, color = AniLifeColors.Foreground, fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
			val pager = if (isGlassTheme) {
				Modifier.glassSurface(if (isLiquidGlass) CircleShape else GlassShapes.control, alpha = 0.42f).padding(4.dp)
			} else Modifier
			Row(pager, verticalAlignment = Alignment.CenterVertically) {
				HomeArrow(Icons.Rounded.ChevronLeft, uiText(UiText.HOME_SCROLL_LEFT), state, -1) { jump(-1) }
				HomeArrow(Icons.Rounded.ChevronRight, uiText(UiText.HOME_SCROLL_RIGHT), state, 1) { jump(1) }
				if (!infinite) {
					(1..HOME_PAGE_LIMIT).forEach { number ->
						val enabled = number <= availablePages
						Box(
							Modifier.size(32.dp).clip(if (isLiquidGlass) CircleShape else RoundedCornerShape(8.dp))
								.background(if (number == page) AniLifeColors.Primary else AniLifeColors.Background.copy(alpha = 0f))
								.clickable(enabled = enabled) { onPage(number) }
								.pointerHoverIcon(PointerIcon.Hand),
							contentAlignment = Alignment.Center,
						) {
							Text(number.toString(), fontSize = 12.sp, color = if (number == page) AniLifeColors.PrimaryForeground else AniLifeColors.MutedForeground.copy(alpha = if (enabled) 1f else 0.35f))
						}
					}
				}
			}
		}
		LazyRow(state = state, contentPadding = PaddingValues(horizontal = 32.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
			itemsIndexed(items, key = { _, item -> itemKey(item) }) { _, item -> itemContent(item) }
		}
	}
}

@Composable
private fun HomeArrow(icon: ImageVector, description: String, state: LazyListState, direction: Int, onClick: () -> Unit) {
	val interaction = remember { MutableInteractionSource() }
	val hovered by interaction.collectIsHoveredAsState()
	val pressed by interaction.collectIsPressedAsState()
	var held by remember { mutableStateOf(false) }
	val speed = with(LocalDensity.current) { 360.dp.toPx() }
	LaunchedEffect(pressed, state, direction, speed) {
		if (pressed) {
			held = false
			delay(300)
			held = true
			var previous = withFrameNanos { it }
			while (true) {
				val now = withFrameNanos { it }
				state.scrollBy(direction * speed * ((now - previous) / 1_000_000_000f).coerceAtMost(0.05f))
				previous = now
			}
		}
	}
	Box(
		Modifier.size(32.dp).clip(if (isLiquidGlass) CircleShape else RoundedCornerShape(8.dp))
			.background(if (hovered) AniLifeColors.CardHover else AniLifeColors.Background.copy(alpha = 0f))
			.clickable(interactionSource = interaction, indication = null) { if (!held) onClick(); held = false }
			.pointerHoverIcon(PointerIcon.Hand),
		contentAlignment = Alignment.Center,
	) {
		Icon(icon, description, tint = if (hovered) AniLifeColors.Foreground else AniLifeColors.MutedForeground, modifier = Modifier.size(18.dp))
	}
}
