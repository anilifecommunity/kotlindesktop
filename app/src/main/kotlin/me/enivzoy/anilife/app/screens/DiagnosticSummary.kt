package me.enivzoy.anilife.app.screens

import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.ui.theme.ThemeMode

// Build from an allowlist. Raw logs and settings can contain credentials, paths and titles.
internal fun diagnosticSummary(settings: AppSettings, version: String): String = buildString {
    val runtime = Runtime.getRuntime()
    val mib = 1024L * 1024
    val build = version.takeIf { it.matches(Regex("[A-Za-z0-9.+_-]{1,60}")) } ?: "development"
    appendLine("AniLife Desktop $build")
    appendLine("Java ${Runtime.version().feature()} · ${System.getProperty("os.name")} · ${System.getProperty("os.arch")}")
    appendLine("Processors ${runtime.availableProcessors()}")
    appendLine("Heap used ${(runtime.totalMemory() - runtime.freeMemory()) / mib} MiB of ${runtime.maxMemory() / mib} MiB")
    appendLine("Theme ${ThemeMode.fromStorage(settings.themeMode).name}")
    appendLine("Software rendering ${settings.softwareUiRendering}")
    appendLine("Performance mode ${settings.performanceMode}")
    appendLine("Offline mode ${settings.offlineMode}")
    appendLine("Manga enabled ${settings.expManga}")
}
