package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.enivzoy.anilife.app.data.*
import me.enivzoy.anilife.app.ui.*

internal val LocalSuwayomi = staticCompositionLocalOf<SuwayomiRuntime?> { null }

@Composable
internal fun rememberSuwayomiRuntime(): SuwayomiRuntime {
    val shared = LocalSuwayomi.current
    if (shared != null) return shared
    val runtime = remember { SuwayomiRuntime() }
    DisposableEffect(runtime) {
        val jvmExit = Thread({ runtime.close() }, "anilife-suwayomi-stop")
        Runtime.getRuntime().addShutdownHook(jvmExit)
        onDispose {
            runtime.close()
            try { Runtime.getRuntime().removeShutdownHook(jvmExit) } catch (_: IllegalStateException) {
                // Already exiting.
            }
        }
    }
    return runtime
}

@Composable
internal fun SuwayomiSetup(
    runtime: SuwayomiRuntime,
    status: ServerStatus,
    settings: AppSettings,
    update: ((AppSettings) -> AppSettings) -> Unit,
    compact: Boolean = false,
    enabled: Boolean = true,
) {
    val port = settings.mangaPort
    LaunchedEffect(runtime, port) { runtime.detect(port) }
    val phase = if (status.port == port) status.phase else ServerPhase.Checking
    if (compact && phase == ServerPhase.Connected) return
    var terms by remember(port) { mutableStateOf(false) }
    val message = when (phase) {
        ServerPhase.Idle, ServerPhase.Checking -> uiText(UiText.SUWA_CHECK)
        ServerPhase.Offline -> uiText(UiText.MANGA_OFFLINE)
        ServerPhase.Downloading -> uiText(UiText.SUWA_DOWNLOADING, status.bytes / 1_000_000)
        ServerPhase.Verifying -> uiText(UiText.SUWA_VERIFYING)
        ServerPhase.Starting -> uiText(UiText.SUWA_STARTING)
        ServerPhase.Connected -> uiText(if (status.managed) UiText.SUWA_ONLINE else UiText.SUWA_EXTERNAL, port)
        ServerPhase.PortBusy -> uiText(UiText.SUWA_BUSY, port)
        ServerPhase.MissingJava -> uiText(UiText.SUWA_JAVA)
        ServerPhase.DownloadFailed -> uiText(UiText.SUWA_DOWNLOAD_FAILED)
        ServerPhase.InvalidFile -> uiText(UiText.SUWA_INVALID)
        ServerPhase.StartFailed -> uiText(UiText.SUWA_FAILED)
        ServerPhase.Exited -> uiText(UiText.SUWA_EXITED)
    }
    Column(Modifier.fillMaxWidth().background(AniLifeColors.Card, RoundedCornerShape(16.dp)).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (status.busy) CircularProgressIndicator(Modifier.size(20.dp), color = AniLifeColors.Primary, strokeWidth = 2.dp)
            Text(message, modifier = Modifier.weight(1f), fontSize = 14.sp, lineHeight = 20.sp,
                color = if (phase == ServerPhase.Connected) AniLifeColors.Primary else AniLifeColors.CardForeground)
            when {
                status.busy -> TextButton(onClick = runtime::stop) { Text(uiText(UiText.CANCEL)) }
                status.managed -> GlassButton(onClick = runtime::stop, compact = true, enabled = enabled,
                    leadingIcon = Icons.Rounded.Stop) { Text(uiText(UiText.SUWA_STOP)) }
                phase == ServerPhase.Connected -> Unit
                phase == ServerPhase.PortBusy || phase == ServerPhase.MissingJava ->
                    TextButton(onClick = { runtime.detect(port) }) { Text(uiText(UiText.UPSCALE_RETRY)) }
                status.installed && phase != ServerPhase.InvalidFile ->
                    GlassButton(onClick = { runtime.start(port) }, enabled = enabled, accent = true,
                        leadingIcon = Icons.Rounded.PlayArrow) { Text(uiText(UiText.SUWA_START)) }
                phase != ServerPhase.Idle && phase != ServerPhase.Checking ->
                    GlassButton(onClick = { terms = true }, enabled = enabled, accent = true,
                        leadingIcon = Icons.Rounded.CloudDownload) { Text(uiText(UiText.MANGA_SERVER_LINK)) }
            }
        }
        if (phase == ServerPhase.Downloading) {
            LinearProgressIndicator(progress = { (status.bytes.toFloat() / SUWAYOMI_BYTES).coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(), color = AniLifeColors.Primary)
        }
        if (!compact && (status.installed || settings.mangaAutoStart)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(uiText(UiText.SUWA_AUTOSTART), Modifier.weight(1f), color = AniLifeColors.CardForeground, fontSize = 14.sp)
                SettingsSwitch(settings.mangaAutoStart, enabled = status.installed || settings.mangaAutoStart) { checked ->
                    update { it.copy(mangaAutoStart = checked) }
                }
            }
        }
    }
    if (terms) {
        SuwayomiTerms(
            onDecline = { terms = false },
            onAccept = { terms = false; runtime.acceptAndInstall(port) },
        )
    }
}

@Composable
private fun SuwayomiTerms(onDecline: () -> Unit, onAccept: () -> Unit) {
    val opener = LocalUriHandler.current
    val license = "$SUWAYOMI_PROJECT/tree/$SUWAYOMI_VERSION#license"
    var showLink by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDecline,
        containerColor = AniLifeColors.Card,
        titleContentColor = AniLifeColors.CardForeground,
        textContentColor = AniLifeColors.CardForeground,
        title = { Text(uiText(UiText.SUWA_TERMS), fontSize = 20.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(uiText(UiText.SUWA_INDEPENDENT), fontWeight = FontWeight.SemiBold)
                Text(uiText(UiText.SUWA_CONSENT, SUWAYOMI_VERSION))
                Text(uiText(UiText.SUWA_PRIVACY))
                TextButton(onClick = {
                    try { opener.openUri(license) } catch (_: Exception) { showLink = true }
                }) { Text(uiText(UiText.SUWA_LICENSE)) }
                if (showLink) Text(license)
            }
        },
        dismissButton = { TextButton(onClick = onDecline) { Text(uiText(UiText.SUWA_DECLINE)) } },
        confirmButton = { Button(onClick = onAccept) { Text(uiText(UiText.SUWA_ACCEPT)) } },
    )
}
