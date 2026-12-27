package me.enivzoy.anilife.app.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import me.enivzoy.anilife.app.player.MpvPlaybackEngine
import me.enivzoy.anilife.app.data.AnimeVideoSource
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.data.AudioLanguage
import me.enivzoy.anilife.app.data.AudioLanguages
import me.enivzoy.anilife.app.data.isLikelyPlayableStream
import me.enivzoy.anilife.app.data.sourceHeight
import me.enivzoy.anilife.app.player.audioLanguageMatches

// Store only explicit preferences. Track numbers and URLs belong to a single stream.
internal data class SeriesPlayback(
    val speed: Float = 1f,
    val audio: String? = null,
    val captions: String? = null,
) {
    val audioLanguage get() = AudioLanguages.parse(audio)
    fun captionsEnabled(default: Boolean) = if (captions == null) default else captions != "off"
}

private fun decodeSeries(value: String): Map<Long, SeriesPlayback> = buildMap {
    for (entry in value.take(8192).split(';')) {
        val fields = entry.split(',', limit = 5)
        if (fields.size != 4) continue
        val id = fields[0].toLongOrNull()?.takeIf { it > 0 } ?: continue
        val speed = fields[1].toFloatOrNull()?.takeIf { it in 0.25f..3f } ?: continue
        val audio = AudioLanguages.parse(fields[2])?.key
        val captions = if (fields[3] in setOf("off", "on")) fields[3] else AudioLanguages.parse(fields[3])?.key
        put(id, SeriesPlayback(speed, audio, captions))
        if (size >= 100) break
    }
}

internal fun AppSettings.seriesPlayback(seriesId: Long?): SeriesPlayback =
    seriesId?.takeIf { rememberSeriesPlayback }?.let { decodeSeries(seriesPlaybackPreferences)[it] } ?: SeriesPlayback()

internal fun AppSettings.updateSeriesPlayback(
    seriesId: Long?,
    transform: (SeriesPlayback) -> SeriesPlayback,
): AppSettings {
    if (!rememberSeriesPlayback || seriesId == null || seriesId <= 0L) return this
    val rows = decodeSeries(seriesPlaybackPreferences)
    val changed = transform(rows[seriesId] ?: SeriesPlayback())
    val updated = mapOf(seriesId to changed) + (rows - seriesId)
    val encoded = updated.entries.take(100).joinToString(";") { (id, item) ->
        val audio = item.audioLanguage?.key.orEmpty()
        val sub = item.captions?.takeIf { it == "off" || it == "on" } ?: AudioLanguages.parse(item.captions)?.key.orEmpty()
        "$id,${item.speed},$audio,$sub"
    }
    return copy(seriesPlaybackPreferences = encoded)
}

internal fun nextAutoplayEpisode(episodes: List<Double>, episode: Double?, filler: Set<Double>): Double? =
    nextEpisodeNumber(if (filler.isEmpty()) episodes else episodes.filterNot { it in filler }, episode)

internal fun slowerConnectionSource(
    current: AnimeVideoSource,
    alternatives: List<AnimeVideoSource>,
    failed: Set<String>,
    audio: AudioLanguage?,
): AnimeVideoSource? {
    val height = sourceHeight(current.quality)
    val language = audio?.takeIf { it.known } ?: current.audioLanguage
    return alternatives.asSequence().filter {
        it.url != current.url && it.url !in failed && isLikelyPlayableStream(it) &&
            it.audio.equals(current.audio, true) && sourceHeight(it.quality) in 1 until height &&
            (if (language.known) audioLanguageMatches(it.audioLanguage, language)
            else !it.audioLanguage.known && it.provider == current.provider)
    }.maxByOrNull { sourceHeight(it.quality) }
}

internal enum class PlayerDoubleClick { REWIND, FULLSCREEN, FORWARD }

internal fun playerDoubleClick(fraction: Float): PlayerDoubleClick = when {
    fraction < 1f / 3 -> PlayerDoubleClick.REWIND
    fraction > 2f / 3 -> PlayerDoubleClick.FORWARD
    else -> PlayerDoubleClick.FULLSCREEN
}

internal fun sleepMinutesLeft(deadlineNanos: Long, nowNanos: Long): Int =
    ((deadlineNanos - nowNanos).coerceAtLeast(0L) + 59_999_999_999L).div(60_000_000_000L).toInt()

internal class PlayerSleepTimer {
    var deadline by mutableStateOf<Long?>(null)
        private set
    var remaining by mutableIntStateOf(0)
    val expired get() = deadline != null && remaining == 0
    var episodesLeft by mutableIntStateOf(0)
        private set
    val stopAfterCurrent get() = episodesLeft == 1

    fun afterEpisodes(count: Int) {
        set(0)
        episodesLeft = count.coerceIn(0, 3)
    }

    fun episodeChanged() {
        if (episodesLeft > 0) episodesLeft--
    }

    fun set(minutes: Int) {
        episodesLeft = 0
        remaining = minutes.coerceIn(0, 90)
        deadline = if (remaining > 0) System.nanoTime() + remaining * 60_000_000_000L else null
    }
}

@Composable
internal fun rememberPlayerSleepTimer(engine: MpvPlaybackEngine?, onExpired: () -> Unit): PlayerSleepTimer {
    val timer = remember { PlayerSleepTimer() }
    LaunchedEffect(timer.deadline) {
        val deadline = timer.deadline ?: return@LaunchedEffect
        while (true) {
            val now = System.nanoTime()
            timer.remaining = sleepMinutesLeft(deadline, now)
            if (timer.remaining == 0) break
            delay(((deadline - now) / 1_000_000L).coerceIn(1L, 60_000L))
        }
    }
    // A timer can expire in the middle of a transition. Wait for the replacement
    // engine rather than letting a pending autoplay continue overnight.
    LaunchedEffect(timer.expired, engine, engine?.isLoading) {
        if (!timer.expired || engine == null || engine.isLoading) return@LaunchedEffect
        onExpired()
        if (!engine.hasEnded && engine.isPlaying) engine.togglePause()
        timer.set(0)
    }
    return timer
}
