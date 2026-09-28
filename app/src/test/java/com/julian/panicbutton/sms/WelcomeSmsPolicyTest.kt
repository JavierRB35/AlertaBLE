package com.julian.panicbutton.sms

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WelcomeSmsPolicyTest {
    @Test fun automaticBudgetStopsAfterThreeAttempts() {
        assertFalse(WelcomeSmsPolicy.exhausted(0))
        assertFalse(WelcomeSmsPolicy.exhausted(2))
        assertTrue(WelcomeSmsPolicy.exhausted(3))
        assertTrue(WelcomeSmsPolicy.exhausted(8))
    }

    @Test fun retryDelaysAreBounded() {
        assertEquals(60_000L,WelcomeSmsPolicy.retryDelayAfterFailure(1))
        assertEquals(5*60_000L,WelcomeSmsPolicy.retryDelayAfterFailure(2))
        assertNull(WelcomeSmsPolicy.retryDelayAfterFailure(3))
    }

    @Test fun failedFinalNeverRetriesAutomatically() {
        assertFalse(WelcomeSmsPolicy.retryReady("FAILED_FINAL",3,Long.MAX_VALUE,0L))
    }

    @Test fun failedStateHonoursCooldown() {
        assertFalse(WelcomeSmsPolicy.retryReady("FAILED",1,1_000L,2_000L))
        assertTrue(WelcomeSmsPolicy.retryReady("FAILED",1,2_000L,2_000L))
    }
}
