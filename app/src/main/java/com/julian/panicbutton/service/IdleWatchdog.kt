package com.julian.panicbutton.service

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.SystemClock

/**
 * System alarm that wakes the CPU while the phone is in deep sleep / Doze.
 *
 * The foreground service runs its BLE watchdog and health check on a 1 s Handler tick. That tick
 * is driven by uptime, which stops while the CPU sleeps. As long as the Shelly beacon keeps
 * arriving, every advertisement wakes the CPU and the tick advances. If the button goes silent
 * (dead battery, out of range, Beacon Mode lost), nothing wakes the CPU and the "button not
 * detected" critical warning could be postponed for hours. This alarm guarantees a periodic check.
 *
 * It is only a supervision wake-up: it NEVER triggers an alert by itself.
 */
object IdleWatchdog {
    /** Doze allows roughly one allow-while-idle alarm every ~9 min per app; 10 min stays inside. */
    const val INTERVAL_MS = 10 * 60_000L
    /** Time given to the repaired BLE routes to receive the next beacon (Shelly: every ~12 s). */
    const val SETTLE_MS = 15_000L
    /** Partial wake lock held while repairing, waiting for a beacon and evaluating health. */
    const val HOLD_MS = 30_000L
    private const val REQUEST_CODE = 2101

    enum class Mode { EXACT, INEXACT, UNAVAILABLE }

    /** Pure rule: the chain is considered broken if the expected fire time passed long ago. */
    fun overdue(scheduledAtElapsed: Long, nowElapsed: Long): Boolean =
        scheduledAtElapsed <= 0L || nowElapsed - scheduledAtElapsed > INTERVAL_MS

    private fun pending(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context,
        REQUEST_CODE,
        Intent(context, IdleWatchdogReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    fun exactAllowed(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < 31) return true
        val am = context.getSystemService(AlarmManager::class.java) ?: return false
        return runCatching { am.canScheduleExactAlarms() }.getOrDefault(false)
    }

    /**
     * Schedules (or replaces) the next wake-up. The same PendingIntent is reused, so calling this
     * repeatedly never stacks alarms. Returns the elapsed-realtime instant scheduled, or -1.
     */
    fun schedule(context: Context): Long {
        val am = context.getSystemService(AlarmManager::class.java) ?: run { lastMode = Mode.UNAVAILABLE; return -1L }
        val at = SystemClock.elapsedRealtime() + INTERVAL_MS
        val pi = pending(context)
        val exact = exactAllowed(context)
        val result = runCatching {
            if (exact) {
                am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi)
                Mode.EXACT
            } else {
                am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi)
                Mode.INEXACT
            }
        }.recoverCatching {
            // Exact-alarm permission may be revoked between the check and the call.
            am.setAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi)
            Mode.INEXACT
        }
        lastMode = result.getOrDefault(Mode.UNAVAILABLE)
        scheduledAtElapsed = if (result.isSuccess) at else -1L
        return scheduledAtElapsed
    }

    fun cancel(context: Context) {
        runCatching { context.getSystemService(AlarmManager::class.java)?.cancel(pending(context)) }
        lastMode = Mode.UNAVAILABLE
        scheduledAtElapsed = -1L
    }

    /** Next fire time known to this process (shared by the receiver and the service); -1 if none. */
    @Volatile
    var scheduledAtElapsed: Long = -1L
        private set

    @Volatile
    var lastMode: Mode = Mode.UNAVAILABLE
        private set
}
