package me.enivzoy.anilife.app.data

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class NetworkSettingsTest {
    @Test
    fun networkChoicesPersistAndValidate() {
        val root = Files.createTempDirectory("anilife-network-settings")
        val file = root.resolve("settings.properties").toFile()
        try {
            AppSettingsStore(file).update { settings ->
                settings.copy(
                    dnsProvider = "google",
                    proxyMode = "manual",
                    proxyKind = "socks4",
                    proxyHost = "127.0.0.1",
                    proxyPort = 9050,
                    proxyUsername = "user",
                    expProxyOnRateLimit = true,
                )
            }
            val restored = AppSettingsStore(file).settings.value
            assertEquals("google", restored.dnsProvider)
            assertEquals("manual", restored.proxyMode)
            assertEquals("socks4", restored.proxyKind)
            assertEquals("127.0.0.1", restored.proxyHost)
            assertEquals(9050, restored.proxyPort)
            assertEquals("user", restored.proxyUsername)
            assertTrue(restored.expProxyOnRateLimit)
        } finally {
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun invalidNetworkValuesFallBackToDefaults() {
        val root = Files.createTempDirectory("anilife-network-invalid")
        val file = root.resolve("settings.properties").toFile()
        file.writeText(
            """
            dnsProvider=not-a-provider
            proxyMode=sideways
            proxyKind=carrier-pigeon
            proxyPort=99999
            """.trimIndent(),
        )
        try {
            val restored = AppSettingsStore(file).settings.value
            assertEquals("system", restored.dnsProvider)
            assertEquals("direct", restored.proxyMode)
            assertEquals("socks5", restored.proxyKind)
            assertTrue(restored.proxyPort in 1..65535)
        } finally {
            root.toFile().deleteRecursively()
        }
    }
}
