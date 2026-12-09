package com.julian.panicbutton.service

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class IdleWatchdogTest {
    private val interval = IdleWatchdog.INTERVAL_MS

    @Test
    fun neverScheduledIsOverdue() {
        assertTrue(IdleWatchdog.overdue(-1L, 1_000L))
        assertTrue(IdleWatchdog.overdue(0L, 1_000L))
    }

    @Test
    fun pendingAlarmIsNotOverdue() {
        val scheduledAt = 1_000_000L
        assertFalse(IdleWatchdog.overdue(scheduledAt, scheduledAt - interval))
        assertFalse(IdleWatchdog.overdue(scheduledAt, scheduledAt))
    }

    @Test
    fun lateDeliveryWithinOneIntervalIsTolerated() {
        val scheduledAt = 1_000_000L
        assertFalse(IdleWatchdog.overdue(scheduledAt, scheduledAt + interval))
    }

    @Test
    fun chainMissingForMoreThanOneIntervalIsOverdue() {
        val scheduledAt = 1_000_000L
        assertTrue(IdleWatchdog.overdue(scheduledAt, scheduledAt + interval + 1))
    }

    @Test
    fun settleWindowCoversOneShellyBeaconAndFitsInsideWakeLock() {
        assertTrue(IdleWatchdog.SETTLE_MS > 12_000L)
        assertTrue(IdleWatchdog.HOLD_MS > IdleWatchdog.SETTLE_MS)
    }
}
