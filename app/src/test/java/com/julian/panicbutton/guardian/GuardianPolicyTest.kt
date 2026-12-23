package com.julian.panicbutton.guardian

import com.julian.panicbutton.guardian.GuardianPolicy.PROBLEM_AFTER_MS
import com.julian.panicbutton.guardian.GuardianPolicy.REMINDER_AFTER_MS
import com.julian.panicbutton.guardian.ProblemKind.*
import org.junit.Assert.*
import org.junit.Test

class GuardianPolicyTest {
    private val t0 = 1_800_000_000_000L
    private val none = emptySet<ProblemKind>()

    @Test fun shortTransientsAreNeverTold() {
        var d = GuardianPolicy.evaluate(GuardianState(), setOf(BLUETOOTH), t0)
        assertEquals(GuardianNotice.NONE, d.notice); assertTrue(GuardianPolicy.unsettled(d))
        d = GuardianPolicy.evaluate(d.state, setOf(BLUETOOTH), t0 + PROBLEM_AFTER_MS - 1)
        assertEquals(GuardianNotice.NONE, d.notice)
        d = GuardianPolicy.evaluate(d.state, none, t0 + PROBLEM_AFTER_MS + 5)
        assertEquals(GuardianNotice.NONE, d.notice); assertEquals(GuardianState(), d.state)
        assertFalse(GuardianPolicy.unsettled(d))
    }

    @Test fun oneSmsThenRemindersThenResolved() {
        var s = GuardianPolicy.evaluate(GuardianState(), setOf(BLUETOOTH), t0).state
        val told = t0 + PROBLEM_AFTER_MS
        var d = GuardianPolicy.evaluate(s, setOf(BLUETOOTH), told); s = d.state
        assertEquals(GuardianNotice.PROBLEM, d.notice)
        assertEquals(GuardianNotice.NONE, GuardianPolicy.evaluate(s, setOf(BLUETOOTH), told + 60_000).notice)
        d = GuardianPolicy.evaluate(s, setOf(BLUETOOTH), told + REMINDER_AFTER_MS); s = d.state
        assertEquals(GuardianNotice.REMINDER, d.notice)
        d = GuardianPolicy.evaluate(s, none, told + REMINDER_AFTER_MS + 1)
        assertEquals(GuardianNotice.RESOLVED, d.notice); assertEquals(GuardianState(), d.state)
    }

    @Test fun phoneBatteryIsToldAtOnceAndASecondProblemIsAlsoTold() {
        var d = GuardianPolicy.evaluate(GuardianState(), setOf(PHONE_BATTERY), t0)
        assertEquals(GuardianNotice.PROBLEM, d.notice)
        d = GuardianPolicy.evaluate(d.state, setOf(PHONE_BATTERY, BLUETOOTH), t0 + 1)
        assertEquals(GuardianNotice.NONE, d.notice); assertEquals(setOf(PHONE_BATTERY), d.confirmed)
        d = GuardianPolicy.evaluate(d.state, setOf(PHONE_BATTERY, BLUETOOTH), t0 + 1 + PROBLEM_AFTER_MS)
        assertEquals(GuardianNotice.PROBLEM, d.notice); assertEquals(setOf(PHONE_BATTERY, BLUETOOTH), d.confirmed)
        // One of the two is fixed: nothing is announced until all is well.
        assertEquals(GuardianNotice.NONE, GuardianPolicy.evaluate(d.state, setOf(BLUETOOTH), t0 + 2 + PROBLEM_AFTER_MS).notice)
    }

    @Test fun clockGoingBackwardsRestartsTheCount() {
        val d = GuardianPolicy.evaluate(GuardianState(since = mapOf(BLUETOOTH to t0 + 10 * PROBLEM_AFTER_MS)), setOf(BLUETOOTH), t0)
        assertEquals(GuardianNotice.NONE, d.notice); assertEquals(t0, d.state.since[BLUETOOTH])
    }
}
