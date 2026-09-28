package com.julian.panicbutton.alert

import org.junit.Assert.assertEquals
import org.junit.Test

class AlertModePolicyTest {
    @Test fun sameModeReusesActiveSession() {
        assertEquals(AlertModePolicy.Transition.REUSE,AlertModePolicy.transition(false,false))
        assertEquals(AlertModePolicy.Transition.REUSE,AlertModePolicy.transition(true,true))
    }

    @Test fun realActivationClosesPersistedTest() {
        assertEquals(
            AlertModePolicy.Transition.CLOSE_TEST_AND_CREATE_REAL,
            AlertModePolicy.transition(existingTest=true,requestedTest=false)
        )
    }

    @Test fun testNeverReplacesActiveRealEmergency() {
        assertEquals(
            AlertModePolicy.Transition.REJECT_TEST,
            AlertModePolicy.transition(existingTest=false,requestedTest=true)
        )
    }
}
