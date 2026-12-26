package me.enivzoy.anilife.app.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEvent
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.HorizontalAlignmentLine
import androidx.compose.ui.layout.layout
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.PointerInputModifierNode
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import me.enivzoy.anilife.app.ui.theme.LocalAppearance
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.roundToInt

@Composable
internal fun liquidSpring(target: Float, stiffness: Float = 650f, damping: Float = 0.72f): State<Float> {
    if (LocalAppearance.current.reducedMotion || LocalReducedMotion.current) {
        return rememberUpdatedState(target)
    }
    return animateFloatAsState(target, spring(dampingRatio = damping, stiffness = stiffness), label = "liquid")
}

@Composable
internal fun Modifier.liquidPress(hovered: Boolean, pressed: Boolean): Modifier {
    val appearance = LocalAppearance.current
    if (appearance.performanceMode || appearance.reducedMotion || LocalReducedMotion.current) return this
    val pressure by liquidSpring(if (pressed) 1f else 0f, stiffness = 1050f, damping = 0.62f)
    val lift by liquidSpring(if (hovered) 1f else 0f, stiffness = 580f, damping = 0.8f)
    return graphicsLayer {
        // A wide pill should only grow a few pixels, even in a full-width row.
        val aspect = (size.height / size.width.coerceAtLeast(1f)).coerceAtMost(1f)
        scaleX = 1f + aspect * (0.042f * lift - 0.030f * pressure)
        scaleY = 1f + 0.032f * lift - 0.094f * pressure
    }
}

@Composable
internal fun Modifier.liquidGlint(shape: Shape, enabled: Boolean = true): Modifier {
    val appearance = LocalAppearance.current
    if (!enabled || !isLiquidGlass || appearance.performanceMode || appearance.reducedMotion ||
        LocalReducedMotion.current || appearance.glassHighlightIntensity <= 0f
    ) return this
    return then(GlintElement(shape, appearance.glassHighlightIntensity))
}

private data class GlintElement(val shape: Shape, val light: Float) : ModifierNodeElement<GlintNode>() {
    override fun create() = GlintNode(this)
    override fun update(node: GlintNode) { node.spec = this }
}

// Only invalidate drawing while the reflection moves. Mouse events never restart
// the animation, recompose the control or change the backdrop shader's uniforms.
private class GlintNode(var spec: GlintElement) : Modifier.Node(), DrawModifierNode, PointerInputModifierNode {
    private var target = Offset.Zero
    private var point = Offset.Zero
    private var strength = 0f
    private var inside = false
    private var animation: Job? = null

    override fun onPointerEvent(pointerEvent: PointerEvent, pass: PointerEventPass, bounds: IntSize) {
        if (pass != PointerEventPass.Main) return
        when (pointerEvent.type) {
            PointerEventType.Enter, PointerEventType.Move -> {
                val p = pointerEvent.changes.firstOrNull()?.position ?: return
                if (!p.x.isFinite() || !p.y.isFinite()) return
                // A pressed control can still receive drag events beyond its bounds.
                inside = p.x >= 0f && p.x < bounds.width && p.y >= 0f && p.y < bounds.height
                if (inside) {
                    target = p
                    if (strength == 0f) point = p
                }
            }
            PointerEventType.Exit -> inside = false
            else -> return
        }
        if (animation?.isActive == true) return
        if (point == target && strength == desiredStrength) return
        animation = coroutineScope.launch {
            var last = withFrameNanos { it }
            do {
                val now = withFrameNanos { it }
                val ms = (now - last) / 1_000_000f
                last = now
                val goal = desiredStrength
                val fadeMillis = if (inside) 42f else 62f
                point += (target - point) * (1f - exp(-ms / 32f))
                strength += (goal - strength) * (1f - exp(-ms / fadeMillis))
                if ((target - point).getDistanceSquared() < 0.25f) point = target
                if (abs(goal - strength) < 0.01f) strength = goal
                invalidateDraw()
            } while (strength != goal || point != target)
        }
    }

    private val desiredStrength get() = if (inside) 1f else 0f

    override fun onCancelPointerInput() {
        animation?.cancel()
        inside = false
        strength = 0f
        if (isAttached) invalidateDraw()
    }

    override fun onDetach() = onCancelPointerInput()
    override fun onReset() = onCancelPointerInput()

    override fun ContentDrawScope.draw() {
        drawContent()
        if (strength == 0f || size.minDimension <= 0f) return
        val outline = spec.shape.createOutline(size, layoutDirection, this)
        val radius = minOf(84.dp.toPx(), size.minDimension * 1.35f)
        val key = Brush.radialGradient(
            0f to Color.White, 0.48f to Color(0x94DAF2FF), 1f to Color(0x00DAF2FF),
            center = point, radius = radius,
        )
        val light = strength * spec.light
        drawOutline(outline, key, alpha = light * 0.14f)
        drawOutline(outline, key, alpha = light * 0.16f, style = Stroke(6.dp.toPx()))
        drawOutline(outline, key, alpha = (light * 0.86f).coerceAtMost(1f), style = Stroke(2.4.dp.toPx()))
    }
}

// A nested icon (for example, Notifications with its unread badge) contributes its
// actual position through the layout tree, including padding, gaps and spacers.
private val SelectionTop = HorizontalAlignmentLine { first, second -> minOf(first, second) }

internal fun Modifier.glassAnchor(): Modifier = layout { measurable, constraints ->
    val child = measurable.measure(constraints)
    layout(child.width, child.height, mapOf(SelectionTop to 0)) { child.place(0, 0) }
}

/** The lens and its targets scroll together. Only the lens moves between selections. */
@Composable
internal fun GlassSelectionColumn(
    modifier: Modifier,
    lensHeight: Dp,
    lensWidth: Dp? = null,
    accent: Color = AniLifeColors.Primary,
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    horizontalAlignment: Alignment.Horizontal = Alignment.Start,
    content: @Composable ColumnScope.() -> Unit,
) {
    if (!isGlassTheme) {
        Column(modifier, verticalArrangement, horizontalAlignment, content)
        return
    }
    var target by remember { mutableIntStateOf(AlignmentLine.Unspecified) }
    Box(modifier, contentAlignment = Alignment.TopCenter) {
        if (target != AlignmentLine.Unspecified) {
            val marker = Modifier.then(if (lensWidth == null) Modifier.fillMaxWidth() else Modifier.width(lensWidth))
                .height(lensHeight)
            if (isLiquidGlass) {
                // Two springs stretch the lens along its path. Limit the effect on longer jumps.
                val lead by liquidSpring(target.toFloat(), stiffness = 540f, damping = 0.87f)
                val tail by liquidSpring(target.toFloat(), stiffness = 285f, damping = 0.85f)
                Box(
                    marker.offset { IntOffset(0, ((lead + tail) * 0.5f).roundToInt()) }
                        .graphicsLayer {
                            val stretch = (abs(lead - tail) / size.height.coerceAtLeast(1f)).coerceAtMost(0.55f)
                            scaleY = 1f + stretch
                            scaleX = 1f - stretch * (if (lensWidth == null) 0.04f else 0.24f)
                        }
                        .glassSurface(CircleShape, alpha = 0.6f, accent = accent),
                )
            } else {
                val position by frostedTransition(target.toFloat(), duration = 220)
                Box(
                    marker.offset { IntOffset(0, position.roundToInt()) }
                        .glassSurface(GlassShapes.control, alpha = 0.46f, accent = accent),
                )
            }
        }
        Column(
            Modifier.fillMaxWidth().layout { measurable, constraints ->
                val column = measurable.measure(constraints)
                val top = column[SelectionTop]
                layout(column.width, column.height) {
                    target = top
                    column.place(0, 0)
                }
            },
            verticalArrangement = verticalArrangement,
            horizontalAlignment = horizontalAlignment,
            content = content,
        )
    }
}
