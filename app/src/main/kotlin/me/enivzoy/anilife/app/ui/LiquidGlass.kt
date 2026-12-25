package me.enivzoy.anilife.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.onPointerEvent
import androidx.compose.ui.unit.dp
import com.kashif_e.backdrop.Backdrop
import com.kashif_e.backdrop.BackdropEffectScope
import com.kashif_e.backdrop.drawBackdrop
import com.kashif_e.backdrop.effects.blur
import com.kashif_e.backdrop.platform.PlatformCapabilities
import me.enivzoy.anilife.app.ui.theme.LocalAppearance
import me.enivzoy.anilife.app.ui.theme.ThemeMode
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.RuntimeEffect
import org.jetbrains.skia.RuntimeShaderBuilder

internal val isLiquidGlass: Boolean
    @Composable get() = LocalAppearance.current.themeMode == ThemeMode.LIQUID_GLASS

// Only the artwork is filtered. The centre is a single sample, with a curved lens and
// a small wavelength split confined to the perimeter. Radii run clockwise from top left.
private const val LIQUID_LENS = """
uniform shader content;
uniform float2 halfSize;
uniform float2 origin;
uniform float4 radii;
uniform float width;
uniform float light;
uniform float pressure;

half4 main(float2 xy) {
    float2 p = xy - origin;
    float r = p.y < 0.0 ? (p.x < 0.0 ? radii.x : radii.y) : (p.x < 0.0 ? radii.w : radii.z);
    float2 q = abs(p) - halfSize + r;
    float2 arc = max(q, float2(0));
    float d = r - length(arc) - min(max(q.x, q.y), 0.0);
    if (d >= width) return content.eval(xy);

    float2 axis = q.x > q.y ? float2(1, 0) : float2(0, 1);
    float2 normal = sign(p) * (length(arc) > 0.001 ? normalize(arc) : axis);
    float t = clamp(1.0 - d / width, 0.0, 1.0);
    float bend = t * t * (1.0 + 0.65 * t);
    float2 samplePoint = xy - normal * (width * (0.68 + 0.24 * pressure) * bend);
    float2 dispersion = normal * (width * 0.052 * bend);
    half4 c = content.eval(samplePoint);
    c.r = content.eval(samplePoint - dispersion).r;
    c.b = content.eval(samplePoint + dispersion).b;

    float incidence = dot(normal, normalize(float2(-0.60 + 1.20 * pressure, -0.80)));
    float glint = pow(abs(incidence), 4.0) * (incidence > 0.0 ? 1.0 : 0.68);
    float shine = (0.07 + glint * 0.45) * pow(t, 5.0) * light;
    return half4(mix(min(c.rgb, half3(c.a)), half3(c.a), half(shine)), c.a);
}
"""

// Share the compiled program, never the mutable uniforms, between controls.
private val lensProgram by lazy {
    try {
        RuntimeEffect.makeForShader(LIQUID_LENS)
    } catch (_: RuntimeException) {
        null
    }
}

private fun BackdropEffectScope.liquidLens(highlights: Float, pressure: Float) {
    if (!PlatformCapabilities.supportsRuntimeShader) return
    val program = lensProgram ?: return
    val outline = shape.createOutline(size, layoutDirection, this)
    if (outline is Outline.Generic) return
    val corners = (outline as? Outline.Rounded)?.roundRect
    RuntimeShaderBuilder(program).use { builder ->
        builder.uniform("halfSize", size.width / 2, size.height / 2)
        builder.uniform("origin", size.width / 2 + padding, size.height / 2 + padding)
        builder.uniform(
            "radii",
            corners?.topLeftCornerRadius?.x ?: 0f, corners?.topRightCornerRadius?.x ?: 0f,
            corners?.bottomRightCornerRadius?.x ?: 0f, corners?.bottomLeftCornerRadius?.x ?: 0f,
        )
        builder.uniform("width", minOf(18.dp.toPx(), size.minDimension * 0.29f))
        builder.uniform("light", highlights)
        builder.uniform("pressure", pressure)
        imageFilter = ImageFilter.makeRuntimeShader(builder, "content", imageFilter)
    }
}

@OptIn(ExperimentalComposeUiApi::class)
@Composable
internal fun Modifier.liquidSurface(
    shape: Shape,
    alpha: Float,
    accent: Color?,
    interaction: Float,
    backdrop: Backdrop?,
): Modifier {
    val appearance = LocalAppearance.current
    val light = appearance.glassHighlightIntensity
    val tint = AniLifeColors.Background.copy(
        alpha = (alpha * (1.25f - appearance.glassTransparency)).coerceIn(0.16f, 0.84f),
    )
    val rim = remember(light) {
        Brush.linearGradient(
            0f to Color.White.copy(alpha = 0.60f * light),
            0.32f to Color.White.copy(alpha = 0.19f * light),
            0.60f to Color.White.copy(alpha = 0.08f * light),
            1f to Color.White.copy(alpha = 0.46f * light),
        )
    }
    if (backdrop == null || !PlatformCapabilities.supportsBlur) {
        return background(tint.copy(alpha = 0.86f), shape)
            .background(accent?.copy(alpha = 0.18f) ?: Color.Transparent, shape)
            .border(1.dp, rim, shape)
    }
    val glow = liquidSpring(interaction, stiffness = 900f)
    val pointer = remember { mutableStateOf(Offset.Unspecified) }
    val tracked = if (appearance.reducedMotion || light == 0f) this else {
        onPointerEvent(PointerEventType.Move) { event ->
            pointer.value = event.changes.firstOrNull()?.position ?: Offset.Unspecified
        }.onPointerEvent(PointerEventType.Exit) { pointer.value = Offset.Unspecified }
    }
    val sheen = remember(light) {
        Brush.verticalGradient(
            0f to Color.White.copy(alpha = 0.13f * light),
            0.42f to Color.White.copy(alpha = 0.036f * light),
            0.82f to Color.White.copy(alpha = 0.012f * light),
            1f to Color.White.copy(alpha = 0.065f * light),
        )
    }
    return tracked.drawBackdrop(
        backdrop = backdrop,
        shape = { shape },
        effects = {
            // Backdrop attaches before measurement. Never pass unspecified dimensions to Skia.
            if (!size.minDimension.isFinite() || size.minDimension < 2f) return@drawBackdrop
            val sigma = minOf(6.dp.toPx(), size.minDimension * 0.07f) * appearance.glassBlurIntensity
            if (sigma >= 0.6f) blur(sigma)
            liquidLens(light, if (appearance.reducedMotion) 0f else glow.value.coerceIn(0f, 1f))
        },
        highlight = null,
        onDrawSurface = {
            drawRect(tint)
            if (accent != null) drawRect(accent.copy(alpha = 0.24f + glow.value * 0.12f))
            drawRect(sheen)
            if (glow.value > 0f) drawRect(Color.White.copy(alpha = 0.10f * glow.value * light))
            if (!appearance.reducedMotion && light > 0f && pointer.value != Offset.Unspecified) {
                drawReflection(pointer.value, light)
            }
        },
    ).border(1.dp, rim, shape)
}

private fun DrawScope.drawReflection(point: Offset, light: Float) {
    val radius = minOf(112.dp.toPx(), size.minDimension * 1.5f)
    if (radius <= 0f || !point.x.isFinite() || !point.y.isFinite()) return
    drawCircle(
        Brush.radialGradient(listOf(Color.White.copy(alpha = 0.15f * light), Color.White.copy(alpha = 0f)), point, radius),
        radius, point,
    )
}

@Composable
internal fun LiquidWallpaper() {
    Box(Modifier.fillMaxSize().drawWithCache {
        val base = AniLifeColors.Background
        val accent = AniLifeColors.Primary
        val mist = Brush.radialGradient(
            listOf(accent.copy(alpha = 0.30f), accent.copy(alpha = 0f)),
            Offset(size.width * 0.14f, 0f), size.minDimension.coerceAtLeast(1f) * 0.77f,
        )
        val water = Brush.radialGradient(
            listOf(Color(0x493991BA), Color(0x003991BA)),
            Offset(size.width * 0.94f, size.height * 0.85f), size.minDimension.coerceAtLeast(1f) * 0.8f,
        )
        val ribbon = Brush.radialGradient(
            0f to Color(0x001D93BA),
            0.53f to Color(0x121D93BA),
            0.65f to Color(0x393BBCE5),
            0.67f to Color(0x163486BE),
            0.83f to Color(0x003486BE),
            1f to Color(0x003486BE),
            center = Offset(size.width * 0.34f, -size.height * 0.50f),
            radius = (size.height * 1.5f).coerceAtLeast(1f),
        )
        onDrawBehind {
            drawRect(base)
            drawRect(mist)
            drawRect(water)
            drawRect(ribbon)
        }
    })
}
