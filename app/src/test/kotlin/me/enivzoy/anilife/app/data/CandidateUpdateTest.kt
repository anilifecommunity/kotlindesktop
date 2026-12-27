package me.enivzoy.anilife.app.data

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import me.enivzoy.anilife.core.model.Update
import java.net.InetSocketAddress
import java.net.http.HttpClient
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class CandidateUpdateTest {

    private fun release(
        tag: String,
        publishedAt: String?,
        draft: Boolean = false,
        prerelease: Boolean = false,
        assets: List<String> = listOf("base"),
    ): String {
        val version = parseReleaseTag(tag)!!.normalized()
        val assetJson = assets.joinToString(",") { kind ->
            val name = if (kind == "linux") LINUX_APPIMAGE else "anilife-$version.$kind.msi"
            """{"name":"$name","browser_download_url":"https://example.com/$name","size":42,"digest":"sha256:${"a".repeat(64)}"}"""
        }
        return """
            {
              "tag_name": "$tag",
              "published_at": ${publishedAt?.let { "\"$it\"" } ?: "null"},
              "draft": $draft,
              "prerelease": $prerelease,
              "assets": [$assetJson]
            }
        """.trimIndent()
    }

    private fun discover(
        current: String,
        vararg releases: String,
        portable: Boolean = false,
    ): Update? = parseCandidateReleases(
        pages = listOf("[${releases.joinToString(",")}]"),
        currentVersion = current,
        platform = "windows",
        portable = portable,
    )

    @Test
    fun picksTheNewestReleasePublishedAfterTheInstalledRelease() {
        val update = discover(
            "1.0.4-RELEASE",
            release("v1.0.4-RELEASE", "2026-01-01T00:00:00Z"),
            release("v1.0.4-HOTFIX", "2026-01-02T00:00:00Z"),
            release("v1.0.5-TESTING", "2026-01-03T00:00:00Z", prerelease = true),
            release("v1.0.6-HOTFIX", "2026-01-04T00:00:00Z"),
        )

        assertEquals("1.0.6-HOTFIX", update?.version)
    }

    @Test
    fun installedHotfixExcludesItselfAndSelectsLaterReleases() {
        val update = discover(
            "1.0.4-HOTFIX",
            release("v1.0.4-RELEASE", "2026-01-01T00:00:00Z"),
            release("v1.0.4-HOTFIX", "2026-01-02T00:00:00Z"),
            release("v1.0.5-TESTING", "2026-01-03T00:00:00Z", prerelease = true),
            release("v1.0.6-HOTFIX", "2026-01-04T00:00:00Z"),
        )

        assertEquals("1.0.6-HOTFIX", update?.version)
    }

    @Test
    fun installedTestingSelectsTheLaterHotfix() {
        val update = discover(
            "1.0.5-TESTING",
            release("v1.0.4-RELEASE", "2026-01-01T00:00:00Z"),
            release("v1.0.4-HOTFIX", "2026-01-02T00:00:00Z"),
            release("v1.0.5-TESTING", "2026-01-03T00:00:00Z", prerelease = true),
            release("v1.0.6-HOTFIX", "2026-01-04T00:00:00Z"),
        )

        assertEquals("1.0.6-HOTFIX", update?.version)
    }

    @Test
    fun aBackportPublishedLaterIsNotOfferedAsAnUpgrade() {
        assertNull(
            discover(
                "1.1.0-RELEASE",
                release("v1.1.0-RELEASE", "2026-01-01T00:00:00Z"),
                release("v1.0.9-HOTFIX", "2026-01-02T00:00:00Z"),
            ),
        )
        assertEquals(
            "1.1.1-TESTING",
            discover(
                "1.1.0-RELEASE",
                release("v1.1.0-RELEASE", "2026-01-01T00:00:00Z"),
                release("v1.0.9-HOTFIX", "2026-01-02T00:00:00Z"),
                release("v1.1.1-TESTING", "2026-01-03T00:00:00Z", prerelease = true),
            )?.version,
        )
    }

    @Test
    fun installedLatestReleaseHasNoCandidate() {
        assertNull(
            discover(
                "1.0.6-HOTFIX",
                release("v1.0.4-RELEASE", "2026-01-01T00:00:00Z"),
                release("v1.0.6-HOTFIX", "2026-01-04T00:00:00Z"),
            ),
        )
    }

    @Test
    fun sameNumericVersionWithDifferentSuffixesAreDistinctBaselines() {
        val releaseTag = release("v1.0.4-RELEASE", "2026-01-01T00:00:00Z")
        val hotfixTag = release("v1.0.4-HOTFIX", "2026-01-02T00:00:00Z")
        val later = release("v1.0.5-TESTING", "2026-01-03T00:00:00Z", prerelease = true)

        assertEquals("1.0.4-HOTFIX", discover("1.0.4-RELEASE", releaseTag, hotfixTag)?.version)
        assertEquals("1.0.5-TESTING", discover("1.0.4-HOTFIX", releaseTag, hotfixTag, later)?.version)
    }

    @Test
    fun bareAndReleaseTagsAreAliasesForTheInstalledBaseline() {
        val bareInstalled = discover(
            "1.0.4",
            release("v1.0.4-RELEASE", "2026-01-01T00:00:00Z"),
            release("v1.0.5-RELEASE", "2026-01-02T00:00:00Z"),
        )
        val releaseInstalled = discover(
            "1.0.4-RELEASE",
            release("v1.0.4", "2026-01-01T00:00:00Z"),
            release("v1.0.5-RELEASE", "2026-01-02T00:00:00Z"),
        )

        assertEquals("1.0.5-RELEASE", bareInstalled?.version)
        assertEquals("1.0.5-RELEASE", releaseInstalled?.version)
    }

    @Test
    fun acceptsCaseInsensitiveSuffixesAndOptionalLeadingV() {
        val update = discover(
            "v1.0.4-hotfix",
            release("V1.0.4-Release", "2026-01-01T00:00:00Z"),
            release("v1.0.4-hotfix", "2026-01-02T00:00:00Z"),
            release("v1.0.5-testing", "2026-01-03T00:00:00Z", prerelease = true),
        )

        assertEquals("1.0.5-TESTING", update?.version)
    }

    @Test
    fun newestEligiblePublicationWinsAmongNewerVersions() {
        val update = discover(
            "1.0.5-RELEASE",
            release("v1.0.5-RELEASE", "2026-01-01T00:00:00Z"),
            release("v1.0.6-HOTFIX", "2026-01-02T00:00:00Z"),
            release("v1.0.7-TESTING", "2026-01-03T00:00:00Z", prerelease = true),
        )

        assertEquals("1.0.7-TESTING", update?.version)
    }

    @Test
    fun draftsAndUnpublishedReleasesAreExcluded() {
        val update = discover(
            "1.0.0-RELEASE",
            release("v1.0.0-RELEASE", "2026-01-01T00:00:00Z"),
            release("v1.0.1-HOTFIX", "2026-01-02T00:00:00Z", draft = true),
            release("v1.0.2-HOTFIX", null),
            release("v1.0.3-TESTING", "2026-01-03T00:00:00Z", prerelease = true),
        )

        assertEquals("1.0.3-TESTING", update?.version)
    }

    @Test
    fun missingInstalledReleaseFailsDiagnostically() {
        assertFailsWith<UpdateException> {
            discover(
                "1.0.4-HOTFIX",
                release("v1.0.4-RELEASE", "2026-01-01T00:00:00Z"),
                release("v1.0.5-RELEASE", "2026-01-02T00:00:00Z"),
            )
        }
    }

    @Test
    fun installedReleaseWithoutPublicationDateFailsDiagnostically() {
        assertFailsWith<UpdateException> {
            discover(
                "1.0.4-RELEASE",
                release("v1.0.4-RELEASE", null),
                release("v1.0.5-RELEASE", "2026-01-02T00:00:00Z"),
            )
        }
    }

    @Test
    fun newestEligibleReleaseWithoutInstallerFallsBackToTheNextEligible() {
        val update = discover(
            "1.0.0-RELEASE",
            release("v1.0.0-RELEASE", "2026-01-01T00:00:00Z"),
            release("v1.0.1-RELEASE", "2026-01-02T00:00:00Z"),
            release("v1.0.2-RELEASE", "2026-01-03T00:00:00Z", assets = emptyList()),
        )

        assertEquals("1.0.1-RELEASE", update?.version)
    }

    @Test
    fun portableInstallSelectsPortableAssetAndStandardSelectsBaseAsset() {
        val standard = discover(
            "1.0.0-RELEASE",
            release("v1.0.0-RELEASE", "2026-01-01T00:00:00Z"),
            release("v1.0.1-RELEASE", "2026-01-02T00:00:00Z", assets = listOf("base", "portable")),
        )
        val portable = discover(
            "1.0.0-RELEASE",
            release("v1.0.0-RELEASE", "2026-01-01T00:00:00Z"),
            release("v1.0.1-RELEASE", "2026-01-02T00:00:00Z", assets = listOf("base", "portable")),
            portable = true,
        )

        assertTrue(standard?.url?.endsWith(".base.msi") == true)
        assertTrue(portable?.url?.endsWith(".portable.msi") == true)
    }

    @Test
    fun portableManifestSelectsPortablePlatformAsset() {
        val manifest = """
            {
              "version": "1.0.9",
              "assets": [
                {"platform": "windows", "name": "anilife-1.0.9.base.msi", "url": "https://example.com/base.msi"},
                {"platform": "windows", "name": "anilife-1.0.9.portable.msi", "url": "https://example.com/portable.msi"}
              ]
            }
        """.trimIndent()

        assertEquals(
            "https://example.com/portable.msi",
            parseUpdateManifest(manifest, "1.0.8-RELEASE", "windows", portable = true)?.url,
        )
        assertEquals(
            "https://example.com/base.msi",
            parseUpdateManifest(manifest, "1.0.8-RELEASE", "windows", portable = false)?.url,
        )
    }

    @Test
    fun portableInstallDetectionUsesTheInstallFolder() {
        assertTrue(isPortableInstall("C:\\Users\\me\\AniLifePortableApp", null))
        assertTrue(isPortableInstall(null, "C:\\Users\\me\\AniLifePortableApp\\AniLife.exe"))
        assertTrue(isPortableInstall(null, "C:/Users/me/AniLifePortableApp/AniLife.exe"))
        assertFalse(isPortableInstall("C:\\Users\\me\\AniLifeApp", null))
        assertFalse(isPortableInstall(null, null))
    }

    @Test
    fun paginatesAcrossReleasePagesAndFindsTheNewestCandidate() = runBlocking {
        val pageOne = (1..100).map { index ->
            release(
                "v0.9.${index}-RELEASE",
                "2025-${(index % 12 + 1).toString().padStart(2, '0')}-01T00:00:00Z",
            )
        }.toMutableList()
        // Keep the installed release on page one.
        pageOne[0] = release("v1.0.0-RELEASE", "2026-01-01T00:00:00Z")
        val pageTwo = listOf(
            release("v1.0.1-TESTING", "2026-02-01T00:00:00Z", prerelease = true),
            release("v1.0.2-HOTFIX", "2026-03-01T00:00:00Z", assets = listOf("base", "linux")),
        )
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/releases") { exchange ->
            val page = exchange.requestURI.query.orEmpty()
                .split('&')
                .firstOrNull { it.startsWith("page=") }
                ?.substringAfter('=')
                ?.toIntOrNull()
                ?: 1
            respond(exchange, if (page == 1) "[${pageOne.joinToString(",")}]" else "[${pageTwo.joinToString(",")}]")
        }
        server.start()
        try {
            val updater = Updater(
                http = HttpClient.newHttpClient(),
                manifestUrl = "http://127.0.0.1:${server.address.port}/manifest",
                fallbackManifestUrl = "http://127.0.0.1:${server.address.port}/fallback",
                releasesUrl = "http://127.0.0.1:${server.address.port}/releases",
                portableInstall = false,
            )
            val skipped = updater.check("1.0.0-RELEASE", UpdateChannel.CANDIDATE, skippedVersion = "1.0.2-HOTFIX")
            assertEquals(null, skipped)
            assertEquals(null, updater.update.value)
            val newer = updater.check("1.0.0-RELEASE", UpdateChannel.CANDIDATE, skippedVersion = "1.0.1-TESTING")
            assertEquals("1.0.2-HOTFIX", newer?.version)
            val update = updater.check("1.0.0-RELEASE", UpdateChannel.CANDIDATE)
            assertEquals("1.0.2-HOTFIX", update?.version)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun rateLimitedReleaseListReportsRetryMessage() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/releases") { exchange ->
            exchange.responseHeaders.add("X-RateLimit-Remaining", "0")
            exchange.responseHeaders.add("X-RateLimit-Reset", "1794697773")
            exchange.sendResponseHeaders(403, -1)
            exchange.close()
        }
        server.start()
        try {
            val updater = Updater(
                http = HttpClient.newHttpClient(),
                manifestUrl = "http://127.0.0.1:${server.address.port}/manifest",
                fallbackManifestUrl = "http://127.0.0.1:${server.address.port}/fallback",
                releasesUrl = "http://127.0.0.1:${server.address.port}/releases",
                portableInstall = false,
            )
            val failure = assertFailsWith<UpdateException> {
                updater.check("1.0.0-RELEASE", UpdateChannel.CANDIDATE)
            }
            assertTrue(failure.message.orEmpty().contains("rate limit", ignoreCase = true))
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun networkFailureIsReportedAsAnUpdateFailure(): Unit = runBlocking {
        val updater = Updater(
            http = HttpClient.newHttpClient(),
            manifestUrl = "http://127.0.0.1:1/manifest",
            fallbackManifestUrl = "http://127.0.0.1:1/fallback",
            releasesUrl = "http://127.0.0.1:1/releases",
            portableInstall = false,
        )
        assertFailsWith<UpdateException> {
            updater.check("1.0.0-RELEASE", UpdateChannel.CANDIDATE)
        }
    }

    private fun respond(exchange: HttpExchange, body: String) {
        val bytes = body.toByteArray(Charsets.UTF_8)
        exchange.responseHeaders.add("Content-Type", "application/json")
        exchange.sendResponseHeaders(200, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
        exchange.close()
    }
}
