package me.enivzoy.anilife.app.data

/** Uncompressed YUV4MPEG2. Deterministic range data that also passes real FFprobe validation. */
internal fun transferVideo(frames: Int = 15): ByteArray {
    val header = "YUV4MPEG2 W512 H384 F24:1 Ip A1:1 C420jpeg\n".toByteArray()
    val marker = "FRAME\n".toByteArray()
    val frameSize = 512 * 384 * 3 / 2 + marker.size
    return ByteArray(header.size + frames * frameSize) { (it % 251).toByte() }.also { bytes ->
        header.copyInto(bytes)
        repeat(frames) { marker.copyInto(bytes, header.size + it * frameSize) }
    }
}
