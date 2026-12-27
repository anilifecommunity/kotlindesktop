package me.enivzoy.anilife.app.data

import kotlinx.coroutines.runBlocking
import java.nio.file.Files
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProviderResourceRegressionTest {
	@BeforeTest
	fun enableProviders() {
		ExtensionIndexer.setProviderSystemEnabledForTests(true)
	}

	@Test
	fun lookupChecksTheIndexAndSelectedFileAgainBeforeRunningTheModule() = runBlocking {
		val root = Files.createTempDirectory("provider-index")
		val path = root.resolve("fixture.wasm")
		try {
			javaClass.getResourceAsStream("/providers/provider-fixture.wasm")!!.use { Files.copy(it, path) }
			val loader = WasmAnimeProviders(WasmProviderFileStore(root))
			val index = loader.providerIndex(false)
			val name = index.keys.single()
			assertEquals(path, index[name])
			val job = coroutineContext[kotlinx.coroutines.Job]!!
			fun lookup() = loader.sourcesFor(name, path, job, WasmAnimeTitle(1, null, emptyList()), 1.0, false, false)
			ExtensionIndexer.setProviderSystemEnabledForTests(false)
			assertTrue(lookup().isEmpty())
			assertTrue(loader.providerIndex(false).isEmpty())
			ExtensionIndexer.setProviderSystemEnabledForTests(true)
			assertEquals(index, loader.providerIndex(false))
			Files.delete(path)
			assertTrue(lookup().isEmpty())
			assertTrue(loader.providerIndex(false).isEmpty())
			assertEquals(0, loader.activeInstanceCount())
		} finally {
			ExtensionIndexer.setProviderSystemEnabledForTests(true)
			root.toFile().deleteRecursively()
		}
	}

	@Test
	fun optionalRealImportedProviderDoesNotRetainInstances() {
		val source = System.getenv("ANILIFE_TEST_WASI_PROVIDER")
		org.junit.jupiter.api.Assumptions.assumeTrue(source != null, "Set ANILIFE_TEST_WASI_PROVIDER to run the real-provider test")
		val root = Files.createTempDirectory("real-provider-resources")
		val path = root.resolve("provider.wasm")
		try {
			Files.copy(java.nio.file.Path.of(source), path)
			val loader = WasmAnimeProviders(WasmProviderFileStore(root))
			val validation = loader.validateImported(path)
			if (validation.state != ImportedProviderState.Ready) {
				assertEquals(0, loader.activeInstanceCount())
				return
			}
			repeat(4) {
				Files.setLastModifiedTime(path, java.nio.file.attribute.FileTime.fromMillis(System.currentTimeMillis() + it * 2_000L))
				assertTrue(loader.importedProviderStatus(path))
				assertEquals(0, loader.activeInstanceCount())
			}
		} finally {
			Files.deleteIfExists(path)
			Files.deleteIfExists(root)
		}
	}

	@Test
	fun nativeInstancesAreReleasedAfterRepeatedLookupsAndFailures() {
		val root = Files.createTempDirectory("provider-resources")
		val path = root.resolve("provider-fixture.wasm")
		try {
			javaClass.getResourceAsStream("/providers/provider-fixture.wasm")!!.use { Files.copy(it, path) }
			val loader = WasmAnimeProviders(WasmProviderFileStore(root))
			repeat(8) {
				loader.sources(WasmAnimeTitle(0, null, emptyList()), 1.0, false)
				assertEquals(0, loader.activeInstanceCount())
			}
			Files.writeString(path, "(component (core module \$m (func (export \"info\") (result i32) i32.const 0)) (core instance \$i (instantiate \$m)) (func (export \"info\") (result bool) (canon lift (core func \$i \"info\"))))")
			// WAT text passes validation (compiling visits no guest code) and fails only when run.
			assertTrue(loader.importedProviderStatus(path))
			assertEquals(0, loader.activeInstanceCount())
			assertTrue(loader.sources(WasmAnimeTitle(0, null, emptyList()), 1.0, false).isEmpty())
			assertEquals(0, loader.activeInstanceCount())
		} finally {
			Files.deleteIfExists(path)
			Files.deleteIfExists(root)
		}
	}

	@Test
	fun wasiHttpProvidersAreUnsupportedWithoutRetainingInstances() = runBlocking {
		val root = Files.createTempDirectory("provider-http-resources")
		val path = root.resolve("http.wasm")
		try {
			javaClass.getResourceAsStream("/wasi-http-fixture.wasm")!!.use { Files.copy(it, path) }
			val loader = WasmAnimeProviders(WasmProviderFileStore(root))
			repeat(8) {
				assertFalse(loader.importedProviderStatus(path))
				assertEquals(0, loader.activeInstanceCount())
				loader.sources(WasmAnimeTitle(0, null, emptyList()), 1.0, false)
				assertEquals(0, loader.activeInstanceCount())
			}
			val catalog = ProviderCatalog(WasmProviderFileStore(root))
			val status = catalog.importedWithStatus().single()
			assertFalse(status.initialized)
			assertEquals(ImportedProviderState.Unsupported, status.state)
			assertTrue(status.reason!!.contains("wasi:http/"), status.reason)
			Files.delete(path)
			assertTrue(catalog.importedWithStatus().isEmpty())
			Files.writeString(path, "not a component")
			val invalid = catalog.importedWithStatus().single()
			assertFalse(invalid.initialized)
			assertEquals(ImportedProviderState.Invalid, invalid.state)
		} finally {
			Files.deleteIfExists(path)
			Files.deleteIfExists(root)
		}
	}
}
