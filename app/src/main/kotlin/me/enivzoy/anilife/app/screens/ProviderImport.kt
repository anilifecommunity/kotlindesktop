package me.enivzoy.anilife.app.screens

import kotlinx.coroutines.CancellationException
import me.enivzoy.anilife.app.data.ProviderCatalog
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.awt.datatransfer.UnsupportedFlavorException
import java.io.File
import java.io.IOException
import javax.swing.JFileChooser
import javax.swing.filechooser.FileNameExtensionFilter

// Compose's readFiles() converts these Files to URI strings. Keep native paths intact.
internal fun droppedProviderFiles(transferable: Transferable): List<File> {
	val flavor = DataFlavor.javaFileListFlavor
	if (!transferable.isDataFlavorSupported(flavor)) return emptyList()
	return try {
		(transferable.getTransferData(flavor) as? List<*>)?.filterIsInstance<File>().orEmpty()
	} catch (_: UnsupportedFlavorException) {
		emptyList()
	} catch (_: IOException) {
		emptyList()
	}
}

internal fun providerFileChooser(includeManga: Boolean = false): JFileChooser = JFileChooser().apply {
	dialogTitle = "Choose provider modules"
	fileSelectionMode = JFileChooser.FILES_ONLY
	isMultiSelectionEnabled = true
	fileFilter = if (includeManga) FileNameExtensionFilter("Anime (.wasm, .json) · Manga (.pb)", "wasm", "json", "pb")
	else FileNameExtensionFilter("Provider files (.wasm, .json)", "wasm", "json")
}

internal fun chooseProviderFiles(includeManga: Boolean = false): List<File> {
	val chooser = providerFileChooser(includeManga)
	return if (chooser.showOpenDialog(null) == JFileChooser.APPROVE_OPTION) chooser.selectedFiles.toList() else emptyList()
}

internal suspend fun importProviderFiles(files: List<File>, catalog: ProviderCatalog): List<String> =
	importProviderFiles(files) { catalog.import(it.toPath()) }

internal suspend fun importProviderFiles(files: List<File>, import: suspend (File) -> Unit): List<String> {
	val failures = mutableListOf<String>()
	for (file in files) {
		try {
			import(file)
		} catch (cancelled: CancellationException) {
			throw cancelled
		} catch (failure: Exception) {
			failures += "${file.name}: ${failure.message?.takeIf(String::isNotBlank) ?: "Couldn't import provider."}"
		}
	}
	return failures
}
