package com.julian.panicbutton.service

import android.bluetooth.BluetoothAdapter
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.julian.panicbutton.ble.BleScanner
import com.julian.panicbutton.data.SettingsStore
import com.julian.panicbutton.alert.AlertRecord
import com.julian.panicbutton.companion.CompanionSupport
import com.julian.panicbutton.setup.SimSelection

/**
 * Restores monitoring after reboot/update/Bluetooth recovery.
 *
 * Important design point: the BLE PendingIntent scan is restored directly from the receiver
 * before we depend on the foreground service. That gives the physical button a recovery path
 * even if Android temporarily refuses the FGS start during boot. USER_UNLOCKED is also declared
 * in the manifest, so unlocking the phone provides a second independent recovery attempt.
 */
class RecoveryReceiver : BroadcastReceiver() {
    companion object { private var lastBluetoothState = Int.MIN_VALUE }

    override fun onReceive(context: Context, intent: Intent) {
        if(intent.action !in setOf(
                Intent.ACTION_LOCKED_BOOT_COMPLETED,
                Intent.ACTION_BOOT_COMPLETED,
                Intent.ACTION_USER_UNLOCKED,
                Intent.ACTION_MY_PACKAGE_REPLACED,
                BluetoothAdapter.ACTION_STATE_CHANGED
            )) return

        runCatching { restore(context, intent) }.onFailure { error ->
            runCatching {
                val store=SettingsStore(context)
                store.recoveryStatus="Fallo de recuperación (${error.javaClass.simpleName}). Abre Alerta BLE"
                PanicService.issue(context,"No se pudo recuperar la vigilancia tras el arranque. Abre Alerta BLE")
            }
        }
    }

    private fun restore(context: Context, intent: Intent) {
        val store=SettingsStore(context)
        val action=intent.action ?: return

        if(action in setOf(Intent.ACTION_LOCKED_BOOT_COMPLETED, Intent.ACTION_BOOT_COMPLETED)) {
            val boot=AlertRecord.bootCount(context)
            if(boot!=store.recoveredBoot) {
                store.clearPackets()
                BleScanner.failed()
                store.recoveredBoot=boot
            }
        }

        if(action==BluetoothAdapter.ACTION_STATE_CHANGED) {
            val state=intent.getIntExtra(BluetoothAdapter.EXTRA_STATE,-1)
            if(state !in setOf(BluetoothAdapter.STATE_ON,BluetoothAdapter.STATE_OFF) || state==lastBluetoothState) return
            lastBluetoothState=state
            if(state==BluetoothAdapter.STATE_OFF) {
                BleScanner.failed()
                store.scanIssue="Bluetooth desactivado"
                if(store.monitoringEnabled) PanicService.issue(context,"Bluetooth apagado. Los botones no pueden avisar")
                return
            }
            if(state!=BluetoothAdapter.STATE_ON) return
            BleScanner.failed()
        }

        if(!store.monitoringEnabled || !store.smsConsent) {
            if(action in setOf(Intent.ACTION_LOCKED_BOOT_COMPLETED,Intent.ACTION_BOOT_COMPLETED,Intent.ACTION_USER_UNLOCKED)) {
                store.recoveryStatus="Arranque detectado; la vigilancia real estaba desactivada"
            }
            return
        }

        runCatching { SimSelection.pinDefaults(context) }

        // Reinforce system-level presence observation for any BLE button already associated with
        // Android. This layer does not trigger alarms; it only gives Android another way to
        // wake/bind AlertaBLE and repair the real BLE scan during long idle periods.
        val companions = runCatching { CompanionSupport.ensureObservingAuthorized(context) }.getOrDefault(0)
        if (companions > 0) store.log("Refuerzo Android restaurado para $companions botón(es)")

        // First recover the PendingIntent BLE scan. It is independent of the long-running service
        // and can still deliver a compatible BLE event to BleScanReceiver if the process is later removed.
        val scan=BleScanner(context).start(true)
        if(scan.isSuccess) {
            store.recoveryStatus=when(action) {
                Intent.ACTION_LOCKED_BOOT_COMPLETED -> "Arranque bloqueado detectado · escucha BLE recuperada · restaurando servicio"
                Intent.ACTION_BOOT_COMPLETED -> "Arranque completado detectado · escucha BLE recuperada · restaurando servicio"
                Intent.ACTION_USER_UNLOCKED -> "Teléfono desbloqueado · escucha BLE recuperada · restaurando servicio"
                Intent.ACTION_MY_PACKAGE_REPLACED -> "Aplicación actualizada · escucha BLE recuperada · restaurando servicio"
                else -> "Bluetooth disponible · escucha BLE recuperada · restaurando servicio"
            }
        } else {
            store.recoveryStatus="Arranque detectado, pero la escucha BLE aún no pudo registrarse: ${store.scanIssue}"
        }

        // BOOT_COMPLETED is an allowed background-FGS start exemption. On Android 14 the service
        // promotes only the connectedDevice type unless background location is actually available.
        // USER_UNLOCKED gives us a second attempt if the locked-boot start was rejected/too early.
        runCatching {
            ContextCompat.startForegroundService(
                context,
                Intent(context,PanicService::class.java).setAction(PanicService.RESTORE)
            )
        }.onFailure {
            // Do not tear down the BLE scan: keeping it alive is an intentional fallback path.
            store.recoveryStatus += " · Android rechazó temporalmente el servicio; la escucha BLE queda registrada"
            store.log("Servicio en primer plano pendiente tras la recuperación; la escucha BLE PendingIntent sigue activa")
        }
    }
}
