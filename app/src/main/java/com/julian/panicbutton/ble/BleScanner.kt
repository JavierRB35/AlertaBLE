package com.julian.panicbutton.ble

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.bluetooth.BluetoothManager
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.Intent
import com.julian.panicbutton.data.SettingsStore

/**
 * BLE monitoring with two independent in-process layers:
 *
 * 1) a PendingIntent scan that can wake the app if the process is gone;
 * 2) a direct ScanCallback kept by the foreground service for immediate delivery while alive.
 *
 * Both paths feed the same synchronized protocol registry/deduplicator in [BleScanReceiver].
 */
class BleScanner(private val context: Context) {
    companion object {
        var registeredInProcess = false
            private set
        var liveRegisteredInProcess = false
            private set

        private var activeKey = ""
        private var liveKey = ""
        private var liveCallback: ScanCallback? = null

        /** Legacy/global reset used when Bluetooth itself goes down. */
        fun failed() {
            registeredInProcess = false
            liveRegisteredInProcess = false
            activeKey = ""
            liveKey = ""
            liveCallback = null
        }

        fun pendingFailed() {
            registeredInProcess = false
            activeKey = ""
        }

        fun liveFailed() {
            liveRegisteredInProcess = false
            liveKey = ""
            liveCallback = null
        }

        val redundantReady: Boolean get() = registeredInProcess && liveRegisteredInProcess
    }

    private fun pending() = PendingIntent.getBroadcast(
        context,
        2001,
        Intent(context, BleScanReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE
    )

    /**
     * Monitoring uses only exact authorised MAC addresses, independently of manufacturer/protocol.
     * Discovery delegates filters to the registered protocol drivers. Packet validation remains
     * in software, avoiding controller-specific service-data assumptions during long idle periods.
     */
    private fun filters(monitor: Boolean): List<ScanFilter> {
        val ids = if (monitor) SettingsStore(context).activeDeviceIds() else emptyList()
        return if (ids.isEmpty()) PanicDeviceRegistry.discoveryFilters()
        else ids.map { ScanFilter.Builder().setDeviceAddress(it).build() }
    }

    private fun settings(monitor: Boolean): ScanSettings = ScanSettings.Builder()
        .setScanMode(if (monitor) ScanSettings.SCAN_MODE_LOW_LATENCY else ScanSettings.SCAN_MODE_BALANCED)
        .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
        .setReportDelay(0)
        .build()

    private fun key(monitor: Boolean): String = "$monitor:${if (monitor) SettingsStore(context).activeDeviceIds().joinToString() else "discover"}"

    /** PendingIntent layer: survives process death and is Android's documented wake-up path. */
    @SuppressLint("MissingPermission")
    fun start(monitor: Boolean = false, force: Boolean = false): Result<Unit> = runCatching {
        val store = SettingsStore(context)
        val scanner = context.getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeScanner
            ?: error("Activa Bluetooth para escuchar el botón")
        val wantedKey = key(monitor)
        if (!force && registeredInProcess && activeKey == wantedKey) return@runCatching

        // Replace only our PendingIntent registration. A direct ScanCallback remains active while
        // this path is refreshed, so the repair itself does not create a total blind interval.
        scanner.stopScan(pending())
        registeredInProcess = false
        activeKey = ""

        val result = scanner.startScan(filters(monitor), settings(monitor), pending())
        check(result == 0) { "Android rechazó la escucha Bluetooth ($result)" }
        registeredInProcess = true
        activeKey = wantedKey
        store.scanIssue = ""
    }.onFailure {
        pendingFailed()
        SettingsStore(context).scanIssue = it.message ?: "Error de escucha Bluetooth"
    }

    /**
     * Direct low-latency layer owned by the foreground service. It is intentionally redundant with
     * the PendingIntent registration. Duplicate advertisements are eliminated by BleScanReceiver.
     */
    @SuppressLint("MissingPermission")
    fun startLive(monitor: Boolean = true, force: Boolean = false): Result<Unit> = runCatching {
        val store = SettingsStore(context)
        val scanner = context.getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeScanner
            ?: error("Activa Bluetooth para escuchar el botón")
        val wantedKey = key(monitor)
        if (!force && liveRegisteredInProcess && liveKey == wantedKey && liveCallback != null) return@runCatching

        liveCallback?.let { runCatching { scanner.stopScan(it) } }
        liveRegisteredInProcess = false
        liveKey = ""

        val appContext = context.applicationContext
        val callback = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                BleScanReceiver.processResult(appContext, result, "directa")
            }

            override fun onBatchScanResults(results: MutableList<ScanResult>) {
                results.forEach { BleScanReceiver.processResult(appContext, it, "directa") }
            }

            override fun onScanFailed(errorCode: Int) {
                liveFailed()
                val s = SettingsStore(appContext)
                s.scanIssue = "Escucha BLE directa falló ($errorCode)"
                s.log("Escucha BLE directa interrumpida por Android ($errorCode); se reintentará")
            }
        }
        liveCallback = callback
        scanner.startScan(filters(monitor), settings(monitor), callback)
        liveRegisteredInProcess = true
        liveKey = wantedKey
        store.scanIssue = ""
    }.onFailure {
        liveFailed()
        SettingsStore(context).scanIssue = it.message ?: "Error de escucha Bluetooth directa"
    }

    /**
     * Repair both paths one after the other. PendingIntent is repaired while direct scan stays
     * alive; direct scan is then repaired while PendingIntent stays alive.
     */
    fun repair(monitor: Boolean = true, reason: String = "watchdog"): Result<Unit> = runCatching {
        val store = SettingsStore(context)
        start(monitor, force = true).getOrThrow()
        startLive(monitor, force = true).getOrThrow()
        store.lastBleRepairWall = System.currentTimeMillis()
        store.lastBleRepairReason = reason.take(120)
        store.bleRepairCount = store.bleRepairCount + 1
        store.scanIssue = ""
    }

    @SuppressLint("MissingPermission")
    fun stopLive() {
        val scanner = runCatching { context.getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeScanner }.getOrNull()
        liveCallback?.let { cb -> runCatching { scanner?.stopScan(cb) } }
        liveFailed()
    }

    @SuppressLint("MissingPermission")
    fun stop() {
        runCatching { context.getSystemService(BluetoothManager::class.java)?.adapter?.bluetoothLeScanner?.stopScan(pending()) }
        stopLive()
        pendingFailed()
    }
}
