package me.enivzoy.anilife.app.data

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.*
import org.junit.jupiter.api.io.TempDir

class ProviderUpdatesTest {
    private val old = ByteArray(16) { 1 }
    private val current = ByteArray(16) { 2 }
    private val asset = IndexAsset("example.wasm", INDEX_ROOT + "data/example.wasm",
        providerSha256(current), setOf(providerSha256(old)))

    @Test
    fun adoptsEarlierVersionsAndProtectsManualImports(@TempDir root: Path) {
        val target = root.resolve(asset.name)
        val store = WasmProviderFileStore(root)
        var downloads = 0
        val manager = ProviderUpdates(store, {}) { downloads++; current }
        val custom = ByteArray(20) { 3 }
        Files.write(target, custom)
        assertFalse(manager.install(asset))
        assertContentEquals(custom, Files.readAllBytes(target))
        Files.write(target, old)
        markManualProvider(target)
        assertFalse(manager.install(asset))
        forgetManagedProvider(target)
        assertTrue(manager.install(asset))
        assertFalse(manager.install(asset))
        assertEquals(1, downloads)
        assertContentEquals(current, Files.readAllBytes(target))
        Files.write(target, byteArrayOf(1))
        val offline = ProviderUpdates(store, {}) { throw IOException("offline") }
        assertFailsWith<IOException> { offline.install(asset) }
        assertContentEquals(old, Files.readAllBytes(target))
        assertTrue(manager.install(asset))
        assertContentEquals(current, Files.readAllBytes(target))
    }

    @Test
    fun badDownloadOrInvalidComponentLeavesWorkingCopyAlone(@TempDir root: Path) {
        val target = Files.write(root.resolve(asset.name), old)
        val store = WasmProviderFileStore(root)
        assertFailsWith<IllegalArgumentException> { ProviderUpdates(store, {}) { old }.install(asset) }
        assertFailsWith<IllegalStateException> {
            ProviderUpdates(store, { error("invalid component") }) { current }.install(asset)
        }
        assertContentEquals(old, Files.readAllBytes(target))
    }

    @Test
    fun mirrorAndRetryAlwaysUseTheManifestDigest(@TempDir root: Path) {
        val calls = mutableListOf<String>()
        val delays = mutableListOf<Long>()
        val data = fetchProvider(asset, WasmProviderFileStore(root), { delays.add(it) }) { url, _ ->
            calls.add(url)
            when (calls.size) {
                1 -> throw IOException("timeout")
                2 -> old
                else -> current
            }
        }
        assertEquals(listOf(asset.url, INDEX_CDN + asset.name, asset.url), calls)
        assertEquals(listOf(250L, 500L), delays)
        assertContentEquals(current, data)
    }

    @Test
    fun rateLimitDoesNotRetryThrottledOrigin(@TempDir root: Path) {
        val urls = mutableListOf<String>()
        assertFailsWith<IOException> {
            fetchProvider(asset, WasmProviderFileStore(root), {}) { url, _ ->
                urls.add(url)
                if (url == asset.url) throw IndexHttpError(429)
                old
            }
        }
        assertEquals(listOf(asset.url, INDEX_CDN + asset.name), urls)
    }

    @Test
    fun manifestUsesFixedHostsAndSafePaths() {
        fun manifest(name: String) = """[{"name":"$name","sha256":"${asset.sha256}","previous":["${providerSha256(old)}"]}]"""
        assertEquals(asset, parseProviderManifest(manifest(asset.name)).single())
        assertFails { parseProviderManifest(manifest("../example.wasm")) }
        assertFails { parseProviderManifest(manifest("bad.wasm").replace(asset.sha256.orEmpty(), "invalid")) }
    }
}
