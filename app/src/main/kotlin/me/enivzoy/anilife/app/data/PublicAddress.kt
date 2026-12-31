package me.enivzoy.anilife.app.data

import java.net.InetAddress

internal fun isPublicChapterAddress(address: InetAddress): Boolean {
    if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress ||
        address.isSiteLocalAddress || address.isMulticastAddress) return false
    val bytes = address.address.map { it.toInt() and 255 }
    val (a, b, c) = bytes
    if (bytes.size == 16) {
        if (a !in 0x20..0x3f || (a == 0x20 && b == 2)) return false
        return !(a == 0x20 && b == 1 && (c < 2 || (c == 13 && bytes[3] == 184)))
    }
    return a in 1..223 && !(a == 100 && b in 64..127) && !(a == 192 && (b == 0 || b == 88 && c == 99)) &&
        !(a == 198 && (b == 18 || b == 19 || b == 51 && c == 100)) && !(a == 203 && b == 0 && c == 113)
}
