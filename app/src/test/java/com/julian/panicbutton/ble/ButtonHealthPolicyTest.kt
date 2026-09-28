package com.julian.panicbutton.ble

import org.junit.Assert.*
import org.junit.Test

class ButtonHealthPolicyTest {
    @Test fun currentBootUsesMonotonicTimeEvenIfWallClockMovesBackwards() {
        val age=ButtonHealthPolicy.ageMs(
            9_000_000L,1_000_000L,7,
            8_000_000L,900_000L,7,
            1_000L,1_000_000L+46*60_000L,7
        )
        assertEquals(46*60_000L,age)
        assertTrue(age!!>=ButtonHealthPolicy.STALE_AFTER_MS)
    }
    @Test fun rebootGetsAFreshMonotonicGracePeriodBeforeFallingBackToWallClock() {
        val age=ButtonHealthPolicy.ageMs(
            9_000_000L,1_000_000L,6,
            10_000_000L,100_000L,7,
            1_000L,100_000L+44*60_000L,7
        )
        assertEquals(44*60_000L,age)
    }
    @Test fun rebootGraceIsNotPresentedAsANewSignal() {
        val signalAge=ButtonHealthPolicy.signalAgeMs(
            9_400_000L,1_000_000L,6,
            10_000_000L,100_000L,7
        )
        assertEquals(600_000L,signalAge)
        assertFalse(ButtonHealthPolicy.seenThisBoot(1_000_000L,6,7))
        assertTrue(ButtonHealthPolicy.seenThisBoot(90_000L,7,7))
    }
    @Test fun healthNeedsAFreshCheckInTheCurrentBoot() {
        assertFalse(ButtonHealthPolicy.healthVerifiedThisBoot(-1L,-1,100_000L,7))
        assertFalse(ButtonHealthPolicy.healthVerifiedThisBoot(10_000L,6,20_000L,7))
        assertTrue(ButtonHealthPolicy.healthVerifiedThisBoot(10_000L,7,20_000L,7))
        assertFalse(ButtonHealthPolicy.healthVerifiedThisBoot(10_000L,7,10_000L+ButtonHealthPolicy.HEALTH_FRESH_MS+1,7))
    }
    @Test fun beaconHealthUsesFastSupervisionWithoutCallingOneMissAFailure() {
        assertEquals(12_000L,ButtonHealthPolicy.BEACON_EXPECTED_MS)
        assertEquals(ButtonHealthPolicy.SignalState.FRESH,ButtonHealthPolicy.signalState(59_000L))
        assertEquals(ButtonHealthPolicy.SignalState.DELAYED,ButtonHealthPolicy.signalState(61_000L))
        assertEquals(ButtonHealthPolicy.SignalState.DEGRADED,ButtonHealthPolicy.signalState(3*60_000L))
        assertEquals(ButtonHealthPolicy.SignalState.STALE,ButtonHealthPolicy.signalState(5*60_000L))
    }
    @Test fun batteryHasCriticalThresholdAndMustBeFresh() {
        assertTrue(ButtonHealthPolicy.criticalBattery(10)); assertFalse(ButtonHealthPolicy.criticalBattery(11))
        assertTrue(ButtonHealthPolicy.batteryFresh(4*60_000L)); assertFalse(ButtonHealthPolicy.batteryFresh(6*60_000L))
    }

    @Test fun batteryWarningIsConservative() {
        assertFalse(ButtonHealthPolicy.lowBattery(null)); assertFalse(ButtonHealthPolicy.lowBattery(21))
        assertTrue(ButtonHealthPolicy.lowBattery(20)); assertTrue(ButtonHealthPolicy.lowBattery(5))
    }
}
