package me.enivzoy.anilife.app.data

import me.enivzoy.anilife.app.readers.text.*
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.io.TempDir
import java.net.InetAddress
import java.net.URI
import java.nio.file.Path
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.*

class NovelBookTest {
    private val enabled = AppSettings(expWebNovels = true, expLightNovels = true, offlineMode = true)

    private fun epub(root: Path, href: String = "text/two%20words.xhtml") = root.resolve("book.epub").toFile().apply {
        ZipOutputStream(outputStream()).use { zip ->
            fun add(path: String, content: String) {
                zip.putNextEntry(ZipEntry(path))
                zip.write(content.toByteArray())
                zip.closeEntry()
            }
            add("META-INF/container.xml", """<container><rootfiles><rootfile full-path="OEBPS/book.opf"/></rootfiles></container>""")
            add("OEBPS/book.opf", """<package><metadata><dc:title>A walk</dc:title></metadata>
                <manifest>
                  <item id="two" media-type="application/xhtml+xml" href="$href"/>
                  <item id="one" media-type="application/xhtml+xml" href="text/one.xhtml"/>
                  <item id="cover" media-type="application/xhtml+xml" href="cover.xhtml"/>
                </manifest>
                <spine><itemref idref="cover"/><itemref idref="one"/><itemref idref="two"/></spine></package>""")
            add("OEBPS/text/two words.xhtml", "<html><body><h2>Home</h2><p>And back again.</p></body></html>")
            add("OEBPS/cover.xhtml", "<html><body><img src='illustration.jpg'></body></html>")
            add("OEBPS/text/one.xhtml", """<html><body><h1>Departure</h1><script>alert('no')</script>
                <p>Toward the <i>river</i> &amp; beyond.</p></body></html>""")
        }
    }

    @Test
    fun epubUsesSpineOrderAndSkipsImagesAndScriptsWithoutExtracting(@TempDir root: Path) = runBlocking {
        val file = epub(root)
        val book = NovelBook.open(file, enabled)
        assertEquals("A walk", book.title)
        assertEquals(listOf("Departure", "Home"), book.chapters.map { it.title })
        assertEquals("Toward the river & beyond.", book.chapters.first().paragraphs.single())
        assertEquals(listOf("book.epub"), root.toFile().list().orEmpty().toList())
        assertFailsWith<IllegalArgumentException> { NovelBook.open(file, enabled.copy(expLightNovels = false)) }
        Unit
    }

    @Test
    fun archiveReferencesCannotReachExternalOrEscapingTargets(@TempDir root: Path) = runBlocking {
        for (href in listOf("../../outside", "%2e%2e/%2e%2e/outside", "file:///local", "https://example.org/chapter")) {
            assertFailsWith<IllegalArgumentException> { NovelBook.open(epub(root, href), enabled) }
        }
    }

    @Test
    fun textIsSplitByHeadingsAndLongParagraphsAreBounded(@TempDir root: Path) = runBlocking {
        val file = root.resolve("story.txt").toFile()
        file.writeText("Chapter 1\nA day out.\nChapter 2\n" + "x".repeat(4100))
        val result = NovelBook.open(file, enabled)
        assertEquals(listOf("Chapter 1", "Chapter 2"), result.chapters.map { it.title })
        assertTrue(result.chapters.last().paragraphs.all { it.length <= 1800 })
        assertFailsWith<IllegalArgumentException> { NovelBook.open(file, enabled.copy(expWebNovels = false)) }
        Unit
    }

    @Test
    fun htmlReadsArticleOnlyAndNavigationCannotLeaveThePageOrigin() {
        val html = """<link rel="next" href="/chapters/2"><link rel="prev" href="https://other.example.org/1">
            <main><nav>menu</nav><article><h1>Start</h1><style>body{}</style><script>ignored()</script>
            <p>Hello<br>World</p><iframe src="file:///secret"></iframe></article></main>"""
        val book = assertNotNull(NovelBook.html(html.toByteArray(), "Title", URI.create("https://example.org/chapters/1")))
        assertEquals(listOf("Hello", "World"), book.chapters.single().paragraphs)
        assertNull(book.previous)
        assertEquals(URI.create("https://example.org/chapters/2"), book.next)
    }

    @Test
    fun publicNetworkChecksRejectLocalAndReservedRangesAndOfflineModeSkipsNetwork() = runBlocking {
        for (url in listOf("http://example.org", "https://localhost", "https://x.local", "https://user@example.org",
            "https://example.org:1234", "https://127.0.0.1", "https://[::1]", "file:///book")) {
            assertFailsWith<IllegalArgumentException> { publicChapterUri(url) }
        }
        for (ip in listOf("127.0.0.1", "169.254.169.254", "192.168.0.1", "10.0.1.2", "172.28.0.1", "100.64.0.1",
            "198.18.0.1", "::1", "fc00::1", "fe80::a", "2001:db8::1", "2002:7f00:1::")) {
            assertFalse(isPublicChapterAddress(InetAddress.getByName(ip)), ip)
        }
        assertTrue(isPublicChapterAddress(InetAddress.getByName("8.8.8.8")))
        assertFailsWith<IllegalArgumentException> { NovelBook.web("https://example.org", enabled) }
        Unit
    }

    @Test
    fun savedMarksAreBoundedAndNeverContainBookText(@TempDir root: Path) = runBlocking {
        val key = "https://example.org/book?token=hidden"
        val book = NovelBook("Road", listOf(NovelChapter("Journey", listOf("A quiet train."))))
        val heading = NovelMark(0, 0, 16)
        val highlight = NovelMark(0, 1, 45, 2, 7)
        val place = NovelPosition(0, 1, 18, 95, 47, listOf(heading, highlight))
        val store = NovelPositions(root.toFile())
        store.save(key, place)
        assertEquals(place, store.load(key))
        assertEquals("Journey", heading.excerpt(book))
        assertEquals("quiet", highlight.excerpt(book))
        assertNull(highlight.copy(end = 40).excerpt(book))
        assertNull(highlight.copy(chapter = 8).excerpt(book))
        assertEquals(NovelPosition(), store.load("different"))
        val file = root.toFile().listFiles()!!.single()
        assertTrue(file.readText().all { it.isDigit() || it == ',' || it == '\n' })
        file.appendText("\n0,1,-1,0,0\n0,1,1,8,3\ninvalid")
        assertEquals(place, store.load(key))
        store.save(key, place.copy(marks = List(400) { NovelMark(0, 1, it) }))
        assertEquals(NOVEL_MARK_LIMIT, store.load(key).marks.size)
    }

    @Test
    fun progressRoundTripsWithoutStoringAUrlAndCorruptDataFallsBack(@TempDir root: Path) = runBlocking {
        val key = "https://example.org/chapter?query=example"
        val store = NovelPositions(root.toFile())
        val expected = NovelPosition(3, 10, 22, 140)
        store.save(key, expected)
        assertEquals(expected, NovelPositions(root.toFile()).load(key))
        val saved = root.toFile().listFiles().orEmpty().single()
        assertEquals("3,10,22,140", saved.readText())
        saved.writeText("3,10,22")
        assertEquals(NovelPosition(3, 10, 22), store.load(key))
        saved.writeText("3,10,22,2147483647")
        assertEquals(NovelPosition(3, 10, 22), store.load(key))
        assertFalse("example" in saved.name)
        saved.writeText("bad")
        assertEquals(NovelPosition(), store.load(key))
    }
}
