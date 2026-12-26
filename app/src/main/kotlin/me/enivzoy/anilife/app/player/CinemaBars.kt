package me.enivzoy.anilife.app.player

import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.inset
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.IntOffset

// Read just two narrow bands inside each edge. Moving slightly in from the edge
// avoids the black border encoded into some streams and most caption text.
internal fun cinemaEdge(
    width: Int,
    height: Int,
    sides: Boolean,
    far: Boolean,
    pixel: (Int, Int) -> Int,
): Color {
    var r = 0
    var g = 0
    var b = 0
    val across = if (sides) width else height
    val along = if (sides) height else width
    repeat(24) { index ->
        val inset = across / (if (index % 2 == 0) 20 else 8)
        val x = if (far) across - 1 - inset else inset
        val y = (2 * index + 1) * along / 48
        val color = if (sides) pixel(x, y) else pixel(y, x)
        r += color ushr 16 and 255
        g += color ushr 8 and 255
        b += color and 255
    }
    return Color(r / 24, g / 24, b / 24)
}

/** Draw-time only. Never retain a frame or schedule work while playback is paused. */
internal class CinemaBars {
    private var sampledAt: Long? = null
    private var sideBars = false
    private var nearColor = Color.Black
    private var farColor = Color.Black
    private var nearBrush: Brush? = null
    private var farBrush: Brush? = null

    fun draw(scope: DrawScope, frame: ImageBitmap, offset: IntOffset) = with(scope) {
        val sides = offset.x > 0
        val now = System.nanoTime()
        val last = sampledAt
        if (sides != sideBars || last == null || now - last >= 125_000_000L) {
            val pixels = frame.asSkiaBitmap()
            fun sample(far: Boolean) = cinemaEdge(frame.width, frame.height, sides, far, pixels::getColor)
            val weight = if (last == null || sides != sideBars) 1f else 0.26f
            nearColor = lerp(nearColor, sample(false), weight)
            farColor = lerp(farColor, sample(true), weight)
            sideBars = sides
            sampledAt = now
            fun brush(color: Color, reverse: Boolean): Brush {
                val colors = listOf(color.copy(alpha = 0.08f), color.copy(alpha = 0.48f))
                val stops = if (reverse) colors.reversed() else colors
                return if (sides) Brush.horizontalGradient(stops) else Brush.verticalGradient(stops)
            }
            nearBrush = brush(nearColor, false)
            farBrush = brush(farColor, true)
        }
        val dx = if (sides) size.width - offset.x else 0f
        val dy = if (sides) 0f else size.height - offset.y
        nearBrush?.let { inset(0f, 0f, dx, dy) { drawRect(it) } }
        farBrush?.let { inset(dx, dy, 0f, 0f) { drawRect(it) } }
    }
}
