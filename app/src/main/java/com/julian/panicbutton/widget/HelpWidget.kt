package com.julian.panicbutton.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.RemoteViews
import com.julian.panicbutton.MainActivity
import com.julian.panicbutton.R
import com.julian.panicbutton.alert.AlertStore
import com.julian.panicbutton.data.SettingsStore
import com.julian.panicbutton.service.PanicService

/**
 * v1.7.0: home-screen help button, for when the BLE button is far away, flat or lost.
 * Three taps start the same REAL alert as the BLE button. With surveillance off it only opens the
 * app: a "PRUEBA" SMS sent by someone who really needs help would be worse than no SMS.
 */
class HelpWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) = refresh(context)

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != ACTION_TAP) { super.onReceive(context, intent); return }
        val store = SettingsStore(context)
        if (!store.monitoringEnabled || !store.smsConsent) {
            taps = TapPolicy.Taps()
            refresh(context)
            return
        }
        taps = TapPolicy.tap(taps, SystemClock.elapsedRealtime())
        if (TapPolicy.complete(taps)) {
            taps = TapPolicy.Taps()
            store.log("Botón de la pantalla de inicio: tres toques")
            PanicService.triggerFromBle(context, SOURCE)
            val open = runCatching { AlertStore(context).load()?.let { it.status == "OPEN" && !it.test } }.getOrNull() == true
            if (open) show(context, "PIDIENDO AYUDA", "Se está avisando a tus contactos")
            else show(context, "NO SE HA PODIDO", "Abre AlertaBLE")
            resetLater(context, RESULT_MS)
        } else {
            val left = TapPolicy.TAPS_NEEDED - taps.count
            show(context, "PEDIR AYUDA", if (left == 1) "Toca 1 vez más" else "Toca $left veces más")
            resetLater(context, TapPolicy.MAX_GAP_MS)
        }
    }

    /**
     * Never goAsync() here: Android delivers the next tap only when this broadcast has finished, so
     * three quick taps would be counted seconds apart. The monitoring service keeps the process alive.
     */
    private fun resetLater(context: Context, delay: Long) {
        val app = context.applicationContext
        val mine = ++generation
        handler.postDelayed({ if (mine == generation) refresh(app) }, delay)
    }

    companion object {
        const val ACTION_TAP = "com.julian.panicbutton.WIDGET_TAP"
        /** Without accents: it goes inside the SMS. */
        const val SOURCE = "Pantalla de inicio"
        private const val RESULT_MS = 8_000L
        private val handler = Handler(Looper.getMainLooper())
        private var taps = TapPolicy.Taps()
        private var generation = 0

        fun refresh(context: Context) {
            val store = SettingsStore(context)
            if (store.monitoringEnabled) show(context, "PEDIR AYUDA", "Toca 3 veces seguidas")
            else show(context, "AYUDA APAGADA", "Toca para abrir AlertaBLE", armed = false)
        }

        private fun show(context: Context, title: String, detail: String, armed: Boolean = true) {
            runCatching {
                val manager = AppWidgetManager.getInstance(context) ?: return
                val component = ComponentName(context, HelpWidget::class.java)
                if (manager.getAppWidgetIds(component).isEmpty()) return
                val views = RemoteViews(context.packageName, R.layout.widget_help)
                views.setTextViewText(R.id.widgetTitle, title)
                views.setTextViewText(R.id.widgetDetail, detail)
                views.setContentDescription(R.id.widgetRoot, "$title. $detail")
                views.setInt(R.id.widgetRoot, "setBackgroundResource", if (armed) R.drawable.bg_widget_help else R.drawable.bg_widget_off)
                views.setOnClickPendingIntent(R.id.widgetRoot, if (armed) tapIntent(context) else openIntent(context))
                manager.updateAppWidget(component, views)
            }
        }

        private fun tapIntent(context: Context) = PendingIntent.getBroadcast(context, 301,
            Intent(context, HelpWidget::class.java).setAction(ACTION_TAP).addFlags(Intent.FLAG_RECEIVER_FOREGROUND),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        private fun openIntent(context: Context) = PendingIntent.getActivity(context, 302,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)

        fun installed(context: Context): Boolean = runCatching {
            AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, HelpWidget::class.java)).isNotEmpty()
        }.getOrDefault(false)

        /** Android shows its own confirmation. False = this launcher cannot do it from the app. */
        fun requestPin(context: Context): Boolean = runCatching {
            val manager = AppWidgetManager.getInstance(context)
            manager.isRequestPinAppWidgetSupported &&
                manager.requestPinAppWidget(ComponentName(context, HelpWidget::class.java), null, null)
        }.getOrDefault(false)
    }
}
