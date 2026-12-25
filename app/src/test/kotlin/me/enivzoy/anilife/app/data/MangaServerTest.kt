package me.enivzoy.anilife.app.data

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.IOException
import java.net.InetSocketAddress
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class MangaServerTest {
    private class Fixture {
        val calls = CopyOnWriteArrayList<JsonObject>()
        val paths = CopyOnWriteArrayList<String>()
        var status = 200
        var respond: (String) -> String = { """{"data":{}}""" }
        fun input(index: Int) = calls[index].getValue("variables").jsonObject.getValue("input").jsonObject
    }

    private fun localServer(test: suspend Fixture.(MangaServer) -> Unit) = runBlocking {
        val fixture = Fixture()
        val old = ExtensionIndexer.isProviderSystemEnabled
        val http = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        http.createContext("/") { exchange ->
            exchange.use {
                fixture.paths += it.requestURI.path
                val bytes = if (it.requestURI.path == "/api/graphql" && it.requestMethod == "POST") {
                    val call = Json.parseToJsonElement(it.requestBody.readBytes().decodeToString()).jsonObject
                    fixture.calls += call
                    fixture.respond(call.getValue("query").jsonPrimitive.content).toByteArray()
                } else {
                    byteArrayOf(1, 2, 3)
                }
                if (fixture.status == 302) it.responseHeaders.add("Location", "/redirect")
                it.sendResponseHeaders(fixture.status, bytes.size.toLong())
                it.responseBody.write(bytes)
            }
        }
        http.start()
        try {
            ExtensionIndexer.setProviderSystemEnabledForTests(true)
            fixture.test(MangaServer(http.address.port))
        } finally {
            ExtensionIndexer.setProviderSystemEnabledForTests(old)
            http.stop(0)
        }
    }

    @Test
    fun mixedCatalogsStayAvailableAndAdultOnlySourcesStayHiddenInBothLists() = localServer { server ->
        val ratings = listOf("MIXED", "MIXED", "NSFW", "UNKNOWN", "SAFE")
        val names = listOf("MangaDex", "Weeb Central", "Restricted", "Unknown", "General")
        respond = { query ->
            val installed = "extensions(condition" in query
            val nodes = ratings.mapIndexed { i, warning ->
                val base = """"id":"$i","name":"${names[i]}","isNsfw":${warning != "SAFE"}"""
                if (installed) """{"pkgName":"test.pkg$i","contentWarning":"$warning","source":{"nodes":[{$base}]}}"""
                else """{$base,"lang":"en","extension":{"contentWarning":"$warning"}}"""
            }.joinToString(",")
            val field = if (installed) "extensions" else "sources"
            """{"data":{"$field":{"nodes":[$nodes]}}}"""
        }
        assertEquals(listOf("MangaDex", "Weeb Central", "General").sorted(),
            server.sources().filter { it.eligible }.map { it.name }.sorted())
        assertEquals(listOf(1, 1, 0, 0, 1), server.installedPackages().values.toList())
        assertTrue(calls.all { "contentWarning" in it.toString() })
    }

    @Test
    fun installedSourcesAndSearchPreserveLongIdsAndEscapeUserText() = localServer { server ->
        val source = "9223372036854775806"
        respond = { query ->
            if ("FetchSourceMangaInput" in query) {
                """{"data":{"fetchSourceManga":{"mangas":[{"id":51,"title":"A story"}]}}}"""
            } else {
                """{"data":{"sources":{"nodes":[{"id":"$source","name":"Bookshop","lang":"en","isNsfw":false}]}}}"""
            }
        }
        assertEquals(MangaSource(source, "Bookshop", "en", false), server.sources().single())
        val query = "An \"unusual\" name 君"
        assertEquals(MangaTitle(51, "A story"), server.search(source, query).single())
        assertEquals(source, input(1)["source"]?.jsonPrimitive?.content)
        assertEquals(query, input(1)["query"]?.jsonPrimitive?.content)
        assertTrue(query !in calls[1].getValue("query").jsonPrimitive.content)
    }

    @Test
    fun chapterIdsAndPageOrderAreNotInterchangeable() = localServer { server ->
        respond = { query ->
            when {
                "FetchMangaAndChaptersInput" in query -> """{"data":{"fetchMangaAndChapters":{"chapters":[
                    {"id":12,"sourceOrder":2,"name":"Two","chapterNumber":2,"lastPageRead":1,"isRead":false},
                    {"id":28,"sourceOrder":1,"name":"One","chapterNumber":1,"lastPageRead":3,"isRead":true}
                ]}}}"""
                "FetchChapterPagesInput" in query ->
                    """{"data":{"fetchChapterPages":{"chapter":{"id":12,"mangaId":51,"sourceOrder":2,"pageCount":3}}}}"""
                else -> """{"data":{"updateChapter":{"chapter":{"id":12}}}}"""
            }
        }
        val chapters = server.chapters(51)
        assertEquals(listOf(28, 12), chapters.map { it.index })
        assertTrue(chapters.first().read)
        assertEquals(1, chapters.last().lastPageRead)
        assertEquals(3, server.pageCount(51, 12))
        assertEquals("12", input(1).getValue("chapterId").toString())
        assertContentEquals(byteArrayOf(1, 2, 3), server.page(51, 12, 0))
        assertEquals("/api/v1/manga/51/chapter/2/page/0", paths.last())
        assertFailsWith<IllegalArgumentException> { server.page(51, 12, 3) }
        server.progress(51, 12, 2, true)
        assertEquals("12", input(2).getValue("id").toString())
        assertEquals(Json.parseToJsonElement("""{"lastPageRead":2,"isRead":true}"""), input(2)["patch"])
        ExtensionIndexer.setProviderSystemEnabledForTests(false)
        assertFailsWith<IllegalStateException> { server.page(51, 12, 1) }
        assertEquals(4, paths.size)
    }

    @Test
    fun confirmedInstallRegistersMissingStoreAndReusesItOnRetry() = localServer { server ->
        val pkg = "eu.kanade.tachiyomi.extension.en.test"
        val url = MangaCatalog.KEIYOUSHI
        var registered = false
        var installed = false
        respond = { query ->
            when {
                "extensions(condition" in query -> {
                    val nodes = if (installed) """[{"pkgName":"$pkg","source":{"nodes":[{"isNsfw":true}]}}]""" else "[]"
                    """{"data":{"extensions":{"nodes":$nodes}}}"""
                }
                "extensionStores" in query -> {
                    val nodes = if (registered) """[{"indexUrl":"$url"}]""" else "[]"
                    """{"data":{"extensionStores":{"nodes":$nodes}}}"""
                }
                "AddExtensionStoreInput" in query -> {
                    registered = true
                    """{"data":{"addExtensionStore":{"extensionStore":{"indexUrl":"$url"}}}}"""
                }
                "FetchExtensionsInput" in query ->
                    """{"data":{"fetchExtensions":{"extensions":[{"pkgName":"$pkg","isInstalled":$installed,"storeIndexUrl":"$url"}]}}}"""
                else -> {
                    installed = true
                    """{"data":{"updateExtension":{"extension":{"pkgName":"$pkg","isInstalled":true}}}}"""
                }
            }
        }
        coroutineScope {
            launch { server.install(pkg, "https://github.com/keiyoushi/extensions") }
            launch { MangaServer(server.port).install(pkg, url) }
        }
        assertEquals(url, input(2).getValue("indexUrl").jsonPrimitive.content)
        assertEquals(pkg, input(4).getValue("id").jsonPrimitive.content)
        assertEquals("true", input(4).getValue("patch").jsonObject["install"].toString())
        assertEquals(6, calls.size)
        assertEquals(1, calls.count { "updateExtension" in it.toString() })
        assertEquals(mapOf(pkg to 0), server.installedPackages())
    }

    @Test
    fun localIndexCannotRegisterAStoreAndRemoteInstallRejectsPackageFromAnotherStore() = localServer { server ->
        val url = MangaCatalog.KEIYOUSHI
        respond = { query ->
            when {
                "extensions(condition" in query -> """{"data":{"extensions":{"nodes":[]}}}"""
                "extensionStores" in query -> """{"data":{"extensionStores":{"nodes":[{"indexUrl":"$url"}]}}}"""
                else -> """{"data":{"fetchExtensions":{"extensions":[{"pkgName":"example.book","isInstalled":false,"storeIndexUrl":"https://other.test/index.pb"}]}}}"""
            }
        }
        assertFailsWith<MangaPackageUnavailable> { server.install("unknown.package") }
        assertFailsWith<MangaPackageUnavailable> { server.install("example.book", url) }
        assertEquals(5, calls.size)
        assertTrue(calls.none { "addExtensionStore" in it.toString() || "updateExtension" in it.toString() })
    }

    @Test
    fun rejectedRepositoryStopsBeforeFetchingOrInstalling() = localServer { server ->
        respond = { query ->
            if ("extensions(condition" in query) """{"data":{"extensions":{"nodes":[]}}}"""
            else if ("extensionStores" in query) """{"data":{"extensionStores":{"nodes":[]}}}"""
            else """{"errors":[{"message":"server details"}]}"""
        }
        assertFailsWith<MangaRepositoryFailure> { server.install("example.book", MangaCatalog.KEIYOUSHI) }
        assertEquals(3, calls.size)
    }

    @Test
    fun refreshAndRemoveRepositoryUseTheServerStateAndNeverUninstallPackages() = localServer { server ->
        var connected = true
        val url = MangaCatalog.KEIYOUSHI
        respond = { query ->
            when {
                "extensionStores" in query -> {
                    val nodes = if (connected) """[{"indexUrl":"$url"}]""" else "[]"
                    """{"data":{"extensionStores":{"nodes":$nodes}}}"""
                }
                "fetchExtensions" in query -> """{"data":{"fetchExtensions":{"extensions":[]}}}"""
                else -> {
                    connected = false
                    """{"data":{"removeExtensionStore":{"clientMutationId":null}}}"""
                }
            }
        }
        assertEquals(setOf(url), server.repositories())
        server.refreshRepositories()
        server.removeRepository(url)
        assertEquals(url, input(3).getValue("indexUrl").jsonPrimitive.content)
        assertTrue(server.repositories().isEmpty())
        assertTrue(calls.none { "updateExtension" in it.toString() })
    }

    @Test
    fun uninstallTargetsOnlyTheSelectedPackageAndRechecksInventory() = localServer { server ->
        var installed = true
        respond = { query ->
            if ("updateExtension" in query) {
                installed = false
                """{"data":{"updateExtension":{"clientMutationId":null}}}"""
            } else {
                val nodes = if (!installed) "[]" else """[{"pkgName":"test.books","name":"Books","lang":"all",
                    "versionName":"1.0","source":{"nodes":[{"id":"456","name":"Books","isNsfw":false}]}}]"""
                """{"data":{"extensions":{"nodes":$nodes}}}"""
            }
        }
        server.uninstall("test.books")
        server.uninstall("test.books")
        assertEquals("test.books", input(1).getValue("id").jsonPrimitive.content)
        assertEquals("true", input(1).getValue("patch").jsonObject["uninstall"].toString())
        assertEquals(1, calls.count { "updateExtension" in it.toString() })
        assertTrue(calls.none { "removeExtensionStore" in it.toString() })
    }

    @Test
    fun extIndexAndInvalidInputsStopBeforeAnyServerRequest() = localServer { server ->
        assertFailsWith<IllegalArgumentException> { MangaServer(0) }
        assertFailsWith<IllegalArgumentException> { server.addRepository("file:///tmp/index.pb") }
        assertFailsWith<IllegalArgumentException> { server.addRepository("https://example.org/provider.wasm") }
        assertFailsWith<IllegalArgumentException> { server.addRepository("https://example.org/index.pb?token=abc") }
        assertFailsWith<IllegalArgumentException> { server.install("../test") }
        assertFailsWith<IllegalArgumentException> { server.install("test.pkg", "https://example.org/index.pb?token=abc") }
        assertFailsWith<IllegalArgumentException> { server.install("../test", MangaCatalog.KEIYOUSHI) }
        ExtensionIndexer.setProviderSystemEnabledForTests(false)
        assertFailsWith<IllegalStateException> { server.sources() }
        assertFailsWith<IllegalStateException> { server.installedPackages() }
        assertFailsWith<IllegalStateException> { server.removeRepository(MangaCatalog.KEIYOUSHI) }
        assertFailsWith<IllegalStateException> { server.uninstall("test.books") }
        assertFailsWith<IllegalStateException> { server.refreshRepositories() }
        assertFailsWith<IllegalStateException> { server.addRepository(MangaCatalog.KEIYOUSHI) }
        assertFailsWith<IllegalStateException> { server.install("example.source") }
        assertTrue(paths.isEmpty())
    }

    @Test
    fun rejectsGraphQlErrorsAndDoesNotFollowRedirects() = localServer { server ->
        respond = { """{"errors":[{"message":"server details"}],"data":{"sources":{"nodes":[]}}}""" }
        assertFailsWith<IOException> { server.sources() }
        status = 302
        assertFailsWith<IOException> { server.sources() }
        assertEquals(listOf("/api/graphql", "/api/graphql"), paths.toList())
    }
}
