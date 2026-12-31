package me.enivzoy.anilife.app.data

import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest
import java.util.HexFormat
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

internal const val INDEX_ROOT = "https://raw.githubusercontent.com/Enivzoy/extindex/main/"
internal const val INDEX_CDN = "https://cdn.jsdelivr.net/gh/Enivzoy/extindex@main/data/"
private val providerHash = Regex("[0-9a-f]{64}")
private val assetName = Regex("[A-Za-z0-9_-][A-Za-z0-9._-]*\\.(wasm|json|pb)")

internal fun providerSha256(bytes: ByteArray): String =
    HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))

internal fun parseProviderManifest(body: String): List<IndexAsset> {
    val names = mutableSetOf<String>()
    return Json.parseToJsonElement(body).jsonArray.map { entry ->
        val item = entry.jsonObject
        val name = item.getValue("name").jsonPrimitive.content
        val hash = item.getValue("sha256").jsonPrimitive.content
        require(assetName.matches(name) && providerHash.matches(hash)) { "Invalid ExtIndex asset" }
        require(names.add(name.removeSuffix(".json").removeSuffix(".wasm").lowercase())) { "Duplicate ExtIndex asset" }
        val previous = item["previous"]?.jsonArray.orEmpty().map { it.jsonPrimitive.content }.toSet()
        require(previous.all(providerHash::matches)) { "Invalid provider history" }
        IndexAsset(name, "${INDEX_ROOT}data/$name", hash, previous)
    }.also { require(it.isNotEmpty()) { "Empty ExtIndex manifest" } }
}

private fun Path.stateFile(suffix: String): Path = parent.resolve(".extindex").resolve("$fileName.$suffix")

internal fun forgetManagedProvider(target: Path) {
    Files.deleteIfExists(target.stateFile("sha256"))
    Files.deleteIfExists(target.stateFile("backup"))
}

internal fun markManualProvider(target: Path) {
    forgetManagedProvider(target)
    replaceFile(target.stateFile("sha256"), "manual".toByteArray())
}

private fun replaceFile(target: Path, bytes: ByteArray, validate: (Path) -> Unit = {}) {
    // Keep the staging area out of the inventory and its temporary file cleanup.
    val parent = target.parent
    val dir = if (parent.fileName.toString() == ".extindex") parent else parent.resolve(".extindex")
    Files.createDirectories(dir)
    val temp = Files.createTempFile(dir, "incoming-", ".part")
    try {
        Files.write(temp, bytes)
        validate(temp)
        // If atomic replacement isn't supported, keep the working copy untouched.
        Files.move(temp, target, ATOMIC_MOVE, REPLACE_EXISTING)
    } finally {
        Files.deleteIfExists(temp)
    }
}

/** Only a previously managed file or a known ExtIndex release can be replaced. */
internal class ProviderUpdates(
    private val store: WasmProviderFileStore,
    private val validate: (Path) -> Unit,
    private val fetch: (IndexAsset) -> ByteArray,
) {
    fun install(asset: IndexAsset): Boolean {
        val target = store.directory().resolve(asset.name.removeSuffix(".json").removeSuffix(".wasm") + ".wasm")
        if (Files.isSymbolicLink(target)) return false
        val marker = target.stateFile("sha256")
        val backup = target.stateFile("backup")
        val recorded = if (Files.isRegularFile(marker)) Files.readString(marker) else null
        val tracked = recorded != null && providerHash.matches(recorded)
        val existing = Files.exists(target, LinkOption.NOFOLLOW_LINKS)
        if (existing && (recorded == "manual" || asset.sha256 == null)) return false
        val old = if (existing && Files.size(target) in 8..MAX_PROVIDER_MODULE_BYTES) Files.readAllBytes(target) else null
        val hash = old?.let(::providerSha256)
        if (existing && !tracked && hash != asset.sha256 && hash !in asset.previous) return false
        if (hash != null && hash == asset.sha256) {
            if (recorded != hash) replaceFile(marker, hash.toByteArray())
            return false
        }
        val known = hash != null && (hash in asset.previous || recorded == hash)
        if (existing && tracked && !known && Files.isRegularFile(backup) && Files.size(backup) in 8..MAX_PROVIDER_MODULE_BYTES) {
            val saved = Files.readAllBytes(backup)
            val savedHash = providerSha256(saved)
            if (savedHash == asset.sha256 || savedHash in asset.previous) {
                replaceFile(target, saved, validate)
                replaceFile(marker, savedHash.toByteArray())
                if (savedHash == asset.sha256) return true
            }
        }
        val bytes = fetch(asset)
        val digest = providerSha256(bytes)
        require(bytes.size in 8..MAX_PROVIDER_MODULE_BYTES && (asset.sha256 == null || digest == asset.sha256)) {
            "Provider checksum mismatch"
        }
        if (!existing && Files.exists(target)) return false
        replaceFile(target, bytes) { candidate ->
            validate(candidate)
            if (known) replaceFile(backup, old)
        }
        replaceFile(marker, digest.toByteArray())
        return true
    }
}
