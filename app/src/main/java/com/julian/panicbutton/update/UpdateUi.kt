package com.julian.panicbutton.update

import android.app.Activity
import android.widget.Toast
import androidx.appcompat.app.AlertDialog

/** v1.4.0: dialogs shared by the main screen and Configuración. */
object UpdateUi {
    private var dialogShownForCode = 0
    /** Set when the user was sent to "install unknown apps"; resumed on return. */
    private var pendingAfterPermission: UpdateInfo? = null

    /** Main screen: offer a known update once per process, never during an open alert. */
    fun maybeOffer(activity: Activity, force: Boolean = false) {
        val app = activity.applicationContext
        pendingAfterPermission?.let { info ->
            if (UpdateInstaller.canInstall(app)) { pendingAfterPermission = null; startInstall(activity, info); return }
        }
        UpdateChecker.checkIfDue(app, UpdatePolicy.FOREGROUND_INTERVAL_MS) { info ->
            activity.runOnUiThread {
                if (info == null || activity.isFinishing || UpdateChecker.alertOpen(app)) return@runOnUiThread
                if (!force && (dialogShownForCode >= info.versionCode || AutoUpdate.handles(app, info.versionCode))) return@runOnUiThread
                dialogShownForCode = info.versionCode
                offer(activity, info)
            }
        }
    }

    /** Configuración → "Buscar actualizaciones". */
    fun checkNow(activity: Activity) {
        Toast.makeText(activity, "Comprobando actualizaciones…", Toast.LENGTH_SHORT).show()
        UpdateChecker.checkIfDue(activity.applicationContext, 0L, force = true, notify = false) { info ->
            activity.runOnUiThread {
                if (activity.isFinishing) return@runOnUiThread
                val error = UpdateChecker.lastError(activity)
                when {
                    info != null -> offer(activity, info)
                    error.isNotEmpty() -> message(activity, "No se pudo comprobar", "Motivo: $error. La vigilancia y las alertas no se ven afectadas.")
                    else -> message(activity, "Estás al día", "Tienes la última versión (${UpdateChecker.installedName(activity)}).")
                }
            }
        }
    }

    private fun offer(activity: Activity, info: UpdateInfo) {
        val notes = if (info.notes.isNotEmpty()) info.notes else "Sin notas para esta versión."
        AlertDialog.Builder(activity)
            .setTitle("AlertaBLE ${info.versionName} disponible")
            .setMessage("$notes\n\nTienes la ${UpdateChecker.installedName(activity)}. Se descarga la versión oficial, se comprueba su firma y Android te pedirá confirmar la instalación. Contactos, botones y ajustes se conservan y la vigilancia se reactiva sola.")
            .setPositiveButton("Instalar actualización") { _, _ -> startInstall(activity, info) }
            .setNegativeButton("Más tarde", null)
            .show()
    }

    private fun startInstall(activity: Activity, info: UpdateInfo) {
        val app = activity.applicationContext
        if (UpdateChecker.alertOpen(app)) { message(activity, "Alerta activa", "No se instalan actualizaciones durante una alerta. Inténtalo cuando termine."); return }
        if (!UpdateInstaller.canInstall(app)) {
            pendingAfterPermission = info
            AlertDialog.Builder(activity)
                .setTitle("Permitir instalar actualizaciones")
                .setMessage("Android pide permitir que AlertaBLE instale aplicaciones. Activa «Permitir de esta fuente» y vuelve atrás: la instalación continuará.")
                .setPositiveButton("Abrir ajuste") { _, _ -> runCatching { activity.startActivity(UpdateInstaller.unknownSourcesIntent(app)) } }
                .setNegativeButton("Cancelar") { _, _ -> pendingAfterPermission = null }
                .show()
            return
        }
        val progress = AlertDialog.Builder(activity).setTitle("Descargando ${info.versionName}")
            .setMessage("0 %").setCancelable(false).show()
        Thread({
            val result = runCatching { UpdateInstaller.downloadAndVerify(app, info) { pct -> activity.runOnUiThread { progress.setMessage("$pct %") } } }
            activity.runOnUiThread {
                runCatching { progress.dismiss() }
                if (activity.isFinishing) return@runOnUiThread
                result.onSuccess { file ->
                    UpdateChecker.clearNotification(app)
                    runCatching { UpdateInstaller.install(activity, file) }
                        .onFailure { message(activity, "No se pudo abrir el instalador", it.message ?: "Error desconocido") }
                }.onFailure { message(activity, "Actualización no instalada", it.message ?: "Error desconocido") }
            }
        }, "alertable-update-download").start()
    }

    private fun message(activity: Activity, title: String, text: String) {
        AlertDialog.Builder(activity).setTitle(title).setMessage(text).setPositiveButton("Aceptar", null).show()
    }
}
