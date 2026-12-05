package me.enivzoy.anilife.app.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import me.enivzoy.anilife.core.net.StreakConfigManager
import java.io.File
import kotlin.math.sin

data class DopaminePopupState(
    val streak: Int,
    val longest: Int,
    val username: String,
)

@Composable
fun DopaminePopup(state: DopaminePopupState, onDismiss: () -> Unit) {
    val tier = remember(state.streak) { StreakConfigManager.tierFor(state.streak) }
    val numberFamily = remember(tier?.numberFontFile) {
        tier?.numberFontFile?.let { path ->
            runCatching { FontFamily(Font(File(path))) }.getOrNull()
        } ?: FontFamily.Default
    }
    val dayFamily = remember(tier?.dayFontFile) {
        tier?.dayFontFile?.let { path ->
            runCatching { FontFamily(Font(File(path))) }.getOrNull()
        } ?: FontFamily.Default
    }
    val numberStyle = TextStyle(
        fontFamily = numberFamily,
        fontSize = when {
            state.streak >= 1000 -> 82.sp
            state.streak >= 100 -> 100.sp
            else -> 112.sp
        },
        lineHeight = 104.sp,
        fontWeight = FontWeight.Bold,
        color = AniLifeColors.Foreground,
    )
    val dayStyle = TextStyle(
        fontFamily = dayFamily,
        fontSize = 18.sp,
        lineHeight = 22.sp,
        letterSpacing = 2.sp,
        fontWeight = FontWeight.SemiBold,
        color = AniLifeColors.Primary,
    )
    Box(
        Modifier.fillMaxSize()
            .background(Color.Black.copy(alpha = 0.76f))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
            ) {},
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.widthIn(max = 430.dp)
                .fillMaxWidth()
                .padding(24.dp)
                .liquidGlass(shape = RoundedCornerShape(30.dp))
                .padding(horizontal = 26.dp, vertical = 28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(state.username, color = AniLifeColors.MutedForeground, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(2.dp))
            EffectText(state.streak.toString(), tier?.numberEffects.orEmpty(), numberStyle)
            EffectText("Day Streak", tier?.dayEffects.orEmpty(), dayStyle)
            tier?.let { current ->
                Spacer(Modifier.height(8.dp))
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    current.iconFile?.let { path ->
                        AsyncImage(
                            model = File(path),
                            contentDescription = current.title,
                            modifier = Modifier.size(30.dp),
                            contentScale = ContentScale.Fit,
                        )
                    }
                    Text(current.title, color = AniLifeColors.Primary, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                }
            }
            Text("Longest streak ${state.longest} days", color = AniLifeColors.MutedForeground, fontSize = 11.sp)
            Spacer(Modifier.height(10.dp))
            GlassButton(
                onClick = onDismiss,
                modifier = Modifier.fillMaxWidth(),
                shape = CircleShape,
                accent = true,
            ) {
                Text("Let's go!", fontSize = 14.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun EffectText(text: String, effect: String, style: TextStyle) {
    val normalized = effect.lowercase()
    val transition = rememberInfiniteTransition(label = "streak-effect")
    val progress by transition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1800, easing = LinearEasing), RepeatMode.Restart),
        label = "streak-progress",
    )
    val pulse = 1f + 0.055f * sin(progress * Math.PI * 2).toFloat()
    val brush = when (normalized) {
        "shimmer" -> Brush.linearGradient(
            listOf(AniLifeColors.Primary.copy(alpha = 0.42f), Color.White, AniLifeColors.Primary.copy(alpha = 0.42f)),
            start = Offset(progress * 900f - 450f, 0f),
            end = Offset(progress * 900f, 240f),
        )
        "rainbow" -> Brush.linearGradient(
            listOf(Color(0xFFFF5252), Color(0xFFFFD740), Color(0xFF69F0AE), Color(0xFF40C4FF), Color(0xFFB388FF), Color(0xFFFF4081)),
            start = Offset(0f, 0f),
            end = Offset(700f, 240f),
        )
        else -> null
    }
    val shadow = if (normalized == "glow") Shadow(AniLifeColors.Primary, blurRadius = 26f) else null
    val textStyle = if (brush != null) {
        style.copy(brush = brush, shadow = shadow)
    } else {
        style.copy(shadow = shadow)
    }
    Box(
        modifier = if (normalized == "pulse") Modifier.scale(pulse) else Modifier,
        contentAlignment = Alignment.Center,
    ) {
        if (normalized == "glitter" || normalized == "flame" || normalized == "cosmic") {
            StreakParticles(normalized, progress, Modifier.matchParentSize())
        }
        Text(text, style = textStyle)
    }
}

@Composable
private fun StreakParticles(effect: String, progress: Float, modifier: Modifier = Modifier) {
    val colors = when (effect) {
        "flame" -> listOf(Color(0xFFFF7043), Color(0xFFFFCA28), Color(0xFFFF5252))
        "cosmic" -> listOf(Color(0xFFB388FF), Color(0xFF40C4FF), Color.White)
        else -> listOf(Color(0xFFFFF59D), Color.White, Color(0xFFFFD54F))
    }
    Canvas(modifier) {
        repeat(30) { index ->
            val drift = progress * (0.10f + (index % 4) * 0.035f)
            val x = size.width * (((index * 37) % 100) / 100f + drift) % size.width
            val y = size.height * ((((index * 61) % 100) / 100f + progress * (0.18f + (index % 3) * 0.06f)) % 1f)
            drawCircle(
                color = colors[index % colors.size].copy(alpha = 0.55f + (index % 3) * 0.12f),
                radius = 1.4f + (index % 3) * 1.2f,
                center = Offset(x, y),
            )
        }
    }
}