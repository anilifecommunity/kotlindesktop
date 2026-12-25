package me.enivzoy.anilife.app.screens

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.datatransfer.Transferable
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue
import javax.swing.JFileChooser

class ProviderImportTest {
	@Test
	fun nativeDropPreservesPathsAndRejectsText() {
		val files = listOf(File("My providers/One #1.wasm").absoluteFile, File("例%20.json").absoluteFile)
		val drop = object : Transferable {
			override fun getTransferDataFlavors() = arrayOf(DataFlavor.javaFileListFlavor)
			override fun isDataFlavorSupported(flavor: DataFlavor) = flavor == DataFlavor.javaFileListFlavor
			override fun getTransferData(flavor: DataFlavor): Any = files
		}
		assertEquals(files, droppedProviderFiles(drop))
		assertTrue(droppedProviderFiles(StringSelection("not a file")).isEmpty())
	}

	@Test
	fun chooserAllowsMultipleProviderFiles() {
		val chooser = providerFileChooser()
		assertTrue(chooser.isMultiSelectionEnabled)
		assertEquals(JFileChooser.FILES_ONLY, chooser.fileSelectionMode)
		assertTrue(chooser.fileFilter.accept(File("one.wasm")))
		assertTrue(chooser.fileFilter.accept(File("two.json")))
		assertTrue(!chooser.fileFilter.accept(File("index.pb")))
		assertTrue(providerFileChooser(includeManga = true).fileFilter.accept(File("index.pb")))
	}

	@Test
	fun importsEverySelectedFileAndReportsEachFailure() = runBlocking {
		val files = listOf(File("one.wasm"), File("bad.json"), File("two.wasm"), File("bad.wasm"))
		val attempted = mutableListOf<String>()
		val failures = importProviderFiles(files) { file ->
			attempted += file.name
			if (file.name.startsWith("bad")) error("Invalid provider")
		}
		assertEquals(files.map { it.name }, attempted)
		assertEquals(listOf("bad.json: Invalid provider", "bad.wasm: Invalid provider"), failures)
	}

	@Test
	fun cancellationStopsTheImport() = runBlocking {
		val attempted = mutableListOf<String>()
		assertFailsWith<CancellationException> {
			importProviderFiles(listOf(File("first.wasm"), File("second.wasm"))) { file ->
				attempted += file.name
				throw CancellationException("Cancelled")
			}
		}
		assertEquals(listOf("first.wasm"), attempted)
	}
}
