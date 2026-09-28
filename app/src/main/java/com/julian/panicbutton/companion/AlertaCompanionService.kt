package com.julian.panicbutton.companion

import android.companion.AssociationInfo
import android.companion.CompanionDeviceService
import android.content.Intent
import android.os.Build
import android.os.SystemClock
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import com.julian.panicbutton.ble.BleScanner
import com.julian.panicbutton.data.SettingsStore
import com.julian.panicbutton.service.PanicService

/**
 * Bound by Android while an associated BLE button is present.
 * Presence NEVER means "panic": it only repairs the monitoring infrastructure.
 */
@RequiresApi(31)
class AlertaCompanionService : CompanionDeviceService() {
    companion object {
        private const val DISAPPEAR_LOG_DEBOUNCE_MS = 2 * 60_000L
    }

    override fun onDeviceAppeared(address: String) {
        reinforce(address, "presencia Android recuperada")
    }

    override fun onDeviceDisappeared(address: String) {
        handleDisappeared(address)
    }

    @RequiresApi(33)
    override fun onDeviceAppeared(associationInfo: AssociationInfo) {
        reinforce(associationInfo.deviceMacAddress?.toString(), "presencia Android recuperada")
    }

    @RequiresApi(33)
    override fun onDeviceDisappeared(associationInfo: AssociationInfo) {
        associationInfo.deviceMacAddress?.toString()?.let { handleDisappeared(it) }
    }

    private fun handleDisappeared(address: String) {
        val store = SettingsStore(this)
        if (!store.monitoringEnabled || !store.smsConsent || address !in store.activeDeviceIds()) return

        // A disappearance callback can be a real out-of-range event or Android/Samsung losing its
        // own presence observation while idle. Never use it as a panic event. Instead repair our
        // independent scans immediately so the next physical press does not have to wake the path.
        val now = SystemClock.elapsedRealtime()
        val previous = store.companionDisappearElapsed(address)
        if (previous < 0L || now - previous >= DISAPPEAR_LOG_DEBOUNCE_MS) {
            store.log("Android perdió la presencia de ${address.takeLast(5)}; reforzando escucha BLE")
            store.companionDisappeared(address, now)
        }

        val scanner = BleScanner(this)
        scanner.start(true, force = true).onFailure {
            store.scanIssue = it.message ?: "No se pudo reforzar la escucha BLE tras perder presencia"
        }
        if (PanicService.running) {
            scanner.startLive(true, force = true).onFailure {
                store.scanIssue = it.message ?: "No se pudo reforzar la escucha BLE directa"
            }
        }
        PanicService.wake(this)
    }

    private fun reinforce(address: String?, reason: String) {
        val store = SettingsStore(this)
        if (!store.monitoringEnabled || !store.smsConsent) return
        if (address != null && address !in store.activeDeviceIds()) return

        // Do not trigger an alert here. Repair only the scans + FGS; the protocol parser
        // remains the exclusive trigger for a real button event.
        val scanner = BleScanner(this)
        scanner.start(true, force = true).onSuccess {
            store.scanIssue = ""
            store.log("$reason: escucha BLE reforzada${address?.let { " · ${it.takeLast(5)}" } ?: ""}")
        }.onFailure {
            store.scanIssue = it.message ?: "No se pudo reforzar la escucha BLE"
        }
        if (PanicService.running) scanner.startLive(true, force = true)

        runCatching {
            ContextCompat.startForegroundService(
                this,
                Intent(this, PanicService::class.java).setAction(PanicService.RESTORE)
            )
        }.onFailure {
            store.recoveryStatus = "Android detectó el botón, pero no pudo restaurar el servicio: ${it.javaClass.simpleName}"
        }
    }
}
