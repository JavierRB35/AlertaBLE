package com.julian.panicbutton.service

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TestReminderPolicyTest {
    private val day = 24 * 60 * 60_000L
    private val t0 = 1_700_000_000_000L

    @Test fun recentTestIsNotDue() = assertNull(TestReminderPolicy.daysSince(t0, t0 - 90 * day, t0 + 29 * day))
    @Test fun oldTestIsDue() = assertEquals(31L, TestReminderPolicy.daysSince(t0, t0 - 90 * day, t0 + 31 * day))
    @Test fun noTestCountsFromBaseline() {
        assertNull(TestReminderPolicy.daysSince(0L, t0, t0 + 10 * day))
        assertEquals(30L, TestReminderPolicy.daysSince(0L, t0, t0 + 30 * day))
    }
    @Test fun unknownStartNeverNags() = assertNull(TestReminderPolicy.daysSince(0L, 0L, t0))
    @Test fun clockBackwardsNeverNags() = assertNull(TestReminderPolicy.daysSince(t0, 0L, t0 - day))
}
