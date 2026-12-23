package com.julian.panicbutton.guardian

import java.util.Calendar
import java.util.Locale
import java.util.TimeZone

enum class StatusFrequency { OFF, DAILY, WEEKLY }

/** v1.6.0: when the periodic status SMS is due. Pure. [weekday] uses java.util.Calendar numbers. */
data class StatusPlan(
    val frequency: StatusFrequency = StatusFrequency.OFF,
    val weekday: Int = Calendar.MONDAY,
    val hour: Int = 10,
    val minute: Int = 0
) {
    val enabled: Boolean get() = frequency != StatusFrequency.OFF

    fun time(): String = String.format(Locale.ROOT, "%d:%02d", hour, minute)

    fun every(): String = if (frequency == StatusFrequency.WEEKLY) "cada ${WEEKDAYS[weekday]}" else "cada dia"

    /** First planned instant strictly after [nowWall], in local time (daylight saving included). */
    fun nextAfter(nowWall: Long, zone: TimeZone = TimeZone.getDefault()): Long {
        if (!enabled) return -1L
        val c = Calendar.getInstance(zone).apply {
            timeInMillis = nowWall
            set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, minute); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        while (c.timeInMillis <= nowWall || (frequency == StatusFrequency.WEEKLY && c.get(Calendar.DAY_OF_WEEK) != weekday))
            c.add(Calendar.DAY_OF_MONTH, 1)
        return c.timeInMillis
    }

    /** A late message (phone off, no signal) waits for the morning instead of waking anybody. */
    fun due(nextWall: Long, nowWall: Long, zone: TimeZone = TimeZone.getDefault()): Boolean {
        if (!enabled || nextWall <= 0L || nowWall < nextWall) return false
        if (nowWall - nextWall <= LATE_MS) return true
        return Calendar.getInstance(zone).apply { timeInMillis = nowWall }.get(Calendar.HOUR_OF_DAY) in QUIET_END until QUIET_START
    }

    /** True when the stored instant cannot belong to this plan (never set, or the clock moved back). */
    fun stale(nextWall: Long, nowWall: Long): Boolean = enabled && (nextWall <= 0L || nextWall - nowWall > MAX_AHEAD_MS)

    companion object {
        const val LATE_MS = 2 * 60 * 60_000L
        const val QUIET_START = 22
        const val QUIET_END = 9
        private const val MAX_AHEAD_MS = 8L * 24 * 60 * 60_000L
        /** Shown in SMS, so without accents. */
        val WEEKDAYS = mapOf(Calendar.MONDAY to "lunes", Calendar.TUESDAY to "martes", Calendar.WEDNESDAY to "miercoles",
            Calendar.THURSDAY to "jueves", Calendar.FRIDAY to "viernes", Calendar.SATURDAY to "sabado", Calendar.SUNDAY to "domingo")
    }
}
