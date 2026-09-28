package com.julian.panicbutton.ble

import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult

/** Normalized BLE advertisement consumed by AlertaBLE, independent of manufacturer. */
data class PanicAdvertisement(
    val protocolId: String,
    val protocolLabel: String,
    val eventCode: Int?,
    val batteryPercent: Int?,
    val batteryObserved: Boolean,
    val encryptedUnsupported: Boolean,
    val fingerprint: String,
    val deviceTypeId: Int? = null,
    val modelName: String? = null,
    val firmwareLabel: String? = null
) {
    val eventLabel: String? get() = eventCode?.let { PanicGesture.eventName(it) }
}

/**
 * One driver translates one physical BLE protocol into [PanicAdvertisement].
 * Adding a new wristband should require a new driver plus registration in
 * [PanicDeviceRegistry], not changes to the emergency engine.
 */
interface PanicDeviceDriver {
    val protocolId: String
    val protocolLabel: String
    val discoveryFilters: List<ScanFilter>
    val heartbeatExpected: Boolean
    val expectedDeviceTypeId: Int?
    val supportsShellyMaintenance: Boolean get() = false

    fun parse(result: ScanResult): PanicAdvertisement?
    fun modelName(typeId: Int?): String? = null

    fun modelMatches(typeId: Int?): Boolean =
        typeId == null || expectedDeviceTypeId == null || typeId == expectedDeviceTypeId
}

/** Central registry: the only place where enabled BLE device protocols are selected. */
object PanicDeviceRegistry {
    private val drivers: List<PanicDeviceDriver> = listOf(
        ShellyBthomeDriver
    )

    /** OR filters used only while adding a new button. Monitoring remains MAC-filtered. */
    fun discoveryFilters(): List<ScanFilter> = drivers.flatMap { it.discoveryFilters }

    fun parse(result: ScanResult): PanicAdvertisement? {
        for (driver in drivers) driver.parse(result)?.let { return it }
        return null
    }

    /**
     * A null protocol means a device authorized by v1.0.x. Those releases only supported
     * Shelly/BTHome, so treating that legacy record as Shelly preserves upgrade compatibility.
     */
    fun driver(protocolId: String?): PanicDeviceDriver? = when {
        protocolId.isNullOrBlank() -> ShellyBthomeDriver
        else -> drivers.firstOrNull { it.protocolId == protocolId }
    }

    fun protocolLabel(protocolId: String?): String =
        driver(protocolId)?.protocolLabel ?: protocolId?.takeIf { it.isNotBlank() } ?: "BLE"

    fun modelName(protocolId: String?, typeId: Int?): String? = driver(protocolId)?.modelName(typeId)
    fun modelMatches(protocolId: String?, typeId: Int?): Boolean = driver(protocolId)?.modelMatches(typeId) ?: true
    fun heartbeatExpected(protocolId: String?): Boolean = driver(protocolId)?.heartbeatExpected ?: false
    fun supportsShellyMaintenance(protocolId: String?): Boolean = driver(protocolId)?.supportsShellyMaintenance == true
}
