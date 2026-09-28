package com.julian.panicbutton.ble

import android.bluetooth.le.BluetoothLeScanner
import android.bluetooth.le.ScanResult
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import com.julian.panicbutton.alert.AlertPolicy
import com.julian.panicbutton.data.SettingsStore
import com.julian.panicbutton.service.PanicService

class BleScanReceiver : BroadcastReceiver() {
    @android.annotation.SuppressLint("MissingPermission")
    override fun onReceive(context: Context, intent: Intent) {
        val store = SettingsStore(context)
        if (intent.hasExtra(BluetoothLeScanner.EXTRA_ERROR_CODE)) {
            BleScanner.pendingFailed()
            store.scanIssue = "Error Bluetooth ${intent.getIntExtra(BluetoothLeScanner.EXTRA_ERROR_CODE, -1)}"
            store.log("Ruta BLE PendingIntent con incidencia: ${store.scanIssue}")
            // A failure in one BLE route is not, by itself, a user-facing emergency. If monitoring
            // is active, let the foreground service repair the route and decide whether both paths
            // are actually unavailable.
            if (store.monitoringEnabled) PanicService.wake(context)
            return
        }
        @Suppress("DEPRECATION")
        val results = intent.getParcelableArrayListExtra<ScanResult>(BluetoothLeScanner.EXTRA_LIST_SCAN_RESULT) ?: return
        results.forEach { processResult(context, it, "PendingIntent") }
    }

    companion object {
        /**
         * One synchronized processing gate for both BLE scan paths. Protocol parsing is delegated
         * to [PanicDeviceRegistry], so the emergency engine never depends on a manufacturer format.
         */
        @JvmStatic
        @Synchronized
        @android.annotation.SuppressLint("MissingPermission")
        fun processResult(context: Context, result: ScanResult, path: String) {
            val store = SettingsStore(context)
            val advertisement = PanicDeviceRegistry.parse(result) ?: return
            val address = runCatching { result.device.address }.getOrNull() ?: return
            val now = SystemClock.elapsedRealtime()
            if (!AlertPolicy.freshAdvertisement(now, result.timestampNanos / 1_000_000)) {
                store.log("Paquete BLE antiguo ignorado; comprueba restricciones Bluetooth")
                return
            }

            val authorised = address in store.deviceIds()
            if (authorised) {
                // Telemetry is normalized by the protocol driver before reaching persistent state.
                store.deviceTelemetry(
                    address,
                    advertisement.batteryPercent,
                    advertisement.batteryObserved,
                    advertisement.encryptedUnsupported,
                    System.currentTimeMillis(),
                    now,
                    com.julian.panicbutton.alert.AlertRecord.bootCount(context),
                    advertisement.protocolId,
                    advertisement.deviceTypeId,
                    advertisement.modelName,
                    advertisement.firmwareLabel
                )
                // A surviving PendingIntent or direct scan can recreate the foreground monitor after
                // Android has removed/restarted components, without waiting for the user to open the app.
                if (store.monitoringEnabled && !PanicService.running) PanicService.wake(context)
            }

            if (advertisement.encryptedUnsupported) {
                if (authorised) {
                    store.lastButtonTest = "${store.deviceName(address)} · ${advertisement.protocolLabel} cifrado detectado; pulsaciones aún no descifrables"
                }
                return
            }

            val eventCode = advertisement.eventCode ?: return
            if (eventCode == PanicGesture.EVENT_NONE) return

            val previous = store.lastPacket(address)
            if (AlertPolicy.repeatedPacket(advertisement.fingerprint, previous.first, now, previous.second)) return
            store.packet(address, advertisement.fingerprint, now)

            // Unknown devices are remembered only when a registered driver decodes an actual button
            // event. This prevents periodic nearby BLE devices from becoming authorization candidates.
            if (!authorised) store.seen(address, System.currentTimeMillis(), advertisement.protocolId)
            store.lastSeenDevice = address

            val eventLabel = advertisement.eventLabel ?: PanicGesture.eventName(eventCode)
            val name = if (authorised) store.deviceName(address) else "Botón no autorizado ${address.takeLast(5)}"
            store.lastButtonTest = "$name · $eventLabel · ${advertisement.protocolLabel}"
            store.log("BLE ${address.takeLast(5)} · $eventLabel · ${advertisement.protocolLabel}${if (authorised) " · $name" else " · no autorizado"} · vía $path")

            if (!authorised) return
            if (!store.deviceEnabled(address)) {
                store.log("${store.deviceName(address)} está desactivado; no genera alerta")
                return
            }
            if (eventCode !in store.triggerEvents) {
                store.log("$eventLabel detectada en ${store.deviceName(address)}; no está configurada como alarma")
                return
            }
            PanicService.triggerFromBle(context, store.deviceName(address))
        }
    }
}
