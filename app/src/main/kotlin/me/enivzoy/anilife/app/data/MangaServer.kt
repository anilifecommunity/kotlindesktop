package me.enivzoy.anilife.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.boolean
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.double
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.Proxy
import java.net.URI

// Suwayomi sets the legacy flag on mixed catalogs too. Use the same rating
// distinction as the .pb browser, retaining the flag for older responses.
private fun sourceEligible(warning: String?, nsfw: Boolean): Boolean = when (warning) {
    "MIXED" -> true
    "SAFE", null -> !nsfw
    else -> false
}

internal data class MangaSource(
    val id: String, val name: String, val lang: String, val nsfw: Boolean,
    val contentWarning: String? = null,
) {
    val eligible get() = sourceEligible(contentWarning, nsfw)
}
internal data class MangaTitle(val id: Int, val title: String, val author: String? = null)
internal class MangaPackageUnavailable : IOException("Package unavailable from the selected repository.")
internal class MangaRepositoryFailure(cause: IOException) : IOException("Suwayomi could not load the repository.", cause)
internal enum class SourceProblem { DENIED, LIMITED, TIMEOUT, OFFLINE, TEMPORARY, REJECTED }
internal class MangaSourceFailure(val problem: SourceProblem) : IOException("Suwayomi search: $problem")

private fun sourceProblem(text: String): SourceProblem = when {
    Regex("""(?i)\b429\b|too many requests|rate limit""").containsMatchIn(text) -> SourceProblem.LIMITED
    Regex("""(?i)\b(401|403)\b|forbidden|cloudflare|captcha|access denied""").containsMatchIn(text) -> SourceProblem.DENIED
    Regex("""(?i)timed? ?out|\b(408|504)\b""").containsMatchIn(text) -> SourceProblem.TIMEOUT
    Regex("""(?i)\b50[0-3]\b|connection reset|temporarily unavailable""").containsMatchIn(text) -> SourceProblem.TEMPORARY
    else -> SourceProblem.REJECTED
}

internal class MangaLoginRequired : IOException("Sign in through the extension settings.")

// index is the stable GraphQL chapter ID. Suwayomi's page endpoint uses sourceOrder instead.
internal data class MangaChapter(
    val index: Int,
    val name: String,
    val number: Double,
    val lastPageRead: Int = 0,
    val read: Boolean = false,
)

/** Local Suwayomi 2.4+ bridge. Extension code and remote source requests stay in the server. */
internal class MangaServer(val port: Int = 4567, private val readTimeoutMs: Int = 45_000) {
    init {
        require(port in 1..65535)
    }

    private data class Pages(val manga: Int, val chapter: Int, val order: Int, val count: Int)

    @Volatile
    private var currentPages: Pages? = null

    suspend fun sources(): List<MangaSource> =
        graph("query { sources { nodes { id name lang isNsfw extension { contentWarning } } } }")
            .getValue("sources").jsonObject.getValue("nodes").jsonArray.map { node ->
                val source = node.jsonObject
                MangaSource(
                    source.getValue("id").jsonPrimitive.content,
                    source.getValue("name").jsonPrimitive.content,
                    source.getValue("lang").jsonPrimitive.content,
                    source.getValue("isNsfw").jsonPrimitive.boolean,
                    (source["extension"] as? JsonObject)?.get("contentWarning")?.jsonPrimitive?.content,
                )
            }.sortedWith(compareBy({ it.id == "0" }, { it.lang }, { it.name }))

    suspend fun search(sourceId: String, query: String): List<MangaTitle> {
        require(sourceId.toLongOrNull() != null && query.isNotBlank())
        val input = buildJsonObject {
            put("source", sourceId) // LongString, never a floating-point JSON number
            put("type", "SEARCH")
            put("page", 1)
            put("query", query.trim())
        }
        return mutate("fetchSourceManga", "mangas { id title author }", input)
            .getValue("mangas").jsonArray.map { node ->
                node.jsonObject.asTitle()
            }
    }

    private fun JsonObject.asTitle() = MangaTitle(
        getValue("id").jsonPrimitive.int, getValue("title").jsonPrimitive.content,
        this["author"]?.jsonPrimitive?.content?.takeUnless { it == "null" || it.isBlank() },
    )

    suspend fun savedTitle(id: Int, source: String): MangaTitle? {
        require(id > 0)
        val book = graph("query { manga(id: $id) { id sourceId title author } }")["manga"] as? JsonObject
        if (book?.get("sourceId")?.jsonPrimitive?.content != source || book["id"]?.jsonPrimitive?.int != id) return null
        return book.asTitle()
    }

    suspend fun chapters(mangaId: Int): List<MangaChapter> {
        val input = buildJsonObject {
            put("id", mangaId)
            put("fetchManga", false)
            put("fetchChapters", true)
        }
        val fields = "chapters { id sourceOrder name chapterNumber lastPageRead isRead }"
        return mutate("fetchMangaAndChapters", fields, input).getValue("chapters").jsonArray
            .sortedBy { it.jsonObject.getValue("sourceOrder").jsonPrimitive.int }
            .map { node ->
                val chapter = node.jsonObject
                MangaChapter(
                    chapter.getValue("id").jsonPrimitive.int,
                    chapter.getValue("name").jsonPrimitive.content,
                    chapter.getValue("chapterNumber").jsonPrimitive.double,
                    chapter.getValue("lastPageRead").jsonPrimitive.int.coerceAtLeast(0),
                    chapter.getValue("isRead").jsonPrimitive.boolean,
                )
            }
    }

    private suspend fun fetchPages(mangaId: Int, chapterIndex: Int): Pages {
        val fields = "chapter { id mangaId sourceOrder pageCount }"
        val chapter = mutate("fetchChapterPages", fields, buildJsonObject { put("chapterId", chapterIndex) })
            .getValue("chapter").jsonObject
        check(chapter.getValue("id").jsonPrimitive.int == chapterIndex &&
            chapter.getValue("mangaId").jsonPrimitive.int == mangaId) { "Suwayomi returned a different chapter." }
        val order = chapter.getValue("sourceOrder").jsonPrimitive.int
        val count = chapter.getValue("pageCount").jsonPrimitive.int
        check(order >= 0 && count in 1..100_000) { "No readable pages were found for this chapter." }
        return Pages(mangaId, chapterIndex, order, count).also { currentPages = it }
    }

    suspend fun pageCount(mangaId: Int, chapterIndex: Int): Int = fetchPages(mangaId, chapterIndex).count

    suspend fun page(mangaId: Int, chapterIndex: Int, pageIndex: Int): ByteArray {
        val info = currentPages?.takeIf { it.manga == mangaId && it.chapter == chapterIndex }
            ?: fetchPages(mangaId, chapterIndex)
        require(pageIndex in 0 until info.count)
        return request("/api/v1/manga/$mangaId/chapter/${info.order}/page/$pageIndex")
    }

    suspend fun progress(mangaId: Int, chapterIndex: Int, pageIndex: Int, read: Boolean) {
        require(mangaId > 0 && chapterIndex > 0 && pageIndex >= 0)
        val input = buildJsonObject {
            put("id", chapterIndex)
            putJsonObject("patch") {
                put("lastPageRead", pageIndex)
                if (read) put("isRead", true)
            }
        }
        mutate("updateChapter", "chapter { id }", input)
    }

    // An installed package may expose no eligible sources. Its package ID is still installed.
    suspend fun installedExtensions(): List<MangaExtension> =
        graph("query { extensions(condition: { isInstalled: true }) { nodes { pkgName name lang versionName contentWarning source { nodes { id name isNsfw } } } } }")
            .getValue("extensions").jsonObject.getValue("nodes").jsonArray.map { node ->
                val item = node.jsonObject
                val warning = item["contentWarning"]?.jsonPrimitive?.content
                val sources = item.getValue("source").jsonObject.getValue("nodes").jsonArray.filter {
                    sourceEligible(warning, it.jsonObject.getValue("isNsfw").jsonPrimitive.boolean)
                }
                val pkg = item.getValue("pkgName").jsonPrimitive.content
                MangaExtension(pkg, item["name"]?.jsonPrimitive?.content ?: pkg,
                    item["lang"]?.jsonPrimitive?.content ?: "all", item["versionName"]?.jsonPrimitive?.content.orEmpty(),
                    false, sources.map { it.jsonObject.getValue("name").jsonPrimitive.content },
                    sources.map { it.jsonObject.getValue("id").jsonPrimitive.content })
            }

    suspend fun installedPackages() = installedExtensions().associate { it.pkg to it.sourceIds.size }

    suspend fun repositories(): Set<String> =
        graph("query { extensionStores { nodes { indexUrl } } }")
            .getValue("extensionStores").jsonObject.getValue("nodes").jsonArray
            .mapTo(mutableSetOf()) { it.jsonObject.getValue("indexUrl").jsonPrimitive.content }

    suspend fun refreshRepositories() {
        mutate("fetchExtensions", "extensions { pkgName }", buildJsonObject {})
    }

    suspend fun removeRepository(indexUrl: String) = installLock.withLock {
        val url = repositoryUrl(indexUrl)
        if (url in repositories()) {
            mutate("removeExtensionStore", "clientMutationId", buildJsonObject { put("indexUrl", url) })
            check(url !in repositories())
        }
    }

    suspend fun uninstall(pkg: String) = installLock.withLock {
        if (pkg in installedPackages()) {
            mutate("updateExtension", "clientMutationId", buildJsonObject {
                put("id", pkg)
                putJsonObject("patch") { put("uninstall", true) }
            })
            check(pkg !in installedPackages())
        }
    }

    private fun repositoryUrl(indexUrl: String): String {
        val uri = requireNotNull(MangaCatalog.remoteUrl(indexUrl)) { "Choose an HTTPS manga index." }
        // Suwayomi persists store URLs. Never register a URL carrying query credentials.
        require(uri.rawQuery == null) { "Choose a repository without query parameters." }
        return uri.toString()
    }

    suspend fun addRepository(indexUrl: String): String {
        val url = repositoryUrl(indexUrl)
        try {
            if (url !in repositories()) {
                val added = mutate("addExtensionStore", "extensionStore { indexUrl }", buildJsonObject { put("indexUrl", url) })
                if (added["extensionStore"]?.jsonObject?.get("indexUrl")?.jsonPrimitive?.content != url) {
                    throw IOException("Unexpected extension store.")
                }
            }
        } catch (failure: IOException) {
            throw MangaRepositoryFailure(failure)
        }
        return url
    }

    private companion object {
        // Different screens can create separate clients for the same Suwayomi instance.
        val installLock = Mutex()
    }

    // Only pass a repository that was shown in the install confirmation dialog.
    suspend fun install(pkg: String, confirmedRepository: String? = null) = installLock.withLock {
        require(pkg.matches(Regex("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+")))
        val url = confirmedRepository?.let(::repositoryUrl)
        if (pkg in installedPackages()) return@withLock
        if (url != null) addRepository(url)
        val catalog = try {
            mutate("fetchExtensions", "extensions { pkgName isInstalled storeIndexUrl }", buildJsonObject {})
        } catch (failure: IOException) {
            throw MangaRepositoryFailure(failure)
        }
        val available = catalog.getValue("extensions").jsonArray.firstOrNull {
            val entry = it.jsonObject
            entry["pkgName"]?.jsonPrimitive?.content == pkg &&
                (url == null || entry["storeIndexUrl"]?.jsonPrimitive?.content == url)
        } ?: throw MangaPackageUnavailable()
        if (available.jsonObject.getValue("isInstalled").jsonPrimitive.boolean) return@withLock
        val input = buildJsonObject {
            put("id", pkg)
            putJsonObject("patch") { put("install", true) }
        }
        val extension = mutate("updateExtension", "extension { pkgName isInstalled }", input).getValue("extension").jsonObject
        check(extension["pkgName"]?.jsonPrimitive?.content == pkg && extension["isInstalled"]?.jsonPrimitive?.boolean == true) {
            "Suwayomi could not install the selected extension."
        }
    }

    private suspend fun mutate(field: String, fields: String, input: JsonObject): JsonObject {
        val type = field.replaceFirstChar { it.uppercaseChar() } + "Input!"
        val query = "mutation(\$input: $type) { $field(input: \$input) { $fields } }"
        return graph(query, input).getValue(field).jsonObject
    }

    private suspend fun graph(query: String, input: JsonObject? = null): JsonObject = withContext(Dispatchers.IO) {
        val body = buildJsonObject {
            put("query", query)
            if (input != null) putJsonObject("variables") { put("input", input) }
        }
        val raw = request("/api/graphql", body.toString())
        val response = Json.parseToJsonElement(raw.decodeToString()).jsonObject
        val errors = response["errors"] as? JsonArray
        if (!errors.isNullOrEmpty()) {
            // Never display arbitrary server text, which can contain URLs and stack traces.
            if (errors.any {
                    it.jsonObject["message"]?.jsonPrimitive?.content
                        ?.contains("username and password in the extension settings", ignoreCase = true) == true
                }) throw MangaLoginRequired()
            if ("fetchSourceManga" in query) {
                throw MangaSourceFailure(sourceProblem(errors.joinToString(" ") {
                    it.jsonObject["message"]?.jsonPrimitive?.content.orEmpty().take(1024)
                }))
            }
            throw IOException("Suwayomi rejected this request. Check the source and server permissions.")
        }
        response.getValue("data").jsonObject
    }

    private suspend fun request(path: String, json: String? = null): ByteArray = runInterruptible(Dispatchers.IO) {
        checkEnabled()
        val limit = if (json == null) 32 * 1024 * 1024 else 8 * 1024 * 1024
        val connection = URI.create("http://127.0.0.1:$port$path").toURL()
            .openConnection(Proxy.NO_PROXY) as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.useCaches = false
            connection.connectTimeout = 3_000
            connection.readTimeout = readTimeoutMs
            if (json != null) {
                connection.requestMethod = "POST"
                connection.doOutput = true
                connection.setRequestProperty("Content-Type", "application/json")
                connection.outputStream.use { it.write(json.toByteArray()) }
            }
            val status = connection.responseCode
            if (status !in 200..299 && json?.contains("fetchSourceManga") == true) {
                throw MangaSourceFailure(sourceProblem(status.toString()))
            }
            if (status !in 200..299) throw IOException("Suwayomi returned HTTP $status.")
            if (connection.contentLengthLong > limit) throw IOException("Suwayomi response is too large.")
            connection.inputStream.use { stream ->
                // Page responses usually declare a size. Avoid growing and then copying a second large buffer.
                val length = connection.contentLengthLong
                if (json == null && length in 1L..limit.toLong()) {
                    val page = ByteArray(length.toInt())
                    if (stream.readNBytes(page, 0, page.size) != page.size || stream.read() != -1) {
                        throw IOException("Incomplete Suwayomi page.")
                    }
                    checkEnabled()
                    return@runInterruptible page
                }
                val bytes = ByteArrayOutputStream()
                val buffer = ByteArray(16 * 1024)
                while (true) {
                    checkEnabled()
                    val n = stream.read(buffer)
                    if (n == -1) break
                    if (n > limit - bytes.size()) throw IOException("Suwayomi response is too large.")
                    bytes.write(buffer, 0, n)
                }
                checkEnabled()
                bytes.toByteArray()
            }
        } catch (e: ConnectException) {
            if (json?.contains("fetchSourceManga") == true) throw MangaSourceFailure(SourceProblem.OFFLINE)
            throw IOException("Start Suwayomi Server on port $port and try again.", e)
        } finally {
            connection.disconnect()
        }
    }

    private fun checkEnabled() {
        check(ExtensionIndexer.isProviderSystemEnabled) { "ExtIndex has disabled providers." }
    }
}
