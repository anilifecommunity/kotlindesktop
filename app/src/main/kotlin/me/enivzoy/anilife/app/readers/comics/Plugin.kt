package me.enivzoy.anilife.app.readers.comics

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import me.enivzoy.anilife.app.data.*
import me.enivzoy.anilife.app.screens.*
import me.enivzoy.anilife.app.ui.*
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.*
import java.util.UUID

/** Inspect only the chosen directory. Never open each archive to populate the list. */
internal suspend fun comicFiles(folder: File): List<File> = withContext(Dispatchers.IO) {
    val files = mutableListOf<File>()
    Files.newDirectoryStream(folder.toPath()).use { paths ->
        for (path in paths) {
            ensureActive()
            val file = path.toFile()
            if (file.name.startsWith('.')) continue
            if ((file.extension.equals("cbz", true) || file.extension.equals("zip", true)) &&
                Files.isRegularFile(path, NOFOLLOW_LINKS)) files.add(file)
        }
    }
    files.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
}

internal class ComicProgress(private val root: Path) {
    private fun record(file: File) = root.resolve(UUID.nameUUIDFromBytes(file.absolutePath.toByteArray()).toString())

    suspend fun page(file: File): Int = withContext(Dispatchers.IO) {
        val path = record(file)
        if (!Files.isRegularFile(path, NOFOLLOW_LINKS)) return@withContext 0
        Files.newInputStream(path, NOFOLLOW_LINKS).use { it.readNBytes(12).decodeToString().toIntOrNull() ?: 0 }
    }

    suspend fun save(file: File, page: Int) = withContext(Dispatchers.IO) {
        Files.createDirectories(root)
        val temp = Files.createTempFile(root, ".progress-", ".tmp")
        try {
            Files.writeString(temp, page.toString())
            Files.move(temp, record(file), ATOMIC_MOVE, REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temp)
        }
        Unit
    }
}

internal class Plugin : DesktopReader {
    @Composable
    override fun Content(settings: AppSettings, update: ((AppSettings) -> AppSettings) -> Unit, back: () -> Unit) {
        key(settings.caveIncognito) {
            var selection by remember { mutableStateOf<File?>(null) }
            var shelf by remember(selection) { mutableStateOf<List<File>?>(null) }
            var query by remember(selection) { mutableStateOf("") }
            var book by remember { mutableStateOf<File?>(null) }
            val progress = remember {
                if (settings.caveIncognito) null else ComicProgress(dependencyDirectory().toPath().resolveSibling("comic-progress"))
            }
            val file = book
            if (file != null) {
                MangaDisplaySession()
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    MangaLoad(file, UiText.MANGA_LOCAL_HELP, {
                        MangaBook.open(file) to (progress?.page(file) ?: 0)
                    }, { book = null }) { (pages, page) ->
                        MangaReader(pages.title, pages.pageCount, settings, update, { book = null },
                            initialPage = page.coerceIn(0, pages.pageCount - 1),
                            onProgress = { current, _ -> progress?.save(file, current) },
                            load = pages::page)
                    }
                }
            } else {
                Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    MangaHeading(ReaderId.COMICS.title(), "AniLife", back)
                    MangaNote(shelfText("Open a CBZ, ZIP or image folder, or browse a folder of comic archives.",
                        "打开 CBZ、ZIP、图片文件夹，或浏览漫画压缩包文件夹。"))
                    GlassButton({
                        pickMangaFile(false)?.let {
                            selection = it
                            if (!it.isDirectory) book = it
                        }
                    }, accent = true) { Text(shelfText("Open file or folder", "打开文件或文件夹")) }
                    val folder = selection
                    if (folder != null) MangaLoad(folder, UiText.MANGA_LOCAL_HELP, {
                        shelf ?: (if (folder.isDirectory) comicFiles(folder) else listOf(folder)).also { shelf = it }
                    }) { files ->
                        if (files.isEmpty()) {
                            GlassButton({ book = folder }) { Text(shelfText("Read image folder", "阅读图片文件夹")) }
                        } else {
                            val matches = remember(query, files) {
                                val term = query.trim()
                                if (term.isEmpty()) files else files.filter { it.name.contains(term, true) }
                            }
                            if (files.size > 1) OutlinedTextField(query, { query = it }, singleLine = true,
                                label = { Text(shelfText("Search comics", "搜索漫画")) })
                            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                items(matches, key = { it.absolutePath }) { comic ->
                                    GlassButton({ book = comic }) { Text(comic.nameWithoutExtension) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
