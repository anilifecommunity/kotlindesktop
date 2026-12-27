package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.material3.Text
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.foundation.background
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import me.enivzoy.anilife.app.ui.AniLifeColors
import me.enivzoy.anilife.app.player.TimelinePreview
import kotlin.math.roundToLong

internal fun timelineSpan(window: me.enivzoy.anilife.core.model.Window?, duration: Double): Pair<Float, Float>? {
    if (window == null || !window.isValid || !duration.isFinite() || duration <= 0 ||
        !window.start.isFinite() || !window.end.isFinite() || window.start < 0 || window.start >= duration
    ) return null
    return (window.start / duration).toFloat() to (window.end / duration).coerceAtMost(1.0).toFloat()
}

internal fun timelinePosition(x: Float, width: Int, inset: Float, duration: Double): Double? {
    if (width <= inset * 2 || !x.isFinite() || !duration.isFinite() || duration <= 0) return null
    return ((x - inset) / (width - 2 * inset)).coerceIn(0f, 1f) * duration
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun PlayerSeekBar(
    positionSeconds: Double,
    durationSeconds: Double,
    onSeek: (Double) -> Unit,
    modifier: Modifier = Modifier,
    trackHeight: Dp = 4.dp,
    skipTimes: me.enivzoy.anilife.core.model.SkipTimes? = null,
    touchHeight: Dp = 30.dp,
    enabled: Boolean = true,
    onScrubChange: (Double?) -> Unit = {},
    previews: TimelinePreview? = null,
    bufferedSeconds: Double = 0.0,
) {
    var dragging by remember(enabled) { mutableStateOf<Double?>(null) }
    var hovering by remember(enabled) { mutableStateOf<Double?>(null) }
    val seek by rememberUpdatedState(onSeek)
    val scrub by rememberUpdatedState(onScrubChange)
    val duration by rememberUpdatedState(durationSeconds.takeIf { it.isFinite() && it > 0.0 } ?: 0.0)
    val fraction = (dragging ?: positionSeconds.takeIf(Double::isFinite).orZero())
        .let { if (duration > 0.0) (it / duration).coerceIn(0.0, 1.0).toFloat() else 0f }
    val trackColor = Color.White.copy(alpha = if (enabled && duration > 0.0) 0.30f else 0.14f)
    val playedColor = Color.White.copy(alpha = if (enabled && duration > 0.0) 0.92f else 0.2f)

    BoxWithConstraints(modifier.fillMaxWidth().height(touchHeight + 18.dp)) {
        val density = LocalDensity.current
        val insetPx = with(density) { 6.dp.toPx() }
        val widthPx = constraints.maxWidth
        fun secondsAt(x: Float) = if (enabled) timelinePosition(x, widthPx, insetPx, duration) else null
        val barModifier = Modifier.matchParentSize()
            .onPointerEvent(PointerEventType.Move) {
                hovering = it.changes.firstOrNull()?.let { change -> secondsAt(change.position.x) }
            }
            .onPointerEvent(PointerEventType.Exit) { hovering = null }
            .pointerInput(enabled, duration > 0, widthPx, insetPx) {
                if (!enabled || duration <= 0) return@pointerInput
                // One captured gesture covers the entire timeline, including unbuffered
                // positions. Never issue a stream seek for each mouse move.
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val start = secondsAt(down.position.x) ?: return@awaitEachGesture
                    down.consume()
                    dragging = start
                    scrub(start)
                    try {
                        while (true) {
                            val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                            if (change.isConsumed) break
                            val target = secondsAt(change.position.x) ?: break
                            change.consume()
                            if (!change.pressed) {
                                seek(target)
                                break
                            }
                            dragging = target
                            scrub(target)
                        }
                    } finally {
                        dragging = null
                        scrub(null)
                    }
                }
            }
        Box(barModifier, contentAlignment = Alignment.BottomCenter) {
            val opening = timelineSpan(skipTimes?.intro, duration)
            val ending = timelineSpan(skipTimes?.outro?.takeIf { outroIsCredits(it, duration) }, duration)
            Canvas(Modifier.fillMaxWidth().height(touchHeight)) {
                val inset = 6.dp.toPx()
                val left = inset
                val right = (size.width - inset).coerceAtLeast(left)
                val y = size.height / 2f
                val stroke = if (dragging != null) (trackHeight.toPx() * 1.7f).coerceAtLeast(8.dp.toPx()) else trackHeight.toPx().coerceAtLeast(4.dp.toPx())
                drawLine(trackColor, Offset(left, y), Offset(right, y), stroke, StrokeCap.Round)
                if (duration > 0 && bufferedSeconds > 0 && positionSeconds.isFinite()) {
                    val start = (positionSeconds / duration).coerceIn(0.0, 1.0).toFloat()
                    val end = ((positionSeconds + bufferedSeconds) / duration).coerceIn(0.0, 1.0).toFloat()
                    drawLine(Color.White.copy(alpha = 0.38f), Offset(left + (right - left) * start, y),
                        Offset(left + (right - left) * end, y), stroke, StrokeCap.Round)
                }
                val x = left + (right - left) * fraction
                if (duration > 0.0) drawLine(playedColor, Offset(left, y), Offset(x, y), stroke, StrokeCap.Round)
                fun mark(span: Pair<Float, Float>?, color: Color) {
                    if (span == null) return
                    drawLine(color, Offset(left + (right - left) * span.first, y),
                        Offset(left + (right - left) * span.second, y), stroke, StrokeCap.Butt)
                }
                mark(opening, Color(0xFFFFCF73))
                mark(ending, Color(0xFF99BEFF))
                drawCircle(playedColor, if (dragging != null) 7.dp.toPx() else 4.dp.toPx(), Offset(x, y))
            }
        }
        (dragging ?: hovering)?.takeIf { enabled && duration > 0 }?.let { preview ->
            val second = preview.coerceIn(0.0, (duration - 0.1).coerceAtLeast(0.0)).toInt()
            var image by remember(previews, second) { mutableStateOf<ImageBitmap?>(previews?.cached(second)) }
            // Cancel a pending decoder even if the drag starts within the same second.
            val draggingNow = dragging != null
            LaunchedEffect(previews, second, draggingNow) {
                image = if (draggingNow) previews?.cached(second) else previews?.at(second)
            }
            val bubbleWidth = if (image == null) 84.dp else 160.dp
            val thumbX = (6.dp + (maxWidth - 12.dp) * (preview / duration).toFloat() - bubbleWidth / 2)
                .coerceIn(0.dp, (maxWidth - bubbleWidth).coerceAtLeast(0.dp))
            Column(
                Modifier.align(Alignment.BottomStart).offset(x = thumbX, y = -touchHeight)
                    .wrapContentSize(Alignment.BottomStart, unbounded = true).width(bubbleWidth)
                    .clip(RoundedCornerShape(8.dp))
                    .background(Brush.verticalGradient(listOf(AniLifeColors.SeekBarTop, AniLifeColors.SeekBarBottom)))
                    .padding(2.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                image?.let { Image(it, null, Modifier.fillMaxWidth().height(88.dp)) }
                Text(formatPlayerTime(preview), Modifier.padding(vertical = 3.dp),
                    color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
        }
    }
}

private fun Double?.orZero(): Double = this ?: 0.0

internal fun formatPlayerTime(seconds: Double): String {
    val total = seconds.takeIf(Double::isFinite)?.coerceAtLeast(0.0)?.roundToLong() ?: 0L
    val hours = total / 3600
    val minutes = (total % 3600) / 60
    val remainder = total % 60
    return if (hours > 0) "%d:%02d:%02d".format(hours, minutes, remainder)
    else "%02d:%02d".format(minutes, remainder)
}

