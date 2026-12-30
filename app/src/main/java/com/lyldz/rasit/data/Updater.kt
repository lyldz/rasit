package com.lyldz.rasit.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import com.lyldz.rasit.util.HttpCancellation
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.math.BigInteger
import java.net.HttpURLConnection
import java.net.URI
import java.net.URL
import java.security.MessageDigest
import java.util.Comparator

data class UpdateInfo(
    val version: String,
    val downloadUrl: String,
    val notes: String,
    val sizeBytes: Long,
    /** Aynı sürümün `<apk>.sha256` dosyası; varsa indirme için zorunludur. */
    val sha256Url: String? = null,
    val isPrerelease: Boolean = false
)

sealed interface DownloadResult {
    data class Ok(val file: File) : DownloadResult
    data object Failed : DownloadResult
    data object NetworkError : DownloadResult
    data object HashMismatch : DownloadResult
    data object IncompatibleApk : DownloadResult
}

private class HttpStatusException(val statusCode: Int) : IOException("HTTP $statusCode")

/**
 * GitHub Releases üzerinden uygulama içi güncelleme (lyldz/rasit).
 *
 * Güvenlik sınırları:
 * - Yalnızca HTTPS, 443 portu ve GitHub alan adları (github.com, api.github.com,
 *   objects.githubusercontent.com, release-assets.githubusercontent.com).
 * - İndirme adresi yalnızca `github.com/lyldz/rasit/releases/download/<etiket>/<dosya>`.
 * - İlk URL ve tüm yönlendirmeler (en fazla 4 adım) her adımda allowlist'e karşı doğrulanır.
 * - Tüm istek başlıkları bağlantı açılmadan (`responseCode` okunmadan) önce uygulanır.
 * - `.sha256` asset'i varsa zorunlu doğrulanır; ağ hatası özet uyuşmazlığından ayrıdır;
 *   ayrıca paket adı, versionCode ve imza sertifikası kurulu uygulamayla karşılaştırılır.
 * - `CancellationException` yutulmaz; yarım indirmeler ve eski `cacheDir/updates/`
 *   dosyaları temizlenir.
 */
object Updater {
    private const val REPO = "lyldz/rasit"
    private const val RELEASES_URL = "https://api.github.com/repos/$REPO/releases?per_page=10"
    private val API_HEADERS = mapOf("Accept" to "application/vnd.github+json")
    private const val TRUSTED_HOST = "github.com"
    private val ENCODED_PATH_ESCAPE = Regex("%(?:2e|2f|5c)", RegexOption.IGNORE_CASE)
    private val TRUSTED_DOWNLOAD_HOSTS = setOf(
        TRUSTED_HOST,
        "objects.githubusercontent.com",
        "release-assets.githubusercontent.com",
    )
    private val API_HOSTS = setOf("api.github.com")
    private val TRUSTED_REDIRECT_HOSTS = TRUSTED_DOWNLOAD_HOSTS + API_HOSTS
    private const val MAX_APK_BYTES = 150L * 1024 * 1024
    private const val MAX_REDIRECTS = 4
    private const val UNIVERSAL_APK_NAME = "app-universal-release.apk"
    private const val LEGACY_APK_NAME = "app-release.apk"
    private val ABI_APK_NAME = Regex("^app-([a-z0-9][a-z0-9_-]*)-release\\.apk$", RegexOption.IGNORE_CASE)
    internal const val UPDATE_DIR_NAME = "updates"
    internal const val STALE_UPDATE_MS = 24L * 60L * 60L * 1000L
    const val USER_AGENT = "rasit-android"

    /** "v0.3.0" > "0.2.0" gibi sayısal sürüm karşılaştırması. */
    fun isNewer(remote: String, current: String): Boolean = compareVersions(remote, current) > 0

    private fun compareVersions(a: String, b: String): Int {
        fun part(value: String): BigInteger =
            value.takeWhile(Char::isDigit).takeIf { it.isNotEmpty() }
                ?.let { runCatching { BigInteger(it) }.getOrNull() }
                ?: BigInteger.ZERO

        fun parts(v: String): List<BigInteger> = v.removePrefix("v").trim()
            .split('.')
            .map(::part)
        val pa = parts(a)
        val pb = parts(b)
        for (i in 0 until maxOf(pa.size, pb.size)) {
            val x = pa.getOrElse(i) { BigInteger.ZERO }
            val y = pb.getOrElse(i) { BigInteger.ZERO }
            val cmp = x.compareTo(y)
            if (cmp != 0) return cmp
        }
        return 0
    }

    /** İndirme adresi yalnızca bu deponun GitHub sürüm adresi olabilir (https, port 443, sorgu/parça/userinfo yok). */
    fun isTrustedUrl(url: String): Boolean = runCatching {
        val uri = URI(url)
        if (uri.scheme?.equals("https", ignoreCase = true) != true) return@runCatching false
        if (!uri.host.equals(TRUSTED_HOST, ignoreCase = true)) return@runCatching false
        if (uri.port != -1 && uri.port != 443) return@runCatching false
        if (uri.rawUserInfo != null || uri.rawQuery != null || uri.rawFragment != null) return@runCatching false
        val rawPath = uri.rawPath ?: return@runCatching false
        if (ENCODED_PATH_ESCAPE.containsMatchIn(rawPath)) return@runCatching false
        if (uri.normalize().rawPath != rawPath) return@runCatching false
        val segments = (uri.path ?: return@runCatching false).split('/')
        if (segments.size != 7 || segments[0].isNotEmpty()) return@runCatching false
        if (segments[1] != "lyldz" || segments[2] != "rasit" ||
            segments[3] != "releases" || segments[4] != "download"
        ) return@runCatching false
        val tag = segments[5]
        val file = segments[6]
        fun unsafe(segment: String): Boolean =
            segment.isEmpty() || segment == "." || segment == ".." ||
                segment.contains('/') || segment.contains('\\')
        !unsafe(tag) && !unsafe(file)
    }.getOrDefault(false)

    internal fun isAllowedRedirectHost(host: String?): Boolean =
        host != null && TRUSTED_REDIRECT_HOSTS.any { it.equals(host, ignoreCase = true) }

    internal fun isAllowedRedirectUrl(url: URL): Boolean =
        url.protocol.equals("https", ignoreCase = true) &&
            (url.port == -1 || url.port == 443) &&
            url.userInfo == null &&
            isAllowedRedirectHost(url.host)

    /** Sürüm notundan okunur bir özet çıkarır. */
    fun cleanNotes(body: String): String {
        val bullets = body.lines()
            .map { it.trim() }
            .filter { it.startsWith("- ") || it.startsWith("* ") }
            .joinToString("\n") { "• " + it.drop(2).replace("**", "").replace("`", "") }
        if (bullets.isNotBlank()) return bullets
        return body.replace("**", "")
            .replace("`", "")
            .lines()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .joinToString("\n")
            .take(600)
    }

    /** `sha256sum` çıktısından ("<64 hex>  dosya") özeti alır; biçim bozuksa null. */
    fun parseSha256(text: String): String? =
        text.trim().split(Regex("\\s+")).firstOrNull()?.lowercase()?.takeIf { it.matches(Regex("[0-9a-f]{64}")) }

    fun sha256Of(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(32 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    private fun deviceSupportedAbis(): List<String> =
        runCatching { Build.SUPPORTED_ABIS?.toList().orEmpty() }.getOrDefault(emptyList())

    private fun abiFromApkName(name: String): String? =
        ABI_APK_NAME.matchEntire(name)?.groupValues?.get(1)?.lowercase()

    /**
     * Release asset'lerinden cihaza en uygun APK'yı seçer:
     * 1. [supportedAbis] öncelik sırasına göre `app-<abi>-release.apk`,
     * 2. `app-universal-release.apk` (universal),
     * 3. eski sürümlerdeki tekil `app-release.apk`,
     * 4. adında `release` geçen ilk APK, 5. ilk APK.
     */
    internal fun selectApkAsset(
        assets: List<Pair<String, JSONObject>>,
        supportedAbis: List<String> = deviceSupportedAbis(),
    ): Pair<String, JSONObject>? {
        val apks = assets.filter { it.first.endsWith(".apk", ignoreCase = true) }
        if (apks.isEmpty()) return null
        val abis = supportedAbis.asSequence()
            .map { it.trim().lowercase() }
            .filter { it.isNotEmpty() && it != "universal" }
        val abiMatch = abis.mapNotNull { abi ->
            apks.firstOrNull { (name, _) -> abiFromApkName(name) == abi }
        }.firstOrNull()
        return abiMatch
            ?: apks.firstOrNull { it.first.equals(UNIVERSAL_APK_NAME, ignoreCase = true) }
            ?: apks.firstOrNull { abiFromApkName(it.first) == "universal" }
            ?: apks.firstOrNull { it.first.equals(LEGACY_APK_NAME, ignoreCase = true) }
            ?: apks.firstOrNull { it.first.contains("release", ignoreCase = true) }
            ?: apks.firstOrNull()
    }

    private fun parseReleaseObject(o: JSONObject, supportedAbis: List<String>): UpdateInfo? {
        if ((o.opt("draft") as? Boolean) == true) return null
        val tag = (o.opt("tag_name") as? String)?.takeIf { it.isNotBlank() } ?: return null
        val assets = o.optJSONArray("assets") ?: return null
        val trusted = ArrayList<Pair<String, JSONObject>>()
        val urls = mutableMapOf<String, String>()
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            val name = asset.opt("name") as? String ?: continue
            val url = asset.opt("browser_download_url") as? String ?: continue
            if (name.isEmpty() || url.isEmpty() || !isTrustedUrl(url)) continue
            trusted.add(name to asset)
            urls[name] = url
        }
        val (apkName, apkObject) = selectApkAsset(trusted, supportedAbis) ?: return null
        val shaName = "$apkName.sha256"
        val body = o.opt("body") as? String ?: ""
        val size = (apkObject.opt("size") as? Number)?.toLong()?.coerceAtLeast(0L) ?: 0L
        return UpdateInfo(
            version = tag,
            downloadUrl = urls.getValue(apkName),
            notes = cleanNotes(body),
            sizeBytes = size,
            sha256Url = urls[shaName],
            isPrerelease = (o.opt("prerelease") as? Boolean) ?: false
        )
    }

    /** `releases?per_page=10` yanıtını ayrıştırır; taslakları ve güvenilir APK'sı olmayanları atlar. */
    internal fun parseReleases(
        json: String,
        supportedAbis: List<String> = deviceSupportedAbis(),
    ): List<UpdateInfo> = runCatching {
        val array = JSONArray(json)
        val result = ArrayList<UpdateInfo>(array.length())
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            parseReleaseObject(item, supportedAbis)?.let(result::add)
        }
        result
    }.getOrDefault(emptyList())

    /**
     * Kararlı sürüm varsa en yüksek kararlı sürümü seçer (ön sürümler kararlı kanala
     * sunulmaz). Hiç kararlı sürüm yoksa (ör. ilk deneme sürümü) en yüksek ön sürümü seçer.
     */
    internal fun selectUpdate(releases: List<UpdateInfo>): UpdateInfo? {
        if (releases.isEmpty()) return null
        val comparator = Comparator<UpdateInfo> { a, b -> compareVersions(a.version, b.version) }
        val stable = releases.filter { !it.isPrerelease }
        return if (stable.isNotEmpty()) stable.maxWithOrNull(comparator)
        else releases.filter { it.isPrerelease }.maxWithOrNull(comparator)
    }

    fun currentVersion(ctx: Context): String =
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "0"

    /**
     * İlk URL ve her yönlendirme adımı [isAllowedUrl] ile doğrulanır; yönlendirmeler
     * elle izlenir (en fazla 4 adım) ve tüm başlıklar `responseCode` okunmadan önce eklenir.
     */
    internal fun open(
        url: String,
        timeout: Int,
        headers: Map<String, String> = emptyMap(),
        isAllowedUrl: (URL) -> Boolean = ::isAllowedRedirectUrl,
        onConnectionCreated: (HttpURLConnection) -> Unit = {},
    ): HttpURLConnection {
        var current = URL(url)
        if (!isAllowedUrl(current)) throw IOException("Untrusted URL host")
        repeat(MAX_REDIRECTS + 1) { attempt ->
            val conn = (current.openConnection() as HttpURLConnection).apply {
                connectTimeout = timeout
                readTimeout = timeout
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", USER_AGENT)
                // Tüm başlıklar bağlantı açılmadan (responseCode okunmadan) önce uygulanır.
                headers.forEach { (name, value) -> setRequestProperty(name, value) }
            }
            onConnectionCreated(conn)
            val code = try {
                conn.responseCode
            } catch (e: Throwable) {
                conn.disconnect()
                throw e
            }
            if (code in 300..399 && code != 304) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (attempt == MAX_REDIRECTS) throw IOException("Too many redirects")
                if (location.isNullOrBlank()) throw IOException("Redirect without location")
                val next = URL(current, location)
                if (!isAllowedUrl(next)) throw IOException("Untrusted redirect host")
                current = next
            } else {
                return conn
            }
        }
        throw IOException("Too many redirects")
    }

    suspend fun fetchLatest(): UpdateInfo? = fetchLatest(RELEASES_URL)

    internal suspend fun fetchLatest(
        url: String,
        isAllowedUrl: (URL) -> Boolean = ::isAllowedRedirectUrl,
    ): UpdateInfo? = withContext(Dispatchers.IO) {
        val cancelScope = HttpCancellation.CancelScope(currentCoroutineContext()[Job])
        runCatching {
            try {
                val conn = open(url, 8000, API_HEADERS, isAllowedUrl) { created ->
                    cancelScope.attach(created)
                }
                currentCoroutineContext().ensureActive()
                if (conn.responseCode != 200) {
                    null
                } else {
                    parseReleases(HttpCancellation.readBodyText(conn))
                }
            } finally {
                cancelScope.disposeAndDisconnect()
            }
        }.onFailure { if (it is CancellationException) throw it }
            .getOrNull()
            ?.let(::selectUpdate)
    }

    private suspend fun fetchTextBlocking(
        url: String,
        timeoutMs: Int = 8000,
        isAllowedUrl: (URL) -> Boolean = ::isAllowedRedirectUrl,
    ): String {
        val cancelScope = HttpCancellation.CancelScope(currentCoroutineContext()[Job])
        try {
            val conn = open(url, timeoutMs, emptyMap(), isAllowedUrl) { created ->
                cancelScope.attach(created)
            }
            currentCoroutineContext().ensureActive()
            val code = conn.responseCode
            if (code != 200) throw HttpStatusException(code)
            return HttpCancellation.readBodyText(conn)
        } finally {
            cancelScope.disposeAndDisconnect()
        }
    }

    /** APK'lar ve geçici dosyalar `cacheDir/updates/` altında tutulur; yedeklemeye dahil edilmez. */
    internal fun updatesDir(ctx: Context): File = File(ctx.cacheDir, UPDATE_DIR_NAME)

    /** `cacheDir/updates/` içindeki eski APK/geçici dosyaları temizler; silinen dosya sayısını döner. */
    internal fun cleanupStaleUpdates(
        dir: File,
        now: Long = System.currentTimeMillis(),
        maxAgeMs: Long = STALE_UPDATE_MS
    ): Int {
        if (!dir.isDirectory) return 0
        var deleted = 0
        dir.listFiles()?.forEach { file ->
            if (file.isFile && now - file.lastModified() > maxAgeMs && file.delete()) {
                deleted++
            }
        }
        return deleted
    }

    private fun isCompatibleUpdate(ctx: Context, apk: File): Boolean {
        return runCatching {
            val pm = ctx.packageManager
            val flags = PackageManager.GET_SIGNING_CERTIFICATES
            val archive = pm.getPackageArchiveInfo(apk.path, flags) ?: return false
            val installed = pm.getPackageInfo(ctx.packageName, flags)
            if (archive.packageName != ctx.packageName ||
                PackageInfoCompat.getLongVersionCode(archive) <= PackageInfoCompat.getLongVersionCode(installed)
            ) return false
            signingCertificatesMatch(
                archive.signingInfo?.apkContentsSigners?.map { it.toCharsString() }?.toSet(),
                installed.signingInfo?.apkContentsSigners?.map { it.toCharsString() }?.toSet()
            )
        }.getOrDefault(false)
    }

    internal fun signingCertificatesMatch(archive: Set<String>?, own: Set<String>?): Boolean =
        !archive.isNullOrEmpty() && !own.isNullOrEmpty() && archive == own

    /**
     * APK'yı `cacheDir/updates/` altına indirir ve doğrular. Ağ işlemleri ve `.sha256`
     * getirimi `Dispatchers.IO` içinde yapılır; [onProgress] indirme iş parçacığından
     * (indirilen bayt, toplam bayt; toplam bilinmiyorsa <= 0) çağrılır.
     */
    suspend fun download(
        ctx: Context,
        info: UpdateInfo,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit
    ): DownloadResult {
        if (!isTrustedUrl(info.downloadUrl) || info.sizeBytes > MAX_APK_BYTES) return DownloadResult.Failed
        if (info.sha256Url != null && !isTrustedUrl(info.sha256Url)) return DownloadResult.HashMismatch
        return downloadToDir(
            info = info,
            dir = updatesDir(ctx),
            onProgress = onProgress,
            verifyApk = { isCompatibleUpdate(ctx, it) },
            urlValidator = { isTrustedUrl(it) },
            redirectValidator = { isAllowedRedirectUrl(it) }
        )
    }

    /**
     * Ağ çağrılarını içeren indirme çekirdeği; tüm ağ işlemleri `Dispatchers.IO` üzerinde
     * yürür. Birim testlerinde yerel `HttpServer` ile kullanılabilmesi için url doğrulayıcıları
     * parametredir.
     */
    internal suspend fun downloadToDir(
        info: UpdateInfo,
        dir: File,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit,
        verifyApk: (File) -> Boolean,
        urlValidator: (String) -> Boolean,
        redirectValidator: (URL) -> Boolean,
        maxApkBytes: Long = MAX_APK_BYTES
    ): DownloadResult = withContext(Dispatchers.IO) {
        if (!urlValidator(info.downloadUrl) || info.sizeBytes > maxApkBytes) return@withContext DownloadResult.Failed
        val expectedSha: String? = if (info.sha256Url != null) {
            val shaUrl = info.sha256Url.takeIf(urlValidator) ?: return@withContext DownloadResult.HashMismatch
            val shaText = try {
                fetchTextBlocking(shaUrl, 8000, redirectValidator)
            } catch (e: CancellationException) {
                throw e
            } catch (_: IOException) {
                return@withContext DownloadResult.NetworkError
            } catch (_: Exception) {
                return@withContext DownloadResult.NetworkError
            }
            parseSha256(shaText) ?: return@withContext DownloadResult.HashMismatch
        } else {
            null
        }
        var destination: File? = null
        var keepFile = false
        val cancelScope = HttpCancellation.CancelScope(currentCoroutineContext()[Job])
        try {
            if (!dir.exists() && !dir.mkdirs()) return@withContext DownloadResult.Failed
            cleanupStaleUpdates(dir, System.currentTimeMillis())
            val conn = open(info.downloadUrl, 30_000, emptyMap(), redirectValidator) { created ->
                cancelScope.attach(created)
            }
            currentCoroutineContext().ensureActive()
            if (conn.responseCode != 200) return@withContext DownloadResult.NetworkError
            val total = conn.contentLengthLong
            if (total > maxApkBytes) return@withContext DownloadResult.Failed
            val temp = File.createTempFile("rasit-", ".apk", dir)
            destination = temp
            var done = 0L
            var lastReport = 0L
            temp.outputStream().use { output ->
                HttpCancellation.readBody(
                    connection = conn,
                    bufferSize = 32 * 1024,
                    maxBytes = maxApkBytes
                ) { buf, n ->
                    done += n
                    output.write(buf, 0, n)
                    val now = System.currentTimeMillis()
                    if (now - lastReport >= 150) {
                        lastReport = now
                        onProgress(done, total)
                    }
                }
            }
            if (done <= 0 || (total > 0 && done != total)) return@withContext DownloadResult.NetworkError
            onProgress(done, total)
            when {
                expectedSha != null && sha256Of(temp) != expectedSha -> DownloadResult.HashMismatch
                !verifyApk(temp) -> DownloadResult.IncompatibleApk
                else -> {
                    keepFile = true
                    DownloadResult.Ok(temp)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: HttpCancellation.HttpBodyTooLargeException) {
            DownloadResult.Failed
        } catch (_: IOException) {
            currentCoroutineContext().ensureActive()
            DownloadResult.NetworkError
        } catch (_: Exception) {
            DownloadResult.Failed
        } finally {
            cancelScope.disposeAndDisconnect()
            if (!keepFile) runCatching { destination?.delete() }
        }
    }

    /** Sistemin paket yükleyicisini FileProvider URI'siyle açar. */
    fun install(ctx: Context, apk: File) {
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", apk)
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
