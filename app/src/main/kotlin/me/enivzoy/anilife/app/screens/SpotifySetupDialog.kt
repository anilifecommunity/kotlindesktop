package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.enivzoy.anilife.app.data.*
import me.enivzoy.anilife.app.ui.*

@Composable
internal fun SpotifySetupButton(controller: SpotifyController) {
    val state by controller.state.collectAsState()
    var manual by remember { mutableStateOf(false) }
    // Wait for the initial library lookup so a known Premium user isn't prompted during sign-in.
    LaunchedEffect(state.busy, state.connected, state.setup, state.page, state.issue) {
        if (!state.busy && state.setup == null && state.issue == null && (!state.connected || state.page != null)) {
            controller.checkSetup()
        }
    }
    GlassButton({
        manual = true
        if (state.setup == null) controller.checkSetup(refresh = true)
    }, compact = true, enabled = !state.busy, leadingIcon = Icons.Rounded.Info) { Text(uiText(UiText.MUSIC_CHECK)) }
    if (!manual && !state.setupPrompt) return
    fun close() {
        manual = false
        controller.dismissSetup()
    }
    AlertDialog(
        onDismissRequest = ::close,
        title = { Text(uiText(UiText.MUSIC_SETUP_TITLE)) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)) {
                SpotifySetupDetails(state, controller::help)
                state.issue?.let { issue ->
                    Text(uiText(issue.messageKey()), color = AniLifeColors.Destructive)
                }
            }
        },
        dismissButton = {
            GlassButton({ controller.checkSetup(refresh = true) }, enabled = !state.busy, compact = true,
                leadingIcon = Icons.Rounded.Refresh) { Text(uiText(UiText.MUSIC_REFRESH)) }
        },
        confirmButton = { TextButton(::close) { Text(uiText(UiText.MUSIC_CLOSE)) } },
    )
}

@Composable
private fun SetupLine(label: UiText, value: UiText) {
    Column {
        Text(uiText(label), color = AniLifeColors.MutedForeground, fontSize = 12.sp)
        Text(uiText(value), fontWeight = FontWeight.SemiBold)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun SpotifySetupDetails(state: SpotifyState, open: (SpotifyHelp) -> Unit) {
    val setup = state.setup ?: SpotifySetup(SpotifyInstall.UNKNOWN)
    SetupLine(UiText.MUSIC_APP, when (setup.install) {
        SpotifyInstall.DESKTOP -> UiText.MUSIC_INSTALLED
        SpotifyInstall.STORE -> UiText.MUSIC_STORE
        SpotifyInstall.MISSING -> UiText.MUSIC_MISSING
        SpotifyInstall.UNKNOWN -> UiText.MUSIC_UNKNOWN
    })
    if (setup.install == SpotifyInstall.DESKTOP) {
        SetupLine(UiText.MUSIC_MODS, when (setup.mod) {
            SpotifyMod.SPICETIFY -> UiText.MUSIC_SPICETIFY
            SpotifyMod.SPOTX_LIKE -> UiText.MUSIC_SPOTX_HINT
            SpotifyMod.OTHER -> UiText.MUSIC_OTHER_MOD
            SpotifyMod.NONE -> UiText.MUSIC_NONE
        })
    }
    SetupLine(UiText.MUSIC_PLAN, when {
        !state.connected -> UiText.MUSIC_UNLINKED
        state.plan == SpotifyPlan.PREMIUM -> UiText.MUSIC_PREMIUM
        state.playbackAccepted -> UiText.MUSIC_ACCEPTED
        state.plan == SpotifyPlan.FREE -> UiText.MUSIC_FREE
        else -> UiText.MUSIC_UNKNOWN
    })
    Text(uiText(UiText.MUSIC_CHECK_NOTE), fontSize = 13.sp)
    val offerPatch = setup.install in setOf(SpotifyInstall.DESKTOP, SpotifyInstall.MISSING) &&
        setup.mod == SpotifyMod.NONE && state.plan != SpotifyPlan.PREMIUM && !state.playbackAccepted
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
        itemVerticalAlignment = Alignment.CenterVertically) {
        if (setup.install == SpotifyInstall.MISSING || offerPatch) {
            GlassButton({ open(SpotifyHelp.DOWNLOAD) }, compact = true, enabled = !state.busy,
                leadingIcon = Icons.AutoMirrored.Rounded.OpenInNew) { Text(uiText(UiText.MUSIC_DOWNLOAD)) }
        }
        GlassButton({ open(SpotifyHelp.ACCOUNT) }, compact = true, enabled = !state.busy,
            leadingIcon = Icons.AutoMirrored.Rounded.OpenInNew) { Text(uiText(UiText.MUSIC_CHECK_ACCOUNT)) }
    }
    if (offerPatch) {
        Text(uiText(UiText.MUSIC_OPTIONAL), fontSize = 13.sp)
        GlassButton({ open(SpotifyHelp.SPOTX) }, compact = true, enabled = !state.busy,
            leadingIcon = Icons.AutoMirrored.Rounded.OpenInNew) { Text(uiText(UiText.MUSIC_PATCH)) }
    }
}
