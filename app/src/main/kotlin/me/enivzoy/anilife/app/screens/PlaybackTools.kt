package me.enivzoy.anilife.app.screens

import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt
import me.enivzoy.anilife.app.data.AnimeVideoSource
import me.enivzoy.anilife.app.data.AppSettings

// Do not persist signed media URLs, local paths, or headers. Different qualities on one
// server usually share the same subtitle timing. Local files have their own slot.
internal fun subtitleOffsetKey(seriesId: Long?, source: AnimeVideoSource?, remote: Boolean): String? {
    if (seriesId == null || seriesId <= 0 || (remote && source == null)) return null
    val origin = if (remote && source != null) {
        listOf(source.provider, source.server, source.audio).joinToString("\u0000").lowercase()
    } else "local"
    return UUID.nameUUIDFromBytes("$seriesId\u0000$origin".toByteArray()).toString()
}

internal fun AppSettings.subtitleOffset(key: String?): Double {
    if (!rememberSeriesPlayback || key == null) return 0.0
    val value = seriesSubtitleOffsets.split(';').firstOrNull { it.startsWith("$key=") }
        ?.substringAfter('=')?.toIntOrNull() ?: return 0.0
    return value.takeIf { it in -6000..6000 }?.div(10.0) ?: 0.0
}

internal fun AppSettings.withSubtitleOffset(key: String?, seconds: Double): AppSettings {
    if (!rememberSeriesPlayback || key == null || !seconds.isFinite()) return this
    val ticks = (seconds.coerceIn(-600.0, 600.0) * 10).roundToInt()
    val updated = buildList {
        if (ticks != 0) add("$key=$ticks")
        addAll(seriesSubtitleOffsets.split(';').filter { it.isNotBlank() && !it.startsWith("$key=") })
    }
    return copy(seriesSubtitleOffsets = updated.take(100).joinToString(";"))
}

internal class SeekUndo(val origin: Double)

internal fun undoForSeek(from: Double, to: Double): SeekUndo? =
    if (from.isFinite() && to.isFinite() && from >= 0 && abs(from - to) >= 30.0) SeekUndo(from) else null
