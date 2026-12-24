package io.github.yyusufak.yurtnet.update

import io.github.yyusufak.yurtnet.core.Release
import io.github.yyusufak.yurtnet.core.ReleaseParser
import io.github.yyusufak.yurtnet.core.isNewer
import io.github.yyusufak.yurtnet.net.await
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

sealed interface CheckResult {
    /** The repository or its first release does not exist yet (HTTP 404): nothing to do, ask again later. */
    data object NoRelease : CheckResult
    data object UpToDate : CheckResult
    data class Available(val release: Release) : CheckResult

    /** A newer release exists but is incomplete or unreadable (no APK, no digest, bad tag). Not retried soon. */
    data object Invalid : CheckResult

    /** Network or server trouble; worth retrying with backoff. */
    data class Failed(val cause: IOException) : CheckResult
}

sealed interface DownloadResult {
    data class Ready(val file: File) : DownloadResult
    data object Mismatch : DownloadResult
    data object TooLarge : DownloadResult
}

/** What the update flow is built on; the real implementation is [UpdateChecker], tests use a fake. */
interface UpdateSource {
    suspend fun check(localVersion: String): CheckResult

    /** Throws [IOException] on network failure. */
    suspend fun download(release: Release, dest: File): DownloadResult
}

/**
 * Asks GitHub Releases for the newest release of [REPO] and downloads its APK.
 *
 * Network policy: only [ALLOWED_HOSTS] over HTTPS, checked on every hop (redirects are followed by hand, at most
 * [MAX_HOPS], and a hop to any other host is an [IOException] before a socket is opened). Requests carry only
 * the fixed [USER_AGENT]: no cookies, no account, no device or personal data. Responses of the JSON endpoints
 * are capped at [MAX_TEXT_BYTES]; the APK at [maxApkBytes] ([MAX_APK_BYTES]).
 *
 * [ALLOWED_HOSTS] was checked against GitHub on 2026-12-13: `https://github.com/<repo>/releases/download/...`
 * answers 302 with `Location: https://release-assets.githubusercontent.com/...` (the older
 * `objects.githubusercontent.com` is no longer used for release assets), so exactly that host is allowed.
 * Should GitHub change it, the download fails and is retried; an app update then has to be installed by hand.
 *
 * The APK is only handed out ([DownloadResult.Ready]) when its SHA-256 equals the digest of the release's
 * `SHA256SUMS` asset; otherwise the file is deleted. Note what that protects against: `SHA256SUMS` comes from the
 * same release as the APK, so it guards against a corrupt or truncated download, not against a tampered release.
 * The trust anchor is Android's own signature check at install time (an update must be signed with the key of the
 * installed app): the release signing key must stay stable, and a build signed with another key (such as a debug
 * build) can never be updated this way.
 */
class UpdateChecker(
    http: OkHttpClient,
    private val apiBase: String = API_BASE,
    private val allowedHosts: Set<String> = ALLOWED_HOSTS,
    private val httpsOnly: Boolean = true,
    private val maxApkBytes: Long = MAX_APK_BYTES,
    /**
     * Where the latest release's files are reachable without the GitHub API, which allows 60 requests an hour per IP
     * address (a whole dorm shares one). Null: ask the API only.
     */
    private val webBase: String? = null,
) : UpdateSource {

    private val client: OkHttpClient = http.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .callTimeout(10, TimeUnit.MINUTES)
        .build()

    override suspend fun check(localVersion: String): CheckResult = withContext(Dispatchers.IO) {
        if (webBase != null) {
            checkWithoutApi(webBase, localVersion)?.let { return@withContext it }
        }
        try {
            val json = open("$apiBase/repos/$REPO/releases/latest".toHttpUrl(), JSON_ACCEPT).use { r ->
                when {
                    r.code == 404 -> return@withContext CheckResult.NoRelease
                    !r.isSuccessful -> throw IOException("HTTP ${r.code}")
                    else -> r.readText(MAX_TEXT_BYTES)
                }
            }
            val tag = ReleaseParser.tag(json) ?: return@withContext CheckResult.Invalid
            if (!isNewer(tag, runningVersion(localVersion))) return@withContext CheckResult.UpToDate
            val sumsUrl = ReleaseParser.sumsUrl(json) ?: return@withContext CheckResult.Invalid
            val sums = open(sumsUrl.toHttpUrl(), null).use { r ->
                when {
                    r.code == 404 -> return@withContext CheckResult.Invalid
                    !r.isSuccessful -> throw IOException("HTTP ${r.code}")
                    else -> r.readText(MAX_TEXT_BYTES)
                }
            }
            ReleaseParser.parse(json, sums)?.let { CheckResult.Available(it) } ?: CheckResult.Invalid
        } catch (e: IOException) {
            CheckResult.Failed(e)
        } catch (e: IllegalArgumentException) {
            CheckResult.Failed(IOException("Bad URL", e)) // an unparseable URL in the release JSON
        }
    }

    /**
     * The latest release's `SHA256SUMS` names its APK (`yurtnet-1.2.3.apk`), so that one small file gives the version
     * and the digest. Null when it cannot be read or understood: the caller then asks the API.
     */
    private suspend fun checkWithoutApi(base: String, localVersion: String): CheckResult? = try {
        open("$base/$REPO/releases/latest/download/${ReleaseParser.SUMS_ASSET}".toHttpUrl(), null).use { r ->
            if (!r.isSuccessful) return null
            val match = SUMS_LINE.find(r.readText(MAX_TEXT_BYTES)) ?: return null
            val (digest, version) = match.destructured
            if (!isNewer(version, runningVersion(localVersion))) return CheckResult.UpToDate
            val tag = "v$version"
            CheckResult.Available(Release(tag, "$base/$REPO/releases/download/$tag/${ReleaseParser.apkName(tag)}", digest.lowercase()))
        }
    } catch (e: IOException) {
        null
    }

    override suspend fun download(release: Release, dest: File): DownloadResult = withContext(Dispatchers.IO) {
        if (dest.isFile) {
            if (sha256(dest).equals(release.sha256, ignoreCase = true)) return@withContext DownloadResult.Ready(dest)
            dest.delete()
        }
        dest.parentFile?.mkdirs()
        // Unique per call, so two downloads can never write into the same file (see UpdateRunner's lock).
        val part = File.createTempFile("yurtnet-", ".part", dest.absoluteFile.parentFile)
        try {
            val url = try {
                release.apkUrl.toHttpUrl()
            } catch (e: IllegalArgumentException) {
                throw IOException("Bad URL", e)
            }
            open(url, "application/octet-stream").use { r ->
                if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                val body = r.body ?: throw IOException("Empty response")
                if (body.contentLength() > maxApkBytes) return@withContext DownloadResult.TooLarge
                val digest = MessageDigest.getInstance("SHA-256")
                var total = 0L
                body.source().use { source ->
                    part.outputStream().buffered().use { out ->
                        val buf = ByteArray(BUFFER)
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val n = source.read(buf)
                            if (n == -1) break
                            total += n
                            if (total > maxApkBytes) return@withContext DownloadResult.TooLarge
                            digest.update(buf, 0, n)
                            out.write(buf, 0, n)
                        }
                    }
                }
                if (!hex(digest.digest()).equals(release.sha256, ignoreCase = true)) return@withContext DownloadResult.Mismatch
            }
            if (!part.renameTo(dest)) throw IOException("Cannot move the download into place")
            DownloadResult.Ready(dest)
        } finally {
            part.delete() // gone after a rename; removes leftovers after a refusal or an error
        }
    }

    /** One GET with manual redirects; the caller closes the response. */
    private suspend fun open(first: HttpUrl, accept: String?): Response {
        var url = first
        repeat(MAX_HOPS + 1) {
            requireAllowed(url)
            val request = Request.Builder().url(url).header("User-Agent", USER_AGENT)
                .apply { if (accept != null) header("Accept", accept) }
                .build()
            val response = client.newCall(request).await()
            if (!response.isRedirect) return response
            val location = response.header("Location")
            response.close()
            url = location?.let { url.resolve(it) } ?: throw IOException("Bad redirect")
        }
        throw IOException("Too many redirects")
    }

    private fun requireAllowed(url: HttpUrl) {
        if (httpsOnly && !url.isHttps) throw IOException("Blocked scheme")
        if (url.host !in allowedHosts) throw IOException("Blocked host")
    }

    private fun Response.readText(limit: Long): String {
        val source = body?.source() ?: throw IOException("Empty response")
        source.request(limit + 1)
        if (source.buffer.size > limit) throw IOException("Response too large")
        return source.readUtf8()
    }

    companion object {
        const val REPO = "yYusufAk/yurtnet"
        const val API_BASE = "https://api.github.com"
        const val WEB_BASE = "https://github.com"
        private val SUMS_LINE = Regex("""(?m)^([0-9a-fA-F]{64})[ \t]+\*?yurtnet-(\d+(?:\.\d+){1,3})\.apk\s*$""")
        const val USER_AGENT = "YurtNet-Updater"
        const val MAX_APK_BYTES = 50L * 1024 * 1024
        val ALLOWED_HOSTS = setOf("api.github.com", "github.com", "release-assets.githubusercontent.com")

        private const val JSON_ACCEPT = "application/vnd.github+json"
        private const val MAX_TEXT_BYTES = 1024L * 1024
        private const val MAX_HOPS = 5
        private const val BUFFER = 64 * 1024

        /** The running build's version for comparison: a debug build's "-suffix" ("0.1.0-debug") is dropped. */
        fun runningVersion(versionName: String): String = versionName.substringBefore('-')

        fun sha256(file: File): String {
            val digest = MessageDigest.getInstance("SHA-256")
            file.inputStream().use { input ->
                val buf = ByteArray(BUFFER)
                while (true) {
                    val n = input.read(buf)
                    if (n == -1) break
                    digest.update(buf, 0, n)
                }
            }
            return hex(digest.digest())
        }

        private fun hex(bytes: ByteArray): String = bytes.joinToString("") { "%02x".format(it) }
    }
}

/** How one run of the update flow ended. */
enum class UpdateOutcome {
    UP_TO_DATE,

    /** A newer, verified APK was handed to the installer (or a notification asks the user to finish it). */
    INSTALLING,

    /** A newer release exists but cannot be trusted (bad digest, too large, incomplete): nothing was installed. */
    REJECTED,

    /** The repository or its first release does not exist (HTTP 404): nothing could be checked. The daily run does not retry. */
    NO_RELEASE,

    /** Offline, GitHub unreachable, GSB Wi-Fi without login ...: try again later. */
    NETWORK_ERROR,

    /** The user has not allowed this app to install packages yet; the verified APK waits in the cache. */
    PERMISSION_NEEDED,

    /** The installer refused; retrying right away will not help. */
    FAILED;

    companion object {
        fun parse(name: String?): UpdateOutcome = entries.firstOrNull { it.name == name } ?: FAILED
    }
}

/** Thrown by the installer when the APK must not be installed (wrong package, not newer ...). */
class UpdateRejectedException(message: String) : Exception(message)

/** Thrown by the installer when the user has not granted "install unknown apps" to this app. */
class InstallPermissionNeededException : Exception("Install permission missing")

/**
 * The whole flow without Android: ask, download into [dir], verify, hand to [install]. [localVersion] is the
 * running build's versionName. Nothing is installed unless the digest matched.
 *
 * Runs never overlap, whoever started them (the daily work or the Settings button): one process-wide lock covers
 * a whole run, and the stale files of earlier runs are cleaned up only after taking it.
 * An automatic run (`manual = false`) skips the release [failedTag] names (its install failed or was refused
 * before) until a newer release appears; a manual run ignores that memory.
 */
class UpdateRunner(
    private val source: UpdateSource,
    private val localVersion: String,
    private val dir: File,
    private val manual: Boolean = false,
    private val failedTag: () -> String? = { null },
    /** Called with the tag when the installer rejects the APK for good (wrong package, not newer, changed on disk). */
    private val rememberFailure: (tag: String) -> Unit = {},
    private val install: (apk: File, release: Release) -> Unit,
) {
    /** Called right before the APK download starts: a newer release was found. */
    var onDownloading: suspend () -> Unit = {}

    /** The newer release a check found, also one the automatic run then skips; null when the running version is the latest. */
    var onAvailable: (tag: String?) -> Unit = {}

    suspend fun run(): UpdateOutcome = lock.withLock {
        // Half downloads of a run that was killed; safe to remove here, nobody else is running.
        pruneOldFiles()
        val c = source.check(localVersion)
        if (c is CheckResult.Available) onAvailable(c.release.tag) else if (c == CheckResult.UpToDate) onAvailable(null)
        when (c) {
            CheckResult.NoRelease -> UpdateOutcome.NO_RELEASE
            CheckResult.UpToDate -> UpdateOutcome.UP_TO_DATE
            CheckResult.Invalid -> UpdateOutcome.REJECTED
            is CheckResult.Failed -> UpdateOutcome.NETWORK_ERROR
            is CheckResult.Available ->
                if (!manual && c.release.tag == failedTag()) UpdateOutcome.UP_TO_DATE else fetchAndInstall(c.release)
        }
    }

    /** Half downloads of a killed run and APKs of versions already installed (or older); nothing else is running. */
    private fun pruneOldFiles() {
        val running = UpdateChecker.runningVersion(localVersion)
        dir.listFiles()?.forEach { f ->
            val version = APK_NAME.matchEntire(f.name)?.groupValues?.get(1)
            if (f.name.endsWith(".part") || (version != null && !isNewer(version, running))) f.delete()
        }
    }

    private suspend fun fetchAndInstall(release: Release): UpdateOutcome {
        val dest = File(dir, "yurtnet-${release.tag.removePrefix("v")}.apk")
        dir.mkdirs()
        // Only the file about to be used survives: old versions and half downloads would just waste cache space.
        dir.listFiles()?.filter { it.name != dest.name }?.forEach { it.delete() }
        onDownloading()
        val file = try {
            when (val d = source.download(release, dest)) {
                is DownloadResult.Ready -> d.file
                DownloadResult.Mismatch, DownloadResult.TooLarge -> return UpdateOutcome.REJECTED
            }
        } catch (e: IOException) {
            return UpdateOutcome.NETWORK_ERROR
        }
        return try {
            install(file, release)
            UpdateOutcome.INSTALLING
        } catch (e: InstallPermissionNeededException) {
            UpdateOutcome.PERMISSION_NEEDED // the verified file stays for the next try
        } catch (e: UpdateRejectedException) {
            file.delete()
            rememberFailure(release.tag) // deterministic: the same APK would be rejected again tomorrow
            UpdateOutcome.REJECTED
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            file.delete()
            UpdateOutcome.FAILED
        }
    }

    private companion object {
        val lock = Mutex()
        val APK_NAME = Regex("""yurtnet-(\d+(?:\.\d+)*)\.apk""")
    }
}
