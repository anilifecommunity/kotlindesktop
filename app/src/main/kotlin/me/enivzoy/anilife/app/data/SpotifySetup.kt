package me.enivzoy.anilife.app.data

import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.ptr.IntByReference
import com.sun.jna.win32.StdCallLibrary
import java.io.File

internal enum class SpotifyInstall { DESKTOP, STORE, MISSING, UNKNOWN }
internal enum class SpotifyMod { SPICETIFY, SPOTX_LIKE, OTHER, NONE }
internal enum class SpotifyPlan { PREMIUM, FREE, UNKNOWN }
internal enum class SpotifyHelp(val url: String) {
    DOWNLOAD("https://www.spotify.com/download/windows/"),
    ACCOUNT("https://www.spotify.com/account/overview/"),
    SPOTX("https://github.com/SpotX-Official/SpotX"),
}

internal data class SpotifySetup(val install: SpotifyInstall, val mod: SpotifyMod = SpotifyMod.NONE) {
    fun suggestSetup(plan: SpotifyPlan) = install == SpotifyInstall.MISSING ||
        (install == SpotifyInstall.DESKTOP && mod == SpotifyMod.NONE && plan != SpotifyPlan.PREMIUM) ||
        (install == SpotifyInstall.STORE && plan == SpotifyPlan.FREE)
}

private interface WindowsPackages : StdCallLibrary {
    fun GetPackagesByPackageFamily(
        family: WString, count: IntByReference, names: Pointer?, length: IntByReference, buffer: Pointer?,
    ): Int
}

// Ask Windows for the package count. A leftover Store cache folder is not proof of installation.
private fun storeInstalled(): Boolean? = try {
    val count = IntByReference()
    val result = Native.load("kernel32", WindowsPackages::class.java).GetPackagesByPackageFamily(
        WString("SpotifyAB.SpotifyMusic_zpdnekdrzrea0"), count, null, IntByReference(), null,
    )
    when (result) {
        0, 122 -> count.value > 0 // ERROR_INSUFFICIENT_BUFFER is expected on a size query.
        else -> null
    }
} catch (_: LinkageError) {
    null
} catch (_: RuntimeException) {
    null
}

/** Only inspect filenames in known client directories. Never execute a patcher or read account files. */
internal fun detectSpotifySetup(): SpotifySetup {
    if (!System.getProperty("os.name").startsWith("Windows", ignoreCase = true)) {
        return SpotifySetup(SpotifyInstall.UNKNOWN)
    }
    val roots = listOfNotNull(
        System.getenv("APPDATA")?.let { File(it, "Spotify") },
        System.getenv("LOCALAPPDATA")?.let { File(it, "Spotify") },
        System.getenv("LOCALAPPDATA")?.let { File(it, "Programs/Spotify") },
        System.getenv("ProgramFiles")?.let { File(it, "Spotify") },
        File(System.getProperty("user.home"), "scoop/apps/spotify/current"),
    )
    return inspectSpotify(roots, ::storeInstalled)
}

internal fun inspectSpotify(roots: List<File>, store: () -> Boolean?): SpotifySetup {
    val root = roots.firstOrNull { it.resolve("Spotify.exe").isFile } ?: return SpotifySetup(
        when (store()) {
            true -> SpotifyInstall.STORE
            false -> SpotifyInstall.MISSING
            null -> SpotifyInstall.UNKNOWN
        },
    )
    fun has(path: String) = root.resolve(path).isFile
    val mod = when {
        has("Apps/xpui/helper/spicetifyWrapper.js") || has("Apps/xpui/spicetifyWrapper.js") -> SpotifyMod.SPICETIFY
        has("Apps/xpui.bak") && (has("Spotify.bak") || has("Spotify.dll.bak")) -> SpotifyMod.SPOTX_LIKE
        has("Apps/xpui/user.css") || has("Apps/xpui.bak") || has("chrome_elf.dll.bak") -> SpotifyMod.OTHER
        else -> SpotifyMod.NONE
    }
    return SpotifySetup(SpotifyInstall.DESKTOP, mod)
}
