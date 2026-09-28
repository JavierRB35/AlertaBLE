package com.julian.panicbutton.ble

import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.os.ParcelUuid
import java.util.UUID

/** Driver for the Shelly BLU Button Tough 1 ZB using unencrypted BTHome v2 advertising. */
object ShellyBthomeDriver : PanicDeviceDriver {
    const val PROTOCOL_ID = "shelly-bthome-v2"
    const val EXPECTED_DEVICE_TYPE = BthomeParser.SHELLY_BLU_BUTTON_TOUGH_1_ZB_TYPE
    val BTHOME_UUID: ParcelUuid = ParcelUuid(UUID.fromString("0000fcd2-0000-1000-8000-00805f9b34fb"))

    override val protocolId: String = PROTOCOL_ID
    override val protocolLabel: String = "Shelly / BTHome v2"
    override val discoveryFilters: List<ScanFilter> =
        listOf(ScanFilter.Builder().setServiceData(BTHOME_UUID, byteArrayOf()).build())
    override val heartbeatExpected: Boolean = true
    override val expectedDeviceTypeId: Int = EXPECTED_DEVICE_TYPE
    override val supportsShellyMaintenance: Boolean = true

    override fun parse(result: ScanResult): PanicAdvertisement? {
        val bytes = result.scanRecord?.getServiceData(BTHOME_UUID) ?: return null
        val advertisement = BthomeParser.parseAdvertisement(bytes) ?: return null
        return PanicAdvertisement(
            protocolId = protocolId,
            protocolLabel = protocolLabel,
            eventCode = advertisement.event?.eventCode,
            batteryPercent = advertisement.batteryPercent,
            batteryObserved = advertisement.batteryObserved,
            encryptedUnsupported = advertisement.encrypted,
            fingerprint = bytes.joinToString("") { "%02x".format(it.toInt() and 0xFF) },
            deviceTypeId = advertisement.deviceTypeId,
            modelName = BthomeParser.deviceModelName(advertisement.deviceTypeId),
            firmwareLabel = advertisement.firmwareLabel
        )
    }

    override fun modelName(typeId: Int?): String? = BthomeParser.deviceModelName(typeId)
}
