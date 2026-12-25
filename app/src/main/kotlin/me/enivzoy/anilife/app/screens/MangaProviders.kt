package me.enivzoy.anilife.app.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import me.enivzoy.anilife.app.data.*
import me.enivzoy.anilife.app.ui.*
import java.io.File

private enum class ProviderAction { Add, Refresh, Disconnect, Install, Uninstall }
private data class ProviderConfirmation(val action: ProviderAction, val repository: String? = null, val item: MangaExtension? = null)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MangaProviders(
    settings: AppSettings,
    update: ((AppSettings) -> AppSettings) -> Unit,
    dropped: File?,
    onRefresh: () -> Unit,
) {
    val central by ExtensionIndexer.mangaIndexes.collectAsState()
    val checking by ExtensionIndexer.syncing.collectAsState()
    val runtime = rememberSuwayomiRuntime()
    val status by runtime.status.collectAsState()
    var port by remember { mutableStateOf(settings.mangaPort.toString()) }
    val server = remember(settings.mangaPort) { MangaServer(settings.mangaPort) }
    var running by remember(server) { mutableStateOf<ProviderConfirmation?>(null) }
    val working = running != null
    var extensions by remember(server) { mutableStateOf<List<MangaExtension>?>(null) }
    val packages = remember(extensions) { extensions?.associate { it.pkg to it.sourceIds.size } }
    var repositories by remember(server) { mutableStateOf<Set<String>?>(null) }
    var showInstalled by remember(server, dropped) { mutableStateOf(false) }
    var failedAdd by remember(server) { mutableStateOf<String?>(null) }
    var inventoryFailed by remember(server) { mutableStateOf(false) }
    var notice by remember { mutableStateOf<UiText?>(null) }
    var confirm by remember(server) { mutableStateOf<ProviderConfirmation?>(null) }
    val scope = rememberCoroutineScope()

    Text(uiText(UiText.MANGA_EXTENSIONS), fontSize = 21.sp, fontWeight = FontWeight.Bold, color = AniLifeColors.Foreground)
    SuwayomiSetup(runtime, status, settings, update, enabled = !working && port.toIntOrNull() == settings.mangaPort)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(port, { value -> port = value.filter(Char::isDigit).take(5) }, Modifier.width(150.dp),
            enabled = !status.managed && !status.busy && !working,
            label = { Text(uiText(UiText.MANGA_PORT)) }, singleLine = true)
        GlassButton(onClick = {
            val number = port.toInt()
            update { it.copy(mangaPort = number, mangaSource = if (it.mangaPort == number) it.mangaSource else "") }
            if (number == settings.mangaPort) runtime.detect(number)
            notice = null
        }, enabled = port.toIntOrNull() in 1..65535 && !working && !status.busy, leadingIcon = Icons.Rounded.Link) {
            Text(uiText(UiText.MANGA_CONNECT))
        }
        TextButton(onClick = onRefresh, enabled = !checking && !working) { Text(uiText(UiText.MANGA_RECHECK)) }
    }
    val ready = status.phase == ServerPhase.Connected && status.port == settings.mangaPort
    val installed = status.sources
    if (ready) {
        if (installed.none { it.id != "0" }) MangaNote(uiText(UiText.MANGA_NO_SOURCE))
        if (installed.isNotEmpty()) MangaSourceSelector(installed, preferredMangaSource(installed, settings), update)
    }

    val preferred = settings.mangaIndex.ifBlank { central.firstOrNull()?.url ?: MangaCatalog.KEIYOUSHI }
    var input by remember(dropped) { mutableStateOf(dropped?.absolutePath) }
    var active by remember(dropped) { mutableStateOf(dropped?.absolutePath) }
    var refresh by remember { mutableIntStateOf(0) }
    val value = input ?: preferred
    LaunchedEffect(server, status.phase, refresh, working) {
        if (working) return@LaunchedEffect
        inventoryFailed = false
        if (!ready) {
            if (!status.busy) {
                extensions = null
                repositories = null
            }
            return@LaunchedEffect
        }
        val result = loadState { server.installedExtensions() }
        if (result is LoadState.Ready) extensions = result.value else inventoryFailed = true
        val stores = loadState { server.repositories() }
        if (stores is LoadState.Ready) repositories = stores.value else {
            repositories = null
            inventoryFailed = true
        }
    }
    fun browse(location: String) {
        showInstalled = false
        active = location.trim()
        input = active
        notice = null
        refresh++
    }
    val connected = ready && !working && !checking && port.toIntOrNull() == settings.mangaPort
    fun execute(action: ProviderConfirmation) {
        if (!connected || running != null) return
        confirm = null
        running = action
        notice = null
        scope.launch {
            try {
                notice = when (action.action) {
                    ProviderAction.Add -> {
                        val url = server.addRepository(requireNotNull(action.repository))
                        repositories = repositories.orEmpty() + url
                        failedAdd = null
                        UiText.MANGA_REPO_ADDED
                    }
                    ProviderAction.Refresh -> {
                        server.refreshRepositories()
                        refresh++
                        UiText.MANGA_REFRESHED
                    }
                    ProviderAction.Disconnect -> {
                        val url = requireNotNull(action.repository)
                        server.removeRepository(url)
                        repositories = repositories.orEmpty() - url
                        UiText.MANGA_DISCONNECTED
                    }
                    ProviderAction.Install -> {
                        val item = requireNotNull(action.item)
                        server.install(item.pkg, action.repository)
                        if (action.repository != null) repositories = repositories.orEmpty() + action.repository
                        extensions = extensions.orEmpty().filterNot { it.pkg == item.pkg } + item
                        runtime.detect(server.port)
                        UiText.MANGA_INSTALL_DONE
                    }
                    ProviderAction.Uninstall -> {
                        val item = requireNotNull(action.item)
                        server.uninstall(item.pkg)
                        extensions = extensions.orEmpty().filterNot { it.pkg == item.pkg }
                        update { current -> current.copy(
                            mangaSource = current.mangaSource.takeUnless { it in item.sourceIds }.orEmpty(),
                            mangaMatches = current.mangaMatches.filterNot {
                                it.startsWith("${server.port}:") && it.split(':').getOrNull(2) in item.sourceIds
                            },
                        ) }
                        runtime.detect(server.port)
                        UiText.MANGA_UNINSTALLED
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (action.action == ProviderAction.Add) failedAdd = action.repository
                notice = when {
                    failure is MangaPackageUnavailable -> if (action.repository == null) UiText.MANGA_NEEDS_REPO else UiText.MANGA_PACKAGE_ERROR
                    action.action == ProviderAction.Uninstall -> UiText.MANGA_UNINSTALL_ERROR
                    action.action == ProviderAction.Install && failure !is MangaRepositoryFailure -> UiText.MANGA_INSTALL_ERROR
                    else -> UiText.MANGA_REPO_ERROR
                }
            } finally { running = null }
        }
    }
    HorizontalDivider(color = AniLifeColors.Border)
    MangaNote(uiText(UiText.MANGA_INDEX_HINT))
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        GlassButton(onClick = { showInstalled = true }, compact = true, enabled = ready && extensions != null,
            accent = showInstalled) { Text(uiText(UiText.PROVIDER_INSTALLED_COUNT, extensions.orEmpty().size)) }
        central.forEach { index ->
            GlassButton(onClick = { browse(index.url) }, compact = true, accent = !showInstalled && active == index.url) {
                Text("ExtIndex  ·  ${index.name}")
            }
        }
        GlassButton(onClick = { browse(MangaCatalog.KEIYOUSHI) }, compact = true, accent = !showInstalled && active == MangaCatalog.KEIYOUSHI) {
            Text("Keiyoushi")
        }
        GlassButton(onClick = { pickMangaFile(true)?.let { browse(it.absolutePath) } },
            compact = true, leadingIcon = Icons.Rounded.FolderOpen) { Text(uiText(UiText.MANGA_CHOOSE)) }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(value, { input = it.take(2048) }, Modifier.weight(1f), singleLine = true,
            label = { Text(uiText(UiText.MANGA_INDEX)) })
        GlassButton(onClick = { browse(value) }, enabled = value.isNotBlank(), accent = true) { Text(uiText(UiText.MANGA_BROWSE)) }
    }
    if (working) CircularProgressIndicator(Modifier.size(22.dp), color = AniLifeColors.Primary)
    notice?.let { MangaNote(uiText(it)) }
    if (inventoryFailed) {
        MangaNote(uiText(UiText.MANGA_INVENTORY_ERROR))
        TextButton(onClick = { refresh++ }) { Text(uiText(UiText.UPSCALE_RETRY)) }
    }
    val location = active
    fun uninstall(item: MangaExtension) {
        val installedItem = extensions?.firstOrNull { it.pkg == item.pkg } ?: return
        confirm = ProviderConfirmation(ProviderAction.Uninstall, item = installedItem)
    }
    if (showInstalled) {
        MangaPackages(extensions.orEmpty(), packages, running?.item?.pkg, connected && !inventoryFailed,
            remove = ::uninstall, install = {})
    } else if (location != null && location == value.trim()) {
        val remote = MangaCatalog.remoteUrl(location)
        val repository = remote?.takeIf { it.rawQuery == null }?.toString()
        if (repository != null) {
            RepositoryControls(repository, repositories, connected && !inventoryFailed, ready, failedAdd == repository,
                running?.takeIf { it.repository == repository }?.action) { operation ->
                val request = ProviderConfirmation(operation, repository)
                if (operation == ProviderAction.Refresh) execute(request) else confirm = request
            }
        }
        MangaLoad(location to refresh, UiText.MANGA_INDEX_ERROR, { MangaCatalog.load(location) }) { entries ->
            // Only remember a successfully parsed catalog. Never persist query credentials.
            LaunchedEffect(location) {
                if (remote?.rawQuery == null) update { it.copy(mangaIndex = location) }
            }
            MangaPackages(entries, packages, running?.item?.pkg, connected && !inventoryFailed, remove = ::uninstall) { item ->
                confirm = ProviderConfirmation(ProviderAction.Install, repository, item)
            }
        }
    }
    confirm?.let { action ->
        AlertDialog(onDismissRequest = { confirm = null },
            title = { Text(uiText(UiText.MANGA_EXTENSIONS)) },
            text = { Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                action.item?.let { Text("${it.name}  ·  ${it.pkg}") }
                if (action.repository != null) {
                    if (action.item != null) Text(uiText(UiText.MANGA_INSTALL_REPO))
                    Text(action.repository)
                } else if (action.action == ProviderAction.Install) Text(uiText(UiText.MANGA_EXISTING_REPO))
                Text(uiText(when (action.action) {
                    ProviderAction.Disconnect -> UiText.MANGA_DISCONNECT_CONFIRM
                    ProviderAction.Uninstall -> UiText.MANGA_UNINSTALL_CONFIRM
                    else -> UiText.MANGA_TRUST
                }))
            } },
            dismissButton = { TextButton(onClick = { confirm = null }) { Text(uiText(UiText.CANCEL)) } },
            confirmButton = {
                TextButton(enabled = connected, onClick = {
                    if (confirm == action) execute(action)
                }) { Text(uiText(UiText.MANGA_CONFIRM)) }
            },
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RepositoryControls(
    url: String, repositories: Set<String>?, enabled: Boolean, ready: Boolean,
    retry: Boolean, action: ProviderAction?, request: (ProviderAction) -> Unit,
) {
    val label = when {
        !ready -> UiText.MANGA_OFFLINE_STATUS
        repositories == null -> UiText.SUWA_CHECK
        action == ProviderAction.Add -> UiText.MANGA_ADDING
        action == ProviderAction.Refresh -> UiText.MANGA_REFRESHING
        action == ProviderAction.Disconnect -> UiText.MANGA_REMOVING
        url in repositories -> UiText.MANGA_CONNECTED
        retry -> UiText.UPSCALE_RETRY
        url == MangaCatalog.KEIYOUSHI -> UiText.MANGA_REGISTER
        else -> UiText.MANGA_ADD_REPO
    }
    val registered = ready && url in repositories.orEmpty()
    FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp),
        itemVerticalAlignment = Alignment.CenterVertically) {
        if (registered) {
            Icon(Icons.Rounded.CheckCircle, null, tint = AniLifeColors.Primary, modifier = Modifier.size(18.dp))
            Text(uiText(label), color = AniLifeColors.Foreground, fontWeight = FontWeight.SemiBold)
            GlassButton({ request(ProviderAction.Refresh) }, enabled = enabled, compact = true, leadingIcon = Icons.Rounded.Refresh) {
                Text(uiText(UiText.REFRESH))
            }
            TextButton(onClick = { request(ProviderAction.Disconnect) }, enabled = enabled) {
                Text(uiText(UiText.MANGA_REMOVE_REPO))
            }
        } else {
            GlassButton({ request(ProviderAction.Add) }, enabled = enabled && repositories != null,
                leadingIcon = Icons.Rounded.Add) { Text(uiText(label)) }
        }
    }
}

@Composable
internal fun MangaPackages(entries: List<MangaExtension>, installed: Map<String, Int>?, installing: String?, enabled: Boolean,
    remove: ((MangaExtension) -> Unit)? = null,
    install: (MangaExtension) -> Unit) {
    var query by remember { mutableStateOf("") }
    var page by remember(query) { mutableIntStateOf(0) }
    val matches = remember(entries, query) {
        val search = query.trim()
        entries.filter { entry ->
            !entry.nsfw && (entry.name.contains(search, true) || entry.lang.equals(search, true) ||
                entry.pkg.contains(search, true) || entry.sources.any { it.contains(search, true) })
        }
    }
    OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
        label = { Text(uiText(UiText.PROVIDER_SEARCH)) })
    val perPage = 12
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(uiText(UiText.PROVIDER_MATCH_COUNT, matches.size), Modifier.weight(1f), color = AniLifeColors.Foreground)
        GlassIconButton({ page-- }, Icons.Rounded.ChevronLeft, uiText(UiText.PREVIOUS), enabled = page > 0)
        MangaNote("${page + 1} / ${maxOf(1, (matches.size + perPage - 1) / perPage)}")
        GlassIconButton({ page++ }, Icons.Rounded.ChevronRight, uiText(UiText.NEXT), enabled = (page + 1) * perPage < matches.size)
    }
    if (matches.isEmpty()) MangaNote(uiText(UiText.MANGA_NO_MATCH))
    for (entry in matches.drop(page * perPage).take(perPage)) {
        val sourceCount = installed?.get(entry.pkg)
        Row(Modifier.fillMaxWidth().background(AniLifeColors.Card, RoundedCornerShape(14.dp)).padding(14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.AutoMirrored.Rounded.MenuBook, null, tint = AniLifeColors.Primary)
            Column(Modifier.weight(1f)) {
                Text(entry.name, color = AniLifeColors.CardForeground, fontWeight = FontWeight.SemiBold)
                Text("${entry.lang.uppercase()}   ·   ${entry.version}   ·   ${entry.pkg}",
                    maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 12.sp, color = AniLifeColors.MutedForeground)
            }
            when {
                installing == entry.pkg -> {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    MangaNote(uiText(if (sourceCount != null) UiText.MANGA_REMOVING else UiText.MANGA_INSTALLING))
                }
                sourceCount != null -> {
                    Icon(Icons.Rounded.CheckCircle, null, tint = AniLifeColors.Primary, modifier = Modifier.size(18.dp))
                    Column(horizontalAlignment = Alignment.End) {
                        Text(uiText(UiText.MANGA_INSTALLED), color = AniLifeColors.CardForeground, fontWeight = FontWeight.SemiBold)
                        if (sourceCount == 0) MangaNote(uiText(UiText.MANGA_FILTERED))
                    }
                    if (remove != null) GlassIconButton({ remove(entry) }, Icons.Rounded.DeleteOutline,
                        uiText(UiText.PROVIDER_REMOVE), enabled = enabled)
                }
                installed == null -> MangaNote(uiText(if (enabled) UiText.SUWA_CHECK else UiText.MANGA_OFFLINE_STATUS))
                else -> GlassButton(onClick = { install(entry) }, enabled = enabled && installing == null, compact = true) {
                    Text(uiText(UiText.MANGA_INSTALL))
                }
            }
        }
    }
}
