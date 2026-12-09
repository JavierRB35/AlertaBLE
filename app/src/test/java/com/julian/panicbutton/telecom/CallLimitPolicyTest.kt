package com.julian.panicbutton.telecom

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CallLimitPolicyTest {
    private val fiveMin = 5 * 60_000L

    @Test fun hangsUpOnlyAfterLimit() {
        assertFalse(CallLimitPolicy.shouldHangUp(fiveMin, fiveMin - 1, false, false, true))
        assertTrue(CallLimitPolicy.shouldHangUp(fiveMin, fiveMin, false, false, true))
    }

    @Test fun noLimitNeverHangsUp() {
        assertFalse(CallLimitPolicy.shouldHangUp(0L, 60 * 60_000L, false, false, true))
    }

    @Test fun neverInsistsAfterOneAttempt() {
        assertFalse(CallLimitPolicy.shouldHangUp(fiveMin, 2 * fiveMin, true, false, true))
    }

    @Test fun neverCutsAfterAnIncomingCallRang() {
        assertFalse(CallLimitPolicy.shouldHangUp(fiveMin, 2 * fiveMin, false, true, true))
    }

    @Test fun neverActsWhileRingingOrIdle() {
        assertFalse(CallLimitPolicy.shouldHangUp(fiveMin, 2 * fiveMin, false, false, false))
    }

    @Test fun unknownStoredValueFallsBackToDefault() {
        assertEquals(CallLimitPolicy.DEFAULT_MINUTES, CallLimitPolicy.normalize(7))
        assertEquals(0, CallLimitPolicy.normalize(0))
        assertEquals(3 * 60_000L, CallLimitPolicy.limitMs(3))
        assertEquals("sin límite", CallLimitPolicy.label(0))
    }
}
