package com.julian.panicbutton.companion

import android.annotation.SuppressLint
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.le.ScanFilter
import android.companion.AssociationRequest
import android.companion.BluetoothLeDeviceFilter
import android.companion.CompanionDeviceManager
import android.content.Context
import android.content.IntentSender
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import com.julian.panicbutton.data.SettingsStore

/**
 * System-level companion-device reinforcement for authorized BLE buttons.
 *
 * This never interprets a companion-presence event as a panic press. Presence is only used
 * to keep/wake the app and restore the real BTHome PendingIntent scan. The BLE parser remains
 * the sole source of button events.
 */
object CompanionSupport {
    fun supported(context: Context): Boolean =
        Build.VERSION.SDK_INT >= 31 &&
            context.packageManager.hasSystemFeature(PackageManager.FEATURE_COMPANION_DEVICE_SETUP)

    @Suppress("DEPRECATION")
    fun associatedAddresses(context: Context): Set<String> {
        if (!supported(context)) return emptySet()
        val manager = context.getSystemService(CompanionDeviceManager::class.java) ?: return emptySet()
        return runCatching {
            if (Build.VERSION.SDK_INT >= 33) {
                manager.myAssociations.mapNotNull { it.deviceMacAddress?.toString()?.uppercase() }.toSet()
            } else {
                manager.associations.map { it.uppercase() }.toSet()
            }
        }.getOrDefault(emptySet())
    }

    fun isAssociated(context: Context, address: String): Boolean =
        address.uppercase() in associatedAddresses(context)

    /** Ask Android to create a companion association for exactly this BLE MAC address. */
    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    fun requestAssociation(
        activity: Activity,
        address: String,
        launchSystemConfirmation: (IntentSender) -> Unit,
        onFailure: (String) -> Unit
    ) {
        if (!supported(activity)) {
            onFailure("Este teléfono no ofrece asociación de dispositivos complementarios.")
            return
        }
        if (!BluetoothAdapter.checkBluetoothAddress(address)) {
            onFailure("La dirección Bluetooth del botón no es válida.")
            return
        }
        if (isAssociated(activity, address)) {
            startObserving(activity, address)
            onFailure("El botón ya está asociado con Android; se ha reactivado su observación.")
            return
        }

        val manager = activity.getSystemService(CompanionDeviceManager::class.java)
            ?: run { onFailure("Android no ofrece CompanionDeviceManager."); return }
        val filter = BluetoothLeDeviceFilter.Builder()
            .setScanFilter(ScanFilter.Builder().setDeviceAddress(address).build())
            .build()
        val request = AssociationRequest.Builder()
            .addDeviceFilter(filter)
            .setSingleDevice(true)
            .build()

        val callback = object : CompanionDeviceManager.Callback() {
            override fun onDeviceFound(intentSender: IntentSender) {
                launchSystemConfirmation(intentSender)
            }

            override fun onAssociationPending(intentSender: IntentSender) {
                launchSystemConfirmation(intentSender)
            }

            override fun onFailure(error: CharSequence?) {
                onFailure(error?.toString()?.ifBlank { null } ?: "Android no pudo asociar el botón.")
            }
        }
        manager.associate(request, callback, Handler(Looper.getMainLooper()))
    }

    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    fun startObserving(context: Context, address: String): Result<Unit> = runCatching {
        if (!supported(context) || !isAssociated(context, address)) return@runCatching
        val manager = context.getSystemService(CompanionDeviceManager::class.java)
            ?: error("CompanionDeviceManager no disponible")
        manager.startObservingDevicePresence(address)
        SettingsStore(context).log("Refuerzo Android activo para ${address.takeLast(5)}")
    }


    @SuppressLint("MissingPermission")
    @Suppress("DEPRECATION")
    fun stopObserving(context: Context, address: String) {
        if (!supported(context) || !isAssociated(context, address)) return
        val manager = context.getSystemService(CompanionDeviceManager::class.java) ?: return
        runCatching { manager.stopObservingDevicePresence(address) }
    }

    fun ensureObservingAuthorized(context: Context): Int {
        if (!supported(context)) return 0
        val store = SettingsStore(context)
        var count = 0
        for (address in store.activeDeviceIds()) {
            if (isAssociated(context, address)) {
                if (startObserving(context, address).isSuccess) count++
            }
        }
        return count
    }

    @Suppress("DEPRECATION")
    fun disassociate(context: Context, address: String) {
        if (!supported(context)) return
        val manager = context.getSystemService(CompanionDeviceManager::class.java) ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= 33) {
                manager.myAssociations
                    .firstOrNull { it.deviceMacAddress?.toString()?.equals(address, ignoreCase = true) == true }
                    ?.let { manager.disassociate(it.id) }
            } else if (manager.associations.any { it.equals(address, ignoreCase = true) }) {
                manager.disassociate(address)
            }
        }
    }
}
