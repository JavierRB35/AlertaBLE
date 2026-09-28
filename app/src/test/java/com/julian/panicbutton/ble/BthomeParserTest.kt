package com.julian.panicbutton.ble

import org.junit.Assert.*
import org.junit.Test

class BthomeParserTest {
    @Test fun parsesEverySupportedButtonEvent() {
        val codes=listOf(0x01,0x02,0x03,0x04,0x05,0x06,0x80)
        for(code in codes) assertEquals(code,BthomeParser.parse(byteArrayOf(0x40,0x3A,code.toByte()))!!.eventCode)
    }
    @Test fun labelsAreStableForConfigurationUi() {
        assertEquals("1 pulsación corta",BthomeParser.eventName(0x01))
        assertEquals("2 pulsaciones largas",BthomeParser.eventName(0x05))
        assertEquals("mantener pulsado",BthomeParser.eventName(0x80))
    }
    @Test fun malformedOrUnknownDataDoesNotInventAButton() {
        assertNull(BthomeParser.parse(byteArrayOf(0x40,0x7E,0x3A,0x04)))
        assertNull(BthomeParser.parse(byteArrayOf(0x40,0x3A)))
        assertNull(BthomeParser.parse(byteArrayOf(0x20,0x3A,0x04)))
        assertNull(BthomeParser.parse(byteArrayOf(0x40,0x3A,0x04,0xF0.toByte())))
    }
    @Test fun shellyDeviceInfoIsSkippedWithCorrectLengths() {
        val bytes=byteArrayOf(0x44,0x00,0x01,0x01,0x64,0x3A,0x04,
            0xF0.toByte(),0x01,0x00,0xF1.toByte(),0x01,0x02,0x03,0x04)
        assertEquals(BthomeParser.EVENT_LONG_PRESS,BthomeParser.parse(bytes)!!.eventCode)
    }
    @Test fun periodicBeaconExposesBatteryWithoutInventingAButtonPress() {
        val a=BthomeParser.parseAdvertisement(byteArrayOf(0x40,0x01,0x61,0xF0.toByte(),0x01,0x00))!!
        assertTrue(a.batteryObserved); assertEquals(97,a.batteryPercent); assertNull(a.event); assertFalse(a.encrypted)
    }
    @Test fun encryptedBthomeIsRecognisedButPayloadIsNotGuessed() {
        val a=BthomeParser.parseAdvertisement(byteArrayOf(0x41,0x12,0x34,0x56))!!
        assertTrue(a.encrypted); assertFalse(a.batteryObserved); assertNull(a.event); assertNull(a.batteryPercent)
        assertNull(BthomeParser.parse(byteArrayOf(0x41,0x3A,0x04)))
    }

    @Test fun shellyZbBeaconExposesModelAndFirmware() {
        val a=BthomeParser.parseAdvertisement(byteArrayOf(
            0x40, 0x01, 0x52,
            0xF0.toByte(), 0x17, 0x00,
            0xF1.toByte(), 0x01, 0x02, 0x03, 0x04,
            0xF2.toByte(), 0x01, 0x02, 0x03
        ))!!
        assertEquals(BthomeParser.SHELLY_BLU_BUTTON_TOUGH_1_ZB_TYPE,a.deviceTypeId)
        assertEquals("Shelly SBBT-102C",BthomeParser.deviceModelName(a.deviceTypeId))
        assertEquals("1.2.3",a.firmwareLabel)
        assertEquals("1.2.3-rc4",a.firmwareRc?.label)
    }

    @Test fun invalidBatteryValueIsUnknownInsteadOfBeingClampedToFull() {
        val adv=BthomeParser.parseAdvertisement(byteArrayOf(0x40,0x01,0xFF.toByte()))!!
        assertTrue(adv.batteryObserved); assertNull(adv.batteryPercent)
    }
}
