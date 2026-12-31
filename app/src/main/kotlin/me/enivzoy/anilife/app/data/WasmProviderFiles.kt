package me.enivzoy.anilife.app.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.Base64
import kotlinx.serialization.json.*
import java.security.MessageDigest
import java.util.UUID

data class ImportedWasmProvider(
    val name: String,
    val path: Path,
    val sizeBytes: Long,
    val sha256: String,
)

internal const val MAX_PROVIDER_MODULE_BYTES = 4L * 1024 * 1024
internal const val MAX_PROVIDER_JSON_BYTES = 8L * 1024 * 1024
private const val MAX_PROVIDER_BASE64_CHARS = ((MAX_PROVIDER_MODULE_BYTES + 2) / 3) * 4

class WasmProviderFileStore(private val directory: Path = providerDirectory()) {
    /** Where imported provider modules are kept. */
    fun directory(): Path = directory

    suspend fun list(): List<ImportedWasmProvider> = withContext(Dispatchers.IO) {
        if (!Files.isDirectory(directory)) return@withContext emptyList()
        Files.list(directory).use { cleanup ->
            cleanup.filter { Files.isRegularFile(it) && it.fileName.toString().startsWith(".") }.forEach { Files.deleteIfExists(it) }
        }
        Files.list(directory).use { paths ->
            paths.filter { Files.isRegularFile(it) && it.fileName.toString().endsWith(".wasm", true) && !it.fileName.toString().startsWith(".") }
                .map { path ->
                    val normalized = path.toAbsolutePath().normalize()
                    ImportedWasmProvider(
                        name = normalized.fileName.toString(),
                        path = normalized,
                        sizeBytes = Files.size(normalized),
                        sha256 = sha256(normalized),
                    )
                }
                .sorted(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
                .toList()
        }
    }

    suspend fun hasModules(): Boolean = withContext(Dispatchers.IO) {
        if (!Files.isDirectory(directory)) return@withContext false
        Files.list(directory).use { paths ->
            paths.anyMatch { path ->
                val name = path.fileName.toString()
                Files.isRegularFile(path) && name.endsWith(".wasm", true) && !name.startsWith(".")
            }
        }
    }

    suspend fun import(source: Path): ImportedWasmProvider = withContext(Dispatchers.IO) {
        val normalizedSource = source.toAbsolutePath().normalize()
        require(Files.isRegularFile(normalizedSource)) { "Select an existing provider file." }
        val isJson = normalizedSource.fileName.toString().endsWith(".json", true)
        val sourceSize = Files.size(normalizedSource)
        if (isJson) {
            require(sourceSize <= MAX_PROVIDER_JSON_BYTES) { "Provider JSON must be at most 8 MiB." }
        } else {
            require(sourceSize in WASM_HEADER_SIZE..MAX_PROVIDER_MODULE_BYTES) {
                "The WebAssembly file must be between 8 bytes and 4 MiB."
            }
        }
        val decodedTemp = if (isJson) decodeProviderJson(normalizedSource) else null
        val wasmSource = decodedTemp ?: normalizedSource
        try {
            require(wasmSource.fileName.toString().endsWith(".wasm", true) || decodedTemp != null) { "Only .wasm or .json provider files can be imported." }
            if (decodedTemp == null) {
                require(normalizedSource.fileName.toString().endsWith(".wasm", true)) { "Only .wasm or .json provider files can be imported." }
            }
            val size = Files.size(wasmSource)
            require(size in WASM_HEADER_SIZE..MAX_PROVIDER_MODULE_BYTES) {
                "The WebAssembly file must be between 8 bytes and 4 MiB."
            }
            validateHeader(wasmSource)
            Files.createDirectories(directory)
            // Clean stale temporaries, but keep this import's freshly decoded module.
            Files.list(directory).use { cleanup ->
                cleanup.filter {
                    Files.isRegularFile(it) && it.fileName.toString().startsWith(".") &&
                        it.toAbsolutePath().normalize() != wasmSource.toAbsolutePath().normalize()
                }.forEach { Files.deleteIfExists(it) }
            }
            val digest = sha256(wasmSource)
            val existing = list().firstOrNull { it.sha256 == digest }
            if (existing != null) return@withContext existing
            val baseName = if (isJson) {
                val obj = Json.parseToJsonElement(Files.readString(normalizedSource)).jsonObject
                val name = obj["fileName"]?.jsonPrimitive?.content?.removeSuffix(".wasm")
                    ?: obj["name"]?.jsonPrimitive?.content
                    ?: "provider"
                safeFileName(name)
            } else {
                safeFileName(wasmSource.fileName.toString().removeSuffix(".wasm").removeSuffix(".WASM"))
            }
            var index = 1
            var destination: Path
            do {
                val suffix = if (index == 1) "" else " ($index)"
                destination = directory.resolve("$baseName$suffix.wasm")
                index++
            } while (Files.exists(destination))
            val temporary = directory.resolve(".${UUID.randomUUID()}.tmp")
            try {
                Files.copy(wasmSource, temporary)
                markManualProvider(destination)
                try {
                    Files.move(temporary, destination, StandardCopyOption.ATOMIC_MOVE)
                } catch (_: java.nio.file.AtomicMoveNotSupportedException) {
                    Files.move(temporary, destination)
                }
            } finally {
                Files.deleteIfExists(temporary)
            }
            ImportedWasmProvider(destination.fileName.toString(), destination, size, digest)
        } finally {
            decodedTemp?.let { Files.deleteIfExists(it) }
        }
    }

    suspend fun exportToJson(provider: ImportedWasmProvider): String = withContext(Dispatchers.IO) {
        val bytes = Files.readAllBytes(provider.path)
        val obj = buildJsonObject {
            put("format", "anilife-provider")
            put("version", 1)
            put("name", provider.name.removeSuffix(".wasm"))
            put("fileName", provider.name)
            put("sha256", provider.sha256)
            put("sizeBytes", provider.sizeBytes)
            put("data", Base64.getEncoder().encodeToString(bytes))
        }
        Json { prettyPrint = true }.encodeToString(JsonObject.serializer(), obj)
    }

    internal fun decodeProviderPayload(text: String): ByteArray {
        require(text.length <= MAX_PROVIDER_JSON_BYTES) { "Provider JSON must be at most 8 MiB." }
        val obj = Json.parseToJsonElement(text).jsonObject
        val data = obj["data"]?.jsonPrimitive?.content ?: error("Provider JSON is missing its data field.")
        require(data.length <= MAX_PROVIDER_BASE64_CHARS) { "Provider JSON data must decode to at most 4 MiB." }
        val bytes = runCatching { Base64.getDecoder().decode(data) }.getOrElse { error("Provider JSON data is not valid base64.") }
        obj["sha256"]?.jsonPrimitive?.contentOrNull?.let {
            require(it.equals(providerSha256(bytes), ignoreCase = true)) { "Provider JSON checksum mismatch." }
        }
        require(bytes.size in WASM_HEADER_SIZE..MAX_PROVIDER_MODULE_BYTES) { "The decoded WebAssembly file must be between 8 bytes and 4 MiB." }
        return bytes
    }

    private fun decodeProviderJson(source: Path): Path {
        val bytes = decodeProviderPayload(Files.readString(source))
        val temp = Files.createTempFile("anilife-provider-", ".wasm")
        try {
            Files.write(temp, bytes)
            validateHeader(temp)
            return temp
        } catch (failure: Exception) {
            Files.deleteIfExists(temp)
            throw failure
        }
    }

    suspend fun remove(module: ImportedWasmProvider) = withContext(Dispatchers.IO) {
        val target = module.path.toAbsolutePath().normalize()
        require(target.parent == directory.toAbsolutePath().normalize() && target.fileName.toString().endsWith(".wasm", true)) {
            "That file isn't an imported provider module."
        }
        Files.deleteIfExists(target)
        forgetManagedProvider(target)
    }

    private fun validateHeader(path: Path) {
        val header = ByteArray(WASM_HEADER_SIZE.toInt())
        Files.newInputStream(path).use { input ->
            var offset = 0
            while (offset < header.size) {
                val read = input.read(header, offset, header.size - offset)
                require(read > 0) { "The file is too short to be a WebAssembly module." }
                offset += read
            }
        }
        require(header.contentEquals(WASM_CORE_HEADER) || header.contentEquals(WASM_COMPONENT_HEADER)) {
            "The file doesn't have a supported WebAssembly module or component header."
        }
    }

    private fun sha256(path: Path): String {
        val digest = MessageDigest.getInstance("SHA-256")
        Files.newInputStream(path).use { input ->
            val buffer = ByteArray(8192)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun safeFileName(value: String): String = value
        .replace(Regex("[<>:\"/\\\\|?*\\p{Cntrl}]"), "_")
        .trim()
        .trimEnd('.', ' ')
        .take(100)
        .ifBlank { "provider" }

    companion object {
        private const val WASM_HEADER_SIZE = 8L
        private val WASM_CORE_HEADER = byteArrayOf(0, 0x61, 0x73, 0x6d, 1, 0, 0, 0)
        private val WASM_COMPONENT_HEADER = byteArrayOf(0, 0x61, 0x73, 0x6d, 0x0d, 0, 1, 0)

        private fun providerDirectory(): Path {
            return File(portableUserDataDirectory(), "providers").toPath()
        }
    }
}

