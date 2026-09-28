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
import java.util.UUID

/**
 * One-shot maintenance operation for Shelly BLU Button Tough 1 ZB (SBBT-102C).
 *
 * It never interprets button presses and never starts an alert. It only bonds/connects to the
 * already-authorized Shelly, enables Beacon Mode and configures buzzer volume HIGH, verifying both.
 */
class ShellyBeaconConfigurator(
    private val context: Context,
    private val address: String,
    private val onStatus: (String) -> Unit,
    private val onFinished: (Result<Outcome>) -> Unit
) {
    data class Outcome(
        val beaconAlreadyActive: Boolean,
        val buzzerAlreadyHigh: Boolean
    )

    companion object {
        val SHELLY_SERVICE_UUID: UUID = UUID.fromString("de8a5aac-a99b-c315-0c80-60d4cbb51225")
        val BEACON_MODE_UUID: UUID = UUID.fromString("cb9e957e-952d-4761-a7e1-4416494a5bfa")
        val BUZZER_LEVEL_UUID: UUID = UUID.fromString("dd78bf35-7680-484e-ad86-1bc1e7738e14")
        val FIND_MY_DEVICE_UUID: UUID = UUID.fromString("5b026510-4088-c297-46d8-be6c736a087b")
        const val BUZZER_HIGH = 3
        private const val TIMEOUT_MS = 55_000L
    }

    private enum class Phase {
        IDLE, BONDING, CONNECTING,
        READING_BEACON, WRITING_BEACON, VERIFYING_BEACON,
        READING_BUZZER, WRITING_BUZZER, VERIFYING_BUZZER
    }

    private val main = Handler(Looper.getMainLooper())
    @Volatile private var finished = false
    @Volatile private var phase = Phase.IDLE
    private var gatt: BluetoothGatt? = null
    private var bondReceiverRegistered = false
    private var beaconAlreadyActive = false
    private var buzzerAlreadyHigh = false

    private val timeout = Runnable {
        fail("Tiempo agotado. Activa durante 1 minuto el emparejamiento BLE del Shelly (4 pulsaciones rápidas o mantener 10 s) y reintenta con el botón cerca del móvil.")
    }

    private val bondReceiver = object : BroadcastReceiver() {
        @SuppressLint("MissingPermission")
        override fun onReceive(c: Context?, intent: Intent?) {
            if (intent?.action != BluetoothDevice.ACTION_BOND_STATE_CHANGED) return
            val device = intentDevice(intent) ?: return
            if (!device.address.equals(address, ignoreCase = true)) return
            when (intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, BluetoothDevice.BOND_NONE)) {
                BluetoothDevice.BOND_BONDED -> {
                    unregisterBondReceiver()
                    connect(device)
                }
                BluetoothDevice.BOND_NONE -> {
                    val previous = intent.getIntExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, BluetoothDevice.BOND_NONE)
                    if (previous == BluetoothDevice.BOND_BONDING) {
                        fail("Android no pudo emparejar el Shelly. Abre su emparejamiento BLE con 4 pulsaciones rápidas o manteniendo 10 s y reintenta.")
                    }
                }
            }
        }
    }

    private val callback = object : BluetoothGattCallback() {
        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (finished) return
            if (status == BluetoothGatt.GATT_SUCCESS && newState == BluetoothProfile.STATE_CONNECTED) {
                postStatus("Shelly conectado. Comprobando Beacon Mode y buzzer…")
                if (!g.discoverServices()) fail("No se pudo iniciar la lectura de servicios BLE del Shelly.")
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                fail(gattError("El Shelly se desconectó antes de terminar", status))
            } else if (status != BluetoothGatt.GATT_SUCCESS) {
                fail(gattError("No se pudo conectar con el Shelly", status))
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            if (finished) return
            if (status != BluetoothGatt.GATT_SUCCESS) {
                fail(gattError("No se pudieron leer los servicios BLE", status))
                return
            }
            val beacon = characteristic(g, BEACON_MODE_UUID)
                ?: run { fail("El dispositivo conectado no expone Beacon Mode del SBBT-102C."); return }
            if (characteristic(g, BUZZER_LEVEL_UUID) == null) {
                fail("El dispositivo conectado no expone el control de volumen del buzzer esperado para el SBBT-102C.")
                return
            }
            phase = Phase.READING_BEACON
            postStatus("Comprobando Beacon Mode…")
            read(g, beacon, "Android no pudo leer Beacon Mode del Shelly.")
        }

        @Suppress("DEPRECATION")
        override fun onCharacteristicRead(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            if (Build.VERSION.SDK_INT >= 33) return
            handleRead(g, characteristic, characteristic.value ?: byteArrayOf(), status)
        }

        override fun onCharacteristicRead(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
            if (Build.VERSION.SDK_INT < 33) return
            handleRead(g, characteristic, value, status)
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, status: Int) {
            if (finished || status != BluetoothGatt.GATT_SUCCESS) {
                if (!finished && status != BluetoothGatt.GATT_SUCCESS) fail(gattError("El Shelly rechazó la escritura BLE", status))
                return
            }
            when {
                characteristic.uuid == BEACON_MODE_UUID && phase == Phase.WRITING_BEACON -> {
                    phase = Phase.VERIFYING_BEACON
                    postStatus("Beacon Mode escrito. Verificando…")
                    read(g, characteristic, "Se escribió Beacon Mode, pero Android no pudo verificarlo.")
                }
                characteristic.uuid == BUZZER_LEVEL_UUID && phase == Phase.WRITING_BUZZER -> {
                    phase = Phase.VERIFYING_BUZZER
                    postStatus("Buzzer configurado. Verificando volumen alto…")
                    read(g, characteristic, "Se escribió el volumen del buzzer, pero Android no pudo verificarlo.")
                }
            }
        }
    }

    @SuppressLint("MissingPermission")
    fun start() {
        if (finished || phase != Phase.IDLE) return
        if (Build.VERSION.SDK_INT >= 31 && ContextCompat.checkSelfPermission(context, Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) {
            fail("Falta el permiso Dispositivos cercanos / Bluetooth para configurar el Shelly.")
            return
        }
        val adapter = context.getSystemService(BluetoothManager::class.java)?.adapter
            ?: run { fail("Este teléfono no ofrece Bluetooth."); return }
        if (!adapter.isEnabled) {
            fail("Activa Bluetooth antes de configurar el Shelly.")
            return
        }
        if (!android.bluetooth.BluetoothAdapter.checkBluetoothAddress(address)) {
            fail("La dirección Bluetooth guardada para el Shelly no es válida.")
            return
        }
        val device = runCatching { adapter.getRemoteDevice(address) }.getOrElse {
            fail("Android no pudo localizar la dirección Bluetooth del Shelly.")
            return
        }
        main.postDelayed(timeout, TIMEOUT_MS)
        if (device.bondState == BluetoothDevice.BOND_BONDED) {
            connect(device)
        } else {
            phase = Phase.BONDING
            postStatus("Emparejando con el Shelly… mantenlo cerca del móvil.")
            registerBondReceiver()
            if (!device.createBond()) {
                fail("Android no pudo iniciar el emparejamiento. Activa el modo BLE con 4 pulsaciones rápidas o manteniendo 10 s y reintenta.")
            }
        }
    }

    fun cancel() {
        if (!finished) finish(null)
    }

    @SuppressLint("MissingPermission")
    private fun connect(device: BluetoothDevice) {
        if (finished) return
        phase = Phase.CONNECTING
        postStatus("Emparejamiento OK. Conectando al Shelly…")
        gatt = runCatching { device.connectGatt(context, false, callback, BluetoothDevice.TRANSPORT_LE) }
            .getOrElse {
                fail("No se pudo abrir la conexión BLE: ${it.javaClass.simpleName}")
                return
            }
        if (gatt == null) fail("Android no pudo abrir la conexión BLE con el Shelly.")
    }

    private fun handleRead(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
        if (finished) return
        if (status != BluetoothGatt.GATT_SUCCESS) {
            fail(gattError("No se pudo leer ${if (characteristic.uuid == BEACON_MODE_UUID) "Beacon Mode" else "el buzzer"}", status))
            return
        }
        when {
            characteristic.uuid == BEACON_MODE_UUID && phase == Phase.READING_BEACON -> {
                beaconAlreadyActive = value.firstOrNull()?.toInt() == 1
                if (beaconAlreadyActive) readBuzzer(g) else writeByte(g, characteristic, 1, Phase.WRITING_BEACON, "Beacon Mode está desactivado. Activándolo…")
            }
            characteristic.uuid == BEACON_MODE_UUID && phase == Phase.VERIFYING_BEACON -> {
                if (value.firstOrNull()?.toInt() == 1) readBuzzer(g)
                else fail("El Shelly respondió, pero Beacon Mode sigue desactivado después de escribirlo.")
            }
            characteristic.uuid == BUZZER_LEVEL_UUID && phase == Phase.READING_BUZZER -> {
                buzzerAlreadyHigh = (value.firstOrNull()?.toInt() ?: -1) == BUZZER_HIGH
                if (buzzerAlreadyHigh) success() else writeByte(g, characteristic, BUZZER_HIGH, Phase.WRITING_BUZZER, "Configurando el buzzer en volumen alto…")
            }
            characteristic.uuid == BUZZER_LEVEL_UUID && phase == Phase.VERIFYING_BUZZER -> {
                if ((value.firstOrNull()?.toInt() ?: -1) == BUZZER_HIGH) success()
                else fail("El Shelly respondió, pero el buzzer no quedó configurado en volumen alto.")
            }
        }
    }

    private fun readBuzzer(g: BluetoothGatt) {
        val buzzer = characteristic(g, BUZZER_LEVEL_UUID)
            ?: run { fail("No se encontró la característica del buzzer del SBBT-102C."); return }
        phase = Phase.READING_BUZZER
        postStatus("Beacon Mode OK. Comprobando volumen del buzzer…")
        read(g, buzzer, "Android no pudo leer el volumen del buzzer.")
    }

    private fun success() {
        finish(Result.success(Outcome(beaconAlreadyActive, buzzerAlreadyHigh)))
    }

    @SuppressLint("MissingPermission")
    private fun read(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, error: String) {
        @Suppress("DEPRECATION")
        if (!g.readCharacteristic(characteristic)) fail(error)
    }

    @SuppressLint("MissingPermission")
    private fun writeByte(g: BluetoothGatt, characteristic: BluetoothGattCharacteristic, value: Int, newPhase: Phase, statusText: String) {
        phase = newPhase
        postStatus(statusText)
        val payload = byteArrayOf(value.toByte())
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
        if (!accepted) fail("Android no aceptó la escritura BLE en el Shelly.")
    }

    private fun characteristic(g: BluetoothGatt, uuid: UUID): BluetoothGattCharacteristic? {
        g.getService(SHELLY_SERVICE_UUID)?.getCharacteristic(uuid)?.let { return it }
        return g.services.asSequence().flatMap { it.characteristics.asSequence() }.firstOrNull { it.uuid == uuid }
    }

    private fun postStatus(message: String) {
        main.post { if (!finished) onStatus(message) }
    }

    private fun fail(message: String) {
        finish(Result.failure(IllegalStateException(message)))
    }

    @SuppressLint("MissingPermission")
    private fun finish(result: Result<Outcome>?) {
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
        ContextCompat.registerReceiver(
            context,
            bondReceiver,
            IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED),
            ContextCompat.RECEIVER_EXPORTED
        )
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

    private fun gattError(prefix: String, status: Int): String {
        val hint = if (status == BluetoothGatt.GATT_INSUFFICIENT_AUTHENTICATION || status == BluetoothGatt.GATT_INSUFFICIENT_ENCRYPTION) {
            " Abre durante 1 minuto el emparejamiento BLE del Shelly con 4 pulsaciones rápidas o manteniendo 10 s."
        } else ""
        return "$prefix (BLE $status).$hint"
    }
}
