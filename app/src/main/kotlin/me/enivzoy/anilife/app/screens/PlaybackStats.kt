package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import me.enivzoy.anilife.app.player.MpvPlaybackEngine
import me.enivzoy.anilife.app.player.PlaybackSnapshot
import me.enivzoy.anilife.app.ui.UiText
import me.enivzoy.anilife.app.ui.uiText

@Composable
internal fun PlaybackStats(engine: MpvPlaybackEngine, modifier: Modifier) {
    val snapshot by produceState<PlaybackSnapshot?>(null, engine, engine.currentUrl) {
        while (isActive) {
            value = withContext(Dispatchers.IO) { engine.readStats() }
            delay(1_000)
        }
    }
    val stats = snapshot ?: return
    Column(modifier.background(Color.Black.copy(alpha = 0.78f), RoundedCornerShape(14.dp)).padding(14.dp)) {
        val fps = stats.fps?.let { String.format(Locale.ROOT, "%.2f fps", it) }
        Text(listOfNotNull(stats.resolution, fps).joinToString("  ·  "), color = Color.White, fontSize = 14.sp)
        val lines = listOf(
            UiText.PLAYER_DECODER to stats.decoder,
            UiText.PLAYER_DROPS to stats.dropped?.toString(),
            UiText.PLAYER_BUFFER to "${stats.buffer} s",
            UiText.PLAYER_NETWORK to stats.bytesPerSecond?.let(::transferRateLabel),
            UiText.PLAYER_OPEN_TIME to stats.openMs?.let { "$it ms" },
        )
        for ((label, value) in lines) {
            Text(uiText(label) + "   " + (value ?: "—"), color = Color.White.copy(alpha = 0.86f), fontSize = 12.sp)
        }
    }
}
