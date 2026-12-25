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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.AlignmentLine
import androidx.compose.ui.layout.HorizontalAlignmentLine
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import me.enivzoy.anilife.app.ui.theme.LocalAppearance
import kotlin.math.abs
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
    if (LocalAppearance.current.reducedMotion || LocalReducedMotion.current) return this
    val pressure by liquidSpring(if (pressed) 1f else 0f, stiffness = 1300f, damping = 0.55f)
    val lift by liquidSpring(if (hovered) 1f else 0f)
    return graphicsLayer {
        scaleX = 1f + 0.035f * lift - 0.045f * pressure
        scaleY = 1f + 0.035f * lift - 0.105f * pressure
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
