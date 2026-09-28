package com.julian.panicbutton.ble

/** Minimal parser for Shelly BTHome v2 service data (UUID 0xFCD2). */
object BthomeParser {
    const val BUTTON_OBJECT_ID = 0x3A
    const val BATTERY_OBJECT_ID = 0x01
    const val DEVICE_TYPE_OBJECT_ID = 0xF0
    const val FIRMWARE_RC_OBJECT_ID = 0xF1
    const val FIRMWARE_MAIN_OBJECT_ID = 0xF2

    /** Shelly Bluetooth Device Id documented for Shelly BLU Button Tough 1 ZB (SBBT-102C). */
    const val SHELLY_BLU_BUTTON_TOUGH_1_ZB_TYPE = 0x17

    // Compatibility aliases: v1.0.x callers/tests keep compiling while the app now uses
    // the vendor-neutral PanicGesture vocabulary outside this parser.
    const val EVENT_NONE = PanicGesture.EVENT_NONE
    const val EVENT_PRESS = PanicGesture.EVENT_PRESS
    const val EVENT_DOUBLE_PRESS = PanicGesture.EVENT_DOUBLE_PRESS
    const val EVENT_TRIPLE_PRESS = PanicGesture.EVENT_TRIPLE_PRESS
    const val EVENT_LONG_PRESS = PanicGesture.EVENT_LONG_PRESS
    const val EVENT_LONG_DOUBLE_PRESS = PanicGesture.EVENT_LONG_DOUBLE_PRESS
    const val EVENT_LONG_TRIPLE_PRESS = PanicGesture.EVENT_LONG_TRIPLE_PRESS
    const val EVENT_HOLD = PanicGesture.EVENT_HOLD

    val SUPPORTED_EVENT_CODES = PanicGesture.SUPPORTED_EVENT_CODES

    data class ButtonEvent(val eventCode: Int) {
        val label: String get() = eventName(eventCode)
    }

    data class FirmwareVersion(
        val major: Int,
        val minor: Int,
        val patch: Int,
        val rc: Int? = null
    ) {
        val label: String
            get() = if (rc != null && rc > 0) "$major.$minor.$patch-rc$rc" else "$major.$minor.$patch"
    }

    data class Advertisement(
        val event: ButtonEvent?,
        val batteryPercent: Int?,
        val batteryObserved: Boolean,
        val encrypted: Boolean,
        val version: Int,
        val deviceTypeId: Int? = null,
        val firmwareMain: FirmwareVersion? = null,
        val firmwareRc: FirmwareVersion? = null
    ) {
        val firmwareLabel: String?
            get() = firmwareMain?.label ?: firmwareRc?.label
    }

    fun eventName(code: Int): String = PanicGesture.eventName(code)

    fun deviceModelName(typeId: Int?): String? = when (typeId) {
        SHELLY_BLU_BUTTON_TOUGH_1_ZB_TYPE -> "Shelly SBBT-102C"
        null -> null
        else -> "Shelly tipo 0x${typeId.toString(16).uppercase().padStart(2, '0')}"
    }

    /** Compatibility helper used by the existing event tests. */
    fun parse(serviceData: ByteArray?): ButtonEvent? = parseAdvertisement(serviceData)?.event

    /**
     * Parses unencrypted BTHome v2 telemetry and button events.
     * For encrypted BTHome we can still prove that a v2 advertisement was seen, but its payload
     * is intentionally not guessed or decrypted until the physical Shelly/key flow is validated.
     *
     * Shelly's vendor objects are encoded little-endian by BTHome. Firmware objects are documented
     * as major.minor.patch(.rc), so their payload bytes map directly to those components.
     */
    fun parseAdvertisement(serviceData: ByteArray?): Advertisement? {
        if (serviceData == null || serviceData.isEmpty()) return null
        val deviceInfo = serviceData[0].toInt() and 0xFF
        val version = (deviceInfo shr 5) and 0x07
        if (version != 2) return null
        val encrypted = deviceInfo and 0x01 != 0
        if (encrypted) return Advertisement(null, null, false, true, version)

        var index = 1
        var found: ButtonEvent? = null
        var battery: Int? = null
        var batteryObserved = false
        var deviceTypeId: Int? = null
        var firmwareMain: FirmwareVersion? = null
        var firmwareRc: FirmwareVersion? = null
        while (index < serviceData.size) {
            val objectId = serviceData[index].toInt() and 0xFF
            val size = objectSize(objectId)
            if (size < 0 || index + 1 + size > serviceData.size) return null
            when (objectId) {
                BUTTON_OBJECT_ID -> {
                    val event = serviceData[index + 1].toInt() and 0xFF
                    found = ButtonEvent(event)
                }
                BATTERY_OBJECT_ID -> {
                    batteryObserved = true
                    battery = (serviceData[index + 1].toInt() and 0xFF).takeIf { it in 0..100 }
                }
                DEVICE_TYPE_OBJECT_ID -> {
                    deviceTypeId = u16le(serviceData, index + 1)
                }
                FIRMWARE_RC_OBJECT_ID -> {
                    firmwareRc = FirmwareVersion(
                        serviceData[index + 1].toInt() and 0xFF,
                        serviceData[index + 2].toInt() and 0xFF,
                        serviceData[index + 3].toInt() and 0xFF,
                        serviceData[index + 4].toInt() and 0xFF
                    )
                }
                FIRMWARE_MAIN_OBJECT_ID -> {
                    firmwareMain = FirmwareVersion(
                        serviceData[index + 1].toInt() and 0xFF,
                        serviceData[index + 2].toInt() and 0xFF,
                        serviceData[index + 3].toInt() and 0xFF
                    )
                }
            }
            index += size + 1
        }
        return Advertisement(found, battery, batteryObserved, false, version, deviceTypeId, firmwareMain, firmwareRc)
    }

    private fun u16le(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)

    private fun objectSize(id: Int): Int = when (id) {
        0x00, 0x01, 0x09, 0x0F, 0x10, 0x11, 0x15, 0x16, 0x17, 0x18,
        0x19, 0x1A, 0x1B, 0x1C, 0x1D, 0x2D, 0x2E, 0x2F, 0x3A -> 1
        0x02, 0x03, 0x0C, 0x12, 0x13, 0x14, 0x3F, 0x40, 0xF0 -> 2
        0x04, 0x05, 0x06, 0x07, 0x08, 0x0A, 0x0B, 0x0D, 0x0E, 0xF2 -> 3
        0xF1 -> 4
        else -> -1 // Never guess the length of an unknown object.
    }
}
