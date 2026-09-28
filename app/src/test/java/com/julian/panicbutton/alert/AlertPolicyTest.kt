package com.julian.panicbutton.alert

import com.julian.panicbutton.sms.AlertMessage
import org.junit.Assert.*
import org.junit.Test

class AlertPolicyTest {
    @Test fun clockChangeCannotExtendAlarmWithinBoot() {
        assertEquals(50_000,AlertPolicy.age(500_000,10_000,4,1,60_000,4))
    }
    @Test fun rebootUsesWallAgeAndRejectsOldOrFutureEvents() {
        val old=AlertPolicy.age(1,1,4,2_000_000,100,5)
        assertFalse(AlertPolicy.mayAutomate(old,"OPEN")); assertFalse(AlertPolicy.mayAutomate(-1,"OPEN"))
    }
    @Test fun fullEmergencyAndTrackingHaveIndependentHorizons() {
        assertEquals(30 * 60_000L, AlertPolicy.WINDOW_MS)
        assertEquals(2 * 60 * 60_000L, AlertPolicy.TRACKING_WINDOW_MS)
        assertTrue(AlertPolicy.mayAutomate(29 * 60_000L,"OPEN"))
        assertFalse(AlertPolicy.mayAutomate(AlertPolicy.WINDOW_MS,"OPEN"))
        assertTrue(AlertPolicy.mayTrack(90 * 60_000L,"OPEN"))
        assertFalse(AlertPolicy.mayTrack(AlertPolicy.TRACKING_WINDOW_MS,"OPEN"))
        assertTrue(AlertPolicy.mayAutomate(40 * 60_000L,"OPEN",45 * 60_000L))
        assertTrue(AlertPolicy.mayTrack(150 * 60_000L,"OPEN",160 * 60_000L))
        assertFalse(AlertPolicy.mayRetrySms(31 * 60_000L,"OPEN",30 * 60_000L,120 * 60_000L,false))
        assertTrue(AlertPolicy.mayRetrySms(31 * 60_000L,"OPEN",30 * 60_000L,120 * 60_000L,true))
        assertFalse(AlertPolicy.mayRetrySms(120 * 60_000L,"OPEN",30 * 60_000L,120 * 60_000L,true))
        for(state in listOf("CANCELLED","AUTO_FINISHED","UNRESOLVED","COUNTDOWN")) {
            assertFalse(AlertPolicy.mayAutomate(10_000,state)); assertFalse(AlertPolicy.mayTrack(10_000,state))
        }
    }
    @Test fun retriesAreBoundedButSpreadAcrossTheEmergency() {
        assertEquals(15_000L,AlertPolicy.retryDelay(1)); assertEquals(45_000L,AlertPolicy.retryDelay(2))
        assertEquals(180_000L,AlertPolicy.retryDelay(3)); assertEquals(300_000L,AlertPolicy.retryDelay(4))
        assertNull(AlertPolicy.retryDelay(5)); assertNull(AlertPolicy.retryDelay(99))
        assertEquals(60_000L,AlertPolicy.RETRIGGER_COOLDOWN_MS)
        assertEquals(75_000L,AlertPolicy.UNKNOWN_RETRY_DELAY_MS)
        assertEquals(60_000L,AlertPolicy.SERVICE_RECHECK_MS)
        assertEquals(5,AlertPolicy.MAX_SMS_ATTEMPTS)
    }
    @Test fun modemNoServiceCallbackCannotImmediatelyBurnTheRetryBudget() {
        assertFalse(AlertPolicy.serviceRetryReady(4_000L,60_000L,false,true))
        assertTrue(AlertPolicy.serviceRetryReady(60_000L,60_000L,false,true))
        assertTrue(AlertPolicy.serviceRetryReady(5_000L,60_000L,true,true))
        assertFalse(AlertPolicy.serviceRetryReady(120_000L,60_000L,true,false))
        assertEquals(60_000L,AlertPolicy.serviceRetryDelay(1)); assertEquals(120_000L,AlertPolicy.serviceRetryDelay(2))
        assertEquals(300_000L,AlertPolicy.serviceRetryDelay(3)); assertEquals(600_000L,AlertPolicy.serviceRetryDelay(4)); assertNull(AlertPolicy.serviceRetryDelay(5))
    }
    @Test fun oldAdvertisementsCannotReplayAnEmergencyAfterLongSleep() {
        assertTrue(AlertPolicy.freshAdvertisement(80_000,79_000)); assertFalse(AlertPolicy.freshAdvertisement(80_000,10_000)); assertFalse(AlertPolicy.freshAdvertisement(80_000,90_000))
    }
    @Test fun dedupDoesNotBlockADifferentPressOrALaterEmergency() {
        assertTrue(AlertPolicy.repeatedPacket("AA","AA",8_000,7_000)); assertFalse(AlertPolicy.repeatedPacket("AB","AA",8_000,7_000)); assertFalse(AlertPolicy.repeatedPacket("AA","AA",13_000,7_000)); assertFalse(AlertPolicy.repeatedPacket("AA","AA",100,7_000))
    }
    @Test fun firstAlertContainsOriginAndNoReplyProtocol() {
        val sms=AlertMessage.initial("Botón Papá",true,"Texto guardado")
        assertTrue(sms.contains("Botón Papá")); assertTrue(sms.contains("Texto guardado"))
        assertFalse(sms.contains("LLAMAME")); assertFalse(sms.contains("OK ")); assertFalse(sms.contains("Ref "))
    }
}
