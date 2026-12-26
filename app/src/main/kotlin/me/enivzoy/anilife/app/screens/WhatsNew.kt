package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import me.enivzoy.anilife.app.data.AppSettings
import me.enivzoy.anilife.app.data.Updater
import me.enivzoy.anilife.app.data.parseAppVersion
import me.enivzoy.anilife.app.ui.GlassButton
import me.enivzoy.anilife.app.ui.UiText
import me.enivzoy.anilife.app.ui.uiText

internal fun upgradedFrom(previous: String, installed: String): Boolean {
    val before = parseAppVersion(previous) ?: return false
    return parseAppVersion(installed)?.isNewerThan(before) == true
}

internal fun AppSettings.acknowledgeVersion(installed: String): AppSettings {
    val pending = upgradedFrom(installed, releaseNotesVersion)
    return copy(
        lastSeenVersion = installed,
        releaseNotesVersion = if (pending) releaseNotesVersion else "",
        releaseNotes = if (pending) releaseNotes else "",
    )
}

@Composable
internal fun WhatsNew(settings: AppSettings, update: ((AppSettings) -> AppSettings) -> Unit) {
    val installed = remember { Updater.currentVersion() }
    if (settings.lastSeenVersion == installed) return
    val acknowledge = { update { it.acknowledgeVersion(installed) } }
    // Establish a baseline on first launch. An update offer is not an installed release.
    if (!upgradedFrom(settings.lastSeenVersion, installed)) {
        LaunchedEffect(installed) { acknowledge() }
        return
    }
    val notes = settings.releaseNotes.takeIf {
        it.isNotBlank() && parseAppVersion(settings.releaseNotesVersion) == parseAppVersion(installed)
    } ?: uiText(UiText.WHATS_NEW_HELP)
    AlertDialog(
        onDismissRequest = acknowledge,
        title = { Text(uiText(UiText.WHATS_NEW, installed)) },
        text = {
            Text(remember(notes) { releaseNotes(notes) },
                Modifier.heightIn(max = 330.dp).verticalScroll(rememberScrollState()))
        },
        confirmButton = {
            GlassButton(onClick = acknowledge, accent = true) { Text(uiText(UiText.WHATS_NEW_CLOSE)) }
        },
    )
}
