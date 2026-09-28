package com.julian.panicbutton.ble

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat

/** Starts the documented SBBT-102C Find My Device buzzer. Never handles emergency events. */
class ShellyFindMyDevice(
    private val context: Context,
    private val address: String,
    private val onStatus: (String) -> Unit,
    private val onFinished: (Result<Unit>) -> Unit
) {
    private val main = Handler(Looper.getMainLooper())
    private var gatt: BluetoothGatt? = null
    private var finished = false
    private var bondReceiverRegistered = false
    private val timeout = Runnable {
        fail("No se pudo localizar el Shelly a tiempo. Acércalo al móvil; si perdió el emparejamiento, activa BLE con 4 pulsaciones rápidas o manteniendo 10 s.")
    }

    private val bondReceiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(c: Context?, intent: Intent?) {
            if (intent?.action != BluetoothDevice.ACTION_BOND_STATE_CHANGED) return
            val device = intentDevice(intent) ?: return
            if (!device.address.equals(address, ignoreCase = true)) return
            when (intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.BOND_NONE)) {
                BluetoothDevice.BOND_BONDED -> { unregisterBondReceiver(); connect(device) }
                BluetoothDevice.BOND_NONE -> {
                    val previous = intent.getIntExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, BluetoothDevice.BOND_NONE)
                    if (previous == BluetoothDevice.BOND_BONDING) fail("Android no pudo emparejar el Shelly para localizarlo.")
                }
            }
        }
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (finished) return
            if (status == BluetoothGatt.GATT_SUCCESS && newState == BluetoothProfile.STATE_CONNECTED) {
                post("Shelly conectado. Activando el localizador sonoro…")
                if (!g.discoverServices()) fail("No se pudieron consultar los servicios BLE del Shelly.")
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                fail("El Shelly se desconectó antes de activar el localizador (BLE $status).")
            } else if (status != BluetoothGatt.GATT_SUCCESS) {
                fail("No se pudo conectar con el Shelly (BLE $status).")
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (finished) return
            if (status != BluetoothGatt.GATT_SUCCESS) { fail("No se pudieron leer los servicios BLE ($status)."); return }
            val characteristic = g.getService(ShellyBeaconConfigurator.SHELLY_SERVICE_UUID)
                ?.getCharacteristic(ShellyBeaconConfigurator.FIND_MY_DEVICE_UUID)
                ?: g.services.asSequence().flatMap { it.characteristics.asSequence() }
                    .firstOrNull { it.uuid == ShellyBeaconConfigurator.FIND_MY_DEVICE_UUID }
                ?: run { fail("El dispositivo no expone Find My Device del SBBT-102C."); return }
            writeStart(g, characteristic)
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            if (finished || characteristic.uuid != ShellyBeaconConfigurator.FIND_MY_DEVICE_UUID) return
            if (status == BluetoothGatt.GATT_SUCCESS) finish(Result.success(Unit))
            else fail("El Shelly rechazó el localizador sonoro (BLE $status). Comprueba que Beacon Mode esté activo.")
        }
    }

    @SuppressLint("MissingPermission")
    fun start() {
        if (finished) return
        if (Build.VERSION.SDK_INT >= 31 && ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            fail("Falta el permiso Dispositivos cercanos / Bluetooth.")
            return
        }
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
            ?: run { fail("Este teléfono no ofrece Bluetooth."); return }
        if (!adapter.isEnabled) { fail("Activa Bluetooth antes de localizar el botón."); return }
        if (!android.bluetooth.BluetoothAdapter.checkBluetoothAddress(address)) { fail("La dirección Bluetooth guardada no es válida."); return }
        val device = runCatching { adapter.getRemoteDevice(address) }.getOrElse { fail("Android no pudo abrir el dispositivo Bluetooth guardado."); return }
        main.postDelayed(timeout, 35_000L)
        if (device.bondState == BluetoothDevice.BOND_BONDED) connect(device)
        else {
            post("El Shelly no está emparejado. Abre su modo BLE y confirma el emparejamiento.")
            registerBondReceiver()
            if (!device.createBond()) fail("Android no pudo iniciar el emparejamiento BLE.")
        }
    }

    fun cancel() { if (!finished) finish(null) }

    @SuppressLint("MissingPermission")
    private fun connect(device: BluetoothDevice) {
        post("Conectando al Shelly…")
        gatt = runCatching { device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE) }
            .getOrElse { fail("No se pudo abrir la conexión BLE: ${it.javaClass.simpleName}"); return }
        if (gatt == null) fail("Android no pudo abrir la conexión BLE con el Shelly.")
    }

    @SuppressLint("MissingPermission")
    private fun writeStart(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic) {
        val payload = byteArrayOf(1)
        val accepted = if (Build.VERSION.SDK_INT >= 33) {
            g.writeCharacteristic(characteristic, payload, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == 0
        } else {
            @Suppress("DEPRECATION")
            characteristic.value = payload
            @Suppress("DEPRECATION")
            characteristic.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
            @Suppress("DEPRECATION")
            g.writeCharacteristic(characteristic)
        }
        if (!accepted) fail("Android no aceptó la orden de localización BLE.")
    }

    private fun post(message: String) { main.post { if (!finished) onStatus(message) } }
    private fun fail(message: String) = finish(Result.failure(IllegalStateException(message)))

    @SuppressLint("MissingPermission")
    private fun finish(result: Result<Unit>?) {
        if (finished) return
        finished = true
        main.removeCallbacks(timeout)
        unregisterBondReceiver()
        runCatching { gatt?.disconnect() }
        runCatching { gatt?.close() }
        gatt = null
        if (result != null) main.post { onFinished(result) }
    }

    private fun registerBondReceiver() {
        if (bondReceiverRegistered) return
        ContextCompat.registerReceiver(context, bondReceiver, IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED), ContextCompat.RECEIVER_EXPORTED)
        bondReceiverRegistered = true
    }

    private fun unregisterBondReceiver() {
        if (!bondReceiverRegistered) return
        runCatching { context.unregisterReceiver(bondReceiver) }
        bondReceiverRegistered = false
    }

    @Suppress("DEPRECATION")
    private fun intentDevice(intent: Intent): BluetoothDevice? =
        if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE, BluetoothDevice::class.java)
        else intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
}
