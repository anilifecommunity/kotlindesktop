package me.enivzoy.anilife.app.data

import com.sun.jna.platform.win32.Crypt32Util
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import me.enivzoy.anilife.core.net.DnsProvider
import me.enivzoy.anilife.core.net.DnsRuntime
import me.enivzoy.anilife.core.net.NetworkProxy
import me.enivzoy.anilife.core.net.ProxyKind
import me.enivzoy.anilife.core.net.ProxyMode
import me.enivzoy.anilife.core.net.ProxyRuntime
import java.io.File
import java.nio.charset.StandardCharsets
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission

/** Proxy passwords are credentials, so they never go into settings.properties. */
internal class ProxyCredentialStore(private val directory: File = portableUserDataDirectory()) {
    private val file = File(directory, "proxy-auth.bin")
    private val writer = CoalescingTaskWriter("proxy-auth", delayMs = 400L)
    private val edits = MutableStateFlow(0L)
    val revision = edits.asStateFlow()

    // The settings panel can disappear before its debounce expires. Let the app's
    // file writer finish pending edits and signal the route observer without exposing the value.
    fun savePassword(password: String) {
        writer.schedule(file) { writePassword(password) }
        edits.update { it + 1L }
    }

    fun readPassword(): String {
        writer.flush(file)
        return readStoredPassword()
    }

    @Synchronized
    private fun readStoredPassword(): String {
        if (!file.isFile) return ""
        return runCatching {
            val bytes = Files.readAllBytes(file.toPath())
            val plaintext = if (isWindows()) Crypt32Util.cryptUnprotectData(bytes) else bytes
            String(plaintext, StandardCharsets.UTF_8)
        }.getOrDefault("")
    }

    @Synchronized
    private fun writePassword(password: String) {
        if (password.isEmpty()) {
            clear()
            return
        }
        try {
            if (!directory.exists() && !directory.mkdirs()) error("Couldn't create the AniLife data folder.")
            val plaintext = password.toByteArray(StandardCharsets.UTF_8)
            Files.write(file.toPath(), if (isWindows()) Crypt32Util.cryptProtectData(plaintext) else plaintext)
            if (!isWindows()) setOwnerOnlyPermissions()
        } catch (_: Exception) {
            // A proxy password that cannot be stored must not make settings unsavable.
        }
    }

    private fun clear() {
        runCatching { file.delete() }
    }

    private fun setOwnerOnlyPermissions() {
        try {
            Files.setPosixFilePermissions(
                file.toPath(),
                setOf(PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE),
            )
        } catch (_: UnsupportedOperationException) {
            // Non-POSIX platforms rely on the per-user application data directory ACL.
        }
    }

    private fun isWindows(): Boolean =
        System.getProperty("os.name").startsWith("Windows", ignoreCase = true)
}

/**
 * Applies the saved DNS/proxy choices to the process-wide network runtime. Called at startup and
 * whenever settings change, so existing clients pick the new route up on their next request.
 */
internal object NetworkSettingsController {
    private val credentials = ProxyCredentialStore()

    @Synchronized
    fun apply(settings: AppSettings) {
        prepare(settings)
        TurboDownloadEngine.refreshNetwork()
    }

    /** Install the initial route before background indexers or clients can start requests. */
    @Synchronized
    fun prepare(settings: AppSettings) {
        DnsRuntime.install(DnsProvider.parse(settings.dnsProvider))
        val mode = when (settings.proxyMode.lowercase()) {
            "manual" -> {
                val proxy = NetworkProxy(
                    kind = runCatching { ProxyKind.valueOf(settings.proxyKind.uppercase()) }
                        .getOrDefault(ProxyKind.SOCKS5),
                    host = settings.proxyHost.trim(),
                    port = settings.proxyPort,
                    username = settings.proxyUsername.trim().takeIf(String::isNotBlank),
                    password = credentials.readPassword().takeIf(String::isNotBlank),
                )
                runCatching { ProxyMode.Manual(proxy.validate()) }.getOrDefault(ProxyMode.Direct)
            }
            "system" -> ProxyMode.System
            else -> ProxyMode.Direct
        }
        ProxyRuntime.apply(mode, fallbackOnly = settings.expProxyOnRateLimit)
    }

    val passwordRevision = credentials.revision

    fun savePassword(password: String) = credentials.savePassword(password)

    fun readPassword(): String = credentials.readPassword()

    fun sameNetwork(a: AppSettings, b: AppSettings): Boolean =
        a.dnsProvider == b.dnsProvider && a.proxyMode == b.proxyMode && a.proxyKind == b.proxyKind &&
            a.proxyHost == b.proxyHost && a.proxyPort == b.proxyPort && a.proxyUsername == b.proxyUsername &&
            a.expProxyOnRateLimit == b.expProxyOnRateLimit
}
