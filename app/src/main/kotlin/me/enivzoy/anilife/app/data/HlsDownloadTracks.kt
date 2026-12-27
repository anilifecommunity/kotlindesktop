package me.enivzoy.anilife.app.data

import java.io.File
import java.io.IOException
import java.nio.file.Files
import kotlin.coroutines.coroutineContext
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** No speculative HTTP requests. Require two independent, definitive transport stream samples. */
internal class EarlyAudioCheck {
    private var firstWasSilent = false

    fun inspect(index: Int, bytes: ByteArray) {
        when (index) {
            0 -> firstWasSilent = confirmedVideoOnlyTs(bytes)
            1 -> if (firstWasSilent && confirmedVideoOnlyTs(bytes)) throw SourceException(SourceFailure.MissingAudio)
        }
    }
}

internal suspend fun earlyAudioCheck(playlist: HlsMediaPlaylist): EarlyAudioCheck? {
    if (coroutineContext[DownloadPolicy]?.requireAudio != true || playlist.externalAudio != null || playlist.audioOrigin != null ||
        playlist.manifestId == null || playlist.discontinuous || playlist.segments.size < 2
    ) return null
    return EarlyAudioCheck()
}

/** Examine only completed parts from this exact playlist. A cache miss leaves final verification in charge. */
internal suspend fun <T> checkNativeAudio(
    playlist: HlsMediaPlaylist,
    stableKey: String?,
    transfer: suspend () -> T,
): T {
    val check = earlyAudioCheck(playlist) ?: return transfer()
    return coroutineScope {
        val monitor = launch(Dispatchers.IO) {
            var index = 0
            try {
                repeat(32) {
                    delay(200)
                    val cache = DownloadParts.open(stableKey, playlist) ?: return@repeat
                    while (index < 2) {
                        val prefix = cache.prefix(index, playlist.segments[index].url) ?: break
                        check.inspect(index++, prefix)
                    }
                    if (index == 2) return@launch
                }
            } catch (failure: SourceException) {
                throw failure
            } catch (_: IOException) {
                // TurboDL can merge and remove the parts while this read is in flight.
            }
        }
        try {
            transfer()
        } finally {
            monitor.cancel()
        }
    }
}

/** Download alternate audio alongside the video, keeping one copy across a TurboDL fallback. */
internal suspend fun <T> withHlsAudio(
    source: ValidatedSource,
    destination: File,
    download: suspend (Deferred<File>?) -> T,
): T {
    val uri = source.playlist?.externalAudio ?: return download(null)
    check(DirectMediaDownloader.findFfmpeg() != null) { "FFmpeg is required to merge separate audio. Run setup and retry." }
    val temporary = Files.createTempFile(destination.parentFile.toPath(), ".anilife-audio-", ".part")
    try {
        return coroutineScope {
            val audio = async(Dispatchers.IO) {
                val playlist = HlsSource.resolveAudioPlaylist(uri, source.headers, source.playlist)
                val expected = source.playlist.expectedSeconds
                val duration = playlist.expectedSeconds
                if (expected != null && duration != null && expected - duration > 5.0) {
                    throw SourceException(SourceFailure.InvalidMedia)
                }
                HlsSource.downloadMediaPlaylist(playlist, source.headers, temporary) { _, _ -> }
                temporary.toFile()
            }
            download(audio)
        }
    } finally {
        Files.deleteIfExists(temporary)
    }
}
