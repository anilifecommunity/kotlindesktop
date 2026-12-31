package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import me.enivzoy.anilife.app.data.*
import me.enivzoy.anilife.app.ui.*
import javax.swing.JFileChooser
import javax.swing.filechooser.FileNameExtensionFilter

@Composable
internal fun ReaderId.title() = when (this) {
    ReaderId.LIGHT -> uiText(UiText.LIGHT_NOVELS)
    ReaderId.WEB -> uiText(UiText.WEB_NOVELS)
    ReaderId.COMICS -> shelfText("Local comics", "本地漫画")
}

@Composable
private fun ReaderId.description() = when (this) {
    ReaderId.LIGHT -> uiText(UiText.EPUB_HELP)
    ReaderId.WEB -> uiText(UiText.WEB_HELP)
    ReaderId.COMICS -> shelfText("Browse a folder of CBZ and ZIP comics and resume your last page.", "浏览 CBZ 和 ZIP 漫画文件夹，继续上次阅读。")
}

private fun choosePackage() = JFileChooser().run {
    isAcceptAllFileFilterUsed = false
    fileFilter = FileNameExtensionFilter("AniLife (.anilife)", "anilife")
    if (showOpenDialog(null) == JFileChooser.APPROVE_OPTION) selectedFile.toPath() else null
}

@Composable
internal fun ReaderSettings(settings: AppSettings, update: ((AppSettings) -> AppSettings) -> Unit) {
    SettingsNote(shelfText("Optional readers · Install from this release or import a matching .anilife file. Removing a reader keeps your progress.",
        "可选阅读器 · 从当前版本安装或导入匹配的 .anilife 文件。移除阅读器会保留进度。"))
    ReaderId.entries.forEach { id -> key(id) { ReaderRow(id, settings, update) } }
}

@Composable
private fun ReaderRow(
    id: ReaderId, settings: AppSettings, update: ((AppSettings) -> AppSettings) -> Unit,
    onReady: ((DesktopReader) -> Unit)? = null,
) {
    val store = remember { ReaderPackages() }
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(onReady == null) }
    var installed by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    val mismatch = shelfText("Choose the matching file for this build", "请选择本版本匹配的文件") + " · " + id.filename
    val failed = shelfText("Couldn’t install the reader. Retry or import", "无法安装阅读器，请重试或导入") + " " + id.filename
    val fileError = shelfText("Check access to the readers folder.", "请检查阅读器文件夹的访问权限。")

    fun operation(error: String, block: suspend () -> Unit) {
        busy = true
        message = null
        scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (_: IncompatibleReader) {
                message = mismatch
            } catch (_: Exception) {
                message = error
            } finally {
                busy = false
            }
        }
    }
    if (onReady == null) LaunchedEffect(id) { operation(fileError) { installed = store.installed(id) } }
    SettingsRow(id.title(), message ?: id.description()) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            if (busy) {
                CircularProgressIndicator(Modifier.size(20.dp))
            } else if (installed && onReady == null) {
                TextButton({ operation(fileError) {
                    store.remove(id)
                    installed = false
                    update { id.set(it, false) }
                } }) { Text(shelfText("Remove", "移除")) }
                SettingsSwitch(id.enabled(settings)) { enabled -> update { id.set(it, enabled) } }
            } else {
                fun install(import: Boolean) {
                    val path = if (import) choosePackage() ?: return else null
                    operation(failed) {
                        val loaded = store.install(id, path, openNow = onReady != null)
                        installed = true
                        if (loaded != null) onReady?.invoke(loaded) else update { id.set(it, true) }
                    }
                }
                TextButton({ install(true) }) { Text(shelfText("Import", "导入")) }
                GlassButton({ install(false) }, compact = true, enabled = !settings.offlineMode) {
                    Text(shelfText("Install", "安装"))
                }
            }
        }
    }
}

@Composable
internal fun ReaderScreen(settings: AppSettings, update: ((AppSettings) -> AppSettings) -> Unit, back: () -> Unit) {
    val enabled = remember(settings.expComics, settings.expLightNovels, settings.expWebNovels) {
        ReaderId.entries.filter { it.enabled(settings) }
    }
    var selected by remember(enabled) { mutableStateOf(enabled.singleOrNull()) }
    val id = selected
    fun leave() { if (enabled.size > 1) selected = null else back() }
    if (id == null) {
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            MangaHeading(uiText(UiText.NOVELS), "AniLife", back)
            enabled.forEach { reader ->
                SettingsRow(reader.title(), reader.description()) {
                    GlassButton({ selected = reader }, compact = true) { Text(shelfText("Open", "打开")) }
                }
            }
        }
        return
    }
    key(id) {
        var reader by remember { mutableStateOf<DesktopReader?>(null) }
        var failed by remember { mutableStateOf(false) }
        LaunchedEffect(id) {
            try {
                reader = ReaderPackages().open(id)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                failed = true
            }
        }
        val loaded = reader
        when {
            loaded != null -> loaded.Content(settings, update, ::leave)
            failed -> Column(Modifier.padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                MangaHeading(id.title(), "AniLife", ::leave)
                MangaNote(shelfText("Install the reader for this build to continue. Your progress is saved separately.",
                    "请安装与当前版本匹配的阅读器。阅读进度单独保存。"))
                ReaderRow(id, settings, update) { reader = it }
            }
            else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        }
    }
}
