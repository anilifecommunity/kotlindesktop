package me.enivzoy.anilife.app.data

private const val TS_PACKET = 188

/**
 * A fast negative check for managed episodes without a separate audio rendition.
 * Accept only a complete, current, single-program PAT and a matching PMT listing just video.
 * Leave fragmented tables, private audio, encryption and unfamiliar formats to final verification.
 */
internal fun confirmedVideoOnlyTs(prefix: ByteArray): Boolean {
    val limit = minOf(prefix.size, TS_PACKET * 256)
    if (limit % TS_PACKET != 0) return false
    var program = -1
    var mapPid = -1
    var videoPid = -1
    for (packet in 0 until limit step TS_PACKET) {
        val flags = prefix.u8(packet + 3)
        if (prefix.u8(packet) != 0x47 || prefix.u8(packet + 1) and 0x80 != 0 ||
            flags and 0xc0 != 0 || flags and 0x30 == 0
        ) return false
        val pid = prefix.u16(packet + 1) and 0x1fff
        if (pid != 0 && pid != mapPid) {
            // Other elementary PIDs can be audio missing from a stale program map.
            if (pid in 0x20..0x1ffe && pid != videoPid) return false
            continue
        }
        val section = prefix.tableStart(packet) ?: return false
        val end = section + 3 + (prefix.u16(section + 1) and 0xfff) - 4 // Exclude CRC.
        if (pid == 0) {
            if (prefix.u8(section) != 0 || end != section + 12) return false
            val number = prefix.u16(section + 8)
            val nextPid = prefix.u16(section + 10) and 0x1fff
            if (number == 0 || nextPid !in 0x20..0x1ffe) return false
            if (program != -1 && (program != number || mapPid != nextPid)) return false
            program = number
            mapPid = nextPid
        } else {
            if (prefix.u8(section) != 2 || prefix.u16(section + 3) != program || end < section + 17) return false
            val stream = section + 12 + (prefix.u16(section + 10) and 0xfff)
            if (stream + 5 > end || stream + 5 + (prefix.u16(stream + 3) and 0xfff) != end) return false
            when (prefix.u8(stream)) {
                0x01, 0x02, 0x10, 0x1b, 0x24 -> Unit // MPEG-1/2/4 video, AVC, HEVC
                else -> return false
            }
            val nextPid = prefix.u16(stream + 1) and 0x1fff
            if (nextPid !in 0x20..0x1ffe || nextPid == mapPid || (videoPid != -1 && nextPid != videoPid)) return false
            videoPid = nextPid
        }
    }
    return videoPid != -1
}

private fun ByteArray.u8(offset: Int) = this[offset].toInt() and 0xff
private fun ByteArray.u16(offset: Int) = (u8(offset) shl 8) or u8(offset + 1)

/** Only handle a single full table section followed by packet stuffing. */
private fun ByteArray.tableStart(packet: Int): Int? {
    val flags = u8(packet + 3)
    if (u8(packet + 1) and 0x40 == 0 || flags and 0x10 == 0) return null
    val pointer = packet + 4 + if (flags and 0x20 == 0) 0 else 1 + u8(packet + 4)
    val start = pointer + 1
    val packetEnd = packet + TS_PACKET
    if (start + 12 > packetEnd || u8(pointer) != 0 || u8(start + 1) and 0xf0 != 0xb0) return null
    if (u8(start + 5) and 0xc1 != 0xc1 || u16(start + 6) != 0) return null
    val end = start + 3 + (u16(start + 1) and 0xfff)
    if (end < start + 12 || end > packetEnd || (end until packetEnd).any { u8(it) != 0xff }) return null
    // CRC-32/MPEG-2 over the section including its transmitted checksum.
    var crc = -1
    for (i in start until end) {
        crc = crc xor (u8(i) shl 24)
        repeat(8) { crc = if (crc < 0) (crc shl 1) xor 0x04c11db7 else crc shl 1 }
    }
    return start.takeIf { crc == 0 }
}
