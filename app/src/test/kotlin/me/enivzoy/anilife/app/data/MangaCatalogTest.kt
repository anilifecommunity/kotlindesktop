package me.enivzoy.anilife.app.data

import com.google.protobuf.CodedOutputStream
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.GZIPOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MangaCatalogTest {
    @Test
    fun distinguishesGithubReposAndProtobufFromAnimeFiles() {
        val repo = "https://github.com/keiyoushi/extensions"
        listOf(repo, "$repo/", "$repo/raw/repo/index.pb", MangaCatalog.KEIYOUSHI).forEach {
            assertTrue(MangaCatalog.accepts(it))
            assertEquals(MangaCatalog.KEIYOUSHI, MangaCatalog.remoteUrl(it).toString())
        }
        assertTrue(MangaCatalog.accepts("https://example.test/store.PB"))
        listOf("", "show.wasm", "anime.json", "https://github.com/keiyoushi/extensions-fake",
            "https://example.test/index.json?q=.pb", "http://example.test/index.pb", "$repo/raw/repo/index.pb?token=test",
            "https://user:pass@example.test/index.pb").forEach { assertFalse(MangaCatalog.accepts(it)) }
    }

    @Test
    fun extIndexOffersOnlyCentralMangaAssetsAlongsideWasm() {
        val base = "https://raw.githubusercontent.com/Enivzoy/extindex/main/data"
        val assets = parseIndexAssets("""[
            {"name":"a.wasm","download_url":"$base/a.wasm"},
            {"name":"b.json","download_url":"$base/b.json"},
            {"name":"books.pb","download_url":"$base/books.pb"},
            {"name":"bad.pb","download_url":"https://example.test/bad.pb"},
            {"name":"x.pb","download_url":"$base/a.wasm"},
            {"name":"../bad.pb","download_url":"$base/../bad.pb"},
            {"name":{},"download_url":"$base/x.pb"}
        ]""")
        assertEquals(listOf(IndexAsset("a.wasm", "$base/a.wasm"), IndexAsset("b.json", "$base/b.json"),
            IndexAsset("books.pb", "$base/books.pb")), assets)
    }

    @Test
    fun parsesCompressedIndexAndPreservesLargeSourceIds() {
        val parsed = MangaCatalog.parse(gzip(store())).single()
        assertEquals(MangaExtension("test.extension.reader", "Example", "all", "1.6.1", false,
            listOf("Example"), listOf("9012345678901234567", "123")), parsed)
        assertTrue(MangaCatalog.parse(store(3)).single().nsfw)
        assertTrue(MangaCatalog.parse(store(0)).single().nsfw)
        assertFalse(MangaCatalog.parse(extensions(1)).single().nsfw)
    }

    @Test
    fun rejectsMalformedOrOversizedData() {
        assertFails { MangaCatalog.parse("{}".toByteArray()) }
        assertFails { MangaCatalog.parse(store().dropLast(1).toByteArray()) }
        assertFails { MangaCatalog.parse(message { writeString(102, "https://example.test/next.pb") }) }
        assertFailsWith<IllegalArgumentException> { MangaCatalog.parse(gzip(ByteArray(4 * 1024 * 1024 + 1))) }
    }

    @Test
    fun extIndexSwitchAlsoGatesLocalFilesAndFolders(@TempDir root: Path) = runBlocking {
        val index = Files.write(root.resolve("index.pb"), gzip(store()))
        val enabled = ExtensionIndexer.isProviderSystemEnabled
        try {
            ExtensionIndexer.setProviderSystemEnabledForTests(false)
            assertFailsWith<IllegalStateException> { MangaCatalog.load(index.toString()) }
            ExtensionIndexer.setProviderSystemEnabledForTests(true)
            assertTrue(MangaCatalog.accepts(root.toString()))
            assertEquals("Example", MangaCatalog.load(root.toString()).single().name)
            assertEquals("Example", MangaCatalog.load(index.toString()).single().name)
        } finally {
            ExtensionIndexer.setProviderSystemEnabledForTests(enabled)
        }
    }

    private fun store(rating: Int = 2) = message {
        writeString(1, "Test catalog")
        writeByteArray(101, extensions(rating))
    }

    private fun extensions(rating: Int) = message {
        writeByteArray(1, message {
            writeString(1, "Example")
            writeString(2, "test.extension.reader")
            writeByteArray(3, message { writeString(1, "https://example.test/ignored.apk") })
            writeString(6, "1.6.1")
            writeInt32(7, rating)
            for ((lang, id) in listOf("en" to 9012345678901234567L, "es" to 123L)) {
                writeByteArray(8, message {
                    writeInt64(1, id)
                    writeString(2, "Example")
                    writeString(3, lang)
                })
            }
        })
    }

    private fun message(write: CodedOutputStream.() -> Unit): ByteArray {
        val bytes = ByteArrayOutputStream()
        CodedOutputStream.newInstance(bytes).apply(write).flush()
        return bytes.toByteArray()
    }

    private fun gzip(input: ByteArray): ByteArray {
        val result = ByteArrayOutputStream()
        GZIPOutputStream(result).use { it.write(input) }
        return result.toByteArray()
    }
}
