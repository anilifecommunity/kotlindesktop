package me.enivzoy.anilife.app.data

import org.junit.jupiter.api.io.TempDir
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NetworkSettingsControllerTest {
    @Test
    fun onlyEditsTriggerRefreshAndReopeningSeesPendingChanges(@TempDir root: Path) {
        val store = ProxyCredentialStore(root.toFile())
        assertEquals("", store.readPassword())
        assertEquals(0L, store.revision.value)
        store.savePassword("one")
        store.savePassword("two")
        assertEquals("two", ProxyCredentialStore(root.toFile()).readPassword())
        assertEquals(2L, store.revision.value)
        store.savePassword("")
        assertEquals("", store.readPassword())
        assertFalse(root.resolve("proxy-auth.bin").toFile().exists())
    }

    @Test
    fun onlyRouteChangesTriggerNetworkReconfiguration() {
        val settings = AppSettings()
        assertTrue(NetworkSettingsController.sameNetwork(settings, settings.copy(reducedMotion = !settings.reducedMotion)))
        for (change in listOf(
            settings.copy(dnsProvider = "custom"),
            settings.copy(proxyMode = "manual"),
            settings.copy(proxyHost = "localhost"),
            settings.copy(proxyPort = 4987),
            settings.copy(proxyKind = "http"),
            settings.copy(proxyUsername = "test"),
            settings.copy(expProxyOnRateLimit = !settings.expProxyOnRateLimit),
        )) assertFalse(NetworkSettingsController.sameNetwork(settings, change))
    }
}
