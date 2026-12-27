package me.enivzoy.anilife.app.screens

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.data.ProbeResult
import me.enivzoy.anilife.app.data.testServiceConnections
import me.enivzoy.anilife.app.ui.UiText
import me.enivzoy.anilife.app.ui.uiText

@Composable
internal fun ConnectionCheck(settings: AppSettings) {
    var testing by remember(settings.offlineMode, settings.dnsProvider) { mutableStateOf(false) }
    var results by remember(settings.offlineMode, settings.dnsProvider) { mutableStateOf(emptyList<Pair<String, ProbeResult>>()) }
    if (testing) {
        LaunchedEffect(Unit) {
            try {
                results = testServiceConnections()
            } finally {
                testing = false
            }
        }
    }
    val help = when {
        settings.offlineMode -> uiText(UiText.NET_TEST_OFFLINE)
        results.isEmpty() -> uiText(UiText.NET_TEST_HELP)
        else -> buildString {
            for ((name, result) in results) {
                if (isNotEmpty()) append("   •   ")
                val text = when {
                    result.timedOut -> uiText(UiText.NET_TEST_TIMEOUT)
                    result.status == null -> uiText(UiText.NET_TEST_FAILED)
                    result.status in 200..299 -> uiText(UiText.NET_TEST_OK, result.elapsedMs)
                    else -> "HTTP ${result.status}"
                }
                append("$name · $text")
            }
        }
    }
    SettingsRow(uiText(UiText.NETWORK), help) {
        SettingsButton(uiText(if (testing) UiText.NET_TEST_BUSY else UiText.NET_TEST), !testing && !settings.offlineMode) {
            results = emptyList()
            testing = true
        }
    }
}
