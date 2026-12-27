package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.enivzoy.anilife.app.data.PlayerAction
import me.enivzoy.anilife.app.ui.UiText
import me.enivzoy.anilife.app.ui.playerActionText
import me.enivzoy.anilife.app.ui.uiText
import java.util.Locale
import kotlinx.coroutines.delay

// Each press has its own identity, even if it repeats the previous action.
internal class ShortcutFeedback(val action: PlayerAction, val seekSeconds: Double)

internal class PlayerFeedbackState {
    private var current by mutableStateOf<ShortcutFeedback?>(null)

    fun report(action: PlayerAction, seekSeconds: Double) {
        current = when (action) {
            // A window change is its own confirmation. Don't carry a label into
            // another window, even if a previous shortcut was still visible.
            PlayerAction.TOGGLE_PIP, PlayerAction.TAKE_SCREENSHOT -> null
            else -> ShortcutFeedback(action, seekSeconds)
        }
    }

    /** Read the state and run the timeout in the window that draws the message. */
    @Composable
    fun visible(): ShortcutFeedback? {
        val shown = current ?: return null
        LaunchedEffect(shown) {
            delay(1_000)
            if (current === shown) current = null
        }
        return shown
    }
}

@Composable
internal fun ShortcutFeedback.label(
    playing: Boolean,
    muted: Boolean,
    volume: Int,
    speed: Float,
    delaySeconds: Double,
    fullscreen: Boolean,
    pip: Boolean,
): String = when (action) {
    PlayerAction.PLAY_PAUSE -> uiText(if (playing) UiText.PLAYER_PLAYING else UiText.PLAYER_PAUSED)
    PlayerAction.MUTE -> uiText(if (muted) UiText.PLAYER_MUTED else UiText.PLAYER_UNMUTED)
    PlayerAction.FULLSCREEN -> uiText(if (fullscreen) UiText.SHORTCUT_FULLSCREEN else UiText.PLAYER_EXIT_FULLSCREEN)
    PlayerAction.TOGGLE_PIP -> uiText(if (pip) UiText.SHORTCUT_PIP else UiText.PLAYER_EXIT_PIP)
    PlayerAction.VOLUME_DOWN, PlayerAction.VOLUME_UP -> "${uiText(UiText.PLAYER_VOLUME)}  $volume%"
    PlayerAction.SPEED_DOWN, PlayerAction.SPEED_UP -> String.format(Locale.ROOT, "%.2f×", speed)
    PlayerAction.SUBTITLE_DELAY_LATER, PlayerAction.SUBTITLE_DELAY_EARLIER ->
        uiText(UiText.PLAYER_DELAY) + String.format(Locale.ROOT, "  %+.1f s", delaySeconds)
    PlayerAction.SEEK_BACKWARD_10, PlayerAction.SEEK_FORWARD_10,
    PlayerAction.SEEK_BACKWARD_5, PlayerAction.SEEK_FORWARD_5 -> String.format(Locale.ROOT, "%+.0f s", seekSeconds)
    else -> uiText(playerActionText(action))
}

@Composable
internal fun PlayerFeedback(text: String, modifier: Modifier = Modifier) {
    Text(
        text, modifier.clip(CircleShape).background(Color.Black.copy(alpha = 0.80f))
            .border(1.dp, Color.White.copy(alpha = 0.20f), CircleShape)
            .padding(horizontal = 18.dp, vertical = 9.dp),
        color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
    )
}

/** One watchdog per source. A pause, a completed file or fresh progress clears the timer. */
internal class StreamWatchdog {
    private var lastPosition = Double.NaN
    private var wasLoaded = false
    private var waitingSince: Long? = null
    private var recovered = false
    private var lowered = false

    fun recovery(nowMs: Long): StreamRecovery? {
        val stalled = nowMs - (waitingSince ?: return null)
        if (stalled >= 20_000) return null
        if (!recovered && stalled >= 8_000) {
            recovered = true
            return StreamRecovery.SEEK_IN_PLACE
        }
        if (!lowered && stalled >= 12_000) {
            lowered = true
            return StreamRecovery.LOWER_QUALITY
        }
        return null
    }

    fun check(
        nowMs: Long, position: Double, active: Boolean, startupBackupReady: Boolean = false,
        verifiedBackup: Boolean = false, receivingMedia: Boolean = false,
        fileLoaded: Boolean = false, openingDub: Boolean = false,
    ): StreamHealth {
        // FileLoaded is progress even if the resume seek and first frame are still pending.
        // Credit it once per load so a genuinely frozen decoder still fails over.
        val justLoaded = fileLoaded && !wasLoaded
        wasLoaded = fileLoaded
        if (justLoaded || !active || !position.isFinite() || position != lastPosition) {
            lastPosition = position
            waitingSince = if (active && position.isFinite()) nowMs else null
            recovered = false
            lowered = false
            return StreamHealth.OK
        }
        val since = waitingSince ?: nowMs.also { waitingSince = it }
        val limit = when {
            !startupBackupReady -> 20_000L
            receivingMedia -> 15_000L
            openingDub -> 10_000L // Opening multiple audio renditions can outlast a fast backup probe.
            verifiedBackup -> 6_000L
            else -> 8_000L
        }
        return when {
            nowMs - since >= limit -> StreamHealth.STALLED
            nowMs - since >= 3_000 -> StreamHealth.WAITING
            else -> StreamHealth.OK
        }
    }
}

internal enum class StreamHealth { OK, WAITING, STALLED }

internal enum class StreamRecovery { SEEK_IN_PLACE, LOWER_QUALITY }
