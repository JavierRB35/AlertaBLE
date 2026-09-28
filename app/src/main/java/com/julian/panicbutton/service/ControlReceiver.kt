package com.julian.panicbutton.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.julian.panicbutton.alert.AlertStore
import com.julian.panicbutton.data.SettingsStore

class ControlReceiver:BroadcastReceiver() {
    override fun onReceive(context:Context,intent:Intent) {
        val action=intent.action ?: return
        if(action==PanicService.RESTORE_STATUS_NOTIFICATION) {
            PanicService.restoreStatusNotification(context)
            return
        }
        if(action !in setOf(PanicService.CANCEL,PanicService.DISARM)) return
        if(action==PanicService.CANCEL) {
            // Safety net for stale PendingIntents from older builds: a broadcast must never cancel
            // a real emergency without the explicit in-app confirmation introduced in v0.5.6.
            val active=runCatching { AlertStore(context).load()?.status in setOf("COUNTDOWN","OPEN","UNRESOLVED") }.getOrDefault(false)
            if(active) {
                SettingsStore(context).log("Cancelación directa ignorada: abre Alerta BLE y confirma la alerta activa")
                PanicService.wake(context)
                return
            }
        }
        PanicService.control(context,action)
    }
}
