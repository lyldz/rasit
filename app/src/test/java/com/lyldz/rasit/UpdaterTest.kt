package com.lyldz.rasit

import com.lyldz.rasit.data.DownloadResult
import com.lyldz.rasit.data.UpdateInfo
import com.lyldz.rasit.data.Updater
import com.lyldz.rasit.ui.components.formatUpdateProgress
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.net.URL
import java.nio.file.Files
import java.security.MessageDigest
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

class UpdaterTest {

    private val baseV011 = "https://github.com/lyldz/rasit/releases/download/v0.1.1/"
    private val baseV010 = "https://github.com/lyldz/rasit/releases/download/v0.1.0/"
    private val baseV013 = "https://github.com/lyldz/rasit/releases/download/v0.1.3/"
    private val baseV014 = "https://github.com/lyldz/rasit/releases/download/v0.1.4/"

    @Test
    fun versionComparison_isNumeric() {
        assertTrue(Updater.isNewer("v0.1.1", "0.1.0"))
        assertTrue(Updater.isNewer("0.2.0", "0.1.9"))
        assertTrue(Updater.isNewer("v1.0.0", "0.9.9"))
        assertTrue(Updater.isNewer("0.10.0", "0.9.0"))
        assertFalse(Updater.isNewer("v0.1.0", "0.1.0"))
        assertFalse(Updater.isNewer("0.1.0", "0.1.1"))
        assertFalse(Updater.isNewer("v0.1.1-beta", "0.1.1"))
    }

    @Test
    fun trustedUrl_acceptsOnlyRasitGitHubReleaseDownloads() {
        assertTrue(Updater.isTrustedUrl(baseV011 + "Rasit-v0.1.1-debug.apk"))
        assertTrue(Updater.isTrustedUrl("https://github.com:443/lyldz/rasit/releases/download/v1/app-release.apk"))
        assertTrue(Updater.isTrustedUrl(baseV011 + "app-release.apk.sha256"))

        assertFalse(Updater.isTrustedUrl("http://github.com/lyldz/rasit/releases/download/v1/a.apk"))
        assertFalse(Updater.isTrustedUrl("https://github.com/other/rasit/releases/download/v1/a.apk"))
        assertFalse(Updater.isTrustedUrl("https://github.com/lyldz/ab/releases/download/v1/a.apk"))
        assertFalse(Updater.isTrustedUrl(baseV011 + "a.apk?x=1"))
        assertFalse(Updater.isTrustedUrl(baseV011 + "a.apk#x"))
        assertFalse(Updater.isTrustedUrl("https://github.com.evil.example/lyldz/rasit/releases/download/v1/a.apk"))
        assertFalse(Updater.isTrustedUrl("https://github.com@evil.example/lyldz/rasit/releases/download/v1/a.apk"))
        assertFalse(Updater.isTrustedUrl("https://github.com/lyldz/rasit/releases/download/v1/../evil.apk"))
        assertFalse(Updater.isTrustedUrl("https://github.com/lyldz/rasit/releases/latest"))
        assertFalse(Updater.isTrustedUrl("https://github.com:8443/lyldz/rasit/releases/download/v1/a.apk"))
        assertFalse(Updater.isTrustedUrl("https://api.github.com/repos/lyldz/rasit/releases"))
        assertFalse(Updater.isTrustedUrl("not a url"))
    }

    @Test
    fun redirectAllowlist_isHttps443AndGitHubHostsOnly() {
        assertTrue(Updater.isAllowedRedirectHost("github.com"))
        assertTrue(Updater.isAllowedRedirectHost("api.github.com"))
        assertTrue(Updater.isAllowedRedirectHost("objects.githubusercontent.com"))
        assertTrue(Updater.isAllowedRedirectHost("release-assets.githubusercontent.com"))
        assertTrue(Updater.isAllowedRedirectHost("RELEASE-ASSETS.GITHUBUSERCONTENT.COM"))
        assertFalse(Updater.isAllowedRedirectHost("evil.example"))
        assertFalse(Updater.isAllowedRedirectHost("github.com.evil.example"))
        assertFalse(Updater.isAllowedRedirectHost(null))

        assertTrue(Updater.isAllowedRedirectUrl(URL("https://release-assets.githubusercontent.com/github-production-release-asset/x?sig=1")))
        assertTrue(Updater.isAllowedRedirectUrl(URL("https://objects.githubusercontent.com/foo")))
        assertTrue(Updater.isAllowedRedirectUrl(URL("https://api.github.com/repos/lyldz/rasit/releases?per_page=10")))
        assertFalse(Updater.isAllowedRedirectUrl(URL("http://release-assets.githubusercontent.com/x")))
        assertFalse(Updater.isAllowedRedirectUrl(URL("https://github.com:8443/x")))
        assertFalse(Updater.isAllowedRedirectUrl(URL("https://evil@github.com/x")))
        assertFalse(Updater.isAllowedRedirectUrl(URL("https://evil.example/x")))
    }

    @Test
    fun parseReleases_skipsDraftsUntrustedAssetsAndSelectsPrereleaseWhenNoStable() {
        val json = """
            [
              {"tag_name":"v0.9.0","draft":true,"prerelease":false,"body":"- Taslak","assets":[
                {"name":"Rasit-v0.9.0-debug.apk","browser_download_url":"${baseV011}Rasit-v0.9.0-debug.apk","size":10}
              ]},
              {"tag_name":"v0.8.0","draft":false,"prerelease":false,"body":"- Kötü","assets":[
                {"name":"Rasit-v0.8.0-debug.apk","browser_download_url":"https://evil.example/Rasit-v0.8.0-debug.apk","size":10}
              ]},
              {"tag_name":"v0.1.0","draft":false,"prerelease":true,"body":"- **Deneme:** ilk sürüm","assets":[
                {"name":"Rasit-v0.1.0-debug.apk","browser_download_url":"${baseV010}Rasit-v0.1.0-debug.apk","size":94236262}
              ]},
              {"tag_name":"v0.1.1","draft":false,"prerelease":true,"body":"- **Radar:** çökme düzeltmesi\n- Canlı bildirim","assets":[
                {"name":"notes.txt","browser_download_url":"${baseV011}notes.txt","size":5},
                {"name":"Rasit-v0.1.1-debug.apk","browser_download_url":"${baseV011}Rasit-v0.1.1-debug.apk","size":94300000},
                {"name":"Rasit-v0.1.1-debug.apk.sha256","browser_download_url":"${baseV011}Rasit-v0.1.1-debug.apk.sha256","size":90}
              ]}
            ]
        """.trimIndent()
        val releases = Updater.parseReleases(json)
        assertEquals(2, releases.size)
        val selected = Updater.selectUpdate(releases)!!
        assertEquals("v0.1.1", selected.version)
        assertTrue(selected.isPrerelease)
        assertEquals("${baseV011}Rasit-v0.1.1-debug.apk", selected.downloadUrl)
        assertEquals("${baseV011}Rasit-v0.1.1-debug.apk.sha256", selected.sha256Url)
        assertEquals(94300000L, selected.sizeBytes)
        assertEquals("• Radar: çökme düzeltmesi\n• Canlı bildirim", selected.notes)
        assertTrue(Updater.isNewer(selected.version, "0.1.0"))
    }

    @Test
    fun selectUpdate_prefersStableAndHighestVersion() {
        fun release(tag: String, pre: Boolean) = com.lyldz.rasit.data.UpdateInfo(
            version = tag,
            downloadUrl = baseV011 + "app-release.apk",
            notes = "",
            sizeBytes = 1,
            isPrerelease = pre
        )
        val mixed = listOf(release("v0.1.1", false), release("v0.2.0", true))
        assertEquals("v0.1.1", Updater.selectUpdate(mixed)!!.version)

        val stables = listOf(release("v0.1.1", false), release("v0.1.3", false), release("v0.1.2", false))
        assertEquals("v0.1.3", Updater.selectUpdate(stables)!!.version)

        val prereleases = listOf(release("v0.1.1", true), release("v0.1.3", true), release("v0.1.2", true))
        assertEquals("v0.1.3", Updater.selectUpdate(prereleases)!!.version)

        assertNull(Updater.selectUpdate(emptyList()))
        assertTrue(Updater.parseReleases("bozuk").isEmpty())
        assertTrue(Updater.parseReleases("""{"message":"Not Found"}""").isEmpty())
    }

    @Test
    fun parseRelease_prefersReleaseApkAndIgnoresUntrustedSha() {
        val json = """
            [
              {"tag_name":"v0.2.0","prerelease":false,"body":"Sürüm notu","assets":[
                {"name":"Rasit-v0.2.0-debug.apk","browser_download_url":"${baseV011}Rasit-v0.2.0-debug.apk","size":1},
                {"name":"app-release.apk","browser_download_url":"${baseV011}app-release.apk","size":2},
                {"name":"app-release.apk.sha256","browser_download_url":"https://evil.example/app-release.apk.sha256","size":3}
              ]}
            ]
        """.trimIndent()
        val selected = Updater.selectUpdate(Updater.parseReleases(json))!!
        assertEquals("${baseV011}app-release.apk", selected.downloadUrl)
        assertNull(selected.sha256Url)
        assertEquals("Sürüm notu", selected.notes)
    }

    private fun splitReleaseJson(): String = """
        [
          {"tag_name":"v0.1.4","prerelease":false,"body":"- ABI split","assets":[
            {"name":"Rasit-v0.1.4-debug.apk","browser_download_url":"${baseV014}Rasit-v0.1.4-debug.apk","size":999},
            {"name":"app-armeabi-v7a-release.apk","browser_download_url":"${baseV014}app-armeabi-v7a-release.apk","size":111},
            {"name":"app-universal-release.apk","browser_download_url":"${baseV014}app-universal-release.apk","size":333},
            {"name":"app-arm64-v8a-release.apk","browser_download_url":"${baseV014}app-arm64-v8a-release.apk","size":222},
            {"name":"app-armeabi-v7a-release.apk.sha256","browser_download_url":"${baseV014}app-armeabi-v7a-release.apk.sha256","size":3},
            {"name":"app-universal-release.apk.sha256","browser_download_url":"${baseV014}app-universal-release.apk.sha256","size":5},
            {"name":"app-arm64-v8a-release.apk.sha256","browser_download_url":"${baseV014}app-arm64-v8a-release.apk.sha256","size":4}
          ]}
        ]
    """.trimIndent()

    @Test
    fun selectApkAsset_choosesAbiBySupportedAbisPriority() {
        val json = splitReleaseJson()

        val arm64 = Updater.selectUpdate(
            Updater.parseReleases(json, supportedAbis = listOf("arm64-v8a", "armeabi-v7a"))
        )!!
        assertEquals("${baseV014}app-arm64-v8a-release.apk", arm64.downloadUrl)
        assertEquals("${baseV014}app-arm64-v8a-release.apk.sha256", arm64.sha256Url)
        assertEquals(222L, arm64.sizeBytes)

        val v7a = Updater.selectUpdate(
            Updater.parseReleases(json, supportedAbis = listOf("armeabi-v7a", "arm64-v8a"))
        )!!
        assertEquals("${baseV014}app-armeabi-v7a-release.apk", v7a.downloadUrl)
        assertEquals("${baseV014}app-armeabi-v7a-release.apk.sha256", v7a.sha256Url)
        assertEquals(111L, v7a.sizeBytes)

        // Cihazın SUPPORTED_ABIS sırası asset sırasından önce gelir: x86_64 yoksa ikinci tercih seçilir.
        val secondSupported = Updater.selectUpdate(
            Updater.parseReleases(json, supportedAbis = listOf("x86_64", "armeabi-v7a", "arm64-v8a"))
        )!!
        assertEquals("${baseV014}app-armeabi-v7a-release.apk", secondSupported.downloadUrl)
        assertEquals("${baseV014}app-armeabi-v7a-release.apk.sha256", secondSupported.sha256Url)
    }

    @Test
    fun selectApkAsset_fallsBackToUniversalWhenNoAbiMatches() {
        val json = splitReleaseJson()

        val x86 = Updater.selectUpdate(
            Updater.parseReleases(json, supportedAbis = listOf("x86_64", "x86"))
        )!!
        assertEquals("${baseV014}app-universal-release.apk", x86.downloadUrl)
        assertEquals("${baseV014}app-universal-release.apk.sha256", x86.sha256Url)
        assertEquals(333L, x86.sizeBytes)

        val noAbis = Updater.selectUpdate(
            Updater.parseReleases(json, supportedAbis = emptyList())
        )!!
        assertEquals("${baseV014}app-universal-release.apk", noAbis.downloadUrl)
        assertEquals("${baseV014}app-universal-release.apk.sha256", noAbis.sha256Url)
    }

    @Test
    fun parseReleases_keepsLegacySingleAppReleaseApkCompatibility() {
        val json = """
            [
              {"tag_name":"v0.1.3","prerelease":false,"body":"eski sürüm","assets":[
                {"name":"app-release.apk","browser_download_url":"${baseV013}app-release.apk","size":55084028},
                {"name":"app-release.apk.sha256","browser_download_url":"${baseV013}app-release.apk.sha256","size":82}
              ]}
            ]
        """.trimIndent()
        val selected = Updater.selectUpdate(
            Updater.parseReleases(json, supportedAbis = listOf("arm64-v8a", "armeabi-v7a"))
        )!!
        assertEquals("${baseV013}app-release.apk", selected.downloadUrl)
        assertEquals("${baseV013}app-release.apk.sha256", selected.sha256Url)
        assertEquals(55084028L, selected.sizeBytes)
    }

    @Test
    fun selectApkAsset_prefersUniversalOverLegacyAliasWhenBothPresent() {
        val json = """
            [
              {"tag_name":"v0.1.4","prerelease":false,"assets":[
                {"name":"app-release.apk","browser_download_url":"${baseV014}app-release.apk","size":1},
                {"name":"app-release.apk.sha256","browser_download_url":"${baseV014}app-release.apk.sha256","size":1},
                {"name":"app-universal-release.apk","browser_download_url":"${baseV014}app-universal-release.apk","size":2},
                {"name":"app-universal-release.apk.sha256","browser_download_url":"${baseV014}app-universal-release.apk.sha256","size":1}
              ]}
            ]
        """.trimIndent()
        val selected = Updater.selectUpdate(
            Updater.parseReleases(json, supportedAbis = listOf("x86_64"))
        )!!
        assertEquals("${baseV014}app-universal-release.apk", selected.downloadUrl)
        assertEquals("${baseV014}app-universal-release.apk.sha256", selected.sha256Url)
    }

    @Test
    fun parseReleases_selectedAbiWithoutSha256LeavesShaUrlNull() {
        val json = """
            [
              {"tag_name":"v0.1.4","prerelease":false,"body":"sha yok","assets":[
                {"name":"app-arm64-v8a-release.apk","browser_download_url":"${baseV014}app-arm64-v8a-release.apk","size":222},
                {"name":"app-universal-release.apk","browser_download_url":"${baseV014}app-universal-release.apk","size":333},
                {"name":"app-universal-release.apk.sha256","browser_download_url":"${baseV014}app-universal-release.apk.sha256","size":5}
              ]}
            ]
        """.trimIndent()
        val selected = Updater.selectUpdate(
            Updater.parseReleases(json, supportedAbis = listOf("arm64-v8a"))
        )!!
        assertEquals("${baseV014}app-arm64-v8a-release.apk", selected.downloadUrl)
        assertNull(selected.sha256Url)
        assertEquals(222L, selected.sizeBytes)
    }

    @Test
    fun parseReleases_matchesSha256OfSelectedApkAmongMultipleVariants() {
        val json = splitReleaseJson()
        val variants = listOf(
            listOf("arm64-v8a") to "app-arm64-v8a-release.apk",
            listOf("armeabi-v7a") to "app-armeabi-v7a-release.apk",
            listOf("x86_64") to "app-universal-release.apk"
        )
        for ((abis, asset) in variants) {
            val selected = Updater.selectUpdate(
                Updater.parseReleases(json, supportedAbis = abis)
            )!!
            assertEquals("${baseV014}$asset", selected.downloadUrl)
            assertEquals("${baseV014}$asset.sha256", selected.sha256Url)
        }

        // Seçilen APK'nın .sha256 asset'i güvenilmezse başka varyantın güvenilir .sha256'sı kullanılmaz.
        val untrustedSelectedSha = json.replace(
            "\"${baseV014}app-arm64-v8a-release.apk.sha256\"",
            "\"https://evil.example/app-arm64-v8a-release.apk.sha256\""
        )
        val arm64 = Updater.selectUpdate(
            Updater.parseReleases(untrustedSelectedSha, supportedAbis = listOf("arm64-v8a"))
        )!!
        assertEquals("${baseV014}app-arm64-v8a-release.apk", arm64.downloadUrl)
        assertNull(arm64.sha256Url)
    }

    @Test
    fun parsesSha256() {
        val hash = "a".repeat(64)
        assertEquals(hash, Updater.parseSha256("$hash  Rasit-v0.1.1-debug.apk\n"))
        assertEquals(hash, Updater.parseSha256(hash.uppercase()))
        assertNull(Updater.parseSha256("not a hash"))
        assertNull(Updater.parseSha256("abc  file"))
    }

    @Test
    fun signatureComparison_requiresNonEmptyEqualSets() {
        assertFalse(Updater.signingCertificatesMatch(null, setOf("own")))
        assertFalse(Updater.signingCertificatesMatch(emptySet(), setOf("own")))
        assertFalse(Updater.signingCertificatesMatch(setOf("apk"), setOf("own")))
        assertFalse(Updater.signingCertificatesMatch(setOf("apk"), null))
        assertTrue(Updater.signingCertificatesMatch(setOf("same"), setOf("same")))
    }

    @Test
    fun cleanupStaleUpdates_deletesOnlyOldFiles() {
        val dir = Files.createTempDirectory("rasit-updates-test").toFile()
        try {
            val now = 1_800_000_000_000L
            val old = File(dir, "old.apk").apply {
                writeText("old")
                setLastModified(now - Updater.STALE_UPDATE_MS - 1000L)
            }
            val fresh = File(dir, "fresh.apk").apply {
                writeText("fresh")
                setLastModified(now - 60_000L)
            }
            assertEquals(1, Updater.cleanupStaleUpdates(dir, now))
            assertFalse(old.exists())
            assertTrue(fresh.exists())
            assertEquals(0, Updater.cleanupStaleUpdates(File(dir, "missing"), now))
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun progressFormatting_showsMbAndPercent() {
        assertEquals("0,0 MB", formatUpdateProgress(0L, 0L))
        assertEquals("12,0 MB", formatUpdateProgress(12L * 1024 * 1024, -1L))
        val text = formatUpdateProgress(12L * 1024 * 1024, 52L * 1024 * 1024)
        assertTrue(text.startsWith("12,0 MB / 52,0 MB · %"))
        assertTrue(text.endsWith("%23"))
        assertTrue(formatUpdateProgress(200L, 100L).endsWith("%100"))
    }

    @Test
    fun fetchLatest_sendsAcceptAndUserAgentBeforeConnectAndParsesReleaseList() {
        val seenAccept = AtomicReference<String?>(null)
        val seenUserAgent = AtomicReference<String?>(null)
        val payload = """
            [{"tag_name":"v0.1.1","prerelease":true,"body":"- **Radar:** düzeltme","assets":[
              {"name":"Rasit-v0.1.1-debug.apk","browser_download_url":"${baseV011}Rasit-v0.1.1-debug.apk","size":94300000},
              {"name":"Rasit-v0.1.1-debug.apk.sha256","browser_download_url":"${baseV011}Rasit-v0.1.1-debug.apk.sha256","size":90}
            ]}]
        """.trimIndent()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/releases") { exchange ->
            seenAccept.set(exchange.requestHeaders.getFirst("Accept"))
            seenUserAgent.set(exchange.requestHeaders.getFirst("User-Agent"))
            val bytes = payload.toByteArray(Charsets.UTF_8)
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val url = "http://127.0.0.1:${server.address.port}/releases"
            val info = runBlocking {
                Updater.fetchLatest(url, isAllowedUrl = { it.host == "127.0.0.1" })
            }
            assertNotNull(info)
            assertEquals("v0.1.1", info!!.version)
            assertEquals("${baseV011}Rasit-v0.1.1-debug.apk", info.downloadUrl)
            assertEquals("${baseV011}Rasit-v0.1.1-debug.apk.sha256", info.sha256Url)
            assertEquals("• Radar: düzeltme", info.notes)
            assertEquals("application/vnd.github+json", seenAccept.get())
            assertEquals(Updater.USER_AGENT, seenUserAgent.get())
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun open_appliesHeadersBeforeConnectAcrossRedirects() {
        val recordedHeaders = CopyOnWriteArrayList<Pair<String?, String?>>()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/start") { exchange ->
            recordedHeaders.add(
                exchange.requestHeaders.getFirst("Accept") to exchange.requestHeaders.getFirst("User-Agent")
            )
            exchange.responseHeaders.add("Location", "/final")
            exchange.sendResponseHeaders(302, -1)
            exchange.close()
        }
        server.createContext("/final") { exchange ->
            recordedHeaders.add(
                exchange.requestHeaders.getFirst("Accept") to exchange.requestHeaders.getFirst("User-Agent")
            )
            val bytes = "ok".toByteArray(Charsets.UTF_8)
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val port = server.address.port
            val conn = Updater.open(
                url = "http://127.0.0.1:$port/start",
                timeout = 5000,
                headers = mapOf("Accept" to "application/vnd.github+json"),
                isAllowedUrl = { it.host == "127.0.0.1" && it.port == port }
            )
            try {
                assertEquals(200, conn.responseCode)
                assertEquals("ok", conn.inputStream.bufferedReader().use { it.readText() })
            } finally {
                conn.disconnect()
            }
            assertEquals(
                listOf(
                    "application/vnd.github+json" to Updater.USER_AGENT,
                    "application/vnd.github+json" to Updater.USER_AGENT
                ),
                recordedHeaders.toList()
            )
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun open_rejectsUntrustedInitialUrlByDefault() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.start()
        try {
            val url = "http://127.0.0.1:${server.address.port}/start"
            try {
                val conn = Updater.open(url, 5000)
                conn.disconnect()
                fail("Untrusted URL IOException bekleniyordu")
            } catch (e: IOException) {
                assertEquals("Untrusted URL host", e.message)
            }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun open_rejectsUntrustedRedirectWhenInitialUrlAllowed() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/start") { exchange ->
            exchange.responseHeaders.add("Location", "/final")
            exchange.sendResponseHeaders(302, -1)
            exchange.close()
        }
        server.start()
        try {
            val url = "http://127.0.0.1:${server.address.port}/start"
            try {
                val conn = Updater.open(url, 5000, isAllowedUrl = { it.path == "/start" })
                conn.disconnect()
                fail("Untrusted redirect IOException bekleniyordu")
            } catch (e: IOException) {
                assertEquals("Untrusted redirect host", e.message)
            }
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun fetchLatest_rethrowsCancellationException() {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/start") { exchange ->
            exchange.responseHeaders.add("Location", "/final")
            exchange.sendResponseHeaders(302, -1)
            exchange.close()
        }
        server.start()
        try {
            val url = "http://127.0.0.1:${server.address.port}/start"
            try {
                runBlocking {
                    Updater.fetchLatest(url) { throw CancellationException("cancelled") }
                }
                fail("CancellationException yutulmamalıydı")
            } catch (e: CancellationException) {
                assertEquals("cancelled", e.message)
            }
        } finally {
            server.stop(0)
        }
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    private fun localInfo(port: Int, shaPath: String?, size: Long = 16L) = UpdateInfo(
        version = "v0.1.2",
        downloadUrl = "http://127.0.0.1:$port/apk",
        notes = "",
        sizeBytes = size,
        sha256Url = shaPath?.let { "http://127.0.0.1:$port$it" }
    )

    private fun localRedirect(port: Int): (URL) -> Boolean =
        { url -> url.host == "127.0.0.1" && url.port == port }

    @Test
    fun downloadToDir_withSha256_verifiesCleansStaleAndReportsProgress() = runBlocking {
        val apkBytes = "rasit-fake-apk-content".toByteArray()
        val hash = sha256Hex(apkBytes)
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/apk") { exchange ->
            exchange.sendResponseHeaders(200, apkBytes.size.toLong())
            exchange.responseBody.use { it.write(apkBytes) }
        }
        server.createContext("/sha") { exchange ->
            val body = "$hash  Rasit-v0.1.2.apk\n".toByteArray(Charsets.UTF_8)
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        val dir = Files.createTempDirectory("rasit-dl-ok").toFile()
        try {
            val stale = File(dir, "stale.apk").apply {
                writeText("old")
                setLastModified(System.currentTimeMillis() - Updater.STALE_UPDATE_MS - 1000L)
            }
            val port = server.address.port
            val progress = ArrayList<Pair<Long, Long>>()
            val result = Updater.downloadToDir(
                info = localInfo(port, "/sha", apkBytes.size.toLong()),
                dir = dir,
                onProgress = { done, total -> progress.add(done to total) },
                verifyApk = { true },
                urlValidator = { true },
                redirectValidator = localRedirect(port)
            )
            assertTrue("Beklenen Ok, gelen $result", result is DownloadResult.Ok)
            val file = (result as DownloadResult.Ok).file
            assertTrue(file.exists())
            assertArrayEquals(apkBytes, file.readBytes())
            assertFalse(stale.exists())
            assertTrue(progress.isNotEmpty())
            assertEquals(apkBytes.size.toLong(), progress.last().first)
            assertEquals(apkBytes.size.toLong(), progress.last().second)
        } finally {
            dir.deleteRecursively()
            server.stop(0)
        }
    }

    @Test
    fun downloadToDir_hashMismatchDeletesTempAndIsDistinctFromNetworkError() = runBlocking {
        val apkBytes = "apk-bytes".toByteArray()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/apk") { exchange ->
            exchange.sendResponseHeaders(200, apkBytes.size.toLong())
            exchange.responseBody.use { it.write(apkBytes) }
        }
        server.createContext("/badsha") { exchange ->
            val body = ("b".repeat(64) + "  Rasit.apk\n").toByteArray(Charsets.UTF_8)
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.createContext("/invalidsha") { exchange ->
            val body = "not-a-sha".toByteArray(Charsets.UTF_8)
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.createContext("/sha404") { exchange ->
            exchange.sendResponseHeaders(404, -1)
            exchange.close()
        }
        server.createContext("/apk404") { exchange ->
            exchange.sendResponseHeaders(404, -1)
            exchange.close()
        }
        server.createContext("/goodsha") { exchange ->
            val body = (sha256Hex(apkBytes) + "  Rasit.apk\n").toByteArray(Charsets.UTF_8)
            exchange.sendResponseHeaders(200, body.size.toLong())
            exchange.responseBody.use { it.write(body) }
        }
        server.start()
        val dir = Files.createTempDirectory("rasit-dl-mismatch").toFile()
        try {
            val port = server.address.port
            suspend fun runDownload(info: UpdateInfo): DownloadResult = Updater.downloadToDir(
                info = info,
                dir = dir,
                onProgress = { _, _ -> },
                verifyApk = { true },
                urlValidator = { true },
                redirectValidator = localRedirect(port)
            )
            val baseInfo = localInfo(port, "/badsha", apkBytes.size.toLong())
            assertEquals(DownloadResult.HashMismatch, runDownload(baseInfo))
            assertTrue(dir.listFiles().orEmpty().none { it.name.endsWith(".apk") })
            assertEquals(DownloadResult.HashMismatch, runDownload(baseInfo.copy(sha256Url = "http://127.0.0.1:$port/invalidsha")))
            assertEquals(DownloadResult.NetworkError, runDownload(baseInfo.copy(sha256Url = "http://127.0.0.1:$port/sha404")))
            assertEquals(
                DownloadResult.NetworkError,
                runDownload(localInfo(port, "/goodsha", apkBytes.size.toLong()).copy(downloadUrl = "http://127.0.0.1:$port/apk404"))
            )
            assertEquals(DownloadResult.NetworkError, runDownload(baseInfo.copy(sha256Url = "http://127.0.0.1:$port/missing-file")))
            assertTrue(dir.listFiles().orEmpty().none { it.name.endsWith(".apk") })
        } finally {
            dir.deleteRecursively()
            server.stop(0)
        }
    }

    @Test
    fun downloadToDir_withoutSha_acceptsAndIncompatibleApkIsRejected() = runBlocking {
        val apkBytes = "apk-bytes".toByteArray()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.createContext("/apk") { exchange ->
            exchange.sendResponseHeaders(200, apkBytes.size.toLong())
            exchange.responseBody.use { it.write(apkBytes) }
        }
        server.start()
        val dir = Files.createTempDirectory("rasit-dl-compat").toFile()
        try {
            val port = server.address.port
            val ok = Updater.downloadToDir(
                info = localInfo(port, shaPath = null, size = apkBytes.size.toLong()),
                dir = dir,
                onProgress = { _, _ -> },
                verifyApk = { true },
                urlValidator = { true },
                redirectValidator = localRedirect(port)
            )
            assertTrue(ok is DownloadResult.Ok)
            (ok as DownloadResult.Ok).file.delete()

            val incompatible = Updater.downloadToDir(
                info = localInfo(port, shaPath = null, size = apkBytes.size.toLong()),
                dir = dir,
                onProgress = { _, _ -> },
                verifyApk = { false },
                urlValidator = { true },
                redirectValidator = localRedirect(port)
            )
            assertEquals(DownloadResult.IncompatibleApk, incompatible)
            assertTrue(dir.listFiles().orEmpty().none { it.name.endsWith(".apk") })
        } finally {
            dir.deleteRecursively()
            server.stop(0)
        }
    }

    @Test
    fun downloadToDir_cancellationDeletesPartialFileAndRethrows() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        val chunk = ByteArray(64 * 1024)
        server.createContext("/slow") { exchange ->
            exchange.sendResponseHeaders(200, 50_000_000L)
            try {
                exchange.responseBody.use { out ->
                    while (true) {
                        out.write(chunk)
                        out.flush()
                        Thread.sleep(10)
                    }
                }
            } catch (_: IOException) {
                // İstemci iptal edince bağlantı kapanır.
            }
        }
        server.start()
        val dir = Files.createTempDirectory("rasit-dl-cancel").toFile()
        try {
            val port = server.address.port
            val info = UpdateInfo(
                version = "v0.1.2",
                downloadUrl = "http://127.0.0.1:$port/slow",
                notes = "",
                sizeBytes = 50_000_000L,
                sha256Url = null
            )
            val started = CompletableDeferred<Unit>()
            val job = launch(Dispatchers.Default) {
                Updater.downloadToDir(
                    info = info,
                    dir = dir,
                    onProgress = { done, _ -> if (done > 0L) started.complete(Unit) },
                    verifyApk = { true },
                    urlValidator = { true },
                    redirectValidator = localRedirect(port)
                )
            }
            withTimeout(10_000) { started.await() }
            job.cancelAndJoin()
            assertTrue(job.isCancelled)
            assertTrue(dir.listFiles().orEmpty().none { it.name.endsWith(".apk") })
        } finally {
            dir.deleteRecursively()
            server.stop(0)
            (server.executor as? ExecutorService)?.shutdownNow()
        }
    }

    @Test
    fun downloadToDir_cancellationWhileWaitingForResponseCodeAbortsPromptly() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        val requestSeen = CountDownLatch(1)
        val release = CountDownLatch(1)
        server.createContext("/hang") { exchange ->
            requestSeen.countDown()
            try {
                release.await(15, TimeUnit.SECONDS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
            exchange.close()
        }
        server.start()
        val dir = Files.createTempDirectory("rasit-dl-hang").toFile()
        try {
            val port = server.address.port
            val info = UpdateInfo(
                version = "v0.1.2",
                downloadUrl = "http://127.0.0.1:$port/hang",
                notes = "",
                sizeBytes = 4096L,
                sha256Url = null
            )
            val job = launch(Dispatchers.Default) {
                Updater.downloadToDir(
                    info = info,
                    dir = dir,
                    onProgress = { _, _ -> },
                    verifyApk = { true },
                    urlValidator = { true },
                    redirectValidator = localRedirect(port)
                )
            }
            assertTrue(requestSeen.await(5, TimeUnit.SECONDS))
            withTimeout(3_000) { job.cancelAndJoin() }
            assertTrue(job.isCancelled)
            assertTrue(dir.listFiles().orEmpty().none { it.name.endsWith(".apk") })
        } finally {
            release.countDown()
            dir.deleteRecursively()
            server.stop(0)
            (server.executor as? ExecutorService)?.shutdownNow()
        }
    }

    @Test
    fun fetchLatest_cancellationWhileBodyStalledReturnsPromptly() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        val requestSeen = CountDownLatch(1)
        val bodyStarted = CountDownLatch(1)
        val release = CountDownLatch(1)
        server.createContext("/releases") { exchange ->
            requestSeen.countDown()
            try {
                exchange.sendResponseHeaders(200, 1000)
                exchange.responseBody.use { out ->
                    out.write(42)
                    out.flush()
                    bodyStarted.countDown()
                    release.await(10, TimeUnit.SECONDS)
                }
            } catch (_: IOException) {
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
        server.start()
        try {
            val port = server.address.port
            val job = launch(Dispatchers.Default) {
                runCatching {
                    Updater.fetchLatest(
                        "http://127.0.0.1:$port/releases",
                        isAllowedUrl = { it.host == "127.0.0.1" && it.port == port }
                    )
                }
            }
            assertTrue(requestSeen.await(5, TimeUnit.SECONDS))
            assertTrue(bodyStarted.await(5, TimeUnit.SECONDS))
            delay(150)
            val start = System.nanoTime()
            job.cancel()
            val cancelMs = (System.nanoTime() - start) / 1_000_000
            assertTrue("fetchLatest cancel() ${cancelMs}ms blokladı", cancelMs < 1_000)
            withTimeout(3_000) { job.join() }
            assertTrue(job.isCancelled)
        } finally {
            release.countDown()
            server.stop(0)
            (server.executor as? ExecutorService)?.shutdownNow()
        }
    }

    @Test
    fun downloadToDir_cancellationWhileBodyStalledReturnsPromptlyAndCleansTempFile() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        val requestSeen = CountDownLatch(1)
        val bodyStarted = CountDownLatch(1)
        val release = CountDownLatch(1)
        server.createContext("/stall-apk") { exchange ->
            requestSeen.countDown()
            try {
                exchange.sendResponseHeaders(200, 1000)
                exchange.responseBody.use { out ->
                    out.write(42)
                    out.flush()
                    bodyStarted.countDown()
                    release.await(10, TimeUnit.SECONDS)
                }
            } catch (_: IOException) {
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
        server.start()
        val dir = Files.createTempDirectory("rasit-dl-stall").toFile()
        try {
            val port = server.address.port
            val info = UpdateInfo(
                version = "v0.1.2",
                downloadUrl = "http://127.0.0.1:$port/stall-apk",
                notes = "",
                sizeBytes = 4096L,
                sha256Url = null
            )
            val progressStarted = CompletableDeferred<Unit>()
            val job = launch(Dispatchers.Default) {
                Updater.downloadToDir(
                    info = info,
                    dir = dir,
                    onProgress = { done, _ -> if (done > 0L) progressStarted.complete(Unit) },
                    verifyApk = { true },
                    urlValidator = { true },
                    redirectValidator = localRedirect(port)
                )
            }
            assertTrue(requestSeen.await(5, TimeUnit.SECONDS))
            assertTrue(bodyStarted.await(5, TimeUnit.SECONDS))
            withTimeout(5_000) { progressStarted.await() }
            delay(150)
            val start = System.nanoTime()
            job.cancel()
            val cancelMs = (System.nanoTime() - start) / 1_000_000
            assertTrue("downloadToDir cancel() ${cancelMs}ms blokladı", cancelMs < 1_000)
            withTimeout(3_000) { job.join() }
            assertTrue(job.isCancelled)
            assertTrue(dir.listFiles().orEmpty().isEmpty())
        } finally {
            release.countDown()
            dir.deleteRecursively()
            server.stop(0)
            (server.executor as? ExecutorService)?.shutdownNow()
        }
    }

    @Test
    fun downloadToDir_cancellationWhileShaFetchBodyStalledReturnsPromptlyAndCleansUp() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        server.executor = Executors.newCachedThreadPool()
        val shaRequestSeen = CountDownLatch(1)
        val shaBodyStarted = CountDownLatch(1)
        val release = CountDownLatch(1)
        server.createContext("/stall-sha") { exchange ->
            shaRequestSeen.countDown()
            try {
                exchange.sendResponseHeaders(200, 1000)
                exchange.responseBody.use { out ->
                    out.write(42)
                    out.flush()
                    shaBodyStarted.countDown()
                    release.await(10, TimeUnit.SECONDS)
                }
            } catch (_: IOException) {
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
        server.start()
        val dir = Files.createTempDirectory("rasit-dl-sha-stall").toFile()
        try {
            val port = server.address.port
            val info = UpdateInfo(
                version = "v0.1.2",
                downloadUrl = "http://127.0.0.1:$port/apk-not-expected",
                notes = "",
                sizeBytes = 4096L,
                sha256Url = "http://127.0.0.1:$port/stall-sha"
            )
            val job = launch(Dispatchers.Default) {
                Updater.downloadToDir(
                    info = info,
                    dir = dir,
                    onProgress = { _, _ -> },
                    verifyApk = { true },
                    urlValidator = { true },
                    redirectValidator = localRedirect(port)
                )
            }
            assertTrue(shaRequestSeen.await(5, TimeUnit.SECONDS))
            assertTrue(shaBodyStarted.await(5, TimeUnit.SECONDS))
            delay(150)
            val start = System.nanoTime()
            job.cancel()
            val cancelMs = (System.nanoTime() - start) / 1_000_000
            assertTrue("fetchTextBlocking cancel() ${cancelMs}ms blokladı", cancelMs < 1_000)
            withTimeout(3_000) { job.join() }
            assertTrue(job.isCancelled)
            assertTrue(dir.listFiles().orEmpty().isEmpty())
        } finally {
            release.countDown()
            dir.deleteRecursively()
            server.stop(0)
            (server.executor as? ExecutorService)?.shutdownNow()
        }
    }
}
