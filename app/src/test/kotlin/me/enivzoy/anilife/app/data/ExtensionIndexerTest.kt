package me.enivzoy.anilife.app.data

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class ExtensionIndexerTest {
    @Test
    fun statusTimeoutRetriesTheSameFileAndStillRequiresOk() {
        fun timeout(): String = throw java.net.http.HttpConnectTimeoutException("test timeout")
        assertTrue(readIndexStatus(::timeout) { "OK\n" })
        assertFalse(readIndexStatus(::timeout) { "NOTOK" })
        assertFailsWith<java.net.http.HttpConnectTimeoutException> {
            readIndexStatus(::timeout, ::timeout)
        }
    }

    @Test
    fun explicitStatusIsFinalEvenWhenTheOtherEndpointWouldEnableProviders() {
        for (status in listOf("NOTOK", "", "ok", "OFF")) {
            assertFalse(readIndexStatus({ status }) { error("must not retry a returned status") })
        }
        assertTrue(readIndexStatus({ "OK" }) { error("unnecessary API request") })
    }

    @Test
    fun statusMustBeExactlyOkAfterTrimming() {
        assertTrue(isIndexStatusOk("OK"))
        assertTrue(isIndexStatusOk("  OK\n"))
        assertFalse(isIndexStatusOk("ok"))
        assertFalse(isIndexStatusOk("OK!"))
        assertFalse(isIndexStatusOk(""))
    }

    @Test
    fun notOkStatusDisablesTheProviderSystem() = runBlocking {
        ExtensionIndexer.setProviderSystemEnabledForTests(true)
        ExtensionIndexer.sync(statusBodyOverride = "NOTOK")

        assertFalse(ExtensionIndexer.isProviderSystemEnabled)
        assertFalse(ExtensionIndexer.enabled.value)
        assertTrue(ExtensionIndexer.checked.value)
        assertEquals(ProviderAccess.DISABLED, ExtensionIndexer.awaitPlaybackAccess())
    }

    @Test
    fun disabledStatusPreventsProviderValidationAndListing() = runBlocking {
        ExtensionIndexer.setProviderSystemEnabledForTests(false)
        val root = java.nio.file.Files.createTempDirectory("disabled-provider")
        try {
            val path = root.resolve("provider.wasm")
            java.nio.file.Files.write(path, byteArrayOf(0, 0x61, 0x73, 0x6d, 0x0d, 0, 1, 0))
            val loader = WasmAnimeProviders(WasmProviderFileStore(root))
            val catalog = ProviderCatalog(WasmProviderFileStore(root))

            assertTrue(loader.validateImportedProviders(listOf(path)).isEmpty())
            assertTrue(catalog.importedWithStatus().isEmpty())
        } finally {
            ExtensionIndexer.setProviderSystemEnabledForTests(true)
            root.toFile().deleteRecursively()
        }
    }

    @Test
    fun indexKeepsOnlySafeWasmAssetsWithHttpsDownloads() {
        val body = """
            [
              {"name": ".gitkeep", "download_url": null},
              {"name": "good.wasm", "download_url": "https://raw.githubusercontent.com/Enivzoy/extindex/main/data/good.wasm"},
              {"name": "disallowed.wasm", "download_url": "http://example.test/disallowed.wasm"},
              {"name": "../escape.wasm", "download_url": "https://raw.githubusercontent.com/Enivzoy/extindex/main/data/../escape.wasm"},
              {"name": "missing-url.wasm", "download_url": null}
            ]
        """.trimIndent()
        assertEquals(
            listOf(IndexAsset("good.wasm", "https://raw.githubusercontent.com/Enivzoy/extindex/main/data/good.wasm")),
            parseIndexAssets(body),
        )
        assertTrue(parseIndexAssets("not json").isEmpty())
    }
}
