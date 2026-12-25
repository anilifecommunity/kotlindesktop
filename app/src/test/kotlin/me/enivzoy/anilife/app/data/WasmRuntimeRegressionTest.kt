package me.enivzoy.anilife.app.data

import ch.qos.logback.classic.Logger
import ch.qos.logback.classic.spi.ILoggingEvent
import ch.qos.logback.core.read.ListAppender
import kotlinx.coroutines.runBlocking
import org.slf4j.LoggerFactory
import java.nio.file.Files
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class WasmRuntimeRegressionTest {
	@Test
	fun simultaneousProviderCallbacksKeepTheirOwnCaches() {
		val loader = WasmAnimeProviders()
		val workers = java.util.concurrent.Executors.newFixedThreadPool(4)
		val barrier = java.util.concurrent.CyclicBarrier(4)
		val wat = """(component
		  (import "anilili:provider/host@1.0.0" (instance ${'$'}host
		    (export "cache-set" (func (param "key" string) (param "value" string) (param "ttl" u32)))))
		  (core module ${'$'}mem (memory (export "memory") 1) (data (i32.const 0) "abcdefgh"))
		  (core instance ${'$'}m (instantiate ${'$'}mem))
		  (core func ${'$'}set (canon lower (func ${'$'}host "cache-set") (memory (core memory ${'$'}m "memory"))))
		  (core module ${'$'}guest
		    (import "" "set" (func ${'$'}set (param i32 i32 i32 i32 i32)))
		    (func (export "write") (param i32)
		      local.get 0 i32.const 1 i32.const 0 i32.const 1 i32.const 30 call ${'$'}set))
		  (core instance ${'$'}i (instantiate ${'$'}guest (with "" (instance (export "set" (func ${'$'}set))))))
		  (func (export "write") (param "index" u32) (canon lift (core func ${'$'}i "write")))
		)"""
		try {
			ai.tegmentum.wasmtime4j.factory.WasmRuntimeFactory.create().createComponentEngine().use { engine ->
				engine.compileComponent(wat.toByteArray(), "callback-test").use { component ->
					val caches = List(4) { java.util.concurrent.ConcurrentHashMap<String, WasmAnimeProviders.CacheValue>() }
					val firstClosed = java.util.concurrent.CountDownLatch(1)
					val tasks = caches.mapIndexed { index, cache ->
						workers.submit {
							barrier.await(10, java.util.concurrent.TimeUnit.SECONDS)
							loader.withInstance(component, emptySet(), cache) { instance ->
								barrier.await(10, java.util.concurrent.TimeUnit.SECONDS)
								instance.invoke("write", ai.tegmentum.wasmtime4j.wit.WitU32.ofUnsigned(index.toLong()))
								barrier.await(10, java.util.concurrent.TimeUnit.SECONDS)
								if (index != 0) {
									check(firstClosed.await(10, java.util.concurrent.TimeUnit.SECONDS))
									instance.invoke("write", ai.tegmentum.wasmtime4j.wit.WitU32.ofUnsigned(index + 4L))
								}
							}
							if (index == 0) firstClosed.countDown()
						}
					}
					tasks.forEach { it.get(40, java.util.concurrent.TimeUnit.SECONDS) }
					assertEquals(listOf(setOf("a"), setOf("b", "f"), setOf("c", "g"), setOf("d", "h")), caches.map { it.keys.toSet() })
				}
			}
		} finally {
			workers.shutdownNow()
		}
	}

	@BeforeTest
	fun enableProviders() {
		ExtensionIndexer.setProviderSystemEnabledForTests(true)
	}

	@Test
	fun fixtureInitializesWhenImported() = runBlocking {
		val root = Files.createTempDirectory("valid-imported-provider")
		try {
			javaClass.getResourceAsStream("/providers/provider-fixture.wasm")!!.use { Files.copy(it, root.resolve("provider-fixture.wasm")) }
			assertTrue(ProviderCatalog(WasmProviderFileStore(root)).importedWithStatus().single().initialized)
		} finally {
			Files.deleteIfExists(root.resolve("provider-fixture.wasm"))
			Files.deleteIfExists(root)
		}
	}

	@Test
	fun importedProviderRunsServersWithoutNetwork() {
		val root = Files.createTempDirectory("provider-servers")
		val path = root.resolve("provider-fixture.wasm")
		val logger = LoggerFactory.getLogger("AniLife.providers") as Logger
		val events = ListAppender<ILoggingEvent>().apply { start() }
		logger.addAppender(events)
		try {
			javaClass.getResourceAsStream("/providers/provider-fixture.wasm")!!.use { Files.copy(it, path) }
			val loader = WasmAnimeProviders(WasmProviderFileStore(root))
			assertTrue(loader.sources(WasmAnimeTitle(0, null, emptyList()), 1.0, false).isEmpty())
			assertEquals(1, events.list.count { it.formattedMessage.contains("resolved episode=1.0") })
		} finally {
			logger.detachAppender(events)
			events.stop()
			Files.deleteIfExists(path)
			Files.deleteIfExists(root)
		}
	}

	@Test
	fun adultModulesAreSkippedForNonAdultTitles() {
		val root = Files.createTempDirectory("provider-adult-filter")
		val path = root.resolve("hentai-fixture.wasm")
		val logger = LoggerFactory.getLogger("AniLife.providers") as Logger
		val events = ListAppender<ILoggingEvent>().apply { start() }
		logger.addAppender(events)
		try {
			javaClass.getResourceAsStream("/providers/provider-fixture.wasm")!!.use { Files.copy(it, path) }
			WasmAnimeProviders(WasmProviderFileStore(root))
				.sources(WasmAnimeTitle(0, null, emptyList()), 1.0, false, adult = false)
			assertFalse(events.list.any { it.formattedMessage.contains("Initialized imported provider hentai-fixture.wasm") })

			events.list.clear()
			WasmAnimeProviders(WasmProviderFileStore(root))
				.sources(WasmAnimeTitle(0, null, emptyList()), 1.0, false, adult = true)
			assertTrue(events.list.any { it.formattedMessage.contains("Initialized imported provider hentai-fixture.wasm") })
		} finally {
			logger.detachAppender(events)
			events.stop()
			Files.deleteIfExists(path)
			Files.deleteIfExists(root)
		}
	}

	@Test
	fun serverQueryPreservesTypedOptionalIdsAndTitles() {
		val query = wasmServerQuery(WasmAnimeTitle(42, 123, listOf("First", "First", "Second")), 1.5, true).toJava()
		assertEquals(42, query["anilist-id"])
		assertEquals(123, (query["mal-id"] as java.util.Optional<*>).get())
		assertEquals(listOf("First", "Second"), query["titles"])
		assertEquals(1.5, query["episode"])
		assertEquals(true, query["dub"])
		val withoutMal = wasmServerQuery(WasmAnimeTitle(0, null, emptyList()), 1.0, false).toJava()
		assertFalse((withoutMal["mal-id"] as java.util.Optional<*>).isPresent)
		assertEquals(emptyList<String>(), withoutMal["titles"])
	}

	@Test
	fun infiniteGuestExhaustsFuel() = verifyRejected(
		"""(component
		  (core module ${'$'}m (func (export "info") (result i32) (loop ${'$'}forever br ${'$'}forever) i32.const 0))
		  (core instance ${'$'}i (instantiate ${'$'}m))
		  (func (export "info") (result bool) (canon lift (core func ${'$'}i "info")))
		)""", "fuel"
	)

	@Test
	fun infiniteGuestHitsEpochDeadline() = verifyRejected(
		"""(component
		  (core module ${'$'}m (func (export "info") (result i32) (loop ${'$'}forever br ${'$'}forever) i32.const 0))
		  (core instance ${'$'}i (instantiate ${'$'}m))
		  (func (export "info") (result bool) (canon lift (core func ${'$'}i "info")))
		)""", "interrupt", WasmProviderLimits(fuel = Long.MAX_VALUE, timeoutMillis = 100)
	)

	@Test
	fun guestMemoryAtLimitCanInstantiate() = verifyRejected(
		"""(component
		  (core module ${'$'}m (memory 1024) (func (export "info") (result i32) i32.const 0))
		  (core instance ${'$'}i (instantiate ${'$'}m))
		  (func (export "info") (result bool) (canon lift (core func ${'$'}i "info")))
		)""", "Provider info was not a record"
	)

	@Test
	fun oversizedGuestMemoryIsRejected() = verifyRejected(
		"""(component
		  (core module ${'$'}m (memory 1025) (func (export "info") (result i32) i32.const 0))
		  (core instance ${'$'}i (instantiate ${'$'}m))
		  (func (export "info") (result bool) (canon lift (core func ${'$'}i "info")))
		)""", "memory"
	)

	@Test
	fun statusValidationDoesNotInstantiateGuest() {
		val root = Files.createTempDirectory("provider-status-no-instance")
		val path = root.resolve("probe.wasm")
		try {
			Files.writeString(
				path,
				"""(component
				  (core module ${'$'}m (func (export "info") (result i32) (loop ${'$'}forever br ${'$'}forever) i32.const 0))
				  (core instance ${'$'}i (instantiate ${'$'}m))
				  (func (export "info") (result bool) (canon lift (core func ${'$'}i "info")))
				)""",
			)
			val loader = WasmAnimeProviders(WasmProviderFileStore(root), WasmProviderLimits(timeoutMillis = 100))
			assertTrue(loader.importedProviderStatus(path))
			assertEquals(0, loader.activeInstanceCount())
			assertTrue(loader.sources(WasmAnimeTitle(0, null, emptyList()), 1.0, false).isEmpty())
			assertEquals(0, loader.activeInstanceCount())
		} finally {
			Files.deleteIfExists(path)
			Files.deleteIfExists(root)
		}
	}

	private fun verifyRejected(wat: String, expected: String, limits: WasmProviderLimits = WasmProviderLimits()) {
		val root = Files.createTempDirectory("provider-limits")
		val path = root.resolve("probe.wasm")
		val logger = LoggerFactory.getLogger("AniLife.providers") as Logger
		val events = ListAppender<ILoggingEvent>().apply { start() }
		logger.addAppender(events)
		try {
			Files.writeString(path, wat)
			val loader = WasmAnimeProviders(WasmProviderFileStore(root), limits)
			assertTrue(loader.sources(WasmAnimeTitle(0, null, emptyList()), 1.0, false).isEmpty())
			assertTrue(events.list.any { it.formattedMessage.contains(expected, ignoreCase = true) }, events.list.joinToString { it.formattedMessage })
		} finally {
			logger.detachAppender(events)
			events.stop()
			Files.deleteIfExists(path)
			Files.deleteIfExists(root)
		}
	}
}
