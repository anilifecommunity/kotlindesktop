package me.enivzoy.anilife.app.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import me.enivzoy.anilife.app.data.AppSettings

internal fun visualEffectsActive(settings: AppSettings, playing: Boolean): Boolean =
	settings.visualEffectsEnabled && !settings.reducedMotion && !settings.performanceMode && !playing

internal fun snowPosition(index: Int, phase: Float): Offset {
	val x = ((index * 47 + 13) % 101) / 100f
	val offset = ((index * 31 + 7) % 101) / 101f
	val cycles = 1 + index % 3
	return Offset(x, (offset + phase * cycles) % 1f)
}

@Composable
internal fun Modifier.snowfall(enabled: Boolean): Modifier {
	if (!enabled) return this
	val transition = rememberInfiniteTransition(label = "snowfall")
	val phase = transition.animateFloat(
		initialValue = 0f,
		targetValue = 1f,
		animationSpec = infiniteRepeatable(tween(24_000, easing = LinearEasing)),
		label = "snowfallPhase",
	)
	val snowColor = AniLifeColors.Foreground
	return drawWithContent {
		drawContent()
		repeat(42) { index ->
			val position = snowPosition(index, phase.value)
			drawCircle(
				color = snowColor.copy(alpha = 0.3f + (index % 4) * 0.08f),
				radius = (1f + index % 3 * 0.55f) * density,
				center = Offset(position.x * size.width, position.y * size.height),
			)
		}
	}
}
