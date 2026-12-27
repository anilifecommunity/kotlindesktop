package me.enivzoy.anilife.app.data

import com.sun.jna.NativeLibrary
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.Path
import java.util.concurrent.TimeUnit

internal fun linuxHost(os: String = System.getProperty("os.name")) = os.equals("Linux", ignoreCase = true)

internal fun linuxX64(arch: String = System.getProperty("os.arch")) =
    arch.lowercase() in setOf("amd64", "x86_64")

internal const val LINUX_MPV = "libmpv.so.2"
private const val UPSCALER = "realesrgan-ncnn-vulkan"
private const val MODEL = "models/realesr-animevideov3-x4"
private const val LINUX_FFMPEG = "ffmpeg-master-latest-linux64-gpl.tar.xz"

internal fun linuxSources(dependency: Dependency, fetch: FetchText): List<Pair<String, () -> DependencySource>> =
    when (dependency) {
        Dependency.JRE -> listOf(
            "Adoptium Linux" to { parseJreSource(fetch(ADOPTIUM_API.replace("os=windows", "os=linux"))) },
            "Temurin Linux" to {
                DependencySource(
                    TEMURIN_PINNED_URL.replace("windows", "linux").replace(".zip", ".tar.gz"),
                    "2edef9e4f81ec5ee426d023336d4cfbd7b4644e99884e7a73a6a867b70b17acf",
                    TEMURIN_PINNED_VERSION,
                )
            },
        )
        Dependency.MPV -> listOf(
            "libmpv Linux" to {
                DependencySource(
                    "https://github.com/Predidit/libmpv-linux-build/releases/download/20261224/libmpv_x86_64.zip",
                    "dbfa5e2946c5351b153bd44ab9f9cf2115060843b0f7ea3ebee58713a9e3a0bb",
                    "20261224",
                )
            },
        )
        Dependency.FFMPEG -> listOf(
            "BtbN Linux" to { parseBtbNChecksums(fetch(BTBN_CHECKSUMS), LINUX_FFMPEG) },
            "BtbN Linux API" to {
                parseReleaseSource(
                    fetch(FFMPEG_RELEASES),
                    Regex("^ffmpeg-(?:N-[a-zA-Z0-9-]+|master-latest)-linux64-gpl[.]tar[.]xz$"),
                )
            },
        )
        Dependency.UPSCALER -> listOf(
            "Real-ESRGAN Ubuntu" to {
                DependencySource(
                    UPSCALER_ARCHIVE.replace("-windows.zip", "-ubuntu.zip"),
                    "e5aa6eb131234b87c0c51f82b89390f5e3e642b7b70f2b9bbe95b6a285a40c96",
                    "v0.2.5.0",
                )
            },
        )
    }

private fun executables(dependency: Dependency) = when (dependency) {
    Dependency.JRE -> listOf("bin/java")
    Dependency.FFMPEG -> listOf("ffmpeg", "ffprobe")
    Dependency.UPSCALER -> listOf(UPSCALER)
    Dependency.MPV -> emptyList()
}

internal fun linuxInstalled(root: Path, dependency: Dependency): Boolean {
    fun exists(name: String) = root.resolve(name).toFile().let { it.isFile && it.length() > 0 }
    return executables(dependency).all { exists(it) && Files.isExecutable(root.resolve(it)) } &&
        when (dependency) {
            Dependency.JRE -> exists("lib/server/libjvm.so")
            Dependency.MPV -> exists(LINUX_MPV)
            Dependency.UPSCALER -> exists("$MODEL.bin") && exists("$MODEL.param")
            Dependency.FFMPEG -> true
        }
}

// Only invoked on archives already verified against their published SHA-256.
internal fun installLinuxArchive(archive: Path, target: Path, dependency: Dependency) {
    val work = Files.createTempDirectory(target.parent, ".install-")
    val staging = Files.createDirectory(work.resolve("new"))
    val backup = work.resolve("old")
    try {
        when (dependency) {
            Dependency.JRE, Dependency.FFMPEG -> extractTar(archive, staging, dependency)
            Dependency.MPV -> {
                extractArchive(archive, staging, { it }) { it == LINUX_MPV }
                val library = staging.resolve(LINUX_MPV)
                if (!usableMpv(library)) {
                    // Older glibc or missing host drivers can prevent the portable build loading.
                    val system = listOf("/usr/lib/x86_64-linux-gnu", "/usr/lib64", "/usr/lib", "/usr/local/lib")
                        .map { Path.of(it, LINUX_MPV) }.firstOrNull(::usableMpv)
                        ?: error("Install libmpv.so.2 (libmpv2) and retry setup.")
                    Files.deleteIfExists(library)
                    Files.createSymbolicLink(library, system)
                }
            }
            Dependency.UPSCALER -> extractArchive(archive, staging, { it }) {
                it == UPSCALER || it.startsWith("models/")
            }
        }
        executables(dependency).forEach {
            val binary = staging.resolve(it)
            check(Files.isRegularFile(binary, LinkOption.NOFOLLOW_LINKS) && binary.toFile().setExecutable(true, true)) {
                "Cannot install executable $it"
            }
        }
        check(linuxInstalled(staging, dependency)) { "Incomplete Linux $dependency package" }
        if (Files.exists(target, LinkOption.NOFOLLOW_LINKS)) Files.move(target, backup)
        try {
            Files.move(staging, target)
        } catch (error: IOException) {
            if (Files.exists(backup)) Files.move(backup, target)
            throw error
        }
    } finally {
        // Never follow the distro library link or delete a backup if rollback failed.
        if (!Files.exists(backup) || !Files.exists(staging)) {
            Files.walk(work).use { files -> files.sorted(Comparator.reverseOrder()).forEach(Files::deleteIfExists) }
        }
    }
}

private fun usableMpv(path: Path): Boolean {
    if (!Files.isRegularFile(path)) return false
    return try {
        NativeLibrary.getInstance(path.toAbsolutePath().toString()).use {
            it.getFunction("mpv_create")
            it.getFunction("mpv_render_context_create")
            it.getFunction("mpv_render_context_render")
            it.getFunction("mpv_client_api_version").invokeLong(emptyArray()) ushr 16 == 2L
        }
    } catch (_: UnsatisfiedLinkError) {
        false
    }
}

private fun extractTar(archive: Path, dest: Path, dependency: Dependency) {
    val tar = listOf("/usr/bin/tar", "/bin/tar").firstOrNull { Files.isExecutable(Path.of(it)) }
        ?: error("Install GNU tar and xz-utils to continue setup.")
    val args = listOf(
        tar, "--extract", "--file", archive.toAbsolutePath().toString(), "--directory", dest.toAbsolutePath().toString(),
        "--no-same-owner", "--no-same-permissions",
    ) + if (dependency == Dependency.JRE) {
        listOf("--strip-components=1")
    } else {
        listOf("--strip-components=2", "--wildcards", "--no-wildcards-match-slash", "*/bin/ffmpeg", "*/bin/ffprobe")
    }
    val process = ProcessBuilder(args).apply {
        environment().remove("TAR_OPTIONS")
        redirectErrorStream(true)
        redirectOutput(ProcessBuilder.Redirect.DISCARD)
    }.start()
    try {
        check(process.waitFor(120, TimeUnit.SECONDS) && process.exitValue() == 0) {
            "Cannot extract $dependency. Check disk space, GNU tar, gzip and xz-utils."
        }
    } finally {
        if (process.isAlive) process.destroyForcibly()
    }
}
