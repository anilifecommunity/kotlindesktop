package me.enivzoy.anilife.app.data

import androidx.compose.runtime.Composable
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.InputStream
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.*
import java.util.Properties
import java.util.concurrent.TimeUnit
import java.util.zip.ZipInputStream

internal interface DesktopReader {
    @Composable
    fun Content(settings: AppSettings, update: ((AppSettings) -> AppSettings) -> Unit, back: () -> Unit)
}

internal enum class ReaderId(val id: String) {
    LIGHT("light"), WEB("web"), COMICS("comics");

    val filename: String get() {
        val platform = if (System.getProperty("os.name").startsWith("Windows", true)) "windows" else "linux"
        return "anilife-$id-$platform.anilife"
    }

    fun enabled(s: AppSettings) = when (this) {
        LIGHT -> s.expLightNovels
        WEB -> s.expWebNovels
        COMICS -> s.expComics
    }

    fun set(s: AppSettings, enabled: Boolean) = when (this) {
        LIGHT -> s.copy(expLightNovels = enabled)
        WEB -> s.copy(expWebNovels = enabled)
        COMICS -> s.copy(expComics = enabled)
    }
}

private const val PACKAGE_LIMIT = 4 * 1024 * 1024
private val expectedHashes by lazy {
    Properties().apply {
        DesktopReader::class.java.getResourceAsStream("/readers.properties")?.use { load(it) }
    }
}
private val readerClient by lazy {
    OkHttpClient.Builder().callTimeout(45, TimeUnit.SECONDS).followSslRedirects(false).build()
}

internal class IncompatibleReader : Exception()

/** Only accept packages pinned by this build. Never put user-selected paths on the classpath. */
internal class ReaderPackages(
    private val root: Path = dependencyDirectory().toPath().resolve("readers"),
) {
    private fun read(input: InputStream, reader: ReaderId): ByteArray {
        val bytes = input.readNBytes(PACKAGE_LIMIT + 1)
        if (bytes.size > PACKAGE_LIMIT || providerSha256(bytes) != expectedHashes.getProperty(reader.filename)) {
            throw IncompatibleReader()
        }
        return bytes
    }

    private fun local(path: Path, reader: ReaderId): ByteArray {
        require(Files.isRegularFile(path, NOFOLLOW_LINKS))
        return Files.newInputStream(path, NOFOLLOW_LINKS).use { read(it, reader) }
    }

    private fun download(reader: ReaderId): ByteArray {
        val release = "https://github.com/anilifecommunity/kotlindesktop/releases/download/v" + Updater.currentVersion()
        val request = Request.Builder().url("$release/${reader.filename}").build()
        return readerClient.newCall(request).execute().use {
            check(it.isSuccessful)
            read(checkNotNull(it.body).byteStream(), reader)
        }
    }

    suspend fun installed(reader: ReaderId): Boolean = runInterruptible(Dispatchers.IO) {
        val path = root.resolve(reader.filename)
        if (!Files.exists(path, NOFOLLOW_LINKS)) return@runInterruptible false
        local(path, reader)
        true
    }

    suspend fun install(reader: ReaderId, source: Path?, openNow: Boolean = false): DesktopReader? = runInterruptible(Dispatchers.IO) {
        val bytes = if (source == null) download(reader) else local(source, reader)
        // Recovery from the Readers screen can use the verified bytes directly.
        val loaded = if (openNow) instantiate(reader, bytes) else null
        Files.createDirectories(root)
        val temp = Files.createTempFile(root, ".reader-", ".tmp")
        try {
            Files.write(temp, bytes)
            Files.move(temp, root.resolve(reader.filename), ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temp)
        }
        loaded
    }

    suspend fun remove(reader: ReaderId) = runInterruptible(Dispatchers.IO) {
        Files.deleteIfExists(root.resolve(reader.filename))
    }

    suspend fun open(reader: ReaderId): DesktopReader = runInterruptible(Dispatchers.IO) {
        instantiate(reader, local(root.resolve(reader.filename), reader))
    }

    private fun instantiate(reader: ReaderId, bytes: ByteArray): DesktopReader {
        val type = "me.enivzoy.anilife.app.readers.${reader.id}.Plugin"
        return try {
            ReaderLoader(bytes).loadClass(type).asSubclass(DesktopReader::class.java).getDeclaredConstructor().newInstance()
        } catch (_: LinkageError) {
            throw IncompatibleReader()
        }
    }
}

// Define from the same verified bytes, even if a package is replaced during reading.
// The loader lives only as long as the open reader. No JAR handles stay locked on Windows.
private class ReaderLoader(bytes: ByteArray) : ClassLoader(DesktopReader::class.java.classLoader) {
    private val classes = mutableMapOf<String, ByteArray>()

    init {
        ZipInputStream(bytes.inputStream()).use { zip ->
            while (true) {
                val name = zip.nextEntry?.name ?: break
                if (name.endsWith(".class")) {
                    classes[name.removeSuffix(".class").replace('/', '.')] = zip.readBytes()
                }
            }
        }
    }

    override fun loadClass(name: String, resolve: Boolean): Class<*> = synchronized(getClassLoadingLock(name)) {
        val type = findLoadedClass(name) ?: classes.remove(name)?.let { defineClass(name, it, 0, it.size) }
            ?: return super.loadClass(name, resolve)
        if (resolve) resolveClass(type)
        type
    }
}
