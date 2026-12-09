package com.julian.panicbutton.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.julian.panicbutton.data.SettingsStore

/**
 * Receives the periodic [IdleWatchdog] alarm. It only supervises: it repairs BLE routes and
 * evaluates health. It never creates an alert.
 */
class IdleWatchdogReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val store = SettingsStore(context)
        if (!store.monitoringEnabled || !store.smsConsent) {
            IdleWatchdog.cancel(context)
            return
        }
        // Schedule the next wake-up FIRST, so a failure below can never break the chain.
        IdleWatchdog.schedule(context)
        PanicService.idleWatchdog(context)
    }
}
