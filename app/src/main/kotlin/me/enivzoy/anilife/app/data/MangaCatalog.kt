package me.enivzoy.anilife.app.data

import com.google.protobuf.CodedInputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import java.io.InputStream
import java.net.URI
import java.nio.file.Files
import java.nio.file.Path
import java.util.zip.GZIPInputStream
import javax.net.ssl.HttpsURLConnection

internal data class MangaExtension(
    val pkg: String,
    val name: String,
    val lang: String,
    val version: String,
    val nsfw: Boolean,
    val sources: List<String>,
    val sourceIds: List<String> = emptyList(),
)

/** Metadata only. Package downloads and extension execution belong to Suwayomi. */
internal object MangaCatalog {
    const val KEIYOUSHI = "https://raw.githubusercontent.com/keiyoushi/extensions/repo/index.pb"
    private const val MAX_BYTES = 4 * 1024 * 1024
    private const val MAX_PACKAGES = 10_000
    private val packagePattern = Regex("[A-Za-z_][A-Za-z0-9_]*(?:\\.[A-Za-z_][A-Za-z0-9_]*)+")
    private val githubRaw = Regex("/([\\w.-]+)/([\\w.-]+)/(?:raw|blob)/(.+\\.pb)", RegexOption.IGNORE_CASE)

    fun accepts(location: String): Boolean {
        val value = location.trim()
        if (value.isEmpty()) return false
        if ("://" in value) return remoteUrl(value) != null
        return value.endsWith(".pb", ignoreCase = true) ||
            runCatching { Files.isDirectory(Path.of(value)) }.getOrDefault(false)
    }

    internal fun remoteUrl(value: String): URI? {
        val uri = runCatching { URI.create(value.trim()) }.getOrNull() ?: return null
        if (!uri.scheme.equals("https", true) || uri.host.isNullOrEmpty() || uri.userInfo != null || uri.fragment != null) return null
        if (uri.host.equals("github.com", true) && uri.port == -1) {
            // Canonicalizing a GitHub URL must not strip a query and make the original
            // (possibly credential-bearing) input appear safe to save in settings.
            if (uri.rawQuery != null) return null
            val path = uri.rawPath.trimEnd('/')
            if (path.equals("/keiyoushi/extensions", true)) return URI.create(KEIYOUSHI)
            val (owner, repo, file) = githubRaw.matchEntire(path)?.destructured ?: return null
            return URI.create("https://raw.githubusercontent.com/$owner/$repo/$file")
        }
        return uri.takeIf { it.path.endsWith(".pb", ignoreCase = true) }
    }

    suspend fun load(location: String): List<MangaExtension> = runInterruptible(Dispatchers.IO) {
        check(ExtensionIndexer.isProviderSystemEnabled) { "Extensions are disabled by ExtIndex." }
        val value = location.trim()
        require(value.isNotEmpty()) { "Choose a manga index first." }
        val bytes = if ("://" in value) {
            val url = requireNotNull(remoteUrl(value)) { "Use the Keiyoushi repository or an HTTPS .pb URL." }
            fetch(url)
        } else {
            val path = Path.of(value)
            val file = if (Files.isDirectory(path)) path.resolve("index.pb") else path
            require(file.fileName.toString().endsWith(".pb", true) && Files.isRegularFile(file)) {
                "Choose a .pb file or a folder containing index.pb."
            }
            Files.newInputStream(file).use { it.boundedBytes() }
        }
        val result = parse(bytes)
        check(ExtensionIndexer.isProviderSystemEnabled) { "Extensions are disabled by ExtIndex." }
        result
    }

    private fun fetch(uri: URI): ByteArray {
        val connection = uri.toURL().openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 10_000
            connection.readTimeout = 20_000
            connection.setRequestProperty("User-Agent", "AniLife-MangaCatalog")
            val status = connection.responseCode
            check(status in 200..299) { "Manga index returned HTTP $status. Check the raw .pb URL." }
            return connection.inputStream.use { it.boundedBytes() }
        } finally {
            connection.disconnect()
        }
    }

    private fun InputStream.boundedBytes(): ByteArray = readNBytes(MAX_BYTES + 1).also {
        require(it.size in 1..MAX_BYTES) { "Manga indexes must be between 1 byte and 4 MiB." }
    }

    // Mihon NetworkExtensionStore uses field 101 for the embedded ExtensionList.
    // A standalone ExtensionList has only repeated field 1. Never follow links inside the index.
    internal fun parse(input: ByteArray): List<MangaExtension> {
        require(input.size in 1..MAX_BYTES) { "Invalid manga index size." }
        val bytes = if (input.size >= 2 && input[0] == 0x1f.toByte() && input[1] == 0x8b.toByte()) {
            GZIPInputStream(input.inputStream()).use { it.boundedBytes() }
        } else input
        val data = CodedInputStream.newInstance(bytes)
        val entries = mutableListOf<MangaExtension>()
        var standalone = true
        data.fields { tag ->
            if (tag != 10) standalone = false
            when (tag) {
                810 -> data.message { readPackages(entries) } // (101 shl 3) or 2
                else -> data.skip(tag)
            }
        }
        if (standalone) CodedInputStream.newInstance(bytes).readPackages(entries)
        require(entries.isNotEmpty()) { "No manga packages found. Choose an index.pb with an embedded extension list." }
        return entries.distinctBy { it.pkg }
    }

    private fun CodedInputStream.readPackages(entries: MutableList<MangaExtension>) {
        fields { tag ->
            if (tag == 10) {
                require(entries.size < MAX_PACKAGES) { "Too many packages in this manga index." }
                entries += message { readPackage() }
            } else skip(tag)
        }
    }

    private fun CodedInputStream.readPackage(): MangaExtension {
        var name = ""
        var pkg = ""
        var version = ""
        var rating = 0
        val sources = mutableListOf<CatalogSource>()
        fields { tag ->
            when (tag) {
                10 -> name = text()
                18 -> pkg = text()
                50 -> version = text()
                56 -> rating = readInt32()
                66 -> {
                    require(sources.size < 512) { "Too many sources in a manga extension." }
                    sources += message { readSource() }
                }
                else -> skip(tag)
            }
        }
        require(packagePattern.matches(pkg) && name.isNotBlank() && version.isNotBlank() && sources.isNotEmpty()) {
            "Invalid manga extension metadata."
        }
        val language = sources.map { it.lang }.distinct().singleOrNull() ?: "all"
        return MangaExtension(pkg, name, language, version, rating !in 1..2,
            sources.map { it.name }.distinct(), sources.map { it.id })
    }

    private data class CatalogSource(val id: String, val name: String, val lang: String)

    private fun CodedInputStream.readSource(): CatalogSource {
        var id = ""
        var name = ""
        var lang = ""
        fields { tag ->
            when (tag) {
                8 -> id = readInt64().toString()
                18 -> name = text()
                26 -> lang = text()
                else -> skip(tag)
            }
        }
        require(id.isNotEmpty() && name.isNotBlank() && lang.isNotBlank()) { "Invalid manga source metadata." }
        return CatalogSource(id, name, lang)
    }

    private fun CodedInputStream.text(): String {
        val length = readRawVarint32()
        require(length in 1..512) { "Invalid manga index text length." }
        return readRawBytes(length).decodeToString(throwOnInvalidSequence = true).trim()
    }

    private inline fun CodedInputStream.fields(read: (Int) -> Unit) {
        while (!isAtEnd) read(readTag())
    }

    private inline fun <T> CodedInputStream.message(read: CodedInputStream.() -> T): T {
        val previous = pushLimit(readRawVarint32())
        val value = read()
        popLimit(previous)
        return value
    }

    private fun CodedInputStream.skip(tag: Int) {
        require((tag and 7) !in 3..4 && skipField(tag)) { "Unsupported manga index field." }
    }
}
