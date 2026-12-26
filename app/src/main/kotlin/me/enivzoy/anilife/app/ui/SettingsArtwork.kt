package me.enivzoy.anilife.app.ui

import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.unit.dp
import org.jetbrains.skia.Image

internal object SettingsArtwork {
    val logo by lazy {
        val bytes = checkNotNull(javaClass.getResourceAsStream("/anilife-about.png")).use { it.readBytes() }
        Image.makeFromEncoded(bytes).use { it.toComposeImageBitmap() }
    }
}

// Anchor the landscape to the right edge. Keep the moon round even on very wide windows.
internal fun Modifier.moonlitBackdrop(base: Color, accent: Color) = drawWithCache {
    val w = size.width
    val h = size.height
    val span = minOf(w, h * 4.6f)
    fun point(x: Float, y: Float) = Offset(w - span * (1 - x), h * y)
    val moon = point(.73f, .39f)
    val radius = minOf(h * .184f, span * .082f)
    val glow = Brush.radialGradient(
        listOf(accent.copy(alpha = .44f), accent.copy(alpha = .11f), accent.copy(alpha = 0f)),
        moon, radius * 3.8f,
    )
    val fade = Brush.horizontalGradient(listOf(base, base.copy(alpha = 0f)), w - span, w - span * .36f)
    fun ridge(vararg peaks: Pair<Float, Float>) = Path().apply {
        moveTo(w - span, h)
        for ((x, y) in peaks) {
            val p = point(x, y)
            lineTo(p.x, p.y)
        }
        lineTo(w, h)
        close()
    }
    val far = ridge(0f to .7f, .28f to .4f, .4f to .61f, .49f to .52f, .52f to .54f,
        .61f to .36f, .67f to .48f, .7f to .46f, .79f to .59f, .93f to .31f, 1f to .42f)
    val near = ridge(0f to .44f, .32f to .63f, .45f to .56f, .6f to .75f, .76f to .57f,
        .81f to .59f, .94f to .43f, 1f to .36f)
    val shore = ridge(0f to .51f, .38f to .69f, .52f to .73f, .69f to .91f, .88f to .72f, 1f to .65f)
    val stars = listOf(point(.37f, .18f), point(.44f, .38f), point(.57f, .12f),
        point(.63f, .24f), point(.83f, .19f), point(.92f, .1f), point(.52f, .28f))
    val ink = lerp(base, accent, .045f)
    val starSize = 1.dp.toPx()
    onDrawBehind {
        drawRect(base)
        drawRect(glow)
        stars.forEachIndexed { index, star ->
            drawCircle(accent.copy(alpha = .75f), starSize * if (index % 2 == 0) 1.25f else .72f, star)
        }
        drawCircle(accent.copy(alpha = .14f), radius * 1.14f, moon)
        drawCircle(accent, radius, moon)
        drawPath(far, lerp(base, accent, .25f))
        drawPath(near, lerp(base, accent, .13f))
        drawPath(shore, ink)
        drawRect(fade)
    }
}
