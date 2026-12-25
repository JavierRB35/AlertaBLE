package com.julian.panicbutton.update

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.julian.panicbutton.MainActivity
import com.julian.panicbutton.alert.AlertStore
import com.julian.panicbutton.data.RuntimeStorage
import com.julian.panicbutton.data.SettingsStore
import org.json.JSONObject
import java.net.URL
import javax.net.ssl.HttpsURLConnection

/**
 * v1.4.0: reads the public latest.json and remembers an available update.
 *
 * Never runs while an alert is OPEN, never blocks the caller (own thread), and any network or
 * format problem is just logged: the core alert never depends on this.
 */
object UpdateChecker {
    const val CHANNEL = "updates_v1"
    private const val NOTIFICATION_ID = 4101
    const val EXTRA_SHOW_UPDATE = "com.julian.panicbutton.SHOW_UPDATE"

    @Volatile private var running = false

    private fun prefs(context: Context) = RuntimeStorage.preferences(context, "updates_v1")

    fun installedCode(context: Context): Long = runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode else @Suppress("DEPRECATION") info.versionCode.toLong()
    }.getOrDefault(Long.MAX_VALUE)

    fun installedName(context: Context): String = runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "?"
    }.getOrDefault("?")

    fun alertOpen(context: Context): Boolean =
        runCatching { AlertStore(context).load()?.status in setOf("COUNTDOWN", "OPEN", "UNRESOLVED") }.getOrDefault(true)

    /** The stored update, only if it is still newer than what is installed. */
    fun available(context: Context): UpdateInfo? {
        val p = prefs(context)
        val code = p.getInt("code", 0)
        if (!UpdatePolicy.isNewer(code, installedCode(context))) return null
        val name = p.getString("name", "") ?: ""
        val info = UpdateInfo(name, code, p.getString("url", "") ?: "", p.getString("sha", "") ?: "",
            p.getLong("size", 0L), p.getString("notes", "") ?: "")
        return if (UpdatePolicy.rejectReason(UpdatePolicy.PACKAGE, info.versionName, info.versionCode,
                info.apkUrl, info.sha256, info.size) == null) info else null
    }

    fun lastCheckWall(context: Context): Long = prefs(context).getLong("last_check", 0L)
    fun lastError(context: Context): String = prefs(context).getString("last_error", "") ?: ""

    /**
     * Checks in the background if [intervalMs] has elapsed (or always when [force]).
     * [done] runs on the checker thread with the update found (or null).
     */
    fun checkIfDue(context: Context, intervalMs: Long, force: Boolean = false, notify: Boolean = true,
                   done: ((UpdateInfo?) -> Unit)? = null) {
        val app = context.applicationContext
        val now = System.currentTimeMillis()
        if (!force && !UpdatePolicy.due(lastCheckWall(app), now, intervalMs)) { done?.invoke(available(app)); return }
        if (alertOpen(app) || running) { done?.invoke(available(app)); return }
        running = true
        Thread({
            var found: UpdateInfo? = null
            try {
                found = fetchAndStore(app)
                if (found != null && notify && !AutoUpdate.handles(app, found.versionCode)) notifyOnce(app, found)
            } finally {
                running = false
                done?.invoke(found ?: available(app))
            }
        }, "alertable-update-check").start()
    }

    private fun fetchAndStore(context: Context): UpdateInfo? {
        val p = prefs(context)
        return try {
            val json = JSONObject(download(UpdatePolicy.MANIFEST_URL))
            val name = json.optString("versionName")
            val code = json.optInt("versionCode", 0)
            val url = json.optString("apkUrl")
            val sha = json.optString("apkSha256").lowercase()
            val size = json.optLong("apkSize", 0L)
            val reason = UpdatePolicy.rejectReason(json.optString("packageName"), name, code, url, sha, size)
            check(json.optInt("schemaVersion", 0) == 1) { "formato desconocido" }
            check(reason == null) { reason ?: "" }
            p.edit().putLong("last_check", System.currentTimeMillis()).putString("last_error", "")
                .putString("name", name).putInt("code", code).putString("url", url).putString("sha", sha)
                .putLong("size", size).putString("notes", UpdatePolicy.cleanNotes(json.optString("notes"))).apply()
            available(context)
        } catch (e: Exception) {
            val msg = e.message?.take(80) ?: e.javaClass.simpleName
            p.edit().putLong("last_check", System.currentTimeMillis()).putString("last_error", msg).apply()
            SettingsStore(context).log("No se pudo comprobar si hay actualizaciones ($msg)")
            null
        }
    }

    private fun download(url: String): String {
        val c = URL(url).openConnection() as HttpsURLConnection
        try {
            c.connectTimeout = 15_000; c.readTimeout = 15_000; c.instanceFollowRedirects = false
            c.setRequestProperty("Accept", "application/json")
            check(c.responseCode == 200) { "HTTP ${c.responseCode}" }
            val bytes = c.inputStream.use { input ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(4096)
                while (true) {
                    val n = input.read(buf); if (n < 0) break
                    out.write(buf, 0, n)
                    check(out.size() <= UpdatePolicy.MAX_MANIFEST_BYTES) { "manifiesto demasiado grande" }
                }
                out.toByteArray()
            }
            return String(bytes, Charsets.UTF_8)
        } finally { c.disconnect() }
    }

    internal fun notifyOnce(context: Context, info: UpdateInfo) {
        val p = prefs(context)
        if (p.getInt("notified_code", 0) >= info.versionCode) return
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel(CHANNEL, "Actualizaciones", NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = "Nuevas versiones oficiales de AlertaBLE"
        })
        val open = PendingIntent.getActivity(context, NOTIFICATION_ID,
            Intent(context, MainActivity::class.java).putExtra(EXTRA_SHOW_UPDATE, true)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val text = if (info.notes.isNotEmpty()) info.notes else "Toca para ver los cambios e instalarla."
        runCatching {
            nm.notify(NOTIFICATION_ID, NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("AlertaBLE ${info.versionName} disponible")
                .setContentText(text).setStyle(NotificationCompat.BigTextStyle().bigText(text))
                .setContentIntent(open).setAutoCancel(true).build())
            p.edit().putInt("notified_code", info.versionCode).apply()
        }
    }

    fun clearNotification(context: Context) {
        runCatching { context.getSystemService(NotificationManager::class.java)?.cancel(NOTIFICATION_ID) }
    }
}
