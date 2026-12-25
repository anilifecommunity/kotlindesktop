package me.enivzoy.anilife.app.data

import kotlin.test.Test
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NetworkSettingsControllerTest {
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
