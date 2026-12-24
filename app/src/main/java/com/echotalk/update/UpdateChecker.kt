package com.echotalk.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.util.Log
import androidx.core.content.FileProvider
import com.echotalk.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.TimeUnit

/**
 * Self-update through GitHub Releases.
 *
 * EchoTalk is distributed as an APK attached to GitHub Releases. "Checking
 * for an update" means listing the repo's releases, picking the highest
 * version that ships an `.apk` asset and is newer than the running
 * [BuildConfig.VERSION_NAME], downloading that APK, and handing it to the
 * system package installer.
 *
 * Android does not allow regular apps to silently install an update: the
 * user must allow "install unknown apps" for this app (once) and confirm
 * the system install dialog. Everything around those two steps — finding
 * the release, downloading, resuming after the permission screen — is
 * automated here.
 *
 * Design notes:
 *  - We query the `/releases` list endpoint rather than `/releases/latest`
 *    because the latter excludes prereleases.
 *  - Downloaded APKs are staged under `filesDir/updates/` (not cacheDir) so
 *    the OS cannot evict them while the user is in system settings granting
 *    the install permission.
 */
object UpdateChecker {

    private const val TAG = "UpdateChecker"

    /** GitHub repository hosting the releases. */
    const val OWNER = "liuzhihaotina"
    const val REPO = "EchoTalk"
    const val RELEASES_URL = "https://github.com/$OWNER/$REPO/releases"

    /** Subdirectory of filesDir where downloaded APKs are staged. */
    private const val UPDATES_DIR = "updates"
    private const val FALLBACK_APK_NAME = "echotalk-update.apk"

    /** Minimum interval between automatic checks. */
    const val AUTO_CHECK_INTERVAL_MS = 24L * 60L * 60L * 1000L

    private const val PREFS = "update_prefs"
    private const val KEY_LAST_CHECK_AT = "last_check_at"

    sealed class CheckResult {
        data class UpdateAvailable(
            val tagName: String,
            val versionName: String,
            val releaseName: String,
            val changelog: String,
            val apkUrl: String,
            val apkSizeBytes: Long,
        ) : CheckResult()

        data object UpToDate : CheckResult()

        /** No non-draft release published yet (or the repo 404'd). */
        data object NoReleaseAvailable : CheckResult()

        /** A newer release exists but no .apk asset is attached to it. */
        data class NoApkAsset(val tagName: String) : CheckResult()

        /** GitHub returned 403 / 451 — rate limit or geo block. */
        data object Forbidden : CheckResult()

        /** DNS / connect / read failure — GitHub is unreachable. */
        data object NetworkUnreachable : CheckResult()

        data class Error(val message: String) : CheckResult()
    }

    sealed class DownloadResult {
        data class Success(val file: File) : DownloadResult()
        data class Error(val message: String) : DownloadResult()
    }

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    /**
     * Download client pinned to HTTP/1.1. On some networks (notably mainland
     * China without a proxy) the HTTP/2 setup to github.com / release-assets
     * hosts gets cut mid-handshake, surfacing as
     * "Required SETTINGS preface not received". HTTP/1.1 is unaffected.
     */
    private val downloadClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .protocols(listOf(Protocol.HTTP_1_1))
        .retryOnConnectionFailure(true)
        .build()

    // ------------------------------------------------------------------ check

    private data class ReleaseInfo(
        val tagName: String,
        val versionName: String,
        val releaseName: String,
        val changelog: String,
        val apkUrl: String?,
        val apkSize: Long,
    )

    /**
     * Lists releases on GitHub and decides whether a newer build is available.
     * Safe to call from any coroutine scope; network work runs on IO.
     */
    suspend fun check(): CheckResult = withContext(Dispatchers.IO) {
        val url = "https://api.github.com/repos/$OWNER/$REPO/releases?per_page=30"
        Log.i(TAG, "GET $url (local=${BuildConfig.VERSION_NAME})")
        try {
            val request = Request.Builder()
                .url(url)
                .header("Accept", "application/vnd.github+json")
                .header("X-GitHub-Api-Version", "2022-11-28")
                .build()
            client.newCall(request).execute().use { response ->
                when {
                    response.code == 404 -> return@withContext CheckResult.NoReleaseAvailable
                    response.code == 403 || response.code == 451 -> {
                        Log.w(TAG, "GitHub API ${response.code} — rate limit or geo block")
                        return@withContext CheckResult.Forbidden
                    }
                    !response.isSuccessful -> {
                        return@withContext CheckResult.Error("GitHub API HTTP ${response.code}")
                    }
                }
                val body = response.body?.string().orEmpty()
                val arr = runCatching { JSONArray(body) }.getOrNull()
                    ?: return@withContext CheckResult.Error("Unexpected response from GitHub")
                if (arr.length() == 0) return@withContext CheckResult.NoReleaseAvailable

                val releases = ArrayList<ReleaseInfo>()
                for (i in 0 until arr.length()) {
                    val o: JSONObject = arr.optJSONObject(i) ?: continue
                    if (o.optBoolean("draft", false)) continue
                    val tag = o.optString("tag_name")
                    if (tag.isEmpty()) continue
                    val (apkUrl, apkSize) = firstApkAsset(o.optJSONArray("assets"))
                    releases += ReleaseInfo(
                        tagName = tag,
                        versionName = normalizeTag(tag),
                        releaseName = o.optString("name").ifEmpty { tag },
                        changelog = o.optString("body", ""),
                        apkUrl = apkUrl,
                        apkSize = apkSize,
                    )
                }
                if (releases.isEmpty()) return@withContext CheckResult.NoReleaseAvailable

                val localVersion = normalizeTag(BuildConfig.VERSION_NAME)
                val comparator = Comparator<ReleaseInfo> { a, b ->
                    compareVersions(a.versionName, b.versionName)
                }

                // Highest release that actually ships an APK and is newer.
                val newer = releases
                    .filter { it.apkUrl != null && compareVersions(it.versionName, localVersion) > 0 }
                    .maxWithOrNull(comparator)

                if (newer != null) {
                    Log.i(TAG, "update available: $localVersion -> ${newer.versionName}")
                    return@withContext CheckResult.UpdateAvailable(
                        tagName = newer.tagName,
                        versionName = newer.versionName,
                        releaseName = newer.releaseName,
                        changelog = newer.changelog,
                        apkUrl = newer.apkUrl!!,
                        apkSizeBytes = newer.apkSize,
                    )
                }

                val highest = releases.maxWithOrNull(comparator)
                if (highest != null && highest.apkUrl == null &&
                    compareVersions(highest.versionName, localVersion) > 0
                ) {
                    return@withContext CheckResult.NoApkAsset(highest.tagName)
                }

                Log.i(TAG, "up to date: local=$localVersion highest=${highest?.versionName}")
                CheckResult.UpToDate
            }
        } catch (e: UnknownHostException) {
            Log.e(TAG, "check failed: ${e.message}")
            CheckResult.NetworkUnreachable
        } catch (e: ConnectException) {
            Log.e(TAG, "check failed: ${e.message}")
            CheckResult.NetworkUnreachable
        } catch (e: SocketTimeoutException) {
            Log.e(TAG, "check failed: ${e.message}")
            CheckResult.NetworkUnreachable
        } catch (e: IOException) {
            Log.e(TAG, "check failed: ${e.javaClass.simpleName}: ${e.message}")
            CheckResult.NetworkUnreachable
        } catch (e: Exception) {
            Log.e(TAG, "check failed: ${e.javaClass.simpleName}: ${e.message}")
            CheckResult.Error(e.message ?: e.javaClass.simpleName)
        }
    }

    /** Returns (downloadUrl, sizeBytes) for the first .apk asset, or (null, 0). */
    private fun firstApkAsset(assets: JSONArray?): Pair<String?, Long> {
        if (assets == null) return null to 0L
        for (i in 0 until assets.length()) {
            val a = assets.optJSONObject(i) ?: continue
            if (a.optString("name").lowercase().endsWith(".apk")) {
                val u = a.optString("browser_download_url").ifEmpty { null }
                if (u != null) return u to a.optLong("size", 0)
            }
        }
        return null to 0L
    }

    /** Strips a leading `v` and any `-preview` / `-rc1` suffix. */
    private fun normalizeTag(tag: String): String {
        val trimmed = tag.trim().removePrefix("v").removePrefix("V")
        val dash = trimmed.indexOf('-')
        return if (dash > 0) trimmed.substring(0, dash) else trimmed
    }

    /** Numeric-aware comparator: 1.0.10 > 1.0.9. Missing trailing parts count as 0. */
    private fun compareVersions(a: String, b: String): Int {
        val ap = a.split('.', '-')
        val bp = b.split('.', '-')
        val n = maxOf(ap.size, bp.size)
        for (i in 0 until n) {
            val x = ap.getOrNull(i) ?: ""
            val y = bp.getOrNull(i) ?: ""
            val xi = x.toIntOrNull()
            val yi = y.toIntOrNull()
            val c = when {
                xi != null && yi != null -> xi.compareTo(yi)
                xi != null && y.isEmpty() -> xi.compareTo(0)
                yi != null && x.isEmpty() -> 0.compareTo(yi)
                else -> x.compareTo(y)
            }
            if (c != 0) return c
        }
        return 0
    }

    // ----------------------------------------------------------------- download

    /**
     * Streams the APK at [url] into `filesDir/updates/`, reporting progress
     * (0..1) through [onProgress] roughly every percent. The staged file is
     * recorded in [PendingUpdateStore] so the install can resume later.
     */
    suspend fun download(
        context: Context,
        url: String,
        versionName: String? = null,
        onProgress: (Float) -> Unit = {},
    ): DownloadResult = withContext(Dispatchers.IO) {
        val dir = File(context.applicationContext.filesDir, UPDATES_DIR).apply { mkdirs() }
        val safeVersion = versionName
            ?.replace(Regex("[^A-Za-z0-9._-]"), "_")
            ?.takeIf { it.isNotEmpty() }
        val outFile = File(dir, safeVersion?.let { "echotalk-$it.apk" } ?: FALLBACK_APK_NAME)

        var lastError: String? = null
        repeat(3) { attempt ->
            try {
                if (outFile.exists()) outFile.delete()
                val request = Request.Builder().url(url).build()
                downloadClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        // An HTTP status (404, 403, ...) won't fix itself on retry.
                        return@withContext DownloadResult.Error("HTTP ${response.code}")
                    }
                    val body = response.body ?: return@withContext DownloadResult.Error("Empty response")
                    val total = body.contentLength()
                    var totalRead = 0L
                    var lastPct = -1
                    body.byteStream().use { input ->
                        outFile.outputStream().use { output ->
                            val buf = ByteArray(64 * 1024)
                            while (true) {
                                val n = input.read(buf)
                                if (n <= 0) break
                                output.write(buf, 0, n)
                                totalRead += n
                                if (total > 0) {
                                    val pct = ((totalRead * 100) / total).toInt()
                                    if (pct != lastPct) {
                                        lastPct = pct
                                        onProgress(pct / 100f)
                                    }
                                }
                            }
                        }
                    }
                    if (total > 0 && totalRead < total) {
                        throw IOException("Download incomplete ($totalRead/$total bytes)")
                    }
                }
                Log.i(TAG, "downloaded ${outFile.length()} bytes to ${outFile.absolutePath}")

                val sha = runCatching { PendingUpdateStore.sha256(outFile) }.getOrNull()
                if (versionName != null) {
                    PendingUpdateStore.save(
                        context,
                        PendingUpdateStore.PendingUpdate(
                            targetVersionName = versionName,
                            apkPath = outFile.absolutePath,
                            apkSize = outFile.length(),
                            sha256 = sha,
                            downloadedAtMs = System.currentTimeMillis(),
                        ),
                    )
                }
                return@withContext DownloadResult.Success(outFile)
            } catch (e: IOException) {
                // Connection reset / SETTINGS preface dropped / timeout: retry.
                lastError = e.message ?: e.javaClass.simpleName
                Log.w(TAG, "download attempt ${attempt + 1} failed: $lastError")
                if (attempt < 2) {
                    Thread.sleep(1000L * (attempt + 1))
                    onProgress(0f)
                }
            } catch (e: Exception) {
                Log.e(TAG, "download failed: ${e.javaClass.simpleName}: ${e.message}")
                return@withContext DownloadResult.Error(e.message ?: e.javaClass.simpleName)
            }
        }
        DownloadResult.Error(lastError ?: "Download failed")
    }

    // ------------------------------------------------------------------ install

    /** True when the OS lets this app launch the package installer. */
    fun canInstall(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
            context.packageManager.canRequestPackageInstalls()

    /** Opens the system "install unknown apps" page for this package. */
    fun openInstallPermissionSettings(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val intent = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES).apply {
            data = Uri.parse("package:${context.packageName}")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
    }

    /**
     * Hands [apk] to the system package installer through FileProvider.
     * Caller must ensure [canInstall] first. Returns false when no installer
     * activity could be launched.
     */
    fun installApk(context: Context, apk: File): Boolean = try {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(intent)
        Log.i(TAG, "installer launched for ${apk.absolutePath}")
        // Once the installer is in flight drop the pending record to avoid
        // firing the intent twice on the next resume; if the user cancels,
        // the next check re-discovers the update.
        PendingUpdateStore.clear(context)
        true
    } catch (e: Exception) {
        Log.e(TAG, "installApk failed: ${e.javaClass.simpleName}: ${e.message}")
        false
    }

    /**
     * Returns the staged APK from a previous download if it is still intact
     * and still newer than the running build. Returns null otherwise (and
     * clears the stale record).
     */
    fun resumablePendingFile(context: Context): File? {
        val pending = PendingUpdateStore.load(context) ?: return null
        if (compareVersions(pending.targetVersionName, normalizeTag(BuildConfig.VERSION_NAME)) <= 0) {
            PendingUpdateStore.clear(context)
            return null
        }
        val file = PendingUpdateStore.verify(pending)
        if (file == null) {
            PendingUpdateStore.clear(context)
            return null
        }
        return file
    }

    // --------------------------------------------------- auto-check bookkeeping

    /** Timestamp (ms) of the last completed auto-update check. */
    fun lastCheckAt(context: Context): Long =
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getLong(KEY_LAST_CHECK_AT, 0L)

    fun markChecked(context: Context) {
        context.applicationContext
            .getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putLong(KEY_LAST_CHECK_AT, System.currentTimeMillis()).apply()
    }
}
