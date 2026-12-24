package com.echotalk.update

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * Persists a downloaded-but-not-yet-installed APK across Activity recreation
 * or process death.
 *
 * The install flow needs the user to visit system settings and grant
 * "install unknown apps" for this app. While the user is there the Activity
 * may be destroyed and rebuilt. If the downloaded file reference only lived
 * in composition state it would be lost and the app would ask the user to
 * download again — so we keep a small JSON record and the APK under
 * `filesDir/updates/`, and re-verify it when the user comes back.
 *
 * Records older than 24h are discarded so a stale APK can't be installed
 * long after the release it belonged to.
 */
object PendingUpdateStore {

    private const val TAG = "PendingUpdateStore"
    private const val PREFS = "pending_update"
    private const val KEY = "pending"
    private const val MAX_AGE_MS = 24L * 60L * 60L * 1000L

    data class PendingUpdate(
        val targetVersionName: String,
        val apkPath: String,
        val apkSize: Long,
        val sha256: String?,
        val downloadedAtMs: Long,
    )

    private fun prefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun save(context: Context, pending: PendingUpdate) {
        val json = JSONObject().apply {
            put("targetVersionName", pending.targetVersionName)
            put("apkPath", pending.apkPath)
            put("apkSize", pending.apkSize)
            if (pending.sha256 != null) put("sha256", pending.sha256) else put("sha256", JSONObject.NULL)
            put("downloadedAtMs", pending.downloadedAtMs)
        }
        prefs(context).edit().putString(KEY, json.toString()).apply()
        Log.i(TAG, "saved pending update version=${pending.targetVersionName} size=${pending.apkSize}")
    }

    fun load(context: Context): PendingUpdate? {
        val p = prefs(context)
        val raw = p.getString(KEY, null) ?: return null
        val obj = runCatching { JSONObject(raw) }.getOrNull()
        if (obj == null) {
            Log.w(TAG, "stored pending update is malformed; clearing")
            p.edit().remove(KEY).apply()
            return null
        }
        val pending = PendingUpdate(
            targetVersionName = obj.optString("targetVersionName"),
            apkPath = obj.optString("apkPath"),
            apkSize = obj.optLong("apkSize"),
            sha256 = obj.optString("sha256", "").takeIf { it.isNotEmpty() && it != "null" },
            downloadedAtMs = obj.optLong("downloadedAtMs"),
        )
        if (System.currentTimeMillis() - pending.downloadedAtMs > MAX_AGE_MS) {
            Log.i(TAG, "pending update expired; clearing")
            clear(context)
            return null
        }
        return pending
    }

    fun clear(context: Context) {
        prefs(context).edit().remove(KEY).apply()
    }

    /**
     * Checks the staged APK still matches what was recorded (exists, size,
     * and sha256 when available). Returns the file when valid, null when the
     * caller should re-download.
     */
    fun verify(pending: PendingUpdate): File? {
        val f = File(pending.apkPath)
        if (!f.exists()) {
            Log.w(TAG, "verify: file missing ${pending.apkPath}")
            return null
        }
        if (f.length() != pending.apkSize) {
            Log.w(TAG, "verify: size mismatch expected=${pending.apkSize} actual=${f.length()}")
            return null
        }
        if (pending.sha256 != null) {
            val actual = runCatching { sha256(f) }.getOrNull()
            if (actual == null || !actual.equals(pending.sha256, ignoreCase = true)) {
                Log.w(TAG, "verify: sha256 mismatch")
                return null
            }
        }
        return f
    }

    fun sha256(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }
}
