package me.enivzoy.anilife.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Dns
import okhttp3.OkHttpClient
import okhttp3.Request
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.jsoup.parser.Parser
import org.jsoup.select.NodeVisitor
import java.io.File
import java.io.InputStream
import java.net.InetAddress
import java.net.NetworkInterface
import java.net.Proxy
import java.net.URI
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.concurrent.TimeUnit
import java.util.zip.ZipFile

internal data class NovelChapter(val title: String, val paragraphs: List<String>)

/** Inert text only. No archive extraction, web view, stylesheet, font or image requests. */
internal class NovelBook(
    val title: String,
    val chapters: List<NovelChapter>,
    val previous: URI? = null,
    val next: URI? = null,
) {
    init { require(chapters.isNotEmpty()) }

    companion object {
        private const val MIB = 1024 * 1024
        private const val MAX_CHAPTERS = 1024
        private const val MAX_PARAGRAPHS = 65_536
        private val heading = Regex("""(?i)^(?:chapter\s+\S+|prologue|epilogue|第.{1,12}[话章回卷]).{0,120}$""")
        private val whitespace = Regex("""\s+""")

        suspend fun open(file: File, settings: AppSettings): NovelBook = runInterruptible(Dispatchers.IO) {
            val path = file.toPath()
            require(Files.isRegularFile(path, NOFOLLOW_LINKS))
            if (file.extension.equals("epub", true)) {
                require(settings.expLightNovels && Files.size(path) <= 128L * MIB)
                return@runInterruptible ZipFile(file).use { epub(it, file.nameWithoutExtension) }
            }
            val type = file.extension.lowercase()
            require(settings.expWebNovels && type in setOf("txt", "htm", "html"))
            val bytes = Files.newInputStream(path, NOFOLLOW_LINKS).use { it.bounded(if (type == "txt") 8 * MIB else 2 * MIB) }
            if (type == "txt") plain(bytes, file.nameWithoutExtension)
            else requireNotNull(html(bytes, file.nameWithoutExtension, null))
        }

        suspend fun web(url: String, settings: AppSettings): NovelBook {
            require(settings.expWebNovels && !settings.offlineMode && settings.proxyMode == "direct")
            val uri = publicChapterUri(url)
            val request = Request.Builder().url(uri.toASCIIString())
                .header("Accept", "text/html, application/xhtml+xml, text/plain").build()
            check(request.url.host.equals(uri.host, true))
            val host = request.url.host
            val resolved = me.enivzoy.anilife.core.net.DnsRuntime.resolve(host)
            return runInterruptible(Dispatchers.IO) {
                val addresses = resolved ?: Dns.SYSTEM.lookup(host)
                if (addresses.isEmpty() || addresses.any { !isPublicChapterAddress(it) || NetworkInterface.getByInetAddress(it) != null }) {
                    throw java.net.UnknownHostException("A public host is required")
                }
                // Pin this request to the checked addresses and keep normal TLS host verification.
                val client = webClient.newBuilder().dns(object : Dns {
                    override fun lookup(hostname: String): List<InetAddress> {
                        if (hostname != host) throw java.net.UnknownHostException("Unexpected host")
                        return addresses
                    }
                }).build()
                client.newCall(request).execute().use { response ->
                    check(response.isSuccessful)
                    val body = checkNotNull(response.body)
                    val type = body.contentType()?.let { it.type + "/" + it.subtype }
                    require(type in setOf("text/html", "application/xhtml+xml", "text/plain"))
                    val bytes = body.byteStream().bounded(2 * MIB)
                    if (type == "text/plain") plain(bytes, uri.host) else requireNotNull(html(bytes, uri.host, uri))
                }
            }
        }

        private fun InputStream.bounded(limit: Int) = readNBytes(limit + 1).also { require(it.size in 1..limit) }

        private fun plain(bytes: ByteArray, title: String): NovelBook {
            val chapters = mutableListOf<NovelChapter>()
            var label = title
            var lines = mutableListOf<String>()
            fun finish() {
                if (lines.isNotEmpty()) chapters += NovelChapter(label, lines)
                lines = mutableListOf()
                require(chapters.size <= MAX_CHAPTERS)
            }
            for (line in paragraphs(bytes.decodeToString(throwOnInvalidSequence = true).removePrefix("\uFEFF"))) {
                if (heading.matches(line)) {
                    finish()
                    label = line
                } else lines.add(line)
            }
            finish()
            return NovelBook(title, chapters)
        }

        private fun paragraphs(text: String): List<String> {
            val result = mutableListOf<String>()
            for (raw in text.lineSequence()) {
                val line = raw.trim()
                if (line.isEmpty()) continue
                require('\u0000' !in line)
                result.addAll(line.chunked(1800))
                require(result.size <= MAX_PARAGRAPHS)
            }
            return result
        }

        private fun parse(bytes: ByteArray, xml: Boolean): org.jsoup.nodes.Document {
            // Bound markup amplification before constructing the DOM. Jsoup never resolves external entities.
            require(bytes.count { it == '<'.code.toByte() } <= 40_000)
            val parser = if (xml) Parser.xmlParser() else Parser.htmlParser()
            return Jsoup.parse(bytes.inputStream(), null, "", parser.setMaxDepth(96))
        }

        internal fun html(bytes: ByteArray, fallback: String, origin: URI?): NovelBook? {
            require(bytes.size in 1..2 * MIB)
            val doc = parse(bytes, false)
            fun adjacent(rel: String): URI? {
                if (origin == null) return null
                val href = doc.select("link[rel][href], a[rel][href]").firstOrNull {
                    it.attr("rel").lowercase().split(whitespace).contains(rel)
                }?.attr("href") ?: return null
                return try {
                    publicChapterUri(origin.resolve(href).toString()).takeIf { it.host.equals(origin.host, true) && it != origin }
                } catch (_: IllegalArgumentException) { null }
            }
            val previous = adjacent("prev")
            val next = adjacent("next")
            doc.select("script, style, noscript, template, nav, footer, form, button, iframe, object, embed, svg, canvas, [hidden]").remove()
            val body = doc.selectFirst("article") ?: doc.selectFirst("main") ?: doc.body()
            val title = (body.selectFirst("h1,h2")?.text() ?: doc.title()).ifBlank { fallback }.take(180)
            val text = StringBuilder()
            body.traverse(object : NodeVisitor {
                override fun head(node: Node, depth: Int) {
                    if (node is Element && (node.isBlock || node.normalName() == "br")) text.appendLine()
                    if (node is TextNode) text.append(node.wholeText.replace(whitespace, " "))
                }
                override fun tail(node: Node, depth: Int) {
                    if (node is Element && node.isBlock) text.appendLine()
                }
            })
            val lines = paragraphs(text.toString())
            val content = if (lines.size > 1 && lines.first() == title) lines.drop(1) else lines
            if (content.isEmpty()) return null
            return NovelBook(title, listOf(NovelChapter(title, content)), previous, next)
        }

        private fun epub(zip: ZipFile, fallback: String): NovelBook {
            require(zip.size() in 1..5000)
            val names = hashSetOf<String>()
            for (entry in zip.entries()) require(names.add(entry.name))
            var remaining = 12 * MIB
            fun read(path: String, limit: Int): ByteArray {
                val entry = requireNotNull(zip.getEntry(path))
                require(!entry.isDirectory && entry.size in 1L..minOf(limit, remaining).toLong())
                val bytes = zip.getInputStream(entry).use { it.bounded(entry.size.toInt()) }
                require(bytes.size.toLong() == entry.size)
                remaining -= bytes.size
                return bytes
            }
            fun Element.tags(name: String) = getAllElements().asSequence()
                .filter { it.normalName().substringAfterLast(':') == name }.toList()
            val container = parse(read("META-INF/container.xml", 512 * 1024), true)
            val path = archivePath("", container.tags("rootfile").first().attr("full-path"))
            val opf = parse(read(path, MIB), true)
            val title = opf.tags("title").firstOrNull()?.text()?.take(180)?.ifBlank { fallback } ?: fallback
            val manifest = mutableMapOf<String, String>()
            for (item in opf.tags("item")) {
                if (item.attr("media-type") !in setOf("application/xhtml+xml", "text/html")) continue
                val id = item.attr("id")
                require(id.isNotBlank() && id !in manifest)
                manifest[id] = archivePath(path.substringBeforeLast('/', ""), item.attr("href"))
            }
            val spine = opf.tags("itemref")
            require(spine.size in 1..MAX_CHAPTERS)
            var paragraphs = 0
            val chapters = mutableListOf<NovelChapter>()
            for (ref in spine) {
                if (Thread.currentThread().isInterrupted) throw InterruptedException()
                if (ref.attr("linear") == "no") continue
                val chapter = manifest[ref.attr("idref")] ?: continue
                val bytes = read(chapter, 2 * MIB)
                val parsed = html(bytes, chapter.substringAfterLast('/').substringBeforeLast('.'), null) ?: continue
                val part = parsed.chapters.single()
                paragraphs += part.paragraphs.size
                require(paragraphs <= MAX_PARAGRAPHS)
                chapters += part
            }
            return NovelBook(title, chapters)
        }

        private fun archivePath(directory: String, href: String): String {
            val uri = URI.create(href.replace(" ", "%20"))
            require(!uri.isAbsolute && uri.rawAuthority == null && uri.rawQuery == null)
            val path = uri.path
            require(path.isNotBlank() && !path.startsWith('/') && '\\' !in path && '\u0000' !in path)
            val parts = directory.split('/').filter { it.isNotBlank() }.toMutableList()
            for (part in path.split('/')) when (part) {
                "", "." -> Unit
                ".." -> { require(parts.isNotEmpty()); parts.removeAt(parts.lastIndex) }
                else -> parts.add(part)
            }
            return parts.joinToString("/")
        }
    }
}

internal fun publicChapterUri(url: String): URI {
    require(url.length <= 4096)
    val uri = URI.create(url.trim())
    require(uri.scheme.equals("https", true) && uri.port in setOf(-1, 443) && uri.rawUserInfo == null)
    val host = requireNotNull(uri.host).lowercase()
    require('.' in host && host.substringAfterLast('.').any { it in 'a'..'z' } && ':' !in host)
    require(listOf(".localhost", ".local", ".internal", ".home", ".onion").none { host.endsWith(it) })
    return URI.create(uri.toASCIIString().substringBefore('#'))
}

internal fun isPublicChapterAddress(address: InetAddress): Boolean {
    if (address.isAnyLocalAddress || address.isLoopbackAddress || address.isLinkLocalAddress ||
        address.isSiteLocalAddress || address.isMulticastAddress) return false
    val bytes = address.address.map { it.toInt() and 255 }
    val (a, b, c) = bytes
    if (bytes.size == 16) {
        if (a !in 0x20..0x3f || (a == 0x20 && b == 2)) return false
        return !(a == 0x20 && b == 1 && (c < 2 || (c == 13 && bytes[3] == 184)))
    }
    return a in 1..223 && !(a == 100 && b in 64..127) && !(a == 192 && (b == 0 || b == 88 && c == 99)) &&
        !(a == 198 && (b == 18 || b == 19 || b == 51 && c == 100)) && !(a == 203 && b == 0 && c == 113)
}

private val webClient by lazy {
    OkHttpClient.Builder().proxy(Proxy.NO_PROXY).followRedirects(false).followSslRedirects(false)
        .retryOnConnectionFailure(false).connectTimeout(7, TimeUnit.SECONDS).callTimeout(20, TimeUnit.SECONDS)
        .build()
}

internal const val NOVEL_MARK_LIMIT = 256
internal const val NOVEL_DEFAULT_SPEED = 30
internal val novelSpeedRange = 5..120

/** Paragraph 0 is the chapter heading. Bookmarks have no character range. */
internal data class NovelMark(
    val chapter: Int, val paragraph: Int, val offset: Int, val start: Int = 0, val end: Int = 0,
) {
    val highlight get() = end > start

    fun excerpt(book: NovelBook): String? {
        val section = book.chapters.getOrNull(chapter) ?: return null
        if (paragraph == 0 && !highlight) return section.title
        val text = section.paragraphs.getOrNull(paragraph - 1) ?: return null
        return when {
            !highlight -> text
            start >= 0 && end <= text.length -> text.substring(start, end)
            else -> null
        }
    }
}

internal data class NovelPosition(
    val chapter: Int = 0, val paragraph: Int = 0, val fontSize: Int = 19, val offset: Int = 0,
    val speed: Int = NOVEL_DEFAULT_SPEED, val marks: List<NovelMark> = emptyList(),
) {
    fun encode(): String = buildString {
        append("$chapter,$paragraph,$fontSize,$offset")
        if (speed != NOVEL_DEFAULT_SPEED) append(",$speed")
        for (mark in marks.take(NOVEL_MARK_LIMIT)) with(mark) {
            appendLine()
            append("$chapter,$paragraph,$offset,$start,$end")
        }
    }
}

/** The position file contains numbers only. Raw paths, URLs and query strings never go to disk. */
internal class NovelPositions(private val directory: File = File(dependencyDirectory().parentFile, "novel-progress")) {
    private val lock = Mutex()
    private fun record(key: String) = directory.toPath().resolve(UUID.nameUUIDFromBytes(key.toByteArray()).toString())

    suspend fun load(key: String) = withContext(Dispatchers.IO) {
        lock.withLock {
            val file = record(key)
            val limit = 16 * 1024
            if (!Files.isRegularFile(file, NOFOLLOW_LINKS) || Files.size(file) > limit) return@withLock NovelPosition()
            val lines = Files.newInputStream(file, NOFOLLOW_LINKS).use { it.readNBytes(limit) }
                .decodeToString().lineSequence().iterator()
            val parts = lines.next().split(',')
            val marks = lines.asSequence().take(NOVEL_MARK_LIMIT).mapNotNull { line ->
                val fields = line.split(',')
                if (fields.size != 5) return@mapNotNull null
                val (chapter, paragraph, offset, start, end) = fields.map { it.toIntOrNull() ?: return@mapNotNull null }
                if (chapter < 0 || paragraph < 0 || offset !in 0..1_000_000 || start < 0 ||
                    (end <= start && (start != 0 || end != 0))) return@mapNotNull null
                NovelMark(chapter, paragraph, offset, start, end)
            }.distinct().toList()
            fun number(index: Int, fallback: Int) = parts.getOrNull(index)?.toIntOrNull() ?: fallback
            NovelPosition(
                number(0, 0).coerceAtLeast(0), number(1, 0).coerceAtLeast(0), number(2, 19).coerceIn(14, 34),
                number(3, 0).takeIf { it in 0..1_000_000 } ?: 0,
                number(4, NOVEL_DEFAULT_SPEED).coerceIn(novelSpeedRange), marks,
            )
        }
    }

    suspend fun save(key: String, position: NovelPosition) = withContext(Dispatchers.IO) {
        lock.withLock {
            val path = Files.createDirectories(directory.toPath())
            check(Files.isDirectory(path, NOFOLLOW_LINKS))
            val temp = Files.createTempFile(path, "reading-", ".part")
            try {
                Files.writeString(temp, position.encode())
                try {
                    Files.move(temp, record(key), StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE)
                } catch (_: AtomicMoveNotSupportedException) {
                    Files.move(temp, record(key), StandardCopyOption.REPLACE_EXISTING)
                }
            } finally {
                Files.deleteIfExists(temp)
            }
        }
    }
}
