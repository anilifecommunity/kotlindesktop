package me.enivzoy.anilife.app.player

import me.enivzoy.anilife.mpv.Mpv

internal data class PlaybackSnapshot(
    val resolution: String?,
    val fps: Double?,
    val decoder: String?,
    val dropped: Long?,
    val buffer: Int,
    val openMs: Long?,
    val bytesPerSecond: Long? = null,
)

// Run only while the diagnostics view is visible. Never include source URLs or headers.
internal fun Mpv.readPlaybackSnapshot(buffer: Int, openMs: Long?): PlaybackSnapshot {
    fun number(property: String) = getDoubleProperty(property)?.takeIf { it.isFinite() && it >= 0 }
    val width = number("width")?.toInt()
    val height = number("height")?.toInt()
    val hw = getStringProperty("hwdec-current")?.takeUnless { it == "no" }
    val codec = (getStringProperty("video-codec") ?: getStringProperty("video-format"))?.take(48)
    return PlaybackSnapshot(
        if (width != null && height != null) "$width × $height" else null,
        number("estimated-vf-fps")?.takeIf { it > 0.0 } ?: number("container-fps"),
        listOfNotNull(codec, hw).joinToString(" · ").ifBlank { null },
        number("frame-drop-count")?.toLong(),
        buffer,
        openMs,
        number("cache-speed")?.toLong(),
    )
}
