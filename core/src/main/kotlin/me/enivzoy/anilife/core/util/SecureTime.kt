package me.enivzoy.anilife.core.util

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URI
import java.time.LocalDate
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter

object SecureTime {
    private const val URL = "https://raw.githubusercontent.com/Enivzoy/extindex/main/home/streaks.json"

    @Volatile
    private var trustedDate: LocalDate? = null

    suspend fun today(): LocalDate {
        trustedDate?.let { return it }
        return withContext(Dispatchers.IO) {
            val remote = runCatching { headDate() }.getOrNull()
            if (remote != null) {
                trustedDate = remote
                remote
            } else {
                LocalDate.now()
            }
        }
    }

    internal fun parseHeader(value: String?): LocalDate? = runCatching {
        ZonedDateTime.parse(value, DateTimeFormatter.RFC_1123_DATE_TIME).toLocalDate()
    }.getOrNull()

    private fun headDate(): LocalDate? {
        val connection = (URI(URL).toURL().openConnection() as HttpURLConnection).apply {
            requestMethod = "HEAD"
            connectTimeout = 5_000
            readTimeout = 5_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "AniLife")
        }
        return try {
            connection.responseCode
            parseHeader(connection.getHeaderField("Date"))
        } finally {
            connection.disconnect()
        }
    }
}