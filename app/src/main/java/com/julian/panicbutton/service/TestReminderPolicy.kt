package com.julian.panicbutton.service

/**
 * v1.3.1: monthly reminder to run a full PRUEBA. Failures outside the phone (a contact who changed
 * number, SIM without credit, carrier blocking SMS) are only revealed by a real end-to-end test.
 * Advisory only: it never blocks or changes the alert itself.
 */
object TestReminderPolicy {
    const val DUE_AFTER_MS = 30L * 24 * 60 * 60_000L
    private const val DAY_MS = 24 * 60 * 60_000L

    /** Days since the last test (or since the baseline when none), or null when not yet due. */
    fun daysSince(lastTestWall: Long, baselineWall: Long, nowWall: Long): Long? {
        val since = maxOf(lastTestWall, baselineWall)
        if (since <= 0L || nowWall < since) return null // Unknown start or clock moved back: never nag.
        val elapsed = nowWall - since
        return if (elapsed >= DUE_AFTER_MS) elapsed / DAY_MS else null
    }
}
