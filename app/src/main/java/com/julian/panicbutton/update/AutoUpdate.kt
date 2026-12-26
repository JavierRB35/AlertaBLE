package com.julian.panicbutton.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.media.AudioManager
import android.os.Build
import android.os.PowerManager
import androidx.annotation.RequiresApi
import com.julian.panicbutton.data.RuntimeStorage
import com.julian.panicbutton.data.SettingsStore
import com.julian.panicbutton.service.PanicService
import java.io.File

/**
 * v1.7.1: installs official updates without asking, on Android 12+ and only once the person has
 * allowed AlertaBLE to install apps.
 *
 * The APK goes through exactly the same checks as a manual update (UpdateInstaller). Installing
 * restarts the app for a few seconds, so it only happens with no alert, no call and the screen off;
 * RecoveryReceiver (MY_PACKAGE_REPLACED) then restores monitoring. If Android wants a confirmation,
 * or it keeps failing, that version is offered by hand as before.
 */
object AutoUpdate {
    private const val WAKE_LOCK_MS = 3 * 60_000L
    @Volatile private var running = false

    private fun prefs(context: Context) = RuntimeStorage.preferences(context, "updates_v1")

    /** True when [code] will be installed on its own, so nobody has to be told about it. */
    fun handles(context: Context, code: Int): Boolean {
        val store = SettingsStore(context)
        // The idle watchdog that installs it only runs while monitoring.
        return store.monitoringEnabled && store.smsConsent && UpdatePolicy.autoInstallPossible(
            Build.VERSION.SDK_INT, UpdateInstaller.canInstall(context), code, prefs(context).getInt("auto_refused_code", 0))
    }

    private fun idle(context: Context): Boolean = UpdatePolicy.idleForInstall(
        alert = UpdateChecker.alertOpen(context) || PanicService.busy,
        call = context.getSystemService(AudioManager::class.java)?.mode != AudioManager.MODE_NORMAL,
        screenOn = context.getSystemService(PowerManager::class.java)?.isInteractive != false)

    /** Called by the idle watchdog. Own thread; never throws. */
    fun installIfIdle(context: Context, info: UpdateInfo) {
        val app = context.applicationContext
        if (Build.VERSION.SDK_INT < 31 || running || !handles(app, info.versionCode) || !idle(app)) return
        val p = prefs(app)
        val now = System.currentTimeMillis()
        if (!UpdatePolicy.due(p.getLong("auto_attempt", 0L), now, UpdatePolicy.AUTO_RETRY_MS)) return
        p.edit().putLong("auto_attempt", now).apply()
        running = true
        Thread({
            val lock = app.getSystemService(PowerManager::class.java)
                ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "AlertaBLE:update")
            try {
                lock?.acquire(WAKE_LOCK_MS)
                val apk = UpdateInstaller.downloadAndVerify(app, info) {}
                // The download takes a while: an alert or a call may have started meanwhile.
                if (idle(app)) commit(app, apk) else p.edit().remove("auto_attempt").apply()
            } catch (e: Exception) {
                failed(app, e.message ?: e.javaClass.simpleName)
            } finally {
                running = false
                runCatching { if (lock?.isHeld == true) lock.release() }
            }
        }, "alertable-auto-update").start()
    }

    @RequiresApi(31)
    private fun commit(context: Context, apk: File) {
        val installer = context.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(apk.length())
            setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                session.openWrite("AlertaBLE.apk", 0, apk.length()).use { out ->
                    apk.inputStream().use { it.copyTo(out) }
                    session.fsync(out)
                }
                val result = PendingIntent.getBroadcast(context, id, Intent(context, AutoUpdateReceiver::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
                SettingsStore(context).log("Instalando la actualización oficial con el móvil en reposo")
                session.commit(result.intentSender)
            }
        } catch (e: Exception) {
            runCatching { installer.abandonSession(id) }
            throw e
        }
    }

    /** Transient problems are retried; after a few, the person is asked as in a manual update. */
    private fun failed(context: Context, reason: String) {
        val p = prefs(context)
        val failures = p.getInt("auto_failures", 0) + 1
        SettingsStore(context).log("No se pudo instalar la actualización sola ($reason)")
        if (failures >= UpdatePolicy.AUTO_MAX_FAILURES) offerByHand(context)
        else p.edit().putInt("auto_failures", failures).apply()
    }

    private fun offerByHand(context: Context) {
        val info = UpdateChecker.available(context) ?: return
        prefs(context).edit().putInt("auto_refused_code", info.versionCode).remove("auto_failures").apply()
        UpdateChecker.notifyOnce(context, info)
    }

    internal fun onResult(context: Context, intent: Intent) {
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_SUCCESS -> {
                prefs(context).edit().remove("auto_attempt").remove("auto_failures").apply()
                UpdateChecker.clearNotification(context)
                SettingsStore(context).log("Actualización instalada: ${UpdateChecker.installedName(context)}")
            }
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val id = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
                runCatching { context.packageManager.packageInstaller.abandonSession(id) }
                SettingsStore(context).log("Android pide confirmar esta actualización")
                offerByHand(context)
            }
            else -> failed(context, "Android, código $status")
        }
    }
}

/** Not exported: only Android's installer reaches it, through our own PendingIntent. */
class AutoUpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        runCatching { AutoUpdate.onResult(context, intent) }
    }
}
